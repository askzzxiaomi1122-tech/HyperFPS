package com.hyperfps;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

final class Ui {
    private Ui() {}

    /** A page opened on top of the main screen (Session stats, Diagnostics). */
    interface Sub {
        /** Returns true if it handled "back" itself. */
        boolean back();
    }

    static int BG = 0xFF070A12;
    static int CARD = 0xFF141926;      // opaque fallback colour
    static int GLASS_TOP = 0x24FFFFFF;
    static int GLASS_BOT = 0x0FFFFFFF;
    static int CHIP = 0x1FFFFFFF;
    static int ACCENT = 0xFF5B8CFF;
    static int TEXT = 0xFFF1F3F8;
    static int SUB = 0xFFA3AAB8;
    static int OK = 0xFF4CD08A;
    static int BAD = 0xFFFF6B6B;
    static int WARN = 0xFFFFB84D;
    static int WARN_BG = 0x33FFB84D;
    static boolean light = false;
    /** Liquid glass style (off = the classic solid look). Stored in the "app" prefs as "glass". */
    static boolean glassOn = false;

    /** Theme choice lives in the "app" prefs: 0 = system, 1 = dark, 2 = light. */
    @SuppressWarnings("deprecation")
    static void applyTheme(Activity a) {
        int mode = Store.app(a).getInt("theme", 0);
        boolean night = (a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        light = mode == 2 || (mode == 0 && !night);
        glassOn = Store.app(a).getBoolean("glass", false);
        if (!glassOn) {
            if (light) {
                BG = 0xFFF4F6FA; CARD = 0xFFFFFFFF; CHIP = 0xFFE6E9F0; ACCENT = 0xFF3D6FF0;
                TEXT = 0xFF14171C; SUB = 0xFF5F6670; OK = 0xFF1E9E5A; BAD = 0xFFD64545;
                WARN = 0xFFB86E00; WARN_BG = 0xFFFFF1D6;
            } else {
                BG = 0xFF0E1116; CARD = 0xFF171B22; CHIP = 0xFF222833; ACCENT = 0xFF5B8CFF;
                TEXT = 0xFFE8EAED; SUB = 0xFF9AA0A6; OK = 0xFF4CD08A; BAD = 0xFFFF6B6B;
                WARN = 0xFFFFB84D; WARN_BG = 0xFF3A2E14;
            }
            GLASS_TOP = CARD;
            GLASS_BOT = CARD;
        } else if (light) {
            BG = 0xFFEAF0FB; CARD = 0xFFFFFFFF; GLASS_TOP = 0xCCFFFFFF; GLASS_BOT = 0x8CFFFFFF;
            CHIP = 0x2A5B6B8C; ACCENT = 0xFF3D6FF0;
            TEXT = 0xFF14171C; SUB = 0xFF566070; OK = 0xFF1E9E5A; BAD = 0xFFD64545;
            WARN = 0xFFB86E00; WARN_BG = 0x44FFB84D;
        } else {
            BG = 0xFF070A12; CARD = 0xFF141926; GLASS_TOP = 0x24FFFFFF; GLASS_BOT = 0x0FFFFFFF;
            CHIP = 0x1FFFFFFF; ACCENT = 0xFF5B8CFF;
            TEXT = 0xFFF1F3F8; SUB = 0xFFA3AAB8; OK = 0xFF4CD08A; BAD = 0xFFFF6B6B;
            WARN = 0xFFFFB84D; WARN_BG = 0x33FFB84D;
        }
        Window w = a.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(BG));
        w.setStatusBarColor(BG);
        w.setNavigationBarColor(BG);
        int flags = light ? (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR) : 0;
        w.getDecorView().setSystemUiVisibility(flags);
    }

    /** Space the floating / bottom navigation bar needs at the end of a page. */
    static int bottomPad(Context c) {
        return dp(c, glassOn ? 110 : 84);
    }

    static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static int lighten(int color, float f) {
        int r = Color.red(color);
        int g = Color.green(color);
        int b = Color.blue(color);
        r += (int) ((255 - r) * f);
        g += (int) ((255 - g) * f);
        b += (int) ((255 - b) * f);
        return Color.argb(Color.alpha(color), r, g, b);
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

    /** Standard glass panel in the current theme. */
    static Drawable glass(Context c, int radiusDp) {
        if (!glassOn) return round(c, CARD, Math.min(radiusDp, 18));
        return new GlassDrawable(c, radiusDp, GLASS_TOP, GLASS_BOT, light);
    }

    /** Accent glass, used for primary buttons and the selected tab. */
    static Drawable accentGlass(Context c, int radiusDp) {
        if (!glassOn) return round(c, ACCENT, radiusDp);
        return new GlassDrawable(c, radiusDp, lighten(ACCENT, 0.18f), ACCENT, false);
    }

    /** Chip background: accent glass when selected, soft glass otherwise. */
    static Drawable chipBg(Context c, boolean selected, int radiusDp) {
        if (!glassOn) return round(c, selected ? ACCENT : CHIP, 12);
        if (selected) return accentGlass(c, radiusDp);
        GradientDrawable g = round(c, CHIP, radiusDp);
        g.setStroke(Math.max(1, dp(c, 1) / 2), light ? 0x33FFFFFF : 0x22FFFFFF);
        return g;
    }

    /** Input field background. */
    static Drawable input(Context c) {
        if (!glassOn) return round(c, CHIP, 12);
        GradientDrawable g = round(c, CHIP, 14);
        g.setStroke(Math.max(1, dp(c, 1) / 2), light ? 0x55FFFFFF : 0x26FFFFFF);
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
        l.setBackground(glass(c, 22));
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
        b.setBackground(primary ? accentGlass(c, 26) : glass(c, 26));
        b.setStateListAnimator(null);
        b.setElevation(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 48));
        lp.setMargins(0, dp(c, 4), 0, dp(c, 4));
        b.setLayoutParams(lp);
        press(b);
        return b;
    }

    static ImageView icon(Context c, int res, int tint, int sizeDp) {
        ImageView v = new ImageView(c);
        v.setImageResource(res);
        v.setColorFilter(tint);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        return v;
    }

    /** Circular glass icon button (top bar, back buttons). */
    static FrameLayout iconButton(Context c, int res, int tint, int sizeDp) {
        FrameLayout f = new FrameLayout(c);
        f.setBackground(glass(c, 40));
        f.addView(icon(c, res, tint, 22), new FrameLayout.LayoutParams(dp(c, 22), dp(c, 22), Gravity.CENTER));
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        press(f);
        return f;
    }

    /** Circular ripple for icon buttons. */
    static void ripple(View v) {
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33808080), null, oval(0xFF000000)));
    }

    /** Springy press feedback. The touch listener never consumes the event, so clicks still work. */
    @SuppressWarnings("ClickableViewAccessibility")
    static void press(View v) {
        v.setOnTouchListener((x, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                x.animate().scaleX(0.96f).scaleY(0.96f).setDuration(110).setInterpolator(new DecelerateInterpolator()).start();
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                x.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(new OvershootInterpolator(2.2f)).start();
            }
            return false;
        });
    }

    static void fadeIn(View v, long delay) {
        v.setAlpha(0f);
        v.setTranslationY(dp(v.getContext(), 14));
        v.animate().alpha(1f).translationY(0f).setStartDelay(delay).setDuration(280)
                .setInterpolator(new DecelerateInterpolator()).start();
    }

    /** Cards slide in one after another. */
    static void stagger(ViewGroup col) {
        int n = Math.min(col.getChildCount(), 8);
        for (int i = 0; i < n; i++) fadeIn(col.getChildAt(i), i * 40L);
    }

    /** Header row with a glass back button, used by the sub pages. */
    static LinearLayout header(Context c, String title, final Runnable back) {
        LinearLayout h = row(c);
        h.setPadding(dp(c, 12), dp(c, 4), dp(c, 12), dp(c, 8));
        FrameLayout b = iconButton(c, R.drawable.ic_arrow_back, TEXT, 44);
        b.setOnClickListener(v -> back.run());
        h.addView(b);
        TextView t = text(c, title, 20, TEXT, true);
        t.setPadding(dp(c, 14), 0, 0, 0);
        h.addView(t);
        return h;
    }
}
