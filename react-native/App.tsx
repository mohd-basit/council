// Council: several AI agents (Claude, ChatGPT, Gemini) answer the same question, read each other's
// answers, improve their own, and one of them writes the final best answer.
import React, { useEffect, useState } from 'react';
import { BackHandler, View } from 'react-native';
import { SafeAreaProvider } from 'react-native-safe-area-context';
import { StatusBar } from 'expo-status-bar';
import { TabBar, ThemeProvider, TopBar, useDesignSystemFonts, useTheme, type TopBarAction } from '@personal/design-system';
import { t } from './src/i18n';
import { OverlayHost, useOverlays } from './src/overlays';
import { AgentEditScreen } from './src/screens/AgentEditScreen';
import { AgentsScreen } from './src/screens/AgentsScreen';
import { AskScreen } from './src/screens/AskScreen';
import { HistoryScreen, SavedRunScreen } from './src/screens/HistoryScreen';
import { CouncilProvider, useCouncil, type Section } from './src/state';

type Tab = 'ask' | 'agents' | 'history';
type Sub = { kind: 'agent'; id: string } | { kind: 'run'; time: number; section: Section } | null;

function Root() {
  const c = useCouncil();
  const { confirm } = useOverlays();
  const { colors } = useTheme();
  const [tab, setTab] = useState<Tab>('ask');
  const [sub, setSub] = useState<Sub>(null);

  /** Leaving a new agent without Save throws it away, like an unsaved form. */
  const dropDrafts = () => c.updateSettings((s) => (s.agents.some((a) => a.draft) ? { ...s, agents: s.agents.filter((a) => !a.draft) } : s));
  const back = () => {
    if (sub) { if (sub.kind === 'agent') dropDrafts(); setSub(null); return true; }
    if (tab !== 'ask') { setTab('ask'); return true; }
    return false;
  };
  useEffect(() => {
    const h = BackHandler.addEventListener('hardwareBackPress', back);
    return () => h.remove();
  });

  const tabNames: Record<Tab, string> = { ask: t('tab_ask'), agents: t('tab_agents'), history: t('tab_history') };
  const savedRun = sub?.kind === 'run' ? c.history.find((r) => r.time === sub.time) : undefined;
  const editing = sub?.kind === 'agent' ? c.settings.agents.find((a) => a.id === sub.id) : undefined;

  let title = tab === 'ask' ? t('app_name') : tabNames[tab];
  const actions: TopBarAction[] = [];
  if (editing) title = editing.name;
  if (savedRun) {
    title = t('answer_title');
    actions.push({ icon: 'delete', label: t('delete_question_title'), onPress: async () => {
      if (await confirm({ title: t('delete_question_title'), action: t('delete'), destructive: true })) {
        c.deleteRun(savedRun.time);
        setSub(null);
      }
    } });
  }
  if (tab === 'ask' && !sub && c.current && !c.running) {
    actions.push({ icon: 'add', label: t('hint_ask_another'), onPress: () => c.clearCurrent() });
  }

  return (
    <View style={{ flex: 1, backgroundColor: colors['background/canvas'] }}>
      <TopBar title={title} size={sub ? 'small' : 'large'} onBack={sub ? back : undefined} actions={actions} />
      <View style={{ flex: 1 }}>
        {editing ? (
          <AgentEditScreen key={editing.id} id={editing.id} onDone={() => setSub(null)} />
        ) : savedRun && sub?.kind === 'run' ? (
          <SavedRunScreen run={savedRun} section={sub.section} onSection={(s) => setSub({ ...sub, section: s })}
            onAskAgain={() => { c.clearCurrent(); c.setDraft(savedRun.question); setSub(null); setTab('ask'); }} />
        ) : tab === 'ask' ? (
          <AskScreen onSetUp={() => setTab('agents')} />
        ) : tab === 'agents' ? (
          <AgentsScreen onEdit={(id) => setSub({ kind: 'agent', id })} />
        ) : (
          <HistoryScreen onOpen={(time) => setSub({ kind: 'run', time, section: 'best' })} />
        )}
      </View>
      {!sub ? (
        <TabBar<Tab> value={tab} onChange={(v) => setTab(v)} tabs={[
          { value: 'ask', icon: 'chat', label: tabNames.ask },
          { value: 'agents', icon: 'person', label: tabNames.agents },
          { value: 'history', icon: 'history', label: tabNames.history },
        ]} />
      ) : null}
    </View>
  );
}

export default function App() {
  const fonts = useDesignSystemFonts();
  if (!fonts) return null;
  return (
    <SafeAreaProvider>
      <ThemeProvider>
        <StatusBar style="auto" />
        <CouncilProvider>
          <OverlayHost>
            <Root />
          </OverlayHost>
        </CouncilProvider>
      </ThemeProvider>
    </SafeAreaProvider>
  );
}
