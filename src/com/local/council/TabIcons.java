package com.local.council;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Line icons for the bottom tab bar, drawn in code so every app shares one set: an icon above a
 * small label, tinted with the phone's accent when selected (the way iOS tab bars look).
 * Shared file: tools/TabIcons.java.in, copied into each app with its package name.
 */
final class TabIcons {
    private TabIcons() {
    }

    /**
     * Puts the icon named {@code key} above the label in a tab cell, shrinks the label to tab-bar
     * size and drops the old underline (the tinted icon now shows which tab is on).
     */
    static void apply(ViewGroup cell, String key, int accent) {
        TextView label = null;
        for (int i = 0; i < cell.getChildCount(); i++) {
            View c = cell.getChildAt(i);
            if (c instanceof TextView && label == null) label = (TextView) c;
            else if (!(c instanceof TextView)) {
                ViewGroup.LayoutParams lp = c.getLayoutParams();
                lp.height = 0;
                if (lp instanceof LinearLayout.LayoutParams) ((LinearLayout.LayoutParams) lp).topMargin = 0;
                c.setLayoutParams(lp);
            }
        }
        if (label == null) return;
        float dp = label.getResources().getDisplayMetrics().density;
        label.setTextSize(12);
        label.setPadding(0, Math.round(6 * dp), 0, Math.round(4 * dp));
        label.setCompoundDrawablePadding(Math.round(3 * dp));
        Icon d = new Icon(key, label, accent, dp);
        int s = Math.round(24 * dp);
        d.setBounds(0, 0, s, s);
        label.setCompoundDrawables(null, d, null, null);
    }

    private static final class Icon extends Drawable {
        private final String key;
        private final TextView label;
        private final int accent;
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);

        Icon(String key, TextView label, int accent, float dp) {
            this.key = key;
            this.label = label;
            this.accent = accent;
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeCap(Paint.Cap.ROUND);
            line.setStrokeJoin(Paint.Join.ROUND);
            fill.setStyle(Paint.Style.FILL);
        }

        @Override
        public void draw(Canvas c) {
            // Selected tabs have a white bold label: the icon then takes the accent colour.
            int col = label.getCurrentTextColor();
            boolean on = label.getTypeface() != null && label.getTypeface().isBold();
            if (on) col = accent;
            line.setColor(col);
            fill.setColor(col);
            float u = getBounds().width() / 24f;
            line.setStrokeWidth(1.7f * u);
            c.save();
            c.translate(getBounds().left, getBounds().top);
            c.scale(u, u);
            line.setStrokeWidth(1.7f);
            drawKey(c);
            c.restore();
        }

        private void rr(Canvas c, float l, float t, float r, float b, float rad) {
            c.drawRoundRect(new RectF(l, t, r, b), rad, rad, line);
        }

        private void drawKey(Canvas c) {
            Path p = new Path();
            switch (key) {
                case "photos":
                    rr(c, 3, 4, 21, 20, 3);
                    p.moveTo(6, 17); p.lineTo(10, 12); p.lineTo(13, 15); p.lineTo(15, 13); p.lineTo(18.5f, 17);
                    c.drawPath(p, line);
                    c.drawCircle(15.5f, 8.5f, 1.5f, line);
                    break;
                case "foryou":
                    p.moveTo(12, 3); p.quadTo(12, 12, 21, 12); p.quadTo(12, 12, 12, 21); p.quadTo(12, 12, 3, 12);
                    p.quadTo(12, 12, 12, 3); p.close();
                    c.drawPath(p, line);
                    break;
                case "albums":
                    rr(c, 3, 7, 17, 21, 2.5f);
                    p.moveTo(7, 4); p.lineTo(18, 4); p.quadTo(21, 4, 21, 7); p.lineTo(21, 17);
                    c.drawPath(p, line);
                    break;
                case "search":
                    c.drawCircle(10.5f, 10.5f, 6.5f, line);
                    c.drawLine(15.5f, 15.5f, 20.5f, 20.5f, line);
                    break;
                case "note":
                    p.moveTo(11, 17); p.lineTo(11, 4); p.lineTo(19, 6); p.lineTo(19, 14);
                    c.drawPath(p, line);
                    c.drawCircle(8, 17, 3, line);
                    c.drawCircle(16, 14, 3, line);
                    break;
                case "radio":
                    c.drawCircle(12, 12, 1.8f, fill);
                    for (float r : new float[]{5, 9}) {
                        RectF o = new RectF(12 - r, 12 - r, 12 + r, 12 + r);
                        c.drawArc(o, 140, 80, false, line);
                        c.drawArc(o, -40, 80, false, line);
                    }
                    break;
                case "grid":
                    rr(c, 4, 4, 10.5f, 10.5f, 2);
                    rr(c, 13.5f, 4, 20, 10.5f, 2);
                    rr(c, 4, 13.5f, 10.5f, 20, 2);
                    rr(c, 13.5f, 13.5f, 20, 20, 2);
                    break;
                case "tune":
                    c.drawArc(new RectF(3, 5, 21, 23), 200, 140, false, line);
                    c.drawLine(12, 14, 16, 8, line);
                    c.drawCircle(12, 14, 1.6f, fill);
                    c.drawLine(5, 19, 19, 19, line);
                    break;
                case "chords":
                    rr(c, 5, 3, 19, 21, 2);
                    c.drawLine(9.67f, 3, 9.67f, 21, line);
                    c.drawLine(14.33f, 3, 14.33f, 21, line);
                    c.drawLine(5, 9, 19, 9, line);
                    c.drawLine(5, 15, 19, 15, line);
                    c.drawCircle(14.33f, 12, 2, fill);
                    break;
                case "practice":
                    p.moveTo(8, 21); p.lineTo(10.5f, 3); p.lineTo(13.5f, 3); p.lineTo(16, 21); p.close();
                    c.drawPath(p, line);
                    c.drawLine(12, 16, 17.5f, 7, line);
                    break;
                case "book":
                    p.moveTo(12, 6); p.quadTo(8, 4, 3, 5); p.lineTo(3, 19); p.quadTo(8, 18, 12, 20);
                    p.quadTo(16, 18, 21, 19); p.lineTo(21, 5); p.quadTo(16, 4, 12, 6); p.close();
                    c.drawPath(p, line);
                    c.drawLine(12, 6, 12, 20, line);
                    break;
                case "play":
                    rr(c, 2.5f, 5, 21.5f, 19, 3);
                    p.moveTo(10, 9); p.lineTo(15.5f, 12); p.lineTo(10, 15); p.close();
                    c.drawPath(p, fill);
                    break;
                case "tv":
                    rr(c, 3, 7, 21, 20, 2.5f);
                    p.moveTo(8, 3); p.lineTo(12, 7); p.lineTo(16, 3);
                    c.drawPath(p, line);
                    break;
                case "globe":
                    c.drawCircle(12, 12, 9, line);
                    c.drawOval(new RectF(8, 3, 16, 21), line);
                    c.drawLine(3, 12, 21, 12, line);
                    break;
                case "bubble":
                    p.moveTo(8, 17); p.lineTo(7, 21); p.lineTo(12.5f, 17);
                    c.drawPath(p, line);
                    rr(c, 3, 4, 21, 17, 4);
                    break;
                case "people":
                    c.drawCircle(9, 8, 3.2f, line);
                    p.moveTo(3, 19); p.quadTo(3, 13.5f, 9, 13.5f); p.quadTo(15, 13.5f, 15, 19);
                    p.moveTo(16.5f, 13.5f); p.quadTo(21, 13.5f, 21, 18);
                    c.drawPath(p, line);
                    c.drawCircle(16.5f, 8.5f, 2.5f, line);
                    break;
                case "clock":
                    c.drawCircle(12, 12, 9, line);
                    p.moveTo(12, 7); p.lineTo(12, 12); p.lineTo(15.5f, 14);
                    c.drawPath(p, line);
                    break;
                case "design":
                    p.moveTo(4, 20); p.lineTo(4, 4); p.lineTo(20, 20); p.close();
                    p.moveTo(8, 16); p.lineTo(8, 12); p.lineTo(12, 16); p.close();
                    c.drawPath(p, line);
                    break;
                case "code":
                    p.moveTo(8, 7); p.lineTo(3, 12); p.lineTo(8, 17);
                    p.moveTo(16, 7); p.lineTo(21, 12); p.lineTo(16, 17);
                    p.moveTo(14, 5); p.lineTo(10, 19);
                    c.drawPath(p, line);
                    break;
                default:
                    c.drawCircle(12, 12, 8, line);
            }
        }

        @Override
        public void setAlpha(int a) {
        }

        @Override
        public void setColorFilter(ColorFilter f) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
