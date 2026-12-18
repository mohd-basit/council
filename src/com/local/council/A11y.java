package com.local.council;

import android.app.Activity;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/**
 * Touch targets of at least 48 dp for every control (WCAG 2.2 2.5.8 asks for 24; 48 is the Android
 * and our own standard). A control that is smaller grows to 48 dp, while its background is inset by
 * the same amount, so it looks the same and only the area you can tap gets bigger.
 * Shared file: tools/A11y.java.in, copied into each app with its package name.
 */
final class A11y {
    private A11y() {
    }

    private static final int DONE = 0x7f0a11a1, RING = 0x7f0a11a2, BACK = 0x7f0a11a3;

    /**
     * A visible focus ring for keyboard and switch users (WCAG 2.4.7 and 2.4.13), and a spoken name
     * for long-press so TalkBack says what it does.
     */
    private static void ring(View v, float dp) {
        if (!(v instanceof android.widget.EditText) && v.getForeground() == null) {
            android.graphics.drawable.GradientDrawable r = new android.graphics.drawable.GradientDrawable();
            r.setCornerRadius(12 * dp);
            r.setStroke(Math.round(3 * dp), 0xFFFFFFFF);
            android.graphics.drawable.StateListDrawable s = new android.graphics.drawable.StateListDrawable();
            s.addState(new int[]{android.R.attr.state_focused}, r);
            s.addState(new int[0], new android.graphics.drawable.ColorDrawable(0));
            v.setForeground(s);
        }
        if (v.isLongClickable() && v.getAccessibilityDelegate() == null) {
            v.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override
                public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                            android.view.accessibility.AccessibilityNodeInfo.ACTION_LONG_CLICK, host.getContext().getString(R.string.a11y_show_options)));
                }
            });
        }
    }

    static void watch(Activity a) {
        View root = a.getWindow().getDecorView();
        // Android 13+ sends Back through a callback, and from Android 16 it no longer calls onBackPressed
        // at all. A screen with its own Back steps (close a panel, go up a level) keeps them this way.
        if (android.os.Build.VERSION.SDK_INT >= 33 && root.getTag(BACK) == null && ownBack(a)) {
            root.setTag(BACK, Boolean.TRUE);
            a.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, a::onBackPressed);
        }
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> fix(root, a.getResources().getDisplayMetrics().density));
    }

    private static boolean ownBack(Activity a) {
        for (Class<?> c = a.getClass(); c != null && c != Activity.class; c = c.getSuperclass()) {
            try {
                c.getDeclaredMethod("onBackPressed");
                return true;
            } catch (NoSuchMethodException e) {
                // not on this class; try its parent
            }
        }
        return false;
    }

    private static void fix(View v, float dp) {
        if (v.getVisibility() != View.VISIBLE) return;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) fix(g.getChildAt(i), dp);
        }
        if (!(v.isClickable() || v.isLongClickable())) return;
        if (v.getTag(RING) == null) {
            v.setTag(RING, Boolean.TRUE);
            ring(v, dp);
        }
        if (v.getTag(DONE) != null) return;
        if (v.getParent() instanceof android.widget.AbsListView) return;   // list rows size themselves
        int min = Math.round(48 * dp), h = v.getHeight(), w = v.getWidth();
        if (h == 0 || w == 0 || (h >= min && w >= min)) return;
        v.setTag(DONE, Boolean.TRUE);
        int padV = Math.max(0, (min - h + 1) / 2), padH = Math.max(0, (min - w + 1) / 2);
        Drawable bg = v.getBackground();
        if (bg != null && (padV > 0 || padH > 0)) {
            // setBackground would replace the control's own padding with the inset: keep the original
            // padding and add the inset, so the text stays where it was inside the same visible shape.
            int l = v.getPaddingLeft(), t = v.getPaddingTop(), r = v.getPaddingRight(), b = v.getPaddingBottom();
            v.setBackground(new InsetDrawable(bg, padH, padV, padH, padV));
            v.setPadding(l + padH, t + padV, r + padH, b + padV);
        }
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp != null) {
            boolean change = false;
            if (lp.height > 0 && lp.height < min) {
                lp.height = min;
                change = true;
            }
            if (lp.width > 0 && lp.width < min) {
                lp.width = min;
                change = true;
            }
            if (change) v.setLayoutParams(lp);
        }
        v.setMinimumHeight(min);
        v.setMinimumWidth(min);
        if (v instanceof TextView) {
            ((TextView) v).setMinHeight(min);
            ((TextView) v).setMinWidth(min);
        }
        v.requestLayout();
    }
}
