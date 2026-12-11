package com.lyricbridge.app;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Material You: цвета берём из системной палитры Android 12+, поэтому тема
 * автоматически совпадает с обоями и темой устройства.
 */
public final class Ui {

    private Ui() {
    }

    private static int col(Context c, int resId, int fallback) {
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                return c.getColor(resId);
            } catch (Throwable ignored) {
            }
        }
        return fallback;
    }

    public static int bg(Context c) {
        return col(c, android.R.color.system_neutral1_900, 0xFF121318);
    }

    public static int surface(Context c) {
        return col(c, android.R.color.system_neutral2_800, 0xFF1E1F25);
    }

    public static int surfaceHigh(Context c) {
        return col(c, android.R.color.system_neutral2_700, 0xFF2A2B31);
    }

    public static int onSurface(Context c) {
        return col(c, android.R.color.system_neutral1_100, 0xFFE3E2E6);
    }

    public static int onSurfaceVariant(Context c) {
        return col(c, android.R.color.system_neutral2_200, 0xFFC5C6D0);
    }

    public static int accent(Context c) {
        return col(c, android.R.color.system_accent1_200, 0xFF8AB4F8);
    }

    public static int accentContainer(Context c) {
        return col(c, android.R.color.system_accent1_600, 0xFF3B5B92);
    }

    public static int onAccent(Context c) {
        return col(c, android.R.color.system_accent1_900, 0xFF0A1B33);
    }

    public static GradientDrawable round(Context c, int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, (int) radiusDp));
        return d;
    }

    public static GradientDrawable roundStroke(Context c, int color, float radiusDp, int strokeColor) {
        GradientDrawable d = round(c, color, radiusDp);
        d.setStroke(dp(c, 1), strokeColor);
        return d;
    }

    public static int dp(Context c, int v) {
        return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
    }

    public static int statusBar(Context c) {
        try {
            int id = c.getResources().getIdentifier("status_bar_height", "dimen", "android");
            if (id > 0) {
                return c.getResources().getDimensionPixelSize(id);
            }
        } catch (Throwable ignored) {
        }
        return dp(c, 24);
    }

    public static int navBar(Context c) {
        try {
            int id = c.getResources().getIdentifier("navigation_bar_height", "dimen", "android");
            if (id > 0) {
                return c.getResources().getDimensionPixelSize(id);
            }
        } catch (Throwable ignored) {
        }
        return dp(c, 16);
    }

    // ---- готовые элементы ----

    public static TextView title(Context c, String text) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        t.setTextColor(onSurface(c));
        t.setPadding(0, dp(c, 4), 0, dp(c, 8));
        return t;
    }

    public static TextView section(Context c, String text) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setTextColor(accent(c));
        t.setPadding(dp(c, 4), dp(c, 18), 0, dp(c, 8));
        t.setLetterSpacing(0.06f);
        return t;
    }

    public static TextView body(Context c, String text) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setTextColor(onSurfaceVariant(c));
        t.setLineSpacing(dp(c, 3), 1f);
        return t;
    }

    public static Button filled(Context c, String text) {
        Button b = new Button(c);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(onAccent(c));
        b.setBackground(round(c, accent(c), 26));
        b.setPadding(dp(c, 18), dp(c, 8), dp(c, 18), dp(c, 8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, 10);
        b.setLayoutParams(lp);
        return b;
    }

    public static Button tonal(Context c, String text) {
        Button b = new Button(c);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(onSurface(c));
        b.setBackground(round(c, surfaceHigh(c), 26));
        b.setPadding(dp(c, 18), dp(c, 8), dp(c, 18), dp(c, 8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, 8);
        b.setLayoutParams(lp);
        return b;
    }

    public static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(round(c, surface(c), 24));
        l.setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, 10);
        l.setLayoutParams(lp);
        return l;
    }

    public static void divider(Context c, LinearLayout root) {
        View v = new View(c);
        v.setBackgroundColor(surfaceHigh(c));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 1));
        lp.topMargin = dp(c, 14);
        lp.bottomMargin = dp(c, 4);
        root.addView(v, lp);
    }
}
