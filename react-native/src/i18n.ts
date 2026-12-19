// The app follows the phone's language (22 languages, copied from the Java app's strings.xml).
import { getLocales } from 'expo-localization';
import { I18nManager } from 'react-native';
import { packs } from './i18n-packs';

const en = packs.en as Record<string, string | string[]>;
const phone = getLocales()[0];
const code = (phone?.languageCode ?? 'en').toLowerCase();

/** The language the app shows, e.g. "hi"; English when the phone's language isn't translated. */
export const lang = packs[code] ? code : 'en';
/** BCP-47 tag for dates, numbers and speech, e.g. "hi-IN". */
export const locale = phone?.languageTag ?? 'en-US';
export const rtl = lang === 'ar' || lang === 'ur';
I18nManager.allowRTL(true);

const pack = packs[lang] as Record<string, string | string[]>;

/** The design system draws its own icons, so drop the text symbols the Java app used ("‹", "✓", "⇄", "★", "+"). */
function tidy(s: string) {
  return s.replace(/^[‹✓⇄★+]\s+/, '').replace(/ {2,}/g, ' ');
}

/** A string in the phone's language; {1}, {2}… are filled with args. */
export function t(key: string, ...args: (string | number)[]): string {
  const raw = pack[key] ?? en[key];
  if (typeof raw !== 'string') return key;
  return tidy(raw).replace(/\{(\d)\}/g, (_, n) => String(args[Number(n) - 1] ?? ''));
}

/** A string list (examples, discussion options, report reasons). */
export function tl(key: string): string[] {
  const raw = pack[key] ?? en[key];
  return Array.isArray(raw) ? raw : [];
}

/** English copy of a list, for the report email to the developer. */
export function tlEnglish(key: string): string[] {
  const raw = en[key];
  return Array.isArray(raw) ? raw : [];
}

/** Seconds with one decimal, written the phone's way (e.g. "3,2" in German). */
export function seconds(ms: number): string {
  const n = Math.floor(ms / 100) / 10;
  try {
    return new Intl.NumberFormat(locale, { minimumFractionDigits: 1, maximumFractionDigits: 1 }).format(n);
  } catch {
    return n.toFixed(1);
  }
}

/** "A, B and C" in the phone's language. */
export function listOf(names: string[]): string {
  try {
    // Intl.ListFormat may be missing on older engines.
    const LF = (Intl as unknown as { ListFormat?: new (l: string, o: object) => { format: (x: string[]) => string } }).ListFormat;
    if (LF) return new LF(locale, { style: 'long', type: 'conjunction' }).format(names);
  } catch {
    /* fall through */
  }
  return names.join(', ');
}

/** A date and time laid out the way the phone's language writes it. */
export function when(time: number, withWeekday = false): string {
  try {
    return new Intl.DateTimeFormat(locale, {
      weekday: withWeekday ? 'short' : undefined, day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit',
    }).format(new Date(time));
  } catch {
    return new Date(time).toLocaleString();
  }
}
