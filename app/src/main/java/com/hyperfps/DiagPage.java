package com.hyperfps;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.Settings;
import android.view.Display;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/** Diagnostics: shows why things may not be working, with a report you can copy. */
public class DiagPage extends LinearLayout implements Ui.Sub {
    private static final int OK = 0, WARN = 1, BAD = 2, INFO = 3;

    private final Activity act;
    private LinearLayout list;
    private final StringBuilder report = new StringBuilder();
    private boolean busy;

    public DiagPage(Activity a, Runnable close) {
        super(a);
        act = a;
        setOrientation(VERTICAL);
        addView(Ui.header(a, "Diagnostics", close));

        ScrollView sv = new ScrollView(a);
        sv.setOverScrollMode(OVER_SCROLL_NEVER);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(VERTICAL);
        col.setPadding(Ui.dp(a, 16), Ui.dp(a, 4), Ui.dp(a, 16), Ui.dp(a, 24));
        sv.addView(col);
        addView(sv, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        list = new LinearLayout(a);
        list.setOrientation(VERTICAL);
        col.addView(list);

        Button again = Ui.button(a, "Run again", true);
        again.setOnClickListener(v -> run());
        col.addView(again);
        Button copy = Ui.button(a, "Copy report", false);
        copy.setOnClickListener(v -> {
            try {
                ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText("HyperFPS report", report.toString()));
                Toast.makeText(a, "Report copied", Toast.LENGTH_SHORT).show();
            } catch (Throwable t) {
                Toast.makeText(a, "Can't copy", Toast.LENGTH_SHORT).show();
            }
        });
        col.addView(copy);
        run();
    }

    @Override
    public boolean back() {
        return false;
    }

    private void run() {
        if (busy) return;
        busy = true;
        list.removeAllViews();
        report.setLength(0);
        add(INFO, "Running checks...", "Some checks use root and can take a few seconds.");
        new Thread(() -> {
            try {
                checks();
            } catch (Throwable t) {
                post(BAD, "Diagnostics crashed", String.valueOf(t));
            }
            act.runOnUiThread(() -> {
                busy = false;
                // drop the "Running checks" placeholder
                if (list.getChildCount() > 1) list.removeViewAt(0);
            });
        }).start();
    }

    private void post(final int st, final String title, final String detail) {
        act.runOnUiThread(() -> add(st, title, detail));
    }

    private void add(int st, String title, String detail) {
        String mark = st == OK ? "[OK] " : st == WARN ? "[!] " : st == BAD ? "[X] " : "[i] ";
        report.append(mark).append(title).append(": ").append(detail).append('\n');

        LinearLayout card = Ui.card(act);
        LinearLayout r = Ui.row(act);
        TextView icon = Ui.text(act, st == OK ? "✓" : st == WARN ? "!" : st == BAD ? "✕" : "i", 20,
                st == OK ? Ui.OK : st == WARN ? Ui.WARN : st == BAD ? Ui.BAD : Ui.ACCENT, true);
        icon.setGravity(android.view.Gravity.CENTER);
        r.addView(icon, new LayoutParams(Ui.dp(act, 32), ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout t = new LinearLayout(act);
        t.setOrientation(VERTICAL);
        t.addView(Ui.text(act, title, 15, Ui.TEXT, true));
        TextView d = Ui.text(act, detail, 12, Ui.SUB, false);
        d.setTextIsSelectable(true);
        t.addView(d);
        r.addView(t, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(r);
        card.setPadding(Ui.dp(act, 12), Ui.dp(act, 10), Ui.dp(act, 12), Ui.dp(act, 10));
        ((LayoutParams) card.getLayoutParams()).bottomMargin = Ui.dp(act, 8);
        list.addView(card);
        Ui.fadeIn(card, 0);
    }

    @SuppressWarnings("deprecation")
    private int panelMax() {
        int max = 60;
        try {
            Display d = act.getWindowManager().getDefaultDisplay();
            for (Display.Mode m : d.getSupportedModes()) max = Math.max(max, Math.round(m.getRefreshRate()));
        } catch (Throwable ignored) {
        }
        return max;
    }

    private static String ago(long t) {
        long s = (System.currentTimeMillis() - t) / 1000;
        if (s < 60) return s + "s ago";
        if (s < 3600) return (s / 60) + " min ago";
        if (s < 86400) return (s / 3600) + " h ago";
        return (s / 86400) + " d ago";
    }

    private void checks() {
        SharedPreferences cfg = Store.config(act);
        SharedPreferences app = Store.app(act);

        String ver = "?";
        try {
            ver = act.getPackageManager().getPackageInfo(act.getPackageName(), 0).versionName;
        } catch (Throwable ignored) {
        }
        post(INFO, "Device", Build.MANUFACTURER + " " + Build.MODEL + "  ·  Android " + Build.VERSION.RELEASE
                + " (SDK " + Build.VERSION.SDK_INT + ")  ·  HyperFPS " + ver);

        post(MainActivity.moduleOk ? OK : BAD, "Module active in LSPosed",
                MainActivity.moduleOk ? "HyperFPS is loaded into its own process."
                        : "Not active. Enable HyperFPS in LSPosed, tick HyperFPS itself in the scope, then reopen the app.");

        post(Store.worldReadable ? OK : BAD, "Settings readable by hooks",
                Store.worldReadable ? "Hooked apps can read your settings."
                        : "The settings file is private, so hooked apps can't read it. Re-enable the module in LSPosed and reopen the app.");

        String os = RootUtil.prop("ro.mi.os.version.name");
        post(os.isEmpty() ? WARN : OK, "HyperOS", os.isEmpty() ? "Not detected. HyperFPS is made for HyperOS." : os);

        boolean root = RootUtil.hasRoot();
        post(root ? OK : BAD, "Root", root ? "Granted (" + RootUtil.managerName() + ")" : "Not granted. Overlay, stats, boost and soft reboot need root.");

        if (app.getBoolean("dirty", false)) {
            post(WARN, "Pending soft reboot", "You changed settings that need a soft reboot (or an app restart) to apply.");
        } else {
            post(OK, "No pending changes", "Nothing is waiting for a soft reboot.");
        }

        boolean master = cfg.getBoolean(Config.MASTER_EN, true);
        post(master ? OK : WARN, "Master switch", master ? "On" : "Off. No app is being unlocked.");

        // enabled apps
        int panel = panelMax();
        List<String> en = new ArrayList<>();
        for (Map.Entry<String, ?> e : cfg.getAll().entrySet()) {
            String k = e.getKey();
            if (k.endsWith(".en") && Boolean.TRUE.equals(e.getValue())) en.add(k.substring(0, k.length() - 3));
        }
        Collections.sort(en);
        post(INFO, "Display", "Panel maximum about " + panel + " Hz. Targets above that can't be reached.");
        if (en.isEmpty()) {
            post(WARN, "Unlocked apps", "No app is enabled. Add some in Hook Apps.");
        }
        PackageManager pm = act.getPackageManager();
        for (String pkg : en) {
            String label = pkg;
            try {
                label = String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
            } catch (Throwable ignored) {
            }
            int fps = cfg.getInt(Config.fps(pkg), Config.DEFAULT_FPS);
            String st = app.getString("st." + pkg, null);
            StringBuilder d = new StringBuilder("Target " + fps + " FPS");
            int level = OK;
            if (fps > panel + 3) {
                d.append(". Above the panel maximum, so the real result is capped.");
                level = WARN;
            }
            if (st == null) {
                d.append(". The hook has never reported from this app. Soft reboot (or force-stop and reopen it), and make sure it is ticked in the LSPosed scope.");
                level = BAD;
            } else {
                try {
                    String[] p = st.split("\\|");
                    d.append(". Last applied ").append(p[0]).append(" FPS, ").append(ago(Long.parseLong(p[1])));
                    if (p.length > 2 && !p[2].isEmpty()) d.append(" (").append(p[2]).append(")");
                } catch (Exception ignored) {
                }
            }
            post(level, label, d.toString());
        }

        // permissions
        post(Settings.canDrawOverlays(act) ? OK : WARN, "Display over other apps",
                Settings.canDrawOverlays(act) ? "Allowed" : "Not allowed. The game overlay and panel can't show.");
        NotificationManager nm = act.getSystemService(NotificationManager.class);
        boolean policy = nm != null && nm.isNotificationPolicyAccessGranted();
        post(INFO, "Do Not Disturb access", policy ? "Granted. Game DND uses the system API."
                : "Not granted. Game DND falls back to a root command, which also works.");

        // root based reads
        if (root) {
            float[] t = RootUtil.readTempsOnce();
            boolean haveTemps = t[0] > 0 || t[1] > 0;
            post(haveTemps ? OK : WARN, "CPU and GPU temperature",
                    haveTemps ? String.format(Locale.US, "CPU %s  ·  GPU %s",
                            t[0] > 0 ? String.format(Locale.US, "%.1f°C", t[0]) : "--",
                            t[1] > 0 ? String.format(Locale.US, "%.1f°C", t[1]) : "--")
                            : "No cpu or gpu thermal zone found, so those temperatures show --.");

            RootUtil.Result sf = RootUtil.su("dumpsys SurfaceFlinger --list | head -n 3");
            boolean sfOk = !sf.out.trim().isEmpty();
            post(sfOk ? OK : WARN, "SurfaceFlinger layers",
                    sfOk ? "Readable. The real FPS overlay should work." : "Can't read layers. The real FPS overlay may show --.");

            RootUtil.Result lg = RootUtil.su("logcat -d -t 3000 2>/dev/null | grep -F 'HyperFPS:' | tail -n 12");
            String log = lg.out.trim();
            post(INFO, "Recent hook log", log.isEmpty()
                    ? "No HyperFPS lines in logcat. Open LSPosed > Logs for the module log, or the hook hasn't run since the last boot."
                    : log);
        }

        // known sets
        TreeSet<Integer> rates = new TreeSet<>();
        try {
            @SuppressWarnings("deprecation")
            Display d = act.getWindowManager().getDefaultDisplay();
            for (Display.Mode m : d.getSupportedModes()) rates.add(Math.round(m.getRefreshRate()));
        } catch (Throwable ignored) {
        }
        post(INFO, "Supported refresh rates", rates.isEmpty() ? "Unknown" : rates + " Hz");
    }
}
