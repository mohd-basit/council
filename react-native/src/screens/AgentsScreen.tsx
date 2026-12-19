// Agents: the list of agents (tap to edit, switch to turn on/off), Add agent, and the three API keys.
import React, { useState } from 'react';
import { View } from 'react-native';
import {
  Avatar, Button, ListRow, Screen, SectionFooter, SectionHeader, Sheet, Switch, TextField, useTheme,
} from '@personal/design-system';
import { t } from '../i18n';
import { useOverlays } from '../overlays';
import { DEFAULT_CLAUDE_MODEL, PROVIDERS, providerName, type ProviderId } from '../providers';
import { toneOf } from '../RunView';
import { useCouncil } from '../state';
import { keyHint, makeAgent, problem } from '../store';

export function AgentsScreen({ onEdit }: { onEdit: (id: string) => void }) {
  const c = useCouncil();
  const { space } = useTheme();
  const [keyFor, setKeyFor] = useState<ProviderId | null>(null);
  const agents = c.settings.agents.filter((a) => !a.draft);

  return (
    <Screen>
      <SectionHeader title={t('tab_agents')} />
      <View>
        {agents.map((a, i) => {
          const prob = a.on ? problem(a, c.keys) : null;
          return (
            <ListRow key={a.id} title={a.name}
              supporting={[a.model || providerName(a.provider), prob].filter(Boolean).join(' · ')}
              leading={<Avatar name={a.name} tone={toneOf(a.provider)} />}
              trailing={<Switch label={a.name} value={a.on} onValueChange={(on) => c.updateAgent(a.id, { on })} />}
              onPress={() => onEdit(a.id)} divider={i < agents.length - 1} />
          );
        })}
      </View>
      <View style={{ alignItems: 'flex-start', marginTop: space.small }}>
        <Button style="secondary" icon="add" label={t('add_agent')} onPress={() => {
          const n = { ...makeAgent(t('agent_n', agents.length + 1), 'anthropic', DEFAULT_CLAUDE_MODEL, t('role_devil')), draft: true };
          c.updateSettings((s) => ({ ...s, agents: [...s.agents, n] }));
          onEdit(n.id);
        }} />
      </View>

      <SectionHeader title={t('api_keys')} />
      <View>
        {PROVIDERS.map((p, i) => {
          const hint = keyHint(c.keys[p.id]);
          return (
            <ListRow key={p.id} title={p.name} supporting={hint ? t('key_saved_as', hint) : t('key_not_added')}
              trailing={<Button style={hint ? 'secondary' : 'primary'} label={t(hint ? 'change' : 'add_key')} onPress={() => setKeyFor(p.id)} />}
              divider={i < PROVIDERS.length - 1} />
          );
        })}
      </View>
      <SectionFooter text={t('keys_note')} />
      <KeySheet provider={keyFor} onClose={() => setKeyFor(null)} />
    </Screen>
  );
}

/** Adding or changing one provider's key. The key is never shown again after saving. */
function KeySheet({ provider, onClose }: { provider: ProviderId | null; onClose: () => void }) {
  const c = useCouncil();
  const { toast } = useOverlays();
  const { space } = useTheme();
  const [value, setValue] = useState('');
  const p = PROVIDERS.find((x) => x.id === provider);
  const close = () => { setValue(''); onClose(); };
  return (
    <Sheet visible={!!p} title={p ? t('key_title', p.name) : ''} onClose={close} hint={p ? t('key_help', p.keyHelp) : undefined}>
      <TextField label={t('key_hint')} value={value} onChangeText={setValue} secureTextEntry autoCapitalize="none"
        autoCorrect={false} importantForAutofill="no" autoComplete="off" />
      <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: space.xsmall }}>
        <Button label={t('save')} disabled={!value.trim()} onPress={async () => {
          await c.setKey(provider!, value);
          toast(t('key_saved'));
          close();
        }} />
        {provider && c.keys[provider] ? (
          <Button style="destructive" label={t('remove')} onPress={async () => {
            await c.setKey(provider, null);
            toast(t('key_removed'));
            close();
          }} />
        ) : null}
        <Button style="text" label={t('cancel')} onPress={close} />
      </View>
    </Sheet>
  );
}
