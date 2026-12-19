// Runs one discussion: every agent answers, then reviews the others' answers for the chosen number of
// rounds, then the judge writes the single best answer. Same prompts and rules as the Java app.
import { ask } from './providers';
import { t } from './i18n';
import type { Agent, Cell, Keys, Run } from './store';

const BASE = (name: string, role: string) =>
  `You are ${name}, one of several AI agents in a council that answers a person's question together. `
  + `Your role: ${role}\nWrite in plain language. Use short Markdown (headings, bullets) only where it helps.\n`
  + 'Reply in the same language as the person\'s question.';

function reviewPrompt(q: string, me: number, agents: Agent[], prev: (Cell | null)[]) {
  let u = `The person asked:\n\n${q}\n\nYour previous answer:\n\n${prev[me]?.text ?? ''}\n\nThe other agents answered:\n\n`;
  agents.forEach((a, i) => {
    if (i !== me && prev[i]) u += `### ${a.name}\n${prev[i]!.text}\n\n`;
  });
  return u + 'Read the other answers critically. First, in 2-4 bullets under "Review", say what they got right that you '
    + 'missed and what they got wrong. Then, under "Improved answer", give your best complete answer, '
    + 'keeping what was right in yours and adopting what was better in theirs. Don\'t agree just to agree. '
    + 'Keep the two headings "Review" and "Improved answer" exactly as written, in English.';
}

/** With one agent, its review-round answer has an "Improved answer" part: show just that. */
function finalText(s: string) {
  const i = s.indexOf('Improved answer');
  if (i < 0) return s;
  const nl = s.indexOf('\n', i);
  return nl < 0 ? s : s.slice(nl + 1).trim();
}

export function newRun(question: string, rounds: number, judge: Agent): Run {
  return { time: Date.now(), question, rounds, judge: judge.name, transcript: [] };
}

/**
 * Fills in `run` as answers arrive; `onUpdate` gets a fresh copy after every change.
 * Stops quietly when `signal` aborts (the person tapped Stop).
 */
export async function discuss(run: Run, agents: Agent[], judge: Agent, keys: Keys, onUpdate: (r: Run) => void, signal: AbortSignal) {
  const push = () => { if (!signal.aborted) onUpdate(structuredCopy(run)); };
  const q = run.question;
  try {
    const latest: (Cell | null)[] = agents.map(() => null); // each agent's newest good answer
    for (let r = 1; r <= run.rounds; r++) {
      if (signal.aborted) return;
      const round: Cell[] = agents.map((a) => ({ name: a.name, pending: true }));
      run.transcript.push(round);
      push();
      const prev = [...latest];
      await Promise.all(agents.map(async (a, i) => {
        if (r > 1 && !prev[i]) { // failed earlier: sit this round out
          round[i] = { name: a.name, error: t('skipped') };
          return;
        }
        const user = r === 1 ? q : reviewPrompt(q, i, agents, prev);
        const rep = await ask(a.provider, keys[a.provider] ?? '', a.model, BASE(a.name, a.role), user, signal);
        round[i] = rep.error !== undefined ? { name: a.name, ms: rep.ms, error: rep.error } : { name: a.name, ms: rep.ms, text: rep.text };
        push();
      }));
      if (signal.aborted) return;
      let good = 0;
      round.forEach((c, i) => { if (c.text) { latest[i] = c; good++; } });
      if (good === 0) break;
      if (good === 1 && agents.length > 1 && r === 1) break; // nothing to discuss with one answer
    }

    if (signal.aborted) return;
    const answers = agents.flatMap((a, i) => (latest[i] ? [`### ${a.name}\n${latest[i]!.text}`] : []));
    if (answers.length === 0) {
      run.final_error = t('no_agent_answered');
    } else if (answers.length === 1) {
      const only = latest.find((l) => l)!;
      run.final = finalText(only.text ?? '');
      run.final_by = only.name;
    } else {
      run.final_pending = true;
      push();
      const sys = BASE(judge.name, `Judge. ${judge.role}`);
      const u = `The person asked:\n\n${q}\n\nAfter discussing it, the council's final answers are:\n\n${answers.join('\n\n')}\n\n`
        + 'Write the single best answer for the person. Keep what the answers agree on and what is '
        + 'best argued; fix anything wrong; settle disagreements with a clear call. Do not mention the '
        + 'council or the agents in the answer itself. After the answer, add a short section titled '
        + '"Where they differed" with at most 3 bullets, or "They agreed" if there were no real differences.';
      const rep = await ask(judge.provider, keys[judge.provider] ?? '', judge.model, sys, u, signal);
      delete run.final_pending;
      if (rep.error !== undefined) run.final_error = t('judge_failed', judge.name, rep.error);
      else Object.assign(run, { final: rep.text, final_by: judge.name, final_ms: rep.ms });
    }
  } catch (e) {
    run.final_error = t('went_wrong', e instanceof Error ? e.message : String(e));
  }
  push();
}

export function structuredCopy<T>(x: T): T {
  return JSON.parse(JSON.stringify(x)) as T;
}

export function hasFinal(run: Run) {
  return run.final !== undefined || run.final_pending === true || run.final_error !== undefined;
}
