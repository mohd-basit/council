// Editing one agent: name, provider, model (with "Show models for my key"), role; Save or Delete.
import React, { useState } from 'react';
import { View } from 'react-native';
import { Avatar, Button, Chip, ListRow, Screen, SectionHeader, Text, TextField, useTheme } from '@personal/design-system';
import { t } from '../i18n';
import { useOverlays } from '../overlays';
import { DEFAULT_CLAUDE_MODEL, modelsOrError, PROVIDERS, providerName, type ProviderId } from '../providers';
import { toneOf } from '../RunView';
import { useCouncil } from '../state';

const MAX_MODELS = 20;

export function AgentEditScreen({ id, onDone }: { id: string; onDone: () => void }) {
  const c = useCouncil();
  const { toast, confirm } = useOverlays();
  const { colors, space } = useTheme();
  const agent = c.settings.agents.find((a) => a.id === id);
  const [name, setName] = useState(agent?.name ?? '');
  const [provider, setProvider] = useState<ProviderId>(agent?.provider ?? 'anthropic');
  const [model, setModel] = useState(agent?.model ?? '');
  const [role, setRole] = useState(agent?.role ?? '');
  const [models, setModels] = useState<{ loading?: boolean; list?: string[]; error?: string } | null>(null);
  if (!agent) return null;

  async function loadModels() {
    const key = c.keys[provider];
    if (!key) { toast(t('add_key_first', providerName(provider))); return; }
    setModels({ loading: true });
    setModels(await modelsOrError(provider, key));
  }

  return (
    <Screen keyboardShouldPersistTaps="handled">
      <View style={{ gap: space.medium, paddingTop: space.xsmall }}>
        <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.small }}>
          <Avatar name={name || agent.name} size="large" tone={toneOf(provider)} />
          <Text color={colors['text/secondary']}>{providerName(provider)}</Text>
        </View>

        <TextField label={t('name')} value={name} onChangeText={setName} />

        <View style={{ gap: space.xsmall }}>
          <Text variant="label/medium">{t('provider')}</Text>
          <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: space.xsmall }}>
            {PROVIDERS.map((p) => (
              <Chip key={p.id} label={p.name} selected={p.id === provider} onPress={() => {
                if (p.id === provider) return;
                setProvider(p.id);
                setModel(p.id === 'anthropic' ? DEFAULT_CLAUDE_MODEL : '');
                setModels(null);
              }} />
            ))}
          </View>
        </View>

        <TextField label={t('model')} placeholder={t('model_hint')} value={model} onChangeText={setModel} autoCapitalize="none" autoCorrect={false} />
        <View style={{ alignItems: 'flex-start' }}>
          <Button style="secondary" icon="search" label={t(models?.loading ? 'loading' : 'show_models')} disabled={models?.loading} onPress={loadModels} />
        </View>
        {models?.error ? <Text color={colors['text/danger']}>{models.error}</Text> : null}
        {models?.list && !models.list.length ? <Text color={colors['text/secondary']}>{t('no_models')}</Text> : null}
        {models?.list?.length ? (
          <View>
            <SectionHeader title={t('models_hint')} />
            {models.list.slice(0, MAX_MODELS).map((m, i, all) => (
              <ListRow key={m} title={m} role="checkbox" checked={m === model.trim()}
                trailingIcon={m === model.trim() ? 'check' : undefined}
                trailing={m === model.trim() ? undefined : <View style={{ width: 20 }} />}
                onPress={() => setModel(m)} divider={i < all.length - 1} />
            ))}
          </View>
        ) : null}

        <TextField label={t('role_label')} placeholder={t('role_hint')} value={role} onChangeText={setRole} multiline />

        <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: space.xsmall, marginTop: space.small }}>
          <Button label={t('save')} icon="check" onPress={() => {
            c.updateAgent(id, {
              name: name.trim() || t('agent_default_name'), provider, model: model.trim(), role: role.trim(), draft: undefined,
            });
            toast(t('saved'));
            onDone();
          }} />
          <Button style="destructive" icon="delete" label={t('delete')} onPress={async () => {
            if (!(await confirm({ title: t('delete_agent_title', agent.name), action: t('delete'), destructive: true }))) return;
            c.updateSettings((s) => ({ ...s, agents: s.agents.filter((a) => a.id !== id) }));
            onDone();
          }} />
        </View>
      </View>
    </Screen>
  );
}
