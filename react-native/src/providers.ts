// Calls the three providers over plain HTTPS (each one's REST endpoint, not three SDKs).
// Ported from the Java app's Providers.java; same requests, same error messages.
import { t } from './i18n';

export type ProviderId = 'anthropic' | 'openai' | 'google';
export const PROVIDERS: { id: ProviderId; name: string; keyHelp: string }[] = [
  { id: 'anthropic', name: 'Claude (Anthropic)', keyHelp: 'console.anthropic.com › API keys' },
  { id: 'openai', name: 'ChatGPT (OpenAI)', keyHelp: 'platform.openai.com › API keys' },
  { id: 'google', name: 'Gemini (Google)', keyHelp: 'aistudio.google.com › Get API key' },
];
export const DEFAULT_CLAUDE_MODEL = 'claude-opus-5-5';

export function providerName(id: string): string {
  return PROVIDERS.find((p) => p.id === id)?.name ?? id;
}

/** One reply from one agent. */
export type Reply = { text?: string; error?: string; ms: number };

class Failure extends Error {}

const ANTHROPIC_VERSION = '2026-10-21';
/** Long answers can take minutes. */
const READ_TIMEOUT_MS = 300_000;

export async function ask(provider: string, key: string, model: string, system: string, user: string, signal?: AbortSignal): Promise<Reply> {
  const t0 = Date.now();
  try {
    let text: string;
    switch (provider) {
      case 'anthropic': text = await claude(key, model, system, user, signal); break;
      case 'openai': text = await openai(key, model, system, user, signal); break;
      case 'google': text = await gemini(key, model, system, user, signal); break;
      default: throw new Failure(t('err_unknown_provider'));
    }
    return { text, ms: Date.now() - t0 };
  } catch (e) {
    return { error: describe(e), ms: Date.now() - t0 };
  }
}

function describe(e: unknown): string {
  if (e instanceof Failure) return e.message;
  if (e instanceof Error && e.name === 'TimeoutError') return t('err_timeout');
  if (e instanceof Error && e.name === 'AbortError') return t('stopped');
  if (e instanceof TypeError) return t('err_no_connection', e.message);
  return t('err_unreadable', e instanceof Error ? e.name : 'Error');
}

/** Models that support Anthropic's server-side refusal fallback. */
function claudeFallback(model: string) {
  return model.startsWith('claude-opus-5') || model.startsWith('claude-sonnet-5-5') || model.startsWith('claude-fable-5');
}

async function claude(key: string, model: string, system: string, user: string, signal?: AbortSignal) {
  const body: Record<string, unknown> = {
    model, max_tokens: 16000, system,
    messages: [{ role: 'user', content: user }],
    output_config: { effort: 'high' },
  };
  const headers: Record<string, string> = { 'x-api-key': key, 'anthropic-version': ANTHROPIC_VERSION };
  if (claudeFallback(model)) {
    body.fallbacks = 'default';
    headers['anthropic-beta'] = 'server-side-fallback-2026-07-01';
  }
  const r = await call('POST', 'https://api.anthropic.com/v1/messages', headers, body, signal);
  if (r.stop_reason === 'refusal') throw new Failure(t('err_claude_declined'));
  let out = ((r.content ?? []) as { type: string; text?: string }[]).filter((b) => b.type === 'text').map((b) => b.text ?? '').join('');
  if (r.stop_reason === 'max_tokens') out += '\n\n' + t('reply_cut_off');
  return need(out);
}

async function openai(key: string, model: string, system: string, user: string, signal?: AbortSignal) {
  const r = await call('POST', 'https://api.openai.com/v1/chat/completions', { Authorization: `Bearer ${key}` }, {
    model, messages: [{ role: 'system', content: system }, { role: 'user', content: user }],
  }, signal);
  const msg = r.choices?.[0]?.message;
  if (!r.choices?.length) throw new Failure(t('err_empty'));
  if (msg?.refusal) throw new Failure(t('err_chatgpt_declined', msg.refusal));
  return need(msg?.content ?? '');
}

async function gemini(key: string, model: string, system: string, user: string, signal?: AbortSignal) {
  const m = model.startsWith('models/') ? model : `models/${model}`;
  const r = await call('POST', `https://generativelanguage.googleapis.com/v1beta/${m}:generateContent`, { 'x-goog-api-key': key }, {
    systemInstruction: { parts: [{ text: system }] },
    contents: [{ role: 'user', parts: [{ text: user }] }],
  }, signal);
  const c = r.candidates?.[0];
  if (!c) {
    throw new Failure(r.promptFeedback ? t('err_gemini_blocked', r.promptFeedback.blockReason ?? '') : t('err_empty'));
  }
  const out = ((c.content?.parts ?? []) as { text?: string; thought?: boolean }[]).filter((p) => !p.thought).map((p) => p.text ?? '').join('');
  if (!out && c.finishReason === 'SAFETY') throw new Failure(t('err_gemini_declined'));
  return need(out);
}

/** Asks the provider which chat models this key can use, newest first. */
export async function models(provider: string, key: string): Promise<string[]> {
  switch (provider) {
    case 'anthropic': {
      const r = await call('GET', 'https://api.anthropic.com/v1/models?limit=100', { 'x-api-key': key, 'anthropic-version': ANTHROPIC_VERSION });
      return ((r.data ?? []) as { id: string }[]).map((d) => d.id); // already newest first
    }
    case 'openai': {
      const r = await call('GET', 'https://api.openai.com/v1/models', { Authorization: `Bearer ${key}` });
      return ((r.data ?? []) as { id: string; created?: number }[])
        .filter(({ id }) => (id.startsWith('gpt-') || /^o\d/.test(id) || id.startsWith('chatgpt'))
          && !/(audio|realtime|tts|transcribe|image|search|embedding|instruct)/.test(id))
        .sort((a, b) => (b.created ?? 0) - (a.created ?? 0))
        .map((d) => d.id);
    }
    case 'google': {
      const r = await call('GET', 'https://generativelanguage.googleapis.com/v1beta/models?pageSize=200', { 'x-goog-api-key': key });
      return ((r.models ?? []) as { name: string; supportedGenerationMethods?: string[] }[])
        .filter((m) => m.supportedGenerationMethods?.includes('generateContent'))
        .map((m) => m.name.replace('models/', ''))
        .filter((id) => id.startsWith('gemini') && !/(embedding|image|tts|audio|live)/.test(id))
        .reverse(); // the list comes oldest first
    }
  }
  return [];
}

/** Model-list errors come back as readable text. */
export async function modelsOrError(provider: string, key: string): Promise<{ list?: string[]; error?: string }> {
  try {
    return { list: await models(provider, key) };
  } catch (e) {
    return { error: e instanceof Failure ? e.message : t('models_failed') };
  }
}

function need(s: string) {
  if (!s || !s.trim()) throw new Failure(t('err_empty'));
  return s.trim();
}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
async function call(method: string, url: string, headers: Record<string, string>, body?: unknown, signal?: AbortSignal): Promise<any> {
  // One controller for both the person's Stop and the time limit (no AbortSignal.any/timeout needed).
  const ctl = new AbortController();
  let timedOut = false;
  const timer = setTimeout(() => { timedOut = true; ctl.abort(); }, READ_TIMEOUT_MS);
  const stop = () => ctl.abort();
  signal?.addEventListener('abort', stop);
  let res: Response;
  let text: string;
  try {
    res = await fetch(url, {
      method,
      headers: { Accept: 'application/json', ...(body ? { 'Content-Type': 'application/json' } : {}), ...headers },
      body: body ? JSON.stringify(body) : undefined,
      signal: ctl.signal,
    });
    text = await res.text();
  } catch (e) {
    if (timedOut) throw new Failure(t('err_timeout'));
    throw e;
  } finally {
    clearTimeout(timer);
    signal?.removeEventListener('abort', stop);
  }
  if (!res.ok) throw new Failure(explain(res.status, text));
  return JSON.parse(text);
}

function explain(code: number, body: string) {
  let detail = '';
  try {
    const e = JSON.parse(body).error;
    detail = typeof e === 'object' && e ? String(e.message ?? '') : e != null ? String(e) : '';
  } catch {
    /* not JSON */
  }
  if (detail.length > 240) detail = detail.slice(0, 240) + '…';
  const what = code === 401 || code === 403 ? t('err_key_refused', code)
    : code === 404 ? t('err_model_not_found')
    : code === 429 ? t('err_rate_limit')
    : code >= 500 ? t('err_provider', code) : t('err_refused', code);
  return detail ? t('err_with_detail', what, detail) : what;
}
