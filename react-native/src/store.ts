// Everything Council keeps, all on this phone:
// - agents and settings: a JSON file in the app's private folder
// - history: the last 40 questions and answers, another JSON file
// - API keys: expo-secure-store (Android Keystore / iOS Keychain); only the last 4 characters are ever shown.
import { File, Paths } from 'expo-file-system';
import * as SecureStore from 'expo-secure-store';
import { DEFAULT_CLAUDE_MODEL, PROVIDERS, type ProviderId } from './providers';
import { t } from './i18n';

export type Agent = { id: string; name: string; provider: ProviderId; model: string; role: string; on: boolean; draft?: boolean };
export type Settings = { agents: Agent[]; judge: string | null; rounds: 1 | 2 | 3 };

/** One agent's turn in one round. */
export type Cell = { name: string; pending?: boolean; text?: string; error?: string; ms?: number; reported?: boolean; reported_reason?: string };
/** One question and everything the council said about it (same shape as the Java app's history). */
export type Run = {
  time: number; question: string; rounds: number; judge: string; transcript: Cell[][];
  final?: string; final_by?: string; final_ms?: number; final_error?: string; final_pending?: boolean;
  reported?: boolean; reported_reason?: string;
};

export const MAX_HISTORY = 40;
const settingsFile = () => new File(Paths.document, 'council.json');
const historyFile = () => new File(Paths.document, 'history.json');

function newId() {
  return `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 10)}`;
}

export function makeAgent(name: string, provider: ProviderId, model: string, role: string): Agent {
  return { id: newId(), name, provider, model, role, on: true };
}

function seed(): Settings {
  return {
    agents: [
      makeAgent('Claude', 'anthropic', DEFAULT_CLAUDE_MODEL, t('role_claude')),
      makeAgent('ChatGPT', 'openai', '', t('role_chatgpt')),
      makeAgent('Gemini', 'google', '', t('role_gemini')),
    ],
    judge: null,
    rounds: 2,
  };
}

function readJson<T>(f: File, fallback: T): T {
  try {
    return f.exists ? (JSON.parse(f.textSync()) as T) : fallback;
  } catch {
    return fallback;
  }
}

function writeJson(f: File, value: unknown) {
  if (!f.exists) f.create();
  f.write(JSON.stringify(value));
}

export function loadSettings(): Settings {
  const s = readJson<Settings | null>(settingsFile(), null);
  if (!s) {
    const fresh = seed();
    writeJson(settingsFile(), fresh);
    return fresh;
  }
  // A new agent left without tapping Save is thrown away, like an unsaved form.
  return { ...s, agents: s.agents.filter((a) => !a.draft) };
}

export function saveSettings(s: Settings) {
  writeJson(settingsFile(), s);
}

export function loadHistory(): Run[] {
  return readJson<Run[]>(historyFile(), []);
}

export function saveHistory(h: Run[]) {
  writeJson(historyFile(), h.slice(0, MAX_HISTORY));
}

/* ---------------- API keys ---------------- */

const keyName = (p: ProviderId) => `key_${p}`;
export type Keys = Partial<Record<ProviderId, string>>;

export async function loadKeys(): Promise<Keys> {
  const out: Keys = {};
  for (const p of PROVIDERS) {
    const v = await SecureStore.getItemAsync(keyName(p.id));
    if (v) out[p.id] = v;
  }
  return out;
}

export async function saveKey(p: ProviderId, secret: string | null) {
  if (!secret || !secret.trim()) await SecureStore.deleteItemAsync(keyName(p));
  else await SecureStore.setItemAsync(keyName(p), secret.trim());
}

/** "…a1b2" for display, never the whole key. */
export function keyHint(k?: string): string | null {
  return k && k.length >= 8 ? `…${k.slice(-4)}` : null;
}

/** Why an agent can't run yet, or null if it's ready. */
export function problem(a: Agent, keys: Keys): string | null {
  if (!keys[a.provider]) return t('needs_key', PROVIDERS.find((p) => p.id === a.provider)?.name ?? a.provider);
  if (!a.model) return t('pick_model');
  return null;
}

export function readyAgents(s: Settings, keys: Keys): Agent[] {
  return s.agents.filter((a) => a.on && !a.draft && problem(a, keys) === null);
}

/** Who writes the final answer: the chosen one, else a Claude agent, else the first. */
export function judgeOf(ready: Agent[], judgeId: string | null): Agent {
  return ready.find((a) => a.id === judgeId) ?? ready.find((a) => a.provider === 'anthropic') ?? ready[0];
}
