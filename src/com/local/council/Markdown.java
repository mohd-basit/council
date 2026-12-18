package com.local.council;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.BulletSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A small Markdown renderer for answers: headings, bold, italic, code, bullets, numbered lists, quotes. */
final class Markdown {
    private Markdown() {
    }

    private static final Pattern INLINE = Pattern.compile("`([^`]+)`|\\*\\*(.+?)\\*\\*|__(.+?)__|(?<![*\\w])\\*(?!\\s)(.+?)(?<!\\s)\\*(?!\\*)");

    static CharSequence render(String md, int accent, int codeBg, float dp) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        String[] lines = md.replace("\r", "").split("\n", -1);
        boolean inCode = false;
        int codeStart = 0;
        boolean lastBlank = true;
        for (String raw : lines) {
            if (raw.trim().startsWith("```")) {
                if (!inCode) {
                    inCode = true;
                    codeStart = out.length();
                } else {
                    inCode = false;
                    int end = out.length();
                    if (end > codeStart && out.charAt(end - 1) == '\n') end--;
                    if (end > codeStart) {
                        out.setSpan(new TypefaceSpan("monospace"), codeStart, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        out.setSpan(new BackgroundColorSpan(codeBg), codeStart, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        out.setSpan(new RelativeSizeSpan(0.88f), codeStart, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                }
                continue;
            }
            if (inCode) {
                out.append(raw).append('\n');
                continue;
            }
            String line = raw;
            String t = line.trim();
            if (t.isEmpty()) {
                if (!lastBlank) out.append('\n');
                lastBlank = true;
                continue;
            }
            lastBlank = false;
            if (t.matches("^(-{3,}|\\*{3,}|_{3,})$")) {
                continue; // horizontal rule: the spacing is enough
            }
            int start = out.length();
            Matcher h = Pattern.compile("^(#{1,6})\\s+(.*)$").matcher(t);
            Matcher bullet = Pattern.compile("^(\\s*)[-*+•]\\s+(.*)$").matcher(line);
            Matcher num = Pattern.compile("^(\\s*)(\\d+)[.)]\\s+(.*)$").matcher(line);
            if (h.matches()) {
                int level = h.group(1).length();
                inline(out, h.group(2), accent, codeBg);
                int end = out.length();
                out.setSpan(new StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new RelativeSizeSpan(level <= 1 ? 1.3f : level == 2 ? 1.18f : 1.06f), start, end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                if (level <= 3) out.setSpan(new ForegroundColorSpan(0xFFFFFFFF), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (bullet.matches()) {
                int indent = bullet.group(1).length() >= 2 ? 1 : 0;
                inline(out, bullet.group(2), accent, codeBg);
                int lead = Math.round((indent * 16 + 4) * dp);
                out.setSpan(new LeadingMarginSpan.Standard(lead), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new BulletSpan(Math.round(10 * dp), accent), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (num.matches()) {
                int indent = num.group(1).length() >= 2 ? 1 : 0;
                String n = num.group(2) + ".  ";
                out.append(n);
                out.setSpan(new ForegroundColorSpan(accent), start, start + n.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new StyleSpan(Typeface.BOLD), start, start + n.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                inline(out, num.group(3), accent, codeBg);
                out.setSpan(new LeadingMarginSpan.Standard(Math.round((indent * 16 + 4) * dp), Math.round((indent * 16 + 22) * dp)),
                        start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (t.startsWith(">")) {
                inline(out, t.replaceFirst("^>\\s?", ""), accent, codeBg);
                out.setSpan(new StyleSpan(Typeface.ITALIC), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new LeadingMarginSpan.Standard(Math.round(12 * dp)), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else {
                inline(out, line, accent, codeBg);
            }
            out.append('\n');
        }
        while (out.length() > 0 && out.charAt(out.length() - 1) == '\n') out.delete(out.length() - 1, out.length());
        return out;
    }

    private static void inline(SpannableStringBuilder out, String s, int accent, int codeBg) {
        Matcher m = INLINE.matcher(s);
        int last = 0;
        while (m.find()) {
            out.append(s, last, m.start());
            int a = out.length();
            if (m.group(1) != null) {
                out.append(m.group(1));
                out.setSpan(new TypefaceSpan("monospace"), a, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new BackgroundColorSpan(codeBg), a, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (m.group(2) != null || m.group(3) != null) {
                out.append(m.group(2) != null ? m.group(2) : m.group(3));
                out.setSpan(new StyleSpan(Typeface.BOLD), a, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new ForegroundColorSpan(0xFFFFFFFF), a, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else {
                out.append(m.group(4));
                out.setSpan(new StyleSpan(Typeface.ITALIC), a, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            last = m.end();
        }
        out.append(s, last, s.length());
    }

    /** Plain text for copying: drops the Markdown symbols. */
    static String plain(String md) {
        return render(md, 0, 0, 1).toString();
    }
}
