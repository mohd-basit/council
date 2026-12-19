// History: past questions (kept only on this phone), each opening its saved answers; Clear all.
import React from 'react';
import { View } from 'react-native';
import { Button, EmptyState, Illustration, ListRow, Screen, useTheme } from '@personal/design-system';
import { t, when } from '../i18n';
import { useOverlays } from '../overlays';
import { RunView } from '../RunView';
import type { Section } from '../state';
import { useCouncil } from '../state';
import type { Run } from '../store';

export function HistoryScreen({ onOpen }: { onOpen: (time: number) => void }) {
  const c = useCouncil();
  const { confirm } = useOverlays();
  const { space } = useTheme();

  if (!c.history.length) {
    return (
      <Screen>
        <EmptyState illustration={<Illustration kind="History" />} title={t('history_empty_title')} body={t('history_empty_body')} />
      </Screen>
    );
  }
  return (
    <Screen>
      <View>
        {c.history.map((run, i) => {
          const by = run.final_by ? ` · ${run.final_by}` : run.final_error !== undefined ? ` · ${t('history_failed')}` : '';
          return (
            <ListRow key={run.time} title={run.question.length > 140 ? `${run.question.slice(0, 140)}…` : run.question}
              supporting={when(run.time) + by} onPress={() => onOpen(run.time)} divider={i < c.history.length - 1} />
          );
        })}
      </View>
      <View style={{ alignItems: 'flex-start', marginTop: space.medium }}>
        <Button style="destructive" icon="delete" label={t('clear_all')} onPress={async () => {
          if (await confirm({ title: t('clear_all_title'), body: t('clear_all_body'), action: t('clear'), destructive: true })) c.clearHistory();
        }} />
      </View>
    </Screen>
  );
}

/** One saved question and its answers. */
export function SavedRunScreen({ run, section, onSection, onAskAgain }: {
  run: Run; section: Section; onSection: (s: Section) => void; onAskAgain: () => void;
}) {
  const c = useCouncil();
  const { space } = useTheme();
  return (
    <Screen>
      <View style={{ gap: space.medium, paddingTop: space.xsmall }}>
        <RunView run={run} section={section} onSection={onSection} agents={c.settings.agents} onChange={c.updateRun} />
        <View style={{ alignItems: 'flex-start' }}>
          <Button style="secondary" icon="rotate" label={t('ask_again')} onPress={onAskAgain} />
        </View>
      </View>
    </Screen>
  );
}
