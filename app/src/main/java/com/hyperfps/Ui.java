package com.hyperfps;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

final class Ui {
    private Ui() {}

    static int BG = 0xFF0E1116;
    static int CARD = 0xFF171B22;
    static int CHIP = 0xFF222833;
    static int ACCENT = 0xFF5B8CFF;
    static int TEXT = 0xFFE8EAED;
    static int SUB = 0xFF9AA0A6;
    static int OK = 0xFF4CD08A;
    static int BAD = 0xFFFF6B6B;
    static int WARN = 0xFFFFB84D;
    static int WARN_BG = 0xFF3A2E14;
    static boolean light = false;

    /** Theme choice lives in the "app" prefs: 0 = system, 1 = dark, 2 = light. */
    @SuppressWarnings("deprecation")
    static void applyTheme(Activity a) {
        int mode = Store.app(a).getInt("theme", 0);
        boolean night = (a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        light = mode == 2 || (mode == 0 && !night);
        if (light) {
            BG = 0xFFF4F6FA; CARD = 0xFFFFFFFF; CHIP = 0xFFE6E9F0; ACCENT = 0xFF3D6FF0;
            TEXT = 0xFF14171C; SUB = 0xFF5F6670; OK = 0xFF1E9E5A; BAD = 0xFFD64545;
            WARN = 0xFFB86E00; WARN_BG = 0xFFFFF1D6;
        } else {
            BG = 0xFF0E1116; CARD = 0xFF171B22; CHIP = 0xFF222833; ACCENT = 0xFF5B8CFF;
            TEXT = 0xFFE8EAED; SUB = 0xFF9AA0A6; OK = 0xFF4CD08A; BAD = 0xFFFF6B6B;
            WARN = 0xFFFFB84D; WARN_BG = 0xFF3A2E14;
        }
        Window w = a.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(BG));
        w.setStatusBarColor(BG);
        w.setNavigationBarColor(BG);
        int flags = light ? (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR) : 0;
        w.getDecorView().setSystemUiVisibility(flags);
    }

    static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable round(Context c, int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    static GradientDrawable oval(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14));
        l.setBackground(round(c, CARD, 16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(c, 12));
        l.setLayoutParams(lp);
        return l;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static Button button(Context c, String label, boolean primary) {
        Button b = new Button(c);
        b.setAllCaps(false);
        b.setText(label);
        b.setTextColor(primary ? 0xFFFFFFFF : TEXT);
        b.setBackground(round(c, primary ? ACCENT : CHIP, 24));
        b.setStateListAnimator(null);
        b.setElevation(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 48));
        lp.setMargins(0, dp(c, 4), 0, dp(c, 4));
        b.setLayoutParams(lp);
        return b;
    }

    static ImageView icon(Context c, int res, int tint, int sizeDp) {
        ImageView v = new ImageView(c);
        v.setImageResource(res);
        v.setColorFilter(tint);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        return v;
    }

    /** Circular ripple for icon buttons. */
    static void ripple(View v) {
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33808080), null, oval(0xFF000000)));
    }
}
