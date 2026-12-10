package com.hyperfps;

import android.app.Activity;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The "What's new" pages shown once after an update (and from About). */
final class WhatsNew {
    private WhatsNew() {}

    private static final int[] ICONS = {
            R.drawable.ic_sparkle, R.drawable.ic_game, R.drawable.ic_bolt, R.drawable.ic_check
    };
    private static final String[] TITLES = {
            "New look", "Game tools", "Smarter by itself", "Diagnostics"
    };
    private static final String[][] BULLETS = {
            {"Pick your style in Home > Appearance: Classic (default) or Liquid glass",
                    "A new glass look across Home, Hook Apps and About",
                    "A living aurora background that drifts and follows your touch",
                    "A floating glass navigation bar with spring animations",
                    "An animated HyperOS style banner in About"},
            {"Game panel: tap the overlay to change the refresh rate, boost or toggle performance mode",
                    "Session stats with FPS and temperature graphs",
                    "Game DND keeps notifications quiet while you play",
                    "Overlay is now glass too"},
            {"Smart auto profile picks Performance, Balanced or Battery for you",
                    "Add all games to Hook Apps with one tap",
                    "Home screen widget with the master switch and temperatures"},
            {"One screen that checks the module, root, settings and every unlocked app",
                    "Shows why a hook did not apply, with a copyable report",
                    "Find it in Home, under Data and tools"}
    };

    static View build(final Activity a, String versionName, final Runnable done) {
        final FrameLayout root = new FrameLayout(a);
        final int n = TITLES.length;
        final int[] page = {0};

        // top: label + version
        LinearLayout top = new LinearLayout(a);
        top.setOrientation(LinearLayout.VERTICAL);
        top.setGravity(Gravity.CENTER_HORIZONTAL);
        top.addView(Ui.text(a, "What's new", 14, Ui.SUB, true));
        TextView ver = Ui.text(a, "HyperFPS " + versionName, 28, Ui.TEXT, true);
        ver.setGravity(Gravity.CENTER);
        ver.setPadding(0, Ui.dp(a, 4), 0, 0);
        top.addView(ver);
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        tp.topMargin = Ui.dp(a, 48);
        root.addView(top, tp);

        // middle: glass card that changes per page
        final LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.dp(a, 22), Ui.dp(a, 24), Ui.dp(a, 22), Ui.dp(a, 24));
        card.setBackground(Ui.glass(a, 28));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL);
        cp.setMargins(Ui.dp(a, 24), Ui.dp(a, 40), Ui.dp(a, 24), Ui.dp(a, 40));
        root.addView(card, cp);

        // bottom: dots, skip, next
        final LinearLayout dots = new LinearLayout(a);
        dots.setOrientation(LinearLayout.HORIZONTAL);
        dots.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams dp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        dp.bottomMargin = Ui.dp(a, 62);
        root.addView(dots, dp);

        final TextView skip = Ui.text(a, "Skip", 15, Ui.SUB, true);
        skip.setPadding(Ui.dp(a, 12), Ui.dp(a, 12), Ui.dp(a, 12), Ui.dp(a, 12));
        skip.setOnClickListener(v -> done.run());
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
        sp.setMargins(Ui.dp(a, 20), 0, 0, Ui.dp(a, 40));
        root.addView(skip, sp);

        final FrameLayout fab = new FrameLayout(a);
        fab.setBackground(Ui.accentGlass(a, 40));
        fab.setElevation(Ui.dp(a, 4));
        final ImageView arrow = Ui.icon(a, R.drawable.ic_arrow_forward, 0xFFFFFFFF, 28);
        fab.addView(arrow, new FrameLayout.LayoutParams(Ui.dp(a, 28), Ui.dp(a, 28), Gravity.CENTER));
        Ui.press(fab);
        FrameLayout.LayoutParams fp = new FrameLayout.LayoutParams(Ui.dp(a, 64), Ui.dp(a, 64), Gravity.BOTTOM | Gravity.END);
        fp.setMargins(0, 0, Ui.dp(a, 28), Ui.dp(a, 28));
        root.addView(fab, fp);

        final Runnable[] render = new Runnable[1];
        final Runnable next = () -> {
            if (page[0] >= n - 1) {
                done.run();
                return;
            }
            go(a, card, page, page[0] + 1, 1, render[0]);
        };
        final Runnable prev = () -> {
            if (page[0] > 0) go(a, card, page, page[0] - 1, -1, render[0]);
        };
        fab.setOnClickListener(v -> next.run());

        render[0] = () -> {
            int i = page[0];
            card.removeAllViews();
            FrameLayout tile = new FrameLayout(a);
            tile.setBackground(Ui.accentGlass(a, 20));
            tile.addView(Ui.icon(a, ICONS[i], 0xFFFFFFFF, 30),
                    new FrameLayout.LayoutParams(Ui.dp(a, 30), Ui.dp(a, 30), Gravity.CENTER));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(Ui.dp(a, 60), Ui.dp(a, 60));
            tlp.gravity = Gravity.CENTER_HORIZONTAL;
            card.addView(tile, tlp);

            TextView t = Ui.text(a, TITLES[i], 24, Ui.TEXT, true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, Ui.dp(a, 16), 0, Ui.dp(a, 10));
            card.addView(t);
            for (String b : BULLETS[i]) {
                LinearLayout r = new LinearLayout(a);
                r.setOrientation(LinearLayout.HORIZONTAL);
                r.setPadding(0, Ui.dp(a, 6), 0, Ui.dp(a, 6));
                TextView dot = Ui.text(a, "•", 15, Ui.ACCENT, true);
                dot.setPadding(0, 0, Ui.dp(a, 10), 0);
                r.addView(dot);
                r.addView(Ui.text(a, b, 15, Ui.TEXT, false),
                        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                card.addView(r);
            }

            dots.removeAllViews();
            for (int k = 0; k < n; k++) {
                View d = new View(a);
                boolean on = k == i;
                d.setBackground(Ui.round(a, on ? Ui.ACCENT : Ui.CHIP, 4));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(a, on ? 22 : 8), Ui.dp(a, 8));
                lp.setMargins(Ui.dp(a, 3), 0, Ui.dp(a, 3), 0);
                dots.addView(d, lp);
            }
            skip.setVisibility(i == n - 1 ? View.INVISIBLE : View.VISIBLE);
        };
        render[0].run();

        // swipe left / right
        final GestureDetector gd = new GestureDetector(a, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (Math.abs(vx) < Math.abs(vy) * 1.2f || Math.abs(vx) < 600f) return false;
                if (vx < 0) next.run();
                else prev.run();
                return true;
            }
        });
        root.setOnTouchListener((v, e) -> {
            gd.onTouchEvent(e);
            return true;
        });
        card.setAlpha(0f);
        card.animate().alpha(1f).setDuration(350).start();
        return root;
    }

    /** Slides the card out, swaps the content, slides it back in. */
    private static void go(Activity a, final LinearLayout card, final int[] page, final int to, final int dir,
                           final Runnable render) {
        final float shift = Ui.dp(a, 48) * dir;
        card.animate().alpha(0f).translationX(-shift).setDuration(140).setInterpolator(new DecelerateInterpolator())
                .withEndAction(() -> {
                    page[0] = to;
                    render.run();
                    card.setTranslationX(shift);
                    card.animate().alpha(1f).translationX(0f).setDuration(220).setInterpolator(new DecelerateInterpolator()).start();
                }).start();
    }
}
