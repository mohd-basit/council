// One question and the council's answers: the question bubble, who is doing what, the section switch
// (Best answer / First answers / Review 1 / Review 2) and the answer cards. Used live on Ask and in History.
import React, { useState } from 'react';
import { Linking, Share, View } from 'react-native';
import * as Clipboard from 'expo-clipboard';
import {
  Avatar, Button, Card, SegmentedControl, Spinner, Status, Text, useTheme, type AvatarTone,
} from '@personal/design-system';
import { hasFinal, structuredCopy } from './council';
import { seconds, t, tl, tlEnglish, when } from './i18n';
import { clip, Markdown, plain } from './Markdown';
import { useOverlays } from './overlays';
import { providerName } from './providers';
import type { Section } from './state';
import type { Agent, Cell, Run } from './store';

/** Where reports go: the developer's public contact address. */
const REPORT_TO = 'mohdbasit972+apps@gmail.com';
const COLLAPSED_LINES = 10;

/** Each provider gets its own avatar colour so answers are easy to tell apart (initials only, no logos). */
export function toneOf(provider?: string): AvatarTone {
  return provider === 'anthropic' ? 'amber' : provider === 'openai' ? 'green' : provider === 'google' ? 'accent' : 'neutral';
}

export function RunView({ run, section, onSection, agents, onChange }: {
  run: Run; section: Section; onSection: (s: Section) => void; agents: Agent[]; onChange: (r: Run) => void;
}) {
  const { colors, space, radius } = useTheme();
  const providerOf = (name: string) => agents.find((a) => a.name === name)?.provider;
  const tr = run.transcript;
  const final = hasFinal(run);
  let shown: Section = section;
  if (shown === 'best' && !final) shown = Math.max(0, tr.length - 1);
  if (typeof shown === 'number' && shown >= tr.length) shown = Math.max(0, tr.length - 1);
  const latest = tr[tr.length - 1];

  const options: { value: string; label: string }[] = [];
  if (final) options.push({ value: 'best', label: t('best_answer') });
  tr.forEach((_, r) => options.push({ value: String(r), label: r === 0 ? t('first_answers') : t('review_n', Math.min(r, 2)) }));

  return (
    <View style={{ gap: space.small }}>
      {/* The question, as a message bubble. */}
      <View style={{ alignItems: 'flex-end', paddingStart: space['4xlarge'] }}>
        <View style={{ backgroundColor: colors['background/accent-subtle'], borderRadius: radius.xlarge, paddingHorizontal: space.medium, paddingVertical: space.small }}>
          <Text selectable variant="body/large/regular">{run.question}</Text>
        </View>
        <Text variant="caption/small" color={colors['text/secondary']} style={{ marginTop: space['2xsmall'], marginEnd: space.xsmall }}>
          {when(run.time, true)}
        </Text>
      </View>

      {/* Who is doing what, at a glance. */}
      {latest ? (
        <Card style="filled">
          {latest.map((cell, i) => (
            <View key={i} style={{ flexDirection: 'row', alignItems: 'center', gap: space.small, minHeight: 32 }}>
              <Avatar name={cell.name} size="small" tone={toneOf(providerOf(cell.name))} />
              <Text style={{ flex: 1 }}>{cell.name}</Text>
              {cell.pending ? (
                <>
                  <Spinner label={t(tr.length === 1 ? 'answering' : 'reviewing')} />
                  <Text variant="body/small/regular" color={colors['text/secondary']}>{t(tr.length === 1 ? 'answering' : 'reviewing')}</Text>
                </>
              ) : cell.error !== undefined ? (
                <Status tone="danger" label={t('failed')} />
              ) : (
                <Status tone="success" label={t('done_in', seconds(cell.ms ?? 0))} />
              )}
            </View>
          ))}
          {run.final_pending ? (
            <Text variant="body/small/regular" color={colors['text/secondary']}>{t('judge_writing', run.judge)}</Text>
          ) : null}
        </Card>
      ) : null}

      {options.length > 1 ? (
        <SegmentedControl label={t('answer_title')} options={options} value={String(shown)}
          onChange={(v) => onSection(v === 'best' ? 'best' : Number(v))} />
      ) : null}

      {shown === 'best'
        ? <BestCard run={run} providerOf={providerOf} onChange={onChange} />
        : (tr[shown] ?? []).map((cell, i) => (
          <AnswerCard key={`${shown}-${i}`} run={run} cell={cell} round={shown as number} index={i}
            provider={providerOf(cell.name)} onChange={onChange} />
        ))}
    </View>
  );
}

function BestCard({ run, providerOf, onChange }: { run: Run; providerOf: (n: string) => string | undefined; onChange: (r: Run) => void }) {
  const { colors, space } = useTheme();
  const { toast } = useOverlays();
  const by = run.final_by ?? run.judge;
  const heading = run.final_by && by !== run.judge ? t('answer_from', by) : t('best_answer_by', by);
  return (
    <Card>
      <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.small }}>
        <Avatar name={by} size="small" tone={toneOf(providerOf(by))} />
        <Text variant="label/medium" color={colors['text/secondary']}>{heading}</Text>
      </View>
      {run.final !== undefined ? (
        <>
          <Markdown text={run.final} selectable />
          <View style={{ flexDirection: 'row', flexWrap: 'wrap', alignItems: 'center', gap: space.xsmall, marginTop: space.xsmall }}>
            <Button label={t('copy')} icon="copy" style="secondary" onPress={async () => {
              await Clipboard.setStringAsync(plain(run.final!));
              toast(t('copied_answer'));
            }} />
            <Button label={t('share')} icon="share" style="secondary" onPress={() => Share.share({ message: plain(run.final!) })} />
            <View style={{ flex: 1 }} />
            <ReportButton run={run} agent={by} provider={providerOf(by)} answer={run.final}
              reported={!!run.reported} onReported={(reason) => onChange({ ...run, reported: true, reported_reason: reason })} />
          </View>
        </>
      ) : run.final_pending ? (
        <Text color={colors['text/secondary']}>{t('writing_best')}</Text>
      ) : (
        <Text color={colors['text/danger']}>{run.final_error}</Text>
      )}
    </Card>
  );
}

function AnswerCard({ run, cell, round, index, provider, onChange }: {
  run: Run; cell: Cell; round: number; index: number; provider?: string; onChange: (r: Run) => void;
}) {
  const { colors, space } = useTheme();
  const [open, setOpen] = useState(false);
  const meta = cell.pending ? t('working') : cell.ms !== undefined ? t('seconds', seconds(cell.ms)) : '';
  const c = cell.text ? clip(cell.text, COLLAPSED_LINES) : null;
  return (
    <Card>
      <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.small }}>
        <Avatar name={cell.name} size="small" tone={toneOf(provider)} />
        <Text variant="body/large/medium" style={{ flex: 1 }}>{cell.name}</Text>
        <Text variant="caption/medium" color={colors['text/secondary']}>{meta}</Text>
      </View>
      {cell.error !== undefined ? (
        <Text color={colors['text/danger']}>{cell.error}</Text>
      ) : c ? (
        <>
          <Markdown text={open ? cell.text! : c.text} selectable={open} />
          <View style={{ flexDirection: 'row', alignItems: 'center' }}>
            {c.clipped ? <Button style="text" label={t(open ? 'show_less' : 'show_more')} onPress={() => setOpen(!open)} /> : null}
            <View style={{ flex: 1 }} />
            <ReportButton run={run} agent={cell.name} provider={provider} answer={cell.text!} reported={!!cell.reported}
              onReported={(reason) => {
                const r = structuredCopy(run);
                Object.assign(r.transcript[round][index], { reported: true, reported_reason: reason });
                onChange(r);
              }} />
          </View>
        </>
      ) : (
        <Text color={colors['text/secondary']}>…</Text>
      )}
    </Card>
  );
}

/** Google Play's generative-AI policy: people can report an answer. Opens their email app; nothing is sent until they send it. */
function ReportButton({ run, agent, provider, answer, reported, onReported }: {
  run: Run; agent: string; provider?: string; answer: string; reported: boolean; onReported: (reason: string) => void;
}) {
  const { pick, confirm, toast } = useOverlays();
  if (reported) return <Text variant="label/medium" accessibilityLabel={t('reported_cd', agent)}>{t('reported')}</Text>;
  return (
    <Button style="text" label={t('report')} hint={t('report_cd', agent)} onPress={async () => {
      const w = await pick({ title: t('report_question'), items: tl('report_reasons'), selected: -1 });
      if (w === null) return;
      const reason = tlEnglish('report_reasons')[w];
      const ok = await confirm({ title: t('report_confirm_title'), body: t('report_confirm_body'), action: t('write_email') });
      if (!ok) return;
      const body = `Reason: ${reason}\nAgent: ${agent} (${providerName(provider ?? '')})\n\nQuestion:\n${run.question}\n\n`
        + `Answer:\n${plain(answer)}\n\nAnything else you'd like to add:\n`;
      const url = `mailto:${REPORT_TO}?subject=${encodeURIComponent(`Council: reported answer (${reason})`)}&body=${encodeURIComponent(body)}`;
      try {
        await Linking.openURL(url);
      } catch {
        await Clipboard.setStringAsync(body);
        toast(t('no_email_app'));
      }
      onReported(reason);
    }} />
  );
}
