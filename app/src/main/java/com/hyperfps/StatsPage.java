package com.hyperfps;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Session stats: list of recorded sessions and a graph for each one. */
public class StatsPage extends LinearLayout implements Ui.Sub {
    private final Activity act;
    private final Runnable close;
    private boolean detail;

    public StatsPage(Activity a, Runnable close) {
        super(a);
        this.act = a;
        this.close = close;
        setOrientation(VERTICAL);
        showList();
    }

    @Override
    public boolean back() {
        if (detail) {
            showList();
            return true;
        }
        return false;
    }

    private void reset(String title, final Runnable back) {
        removeAllViews();
        addView(Ui.header(act, title, back));
    }

    private LinearLayout scrollBody() {
        ScrollView sv = new ScrollView(act);
        sv.setOverScrollMode(OVER_SCROLL_NEVER);
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(VERTICAL);
        col.setPadding(Ui.dp(act, 16), Ui.dp(act, 4), Ui.dp(act, 16), Ui.dp(act, 24));
        sv.addView(col);
        addView(sv, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return col;
    }

    private static String when(long t) {
        return new SimpleDateFormat("d MMM, HH:mm", Locale.US).format(new Date(t));
    }

    private Drawable iconOf(String pkg) {
        try {
            return act.getPackageManager().getApplicationIcon(pkg);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    private void showList() {
        detail = false;
        reset("Session stats", close);
        LinearLayout col = scrollBody();
        final List<Sessions.S> all = Sessions.load(act);

        if (all.isEmpty()) {
            LinearLayout empty = Ui.card(act);
            empty.addView(Ui.text(act, "No sessions yet", 17, Ui.TEXT, true));
            TextView t = Ui.text(act,
                    "Turn on Game monitor in Home, keep \"Record sessions\" on, then play an unlocked app for at least "
                            + Sessions.MIN_SECONDS + " seconds. FPS and temperature graphs show up here.",
                    13, Ui.SUB, false);
            t.setPadding(0, Ui.dp(act, 6), 0, 0);
            empty.addView(t);
            col.addView(empty);
            Ui.stagger(col);
            return;
        }

        long total = 0;
        float sum = 0;
        for (Sessions.S s : all) {
            total += s.dur;
            sum += s.avg * (float) s.dur;
        }
        LinearLayout sm = Ui.card(act);
        sm.addView(Ui.text(act, "Overview", 17, Ui.TEXT, true));
        TextView st = Ui.text(act, String.format(Locale.US, "%d sessions  ·  %s played  ·  %d FPS average",
                all.size(), GraphView.formatTime((int) total), Math.round(sum / Math.max(1, total))), 13, Ui.SUB, false);
        st.setPadding(0, Ui.dp(act, 4), 0, 0);
        sm.addView(st);
        col.addView(sm);

        for (final Sessions.S s : all) {
            LinearLayout card = Ui.card(act);
            LinearLayout r = Ui.row(act);
            ImageView ic = new ImageView(act);
            Drawable d = iconOf(s.pkg);
            if (d != null) ic.setImageDrawable(d);
            r.addView(ic, new LayoutParams(Ui.dp(act, 40), Ui.dp(act, 40)));

            LinearLayout mid = new LinearLayout(act);
            mid.setOrientation(VERTICAL);
            mid.setPadding(Ui.dp(act, 12), 0, 0, 0);
            mid.addView(Ui.text(act, s.label, 16, Ui.TEXT, true));
            mid.addView(Ui.text(act, when(s.start) + "  ·  " + GraphView.formatTime(s.dur), 12, Ui.SUB, false));
            r.addView(mid, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            LinearLayout right = new LinearLayout(act);
            right.setOrientation(VERTICAL);
            right.setGravity(Gravity.END);
            right.addView(Ui.text(act, String.valueOf(s.avg), 22, Ui.ACCENT, true));
            right.addView(Ui.text(act, "avg FPS", 11, Ui.SUB, false));
            r.addView(right);
            card.addView(r);

            TextView line = Ui.text(act, String.format(Locale.US, "Min %d  ·  Max %d  ·  Peak %s", s.min, s.max,
                    s.tmax > 0 ? String.format(Locale.US, "%.1f°C", s.tmax) : "--"), 12, Ui.SUB, false);
            line.setPadding(0, Ui.dp(act, 8), 0, 0);
            card.addView(line);

            card.setOnClickListener(v -> showDetail(s));
            Ui.press(card);
            col.addView(card);
        }

        com.hyperfps.StatsPage self = this;
        android.widget.Button clear = Ui.button(act, "Clear all sessions", false);
        clear.setOnClickListener(v -> new AlertDialog.Builder(act)
                .setTitle("Clear sessions")
                .setMessage("Delete all recorded sessions?")
                .setPositiveButton("Delete", (dd, w) -> {
                    Sessions.clear(act);
                    self.showList();
                })
                .setNegativeButton("Cancel", null)
                .show());
        col.addView(clear);
        Ui.stagger(col);
    }

    private void showDetail(final Sessions.S s) {
        detail = true;
        reset(s.label, this::showList);
        LinearLayout col = scrollBody();

        LinearLayout g = Ui.card(act);
        g.addView(Ui.text(act, when(s.start) + "  ·  " + GraphView.formatTime(s.dur), 13, Ui.SUB, false));
        GraphView gv = new GraphView(act);
        gv.setData(s.fps, s.temp, s.dur);
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(act, 200));
        gp.topMargin = Ui.dp(act, 8);
        g.addView(gv, gp);
        TextView hint = Ui.text(act, "Touch the graph to read a value. Samples are one per second.", 11, Ui.SUB, false);
        hint.setPadding(0, Ui.dp(act, 6), 0, 0);
        g.addView(hint);
        col.addView(g);

        LinearLayout st = Ui.card(act);
        st.addView(Ui.text(act, "Summary", 17, Ui.TEXT, true));
        addStat(st, "Average FPS", String.valueOf(s.avg));
        addStat(st, "Lowest FPS", String.valueOf(s.min));
        addStat(st, "Highest FPS", String.valueOf(s.max));
        addStat(st, "Peak temperature", s.tmax > 0 ? String.format(Locale.US, "%.1f°C", s.tmax) : "--");
        addStat(st, "Duration", GraphView.formatTime(s.dur));
        if (s.bat0 >= 0 && s.bat1 >= 0) {
            addStat(st, "Battery", s.bat0 + "% → " + s.bat1 + "%");
        }
        col.addView(st);

        android.widget.Button del = Ui.button(act, "Delete this session", false);
        del.setOnClickListener(v -> {
            Sessions.remove(act, s.start);
            showList();
        });
        col.addView(del);
        Ui.stagger(col);
    }

    private void addStat(LinearLayout card, String k, String v) {
        LinearLayout r = Ui.row(act);
        r.setPadding(0, Ui.dp(act, 8), 0, 0);
        r.addView(Ui.text(act, k, 14, Ui.SUB, false), new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.addView(Ui.text(act, v, 14, Ui.TEXT, true));
        card.addView(r);
    }
}
