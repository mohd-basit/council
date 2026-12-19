// A small Markdown renderer for answers: headings, bold, italic, code, bullets, numbered lists, quotes
// (ported from the Java app's Markdown.java). Colours and type come from the design system.
import React from 'react';
import { View } from 'react-native';
import { Text, useTheme } from '@personal/design-system';

type Block =
  | { kind: 'h'; level: number; text: string }
  | { kind: 'li'; indent: number; text: string }
  | { kind: 'ol'; indent: number; n: string; text: string }
  | { kind: 'quote'; text: string }
  | { kind: 'code'; text: string }
  | { kind: 'p'; text: string };

export function parse(md: string): Block[] {
  const out: Block[] = [];
  let code: string[] | null = null;
  let para: string[] = [];
  const flush = () => { if (para.length) { out.push({ kind: 'p', text: para.join('\n') }); para = []; } };
  for (const raw of md.replace(/\r/g, '').split('\n')) {
    if (raw.trim().startsWith('```')) {
      if (code) { out.push({ kind: 'code', text: code.join('\n') }); code = null; } else { flush(); code = []; }
      continue;
    }
    if (code) { code.push(raw); continue; }
    const tr = raw.trim();
    if (!tr) { flush(); continue; }
    if (/^(-{3,}|\*{3,}|_{3,})$/.test(tr)) { flush(); continue; } // horizontal rule: the spacing is enough
    let m: RegExpMatchArray | null;
    if ((m = tr.match(/^(#{1,6})\s+(.*)$/))) { flush(); out.push({ kind: 'h', level: m[1].length, text: m[2] }); }
    else if ((m = raw.match(/^(\s*)[-*+•]\s+(.*)$/))) { flush(); out.push({ kind: 'li', indent: m[1].length >= 2 ? 1 : 0, text: m[2] }); }
    else if ((m = raw.match(/^(\s*)(\d+)[.)]\s+(.*)$/))) { flush(); out.push({ kind: 'ol', indent: m[1].length >= 2 ? 1 : 0, n: m[2], text: m[3] }); }
    else if (tr.startsWith('>')) { flush(); out.push({ kind: 'quote', text: tr.replace(/^>\s?/, '') }); }
    else para.push(raw);
  }
  if (code) out.push({ kind: 'code', text: code.join('\n') });
  flush();
  return out;
}

const INLINE = /`([^`]+)`|\*\*(.+?)\*\*|__(.+?)__|(?<![*\w])\*(?!\s)(.+?)(?<!\s)\*(?!\*)/g;

/** Plain text for copying and sharing: drops the Markdown symbols. */
export function plain(md: string): string {
  return parse(md).map((b) => {
    const s = b.text.replace(INLINE, (_, c, b1, b2, i) => c ?? b1 ?? b2 ?? i);
    if (b.kind === 'li') return `• ${s}`;
    if (b.kind === 'ol') return `${b.n}. ${s}`;
    return s;
  }).join('\n');
}

/** Keeps the first `lines` lines of an answer, for the collapsed card. */
export function clip(md: string, lines: number): { text: string; clipped: boolean } {
  const all = md.replace(/\r/g, '').split('\n').filter((l, i, a) => l.trim() || (i > 0 && a[i - 1].trim()));
  return all.length <= lines ? { text: md, clipped: false } : { text: all.slice(0, lines).join('\n'), clipped: true };
}

function Inline({ text }: { text: string }) {
  const { colors } = useTheme();
  const parts: React.ReactNode[] = [];
  let last = 0;
  let k = 0;
  for (const m of text.matchAll(INLINE)) {
    if (m.index! > last) parts.push(text.slice(last, m.index));
    if (m[1] !== undefined) {
      parts.push(<Text key={k++} variant="data/small" style={{ backgroundColor: colors['background/surface-pressed'] }}>{m[1]}</Text>);
    } else if (m[2] !== undefined || m[3] !== undefined) {
      parts.push(<Text key={k++} variant="body/medium/medium" color={colors['text/primary']}>{m[2] ?? m[3]}</Text>);
    } else {
      parts.push(<Text key={k++} style={{ fontStyle: 'italic' }}>{m[4]}</Text>);
    }
    last = m.index! + m[0].length;
  }
  parts.push(text.slice(last));
  return <>{parts}</>;
}

export function Markdown({ text, selectable }: { text: string; selectable?: boolean }) {
  const t = useTheme();
  const { colors, space, radius } = t;
  return (
    <View style={{ gap: space.xsmall }}>
      {parse(text).map((b, i) => {
        switch (b.kind) {
          case 'h':
            return (
              <Text key={i} selectable={selectable} variant={b.level <= 1 ? 'heading/h4' : b.level === 2 ? 'heading/h5' : 'body/large/medium'}
                accessibilityRole="header" style={{ marginTop: i ? space.xsmall : 0 }}>
                <Inline text={b.text} />
              </Text>
            );
          case 'li':
          case 'ol':
            return (
              <View key={i} style={{ flexDirection: 'row', gap: space.xsmall, paddingStart: b.indent * space.medium + space['2xsmall'] }}>
                <Text variant="body/medium/medium" color={colors['text/accent']} importantForAccessibility="no">
                  {b.kind === 'li' ? '•' : `${b.n}.`}
                </Text>
                <Text selectable={selectable} style={{ flex: 1 }}><Inline text={b.text} /></Text>
              </View>
            );
          case 'quote':
            return (
              <View key={i} style={{ borderStartWidth: 3, borderStartColor: colors['border/default'], paddingStart: space.small }}>
                <Text selectable={selectable} style={{ fontStyle: 'italic' }} color={colors['text/secondary']}><Inline text={b.text} /></Text>
              </View>
            );
          case 'code':
            return (
              <View key={i} style={{ backgroundColor: colors['background/surface-pressed'], borderRadius: radius.small, padding: space.small }}>
                <Text selectable={selectable} variant="data/small">{b.text}</Text>
              </View>
            );
          default:
            return <Text key={i} selectable={selectable}><Inline text={b.text} /></Text>;
        }
      })}
    </View>
  );
}
