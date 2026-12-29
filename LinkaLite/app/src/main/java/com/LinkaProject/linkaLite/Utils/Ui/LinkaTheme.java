package com.LinkaProject.linkaLite;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

public final class LinkaTheme {

    public static final String PREFS = "linka_theme_prefs";
    public static final String KEY_DARK = "dark_mode";

    public static final int BG_PAGE_LIGHT = Color.parseColor("#F2F4F7");
    public static final int BG_CARD_LIGHT = Color.parseColor("#FFFFFF");
    public static final int BG_SURFACE_LIGHT = Color.parseColor("#F8FAFC");
    public static final int BORDER_LIGHT = Color.parseColor("#CBD5E1");
    public static final int TEXT_PRIMARY_LIGHT = Color.parseColor("#0F172A");
    public static final int TEXT_SECONDARY_LIGHT = Color.parseColor("#475569");
    public static final int ACCENT_LIGHT = Color.parseColor("#0284C7");

    // X Dark (Lights Out) com contraste real
    public static final int BG_PAGE_DARK = Color.parseColor("#000000");
    public static final int BG_CARD_DARK = Color.parseColor("#000000");
    public static final int BG_SURFACE_DARK = Color.parseColor("#16181C");
    public static final int BORDER_DARK = Color.parseColor("#2F3336");
    public static final int TEXT_PRIMARY_DARK = Color.parseColor("#E7E9EA");
    public static final int TEXT_SECONDARY_DARK = Color.parseColor("#A0A8B0");
    public static final int ACCENT_DARK = Color.parseColor("#1D9BF0");

    private LinkaTheme() {}

    public static boolean isDark(Context ctx) {
        if (ctx == null) return false;
        SharedPreferences p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return p.getBoolean(KEY_DARK, false);
    }

    public static void setDark(Context ctx, boolean dark) {
        if (ctx == null) return;
        SharedPreferences p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        p.edit().putBoolean(KEY_DARK, dark).commit();
    }

    public static boolean toggle(Context ctx) {
        boolean next = !isDark(ctx);
        setDark(ctx, next);
        return next;
    }

    public static int bgPage(Context ctx) {
        return isDark(ctx) ? BG_PAGE_DARK : BG_PAGE_LIGHT;
    }

    public static int bgCard(Context ctx) {
        return isDark(ctx) ? BG_CARD_DARK : BG_CARD_LIGHT;
    }

    public static int bgSurface(Context ctx) {
        return isDark(ctx) ? BG_SURFACE_DARK : BG_SURFACE_LIGHT;
    }

    public static int border(Context ctx) {
        return isDark(ctx) ? BORDER_DARK : BORDER_LIGHT;
    }

    public static int textPrimary(Context ctx) {
        return isDark(ctx) ? TEXT_PRIMARY_DARK : TEXT_PRIMARY_LIGHT;
    }

    public static int textSecondary(Context ctx) {
        return isDark(ctx) ? TEXT_SECONDARY_DARK : TEXT_SECONDARY_LIGHT;
    }

    public static int accent(Context ctx) {
        return isDark(ctx) ? ACCENT_DARK : ACCENT_LIGHT;
    }

    public static String safeText(String value, String fallback) {
        if (value == null) return fallback != null ? fallback : "";
        String trimmed = value.trim();
        if (trimmed.length() == 0 || "null".equalsIgnoreCase(trimmed)) {
            return fallback != null ? fallback : "";
        }
        return trimmed;
    }

    public static void setSafeText(TextView tv, String value, String fallback) {
        if (tv == null) return;
        tv.setText(safeText(value, fallback));
    }

    public static GradientDrawable cardDrawable(Context ctx, float radiusPx) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bgCard(ctx));
        gd.setStroke(1, border(ctx));
        if (radiusPx > 0f) {
            gd.setCornerRadius(radiusPx);
        }
        return gd;
    }

    /**
     * Aplica tema em uma árvore de views sem mexer em ImageView (ícones/fotos ficam intactos).
     */
    public static void applyToContainer(View root, boolean isRootPage) {
        if (root == null) return;
        Context ctx = root.getContext();
        boolean dark = isDark(ctx);

        if (root instanceof EditText) {
            EditText et = (EditText) root;
            et.setBackgroundColor(dark ? BG_SURFACE_DARK : BG_SURFACE_LIGHT);
            et.setTextColor(dark ? TEXT_PRIMARY_DARK : TEXT_PRIMARY_LIGHT);
            et.setHintTextColor(dark ? TEXT_SECONDARY_DARK : TEXT_SECONDARY_LIGHT);
            return;
        }

        if (root instanceof Button) {
            Button btn = (Button) root;
            btn.setTextColor(dark ? TEXT_PRIMARY_DARK : TEXT_PRIMARY_LIGHT);
            return;
        }

        if (root instanceof TextView) {
            TextView tv = (TextView) root;
            tv.setTextColor(dark ? TEXT_PRIMARY_DARK : TEXT_PRIMARY_LIGHT);
            return;
        }

        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            if (isRootPage) {
                vg.setBackgroundDrawable(new ColorDrawable(bgPage(ctx)));
            }
            for (int i = 0; i < vg.getChildCount(); i++) {
                View child = vg.getChildAt(i);
                // Evita pintar fundos de barras que já têm cor própria se quiser preservar
                applyToContainer(child, false);
            }
        }
    }
}
