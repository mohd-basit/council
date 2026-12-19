// App state: agents, settings, keys, history and the discussion that is running.
import React, { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react';
import * as Haptics from 'expo-haptics';
import { discuss, newRun, structuredCopy } from './council';
import {
  judgeOf, loadHistory, loadKeys, loadSettings, readyAgents, saveHistory, saveKey, saveSettings,
  type Agent, type Keys, type Run, type Settings,
} from './store';
import type { ProviderId } from './providers';

/** Which part of a run is shown: the best answer or a round index. */
export type Section = 'best' | number;

type Council = {
  loaded: boolean;
  settings: Settings;
  keys: Keys;
  history: Run[];
  ready: Agent[];
  judge: Agent | undefined;
  /** The run on the Ask screen (running or finished), or null for the welcome screen. */
  current: Run | null;
  running: boolean;
  section: Section;
  setSection: (s: Section) => void;
  draft: string;
  setDraft: (s: string) => void;
  start: (question: string) => void;
  stop: () => void;
  clearCurrent: () => void;
  updateSettings: (change: (s: Settings) => Settings) => void;
  updateAgent: (id: string, change: Partial<Agent>) => void;
  setKey: (p: ProviderId, key: string | null) => Promise<void>;
  updateRun: (run: Run) => void;
  deleteRun: (time: number) => void;
  clearHistory: () => void;
};

const Ctx = createContext<Council | null>(null);
export const useCouncil = () => useContext(Ctx)!;

export function CouncilProvider({ children }: { children: React.ReactNode }) {
  const [settings, setSettings] = useState<Settings>(() => loadSettings());
  const [history, setHistory] = useState<Run[]>(() => loadHistory());
  const [keys, setKeys] = useState<Keys>({});
  const [loaded, setLoaded] = useState(false);
  const [current, setCurrent] = useState<Run | null>(null);
  const [running, setRunning] = useState(false);
  const [section, setSectionState] = useState<Section>('best');
  const [draft, setDraft] = useState('');
  const abort = useRef<AbortController | null>(null);
  const userPicked = useRef(false); // the person chose a section; don't jump while answers arrive

  useEffect(() => {
    loadKeys().then((k) => { setKeys(k); setLoaded(true); }).catch(() => setLoaded(true));
    return () => abort.current?.abort();
  }, []);

  const ready = useMemo(() => readyAgents(settings, keys), [settings, keys]);
  const judge = ready.length ? judgeOf(ready, settings.judge) : undefined;

  const updateSettings = useCallback((change: (s: Settings) => Settings) => {
    setSettings((s) => { const n = change(s); saveSettings(n); return n; });
  }, []);

  const updateAgent = useCallback((id: string, change: Partial<Agent>) => {
    updateSettings((s) => ({ ...s, agents: s.agents.map((a) => (a.id === id ? { ...a, ...change } : a)) }));
  }, [updateSettings]);

  const setKey = useCallback(async (p: ProviderId, key: string | null) => {
    await saveKey(p, key);
    setKeys((k) => { const n = { ...k }; if (key && key.trim()) n[p] = key.trim(); else delete n[p]; return n; });
  }, []);

  const writeHistory = useCallback((change: (h: Run[]) => Run[]) => {
    setHistory((h) => { const n = change(h); saveHistory(n); return n; });
  }, []);

  const setSection = useCallback((s: Section) => { userPicked.current = true; setSectionState(s); }, []);

  const start = useCallback((question: string) => {
    if (!judge || !ready.length) return;
    abort.current?.abort();
    const ctl = new AbortController();
    abort.current = ctl;
    const run = newRun(question, settings.rounds, judge);
    userPicked.current = false;
    setSectionState(0);
    setCurrent(structuredCopy(run));
    setRunning(true);
    setDraft('');
    discuss(run, ready, judge, keys, (r) => {
      setCurrent(r);
      if (!userPicked.current) {
        setSectionState(r.final !== undefined || r.final_pending || r.final_error !== undefined ? 'best' : Math.max(0, r.transcript.length - 1));
      }
    }, ctl.signal).then(() => {
      if (ctl.signal.aborted) return;
      setRunning(false);
      writeHistory((h) => [structuredCopy(run), ...h]);
      Haptics.notificationAsync(Haptics.NotificationFeedbackType.Success).catch(() => {});
    });
  }, [judge, ready, settings.rounds, keys, writeHistory]);

  const stop = useCallback(() => {
    abort.current?.abort();
    setRunning(false);
  }, []);

  const updateRun = useCallback((run: Run) => {
    setCurrent((c) => (c && c.time === run.time ? run : c));
    writeHistory((h) => h.map((r) => (r.time === run.time ? run : r)));
  }, [writeHistory]);

  const value: Council = {
    loaded, settings, keys, history, ready, judge, current, running, section, setSection, draft, setDraft,
    start, stop, clearCurrent: () => setCurrent(null), updateSettings, updateAgent, setKey, updateRun,
    deleteRun: (time) => writeHistory((h) => h.filter((r) => r.time !== time)),
    clearHistory: () => writeHistory(() => []),
  };
  return <Ctx.Provider value={value}>{children}</Ctx.Provider>;
}
