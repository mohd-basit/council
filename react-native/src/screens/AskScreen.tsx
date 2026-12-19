// Ask: the welcome (or the setup prompt), the current discussion, and the composer at the bottom.
import React, { useState } from 'react';
import { Keyboard, KeyboardAvoidingView, Platform, ScrollView, TextInput, View } from 'react-native';
import {
  Avatar, Card, Chip, EmptyState, IconButton, Illustration, SectionHeader, Text, useTheme,
} from '@personal/design-system';
import { ExpoSpeechRecognitionModule, useSpeechRecognitionEvent } from 'expo-speech-recognition';
import { listOf, locale, t, tl } from '../i18n';
import { useOverlays } from '../overlays';
import { RunView, toneOf } from '../RunView';
import { useCouncil } from '../state';

export function AskScreen({ onSetUp }: { onSetUp: () => void }) {
  const c = useCouncil();
  const th = useTheme();
  const { colors, space } = th;

  if (!c.ready.length) {
    return (
      <ScrollView contentContainerStyle={{ padding: th.space.large, gap: space.medium }}>
        <EmptyState illustration={<Illustration kind="Set up" />} title={t('setup_title')} body={t('setup_body')}
          action={{ label: t('setup_button'), icon: 'person', onPress: onSetUp }} />
        {c.current ? <RunView run={c.current} section={c.section} onSection={c.setSection} agents={c.settings.agents} onChange={c.updateRun} /> : null}
      </ScrollView>
    );
  }

  return (
    <KeyboardAvoidingView style={{ flex: 1 }} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
      <ScrollView contentContainerStyle={{ paddingHorizontal: space.large, paddingBottom: space.large, gap: space.small }}
        keyboardShouldPersistTaps="handled">
        {c.current
          ? <RunView run={c.current} section={c.section} onSection={c.setSection} agents={c.settings.agents} onChange={c.updateRun} />
          : welcome()}
      </ScrollView>
      <Composer />
    </KeyboardAvoidingView>
  );

  function welcome() {
    const names = c.ready.map((a) => a.name);
    return (
      <View style={{ gap: space.small }}>
        <View style={{ paddingTop: space.large, gap: space.small }}>
          <View style={{ flexDirection: 'row', gap: space.xsmall }}>
            {c.ready.map((a) => <Avatar key={a.id} name={a.name} size="large" tone={toneOf(a.provider)} />)}
          </View>
          <Text variant="heading/h2">{t('welcome_title')}</Text>
          <Text color={colors['text/secondary']}>
            {t(c.ready.length > 1 ? 'welcome_many' : 'welcome_one', listOf(names))}
          </Text>
        </View>
        <SectionHeader title={t('try_asking')} />
        {tl('examples').map((ex) => (
          <Card key={ex} body={ex} style="filled" onPress={() => c.setDraft(ex)} />
        ))}
      </View>
    );
  }
}

function Composer() {
  const c = useCouncil();
  const { pick, toast } = useOverlays();
  const theme = useTheme();
  const { colors, space, radius, ct } = theme;
  const [listening, setListening] = useState(false);
  const rounds = tl('discussion_options');

  useSpeechRecognitionEvent('result', (e) => {
    if (!e.isFinal) return;
    const said = e.results[0]?.transcript?.trim();
    if (said) c.setDraft(c.draft.trim() ? `${c.draft.trim()} ${said}` : said);
  });
  useSpeechRecognitionEvent('end', () => setListening(false));
  useSpeechRecognitionEvent('error', (e) => {
    setListening(false);
    if (e.error !== 'aborted' && e.error !== 'no-speech') toast(t('no_speech'));
  });

  async function listen() {
    if (listening) { ExpoSpeechRecognitionModule.stop(); return; }
    if (!ExpoSpeechRecognitionModule.isRecognitionAvailable()) { toast(t('no_speech')); return; }
    const perm = await ExpoSpeechRecognitionModule.requestPermissionsAsync();
    if (!perm.granted) return;
    setListening(true);
    ExpoSpeechRecognitionModule.start({ lang: locale, interimResults: false });
  }

  function send() {
    if (c.running) { c.stop(); toast(t('stopped')); return; }
    const q = c.draft.trim();
    if (!q) { toast(t('empty_question')); return; }
    Keyboard.dismiss();
    c.start(q);
  }

  return (
    <View style={{ paddingHorizontal: space.small, paddingTop: space.xsmall, paddingBottom: space.xsmall, gap: space.xsmall,
      backgroundColor: colors['background/canvas'], borderTopWidth: 1, borderTopColor: colors['border/subtle'] }}>
      <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: space.xsmall }}>
        <Chip icon="tune" label={rounds[c.settings.rounds - 1]} onPress={async () => {
          const w = await pick({ title: t('discussion_title'), items: rounds, selected: c.settings.rounds - 1 });
          if (w !== null) c.updateSettings((s) => ({ ...s, rounds: (w + 1) as 1 | 2 | 3 }));
        }} />
        {c.ready.length > 1 && c.judge ? (
          <Chip icon="sparkle" label={t('final_by_chip', c.judge.name)} onPress={async () => {
            const w = await pick({ title: t('final_by_title'), items: c.ready.map((a) => a.name), selected: c.ready.indexOf(c.judge!) });
            if (w !== null) c.updateSettings((s) => ({ ...s, judge: c.ready[w].id }));
          }} />
        ) : null}
      </View>
      <View style={{ flexDirection: 'row', alignItems: 'flex-end', backgroundColor: ct('field', 'field/fill/surface'),
        borderRadius: radius.xlarge, paddingHorizontal: space['2xsmall'] }}>
        <IconButton icon={listening ? 'stop' : 'mic'} label={listening ? t('stop') : t('mic_cd')} selected={listening} onPress={listen} />
        <TextInput
          value={c.draft}
          onChangeText={c.setDraft}
          placeholder={t(c.current ? 'hint_ask_another' : 'hint_ask')}
          placeholderTextColor={colors['text/secondary']}
          accessibilityLabel={t(c.current ? 'hint_ask_another' : 'hint_ask')}
          multiline
          maxFontSizeMultiplier={2}
          selectionColor={colors['border/focus']}
          cursorColor={colors['border/focus']}
          style={[theme.type['body/large/regular'], { flex: 1, color: colors['text/primary'], maxHeight: 140, paddingVertical: space.small, paddingHorizontal: space['2xsmall'] }]}
        />
        <IconButton icon={c.running ? 'stop' : 'arrow-up'} label={t(c.running ? 'stop' : 'ask_council')} style="filled" onPress={send} />
      </View>
    </View>
  );
}
