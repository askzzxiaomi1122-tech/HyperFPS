package com.hyperfps;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Bundle;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

public class MainActivity extends Activity {

    /** Hooked by the module itself; returns true once LSPosed has loaded it into this app. */
    static boolean isActive() {
        return false;
    }

    private static class Req {
        TextView status;
        TextView detail;
    }

    private SharedPreferences cfg;
    private SharedPreferences app;
    private FrameLayout host;

    // flow state
    private boolean mainShown;
    private boolean reqShown;
    private boolean checking;

    // requirement rows
    private Req reqModule;
    private Req reqRoot;
    private Req reqOs;
    private TextView reqNote;
    private String managerLabel = "";
    private String osLabel = "";

    // main screen
    private FrameLayout contentFrame;
    private int tab = 0;
    private final List<View> navItems = new ArrayList<>();
    private LinearLayout pendingBanner;
    private TextView tempView;
    private BroadcastReceiver batteryReceiver;
    private int lastTenths = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        cfg = Store.config(this);
        app = Store.app(this);

        host = new FrameLayout(this);
        host.setBackgroundColor(Ui.BG);
        setContentView(host);

        if (!app.getBoolean("intro_done", false)) {
            showIntro();
        } else {
            showRequirements();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mainShown) {
            selectTab(tab);
            registerBattery();
        } else if (reqShown && !checking) {
            runChecks();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        unregisterBattery();
    }

    // ------------------------------------------------------------------ intro

    private void showIntro() {
        host.removeAllViews();
        mainShown = false;
        reqShown = false;

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        host.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        col.addView(new LogoView(this), new LinearLayout.LayoutParams(Ui.dp(this, 240), Ui.dp(this, 140)));

        TextView name = Ui.text(this, "HyperFPS", 34, Ui.TEXT, true);
        name.setGravity(Gravity.CENTER);
        name.setPadding(0, Ui.dp(this, 24), 0, 0);
        col.addView(name);

        TextView tag = Ui.text(this, "Unlock higher FPS on HyperOS", 15, Ui.SUB, false);
        tag.setGravity(Gravity.CENTER);
        tag.setPadding(0, Ui.dp(this, 6), 0, 0);
        col.addView(tag);

        FrameLayout fab = new FrameLayout(this);
        fab.setBackground(Ui.oval(Ui.ACCENT));
        fab.setElevation(Ui.dp(this, 6));
        ImageView arrow = Ui.icon(this, R.drawable.ic_arrow_forward, 0xFFFFFFFF, 28);
        FrameLayout.LayoutParams ap = new FrameLayout.LayoutParams(Ui.dp(this, 28), Ui.dp(this, 28), Gravity.CENTER);
        fab.addView(arrow, ap);
        fab.setOnClickListener(v -> {
            app.edit().putBoolean("intro_done", true).apply();
            showRequirements();
        });
        FrameLayout.LayoutParams fp = new FrameLayout.LayoutParams(
                Ui.dp(this, 64), Ui.dp(this, 64), Gravity.BOTTOM | Gravity.END);
        fp.setMargins(0, 0, Ui.dp(this, 28), Ui.dp(this, 40));
        host.addView(fab, fp);
    }

    // ----------------------------------------------------------- requirements

    private Req addReq(LinearLayout parent, String title, String hint) {
        Req r = new Req();
        LinearLayout card = Ui.card(this);
        LinearLayout row = Ui.row(this);

        r.status = Ui.text(this, "...", 20, Ui.SUB, true);
        r.status.setGravity(Gravity.CENTER);
        row.addView(r.status, new LinearLayout.LayoutParams(Ui.dp(this, 36), ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(Ui.text(this, title, 16, Ui.TEXT, true));
        r.detail = Ui.text(this, hint, 13, Ui.SUB, false);
        col.addView(r.detail);
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        card.addView(row);
        parent.addView(card);
        return r;
    }

    private void setState(Req r, int st) {
        if (st == 1) {
            r.status.setText("✓");
            r.status.setTextColor(Ui.OK);
        } else if (st == 2) {
            r.status.setText("✕");
            r.status.setTextColor(Ui.BAD);
        } else {
            r.status.setText("...");
            r.status.setTextColor(Ui.SUB);
        }
    }

    private void showRequirements() {
        host.removeAllViews();
        mainShown = false;
        reqShown = true;

        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(this, 24), Ui.dp(this, 48), Ui.dp(this, 24), Ui.dp(this, 24));
        sv.addView(col);
        host.addView(sv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        col.addView(Ui.text(this, "Requirements", 28, Ui.TEXT, true));
        TextView sub = Ui.text(this, "HyperFPS needs all of these to work.", 14, Ui.SUB, false);
        sub.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 20));
        col.addView(sub);

        reqModule = addReq(col, "Module enabled in LSPosed",
                "Enable HyperFPS in LSPosed, tick HyperFPS itself in the module scope, then reopen this app.");
        reqRoot = addReq(col, "Root access (superuser)",
                "Grant superuser permission to HyperFPS when your root manager asks.");
        reqOs = addReq(col, "Xiaomi HyperOS",
                "HyperFPS only works on HyperOS. Other systems are not supported.");

        reqNote = Ui.text(this, "", 13, Ui.WARN, false);
        reqNote.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 12));
        col.addView(reqNote);

        Button again = Ui.button(this, "Check again", true);
        again.setOnClickListener(v -> {
            if (!checking) runChecks();
        });
        col.addView(again);

        runChecks();
    }

    private void runChecks() {
        checking = true;
        setState(reqModule, 0);
        setState(reqRoot, 0);
        setState(reqOs, 0);
        reqNote.setText("");

        final boolean module = isActive();
        setState(reqModule, module ? 1 : 2);

        new Thread(() -> {
            String osName = RootUtil.prop("ro.mi.os.version.name");
            final boolean hyper = !osName.isEmpty();
            final String osText = hyper ? "HyperOS detected (" + osName + ")" : "Not HyperOS. This device is not supported.";
            osLabel = hyper ? osName : "";
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                setState(reqOs, hyper ? 1 : 2);
                reqOs.detail.setText(osText);
            });

            final boolean root = RootUtil.hasRoot();
            final String mgr = root ? RootUtil.managerName() : "";
            managerLabel = mgr;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                setState(reqRoot, root ? 1 : 2);
                if (root) reqRoot.detail.setText("Root granted (" + mgr + ")");

                checking = false;
                if (module && root && hyper) {
                    reqNote.setTextColor(Ui.OK);
                    reqNote.setText("All set!");
                    host.postDelayed(() -> {
                        if (!isDestroyed() && !mainShown) showMain();
                    }, 600);
                } else {
                    reqNote.setTextColor(Ui.WARN);
                    if (!hyper) reqNote.setText("This device is not running HyperOS, so HyperFPS cannot be used.");
                    else if (!module) reqNote.setText("Module is not active yet. Enable it in LSPosed and reopen this app.");
                    else reqNote.setText("Root access is missing. Grant superuser and check again.");
                }
            });
        }).start();
    }

    // -------------------------------------------------------------- main shell

    private void showMain() {
        host.removeAllViews();
        mainShown = true;
        reqShown = false;
        navItems.clear();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        host.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // top bar
        LinearLayout top = Ui.row(this);
        top.setPadding(Ui.dp(this, 20), 0, Ui.dp(this, 8), 0);
        TextView title = Ui.text(this, "HyperFPS", 22, Ui.TEXT, true);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        FrameLayout rebootBtn = new FrameLayout(this);
        Ui.ripple(rebootBtn);
        rebootBtn.addView(Ui.icon(this, R.drawable.ic_power, Ui.TEXT, 24),
                new FrameLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24), Gravity.CENTER));
        rebootBtn.setOnClickListener(v -> confirmReboot());
        top.addView(rebootBtn, new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
        root.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 56)));

        // content
        contentFrame = new FrameLayout(this);
        root.addView(contentFrame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // bottom navigation
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBackgroundColor(Ui.CARD);
        nav.addView(navItem(R.drawable.ic_home, "Home", 0), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        nav.addView(navItem(R.drawable.ic_info, "About", 1), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        root.addView(nav, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 64)));

        selectTab(0);
        registerBattery();
    }

    private View navItem(int iconRes, String label, final int idx) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER);
        ImageView ic = Ui.icon(this, iconRes, Ui.SUB, 24);
        TextView t = Ui.text(this, label, 11, Ui.SUB, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(this, 2), 0, 0);
        l.addView(ic);
        l.addView(t);
        l.setTag(new View[]{ic, t});
        l.setOnClickListener(v -> selectTab(idx));
        navItems.add(l);
        return l;
    }

    private void selectTab(int idx) {
        tab = idx;
        contentFrame.removeAllViews();
        tempView = null;
        contentFrame.addView(idx == 0 ? buildHome() : buildAbout(), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        for (int i = 0; i < navItems.size(); i++) {
            View[] v = (View[]) navItems.get(i).getTag();
            int c = i == idx ? Ui.ACCENT : Ui.SUB;
            ((ImageView) v[0]).setColorFilter(c);
            ((TextView) v[1]).setTextColor(c);
        }
        renderTemp();
    }

    // ------------------------------------------------------------------- home

    private View buildHome() {
        final Context c = this;
        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 16));
        sv.addView(col);

        // pending reboot banner
        pendingBanner = Ui.card(this);
        pendingBanner.setBackground(Ui.round(this, 0xFF3A2E14, 16));
        pendingBanner.addView(Ui.text(this, "Settings changed", 15, Ui.WARN, true));
        TextView pbText = Ui.text(this, "Soft reboot to apply the new settings.", 13, Ui.TEXT, false);
        pbText.setPadding(0, 0, 0, Ui.dp(this, 8));
        pendingBanner.addView(pbText);
        Button pbBtn = Ui.button(this, "Soft reboot", true);
        pbBtn.setOnClickListener(v -> confirmReboot());
        pendingBanner.addView(pbBtn);
        pendingBanner.setVisibility(app.getBoolean("dirty", false) ? View.VISIBLE : View.GONE);
        col.addView(pendingBanner);

        // master switch
        LinearLayout master = Ui.card(this);
        LinearLayout mr = Ui.row(this);
        LinearLayout mt = new LinearLayout(this);
        mt.setOrientation(LinearLayout.VERTICAL);
        mt.addView(Ui.text(this, "Enable HyperFPS", 17, Ui.TEXT, true));
        mt.addView(Ui.text(this, "Master switch for every unlocked app", 13, Ui.SUB, false));
        mr.addView(mt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch masterSw = new Switch(this);
        masterSw.setChecked(cfg.getBoolean(Config.MASTER_EN, true));
        masterSw.setOnCheckedChangeListener((b, on) -> {
            cfg.edit().putBoolean(Config.MASTER_EN, on).apply();
            markDirty();
        });
        mr.addView(masterSw);
        master.addView(mr);
        String status = "Module active";
        if (!managerLabel.isEmpty()) status += "  ·  Root: " + managerLabel;
        if (!osLabel.isEmpty()) status += "  ·  HyperOS " + osLabel;
        TextView st = Ui.text(this, status, 12, Ui.OK, false);
        st.setPadding(0, Ui.dp(this, 8), 0, 0);
        master.addView(st);
        col.addView(master);

        // apps
        LinearLayout apps = Ui.card(this);
        apps.addView(Ui.text(this, "Apps to unlock", 17, Ui.TEXT, true));
        List<String> en = enabledPackages();
        TextView appsSub = Ui.text(this, appsSummary(en), 13, Ui.SUB, false);
        appsSub.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 10));
        apps.addView(appsSub);
        Button choose = Ui.button(this, "Choose apps", true);
        choose.setOnClickListener(v -> startActivity(new Intent(c, AppsActivity.class)));
        apps.addView(choose);
        col.addView(apps);

        // thermal
        LinearLayout th = Ui.card(this);
        LinearLayout tr = Ui.row(this);
        LinearLayout tt = new LinearLayout(this);
        tt.setOrientation(LinearLayout.VERTICAL);
        tt.addView(Ui.text(this, "Limit to 60 FPS when hot", 17, Ui.TEXT, true));
        tt.addView(Ui.text(this, "Drops unlocked apps back to 60 FPS while the battery is hot", 13, Ui.SUB, false));
        tr.addView(tt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch thSw = new Switch(this);
        thSw.setChecked(cfg.getBoolean(Config.THERMAL_EN, false));
        thSw.setOnCheckedChangeListener((b, on) -> {
            cfg.edit().putBoolean(Config.THERMAL_EN, on).apply();
            markDirty();
        });
        tr.addView(thSw);
        th.addView(tr);

        int limit = cfg.getInt(Config.THERMAL_LIMIT, Config.LIMIT_DEFAULT);
        final TextView limitLabel = Ui.text(this, "Limit at " + limit + "°C", 14, Ui.TEXT, false);
        limitLabel.setPadding(0, Ui.dp(this, 14), 0, 0);
        th.addView(limitLabel);
        SeekBar sb = new SeekBar(this);
        sb.setMax(Config.LIMIT_MAX - Config.LIMIT_MIN);
        sb.setProgress(limit - Config.LIMIT_MIN);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                int v = p + Config.LIMIT_MIN;
                limitLabel.setText("Limit at " + v + "°C");
                if (fromUser) {
                    cfg.edit().putInt(Config.THERMAL_LIMIT, v).apply();
                    renderTemp();
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {}

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                markDirty();
            }
        });
        th.addView(sb);
        tempView = Ui.text(this, "Battery: --", 13, Ui.SUB, false);
        th.addView(tempView);
        col.addView(th);

        // default fps
        LinearLayout df = Ui.card(this);
        df.addView(Ui.text(this, "Default FPS", 17, Ui.TEXT, true));
        TextView dfSub = Ui.text(this, "Used when you enable a new app", 13, Ui.SUB, false);
        dfSub.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 10));
        df.addView(dfSub);
        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        final TextView[] chips = new TextView[Config.FPS_OPTIONS.length];
        int curDefault = cfg.getInt(Config.DEFAULT_FPS_KEY, Config.DEFAULT_FPS);
        for (int i = 0; i < chips.length; i++) {
            final int val = Config.FPS_OPTIONS[i];
            TextView chip = Ui.text(this, String.valueOf(val), 14, Ui.SUB, true);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            cp.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
            chip.setOnClickListener(v -> {
                cfg.edit().putInt(Config.DEFAULT_FPS_KEY, val).apply();
                paintChips(chips, val);
            });
            chips[i] = chip;
            chipRow.addView(chip, cp);
        }
        paintChips(chips, curDefault);
        df.addView(chipRow);
        col.addView(df);

        // display info
        LinearLayout di = Ui.card(this);
        di.addView(Ui.text(this, "Display", 17, Ui.TEXT, true));
        TextView diText = Ui.text(this, displayInfo(), 13, Ui.SUB, false);
        diText.setPadding(0, Ui.dp(this, 4), 0, 0);
        di.addView(diText);
        col.addView(di);

        // tools
        LinearLayout tools = Ui.card(this);
        tools.addView(Ui.text(this, "Tools", 17, Ui.TEXT, true));
        TextView toolsSub = Ui.text(this,
                "Force-stop applies changes to your apps. A soft reboot applies everything.", 13, Ui.SUB, false);
        toolsSub.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 10));
        tools.addView(toolsSub);
        Button fs = Ui.button(this, "Force-stop enabled apps", false);
        fs.setOnClickListener(v -> forceStopEnabled());
        tools.addView(fs);
        Button sr = Ui.button(this, "Soft reboot", false);
        sr.setOnClickListener(v -> confirmReboot());
        tools.addView(sr);
        col.addView(tools);

        return sv;
    }

    private void paintChips(TextView[] chips, int selected) {
        for (int i = 0; i < chips.length; i++) {
            boolean sel = Config.FPS_OPTIONS[i] == selected;
            chips[i].setBackground(Ui.round(this, sel ? Ui.ACCENT : Ui.CHIP, 12));
            chips[i].setTextColor(sel ? 0xFFFFFFFF : Ui.SUB);
        }
    }

    @SuppressWarnings("deprecation")
    private String displayInfo() {
        try {
            Display d = getWindowManager().getDefaultDisplay();
            TreeSet<Integer> rates = new TreeSet<>();
            for (Display.Mode m : d.getSupportedModes()) rates.add(Math.round(m.getRefreshRate()));
            StringBuilder sb = new StringBuilder();
            for (int r : rates) {
                if (sb.length() > 0) sb.append(" / ");
                sb.append(r);
            }
            return String.format(Locale.US, "Current: %.0f Hz\nSupported: %s Hz\n\nHyperFPS cannot go above the panel's real maximum.",
                    d.getRefreshRate(), sb);
        } catch (Throwable t) {
            return "Unavailable";
        }
    }

    private List<String> enabledPackages() {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, ?> e : cfg.getAll().entrySet()) {
            String k = e.getKey();
            if (k.endsWith(".en") && Boolean.TRUE.equals(e.getValue())) {
                out.add(k.substring(0, k.length() - 3));
            }
        }
        Collections.sort(out);
        return out;
    }

    private String appsSummary(List<String> pkgs) {
        if (pkgs.isEmpty()) return "No apps selected yet";
        PackageManager pm = getPackageManager();
        StringBuilder sb = new StringBuilder();
        int shown = 0;
        for (String p : pkgs) {
            if (shown == 3) break;
            String label = p;
            try {
                label = String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(p, 0)));
            } catch (PackageManager.NameNotFoundException ignored) {
            }
            if (sb.length() > 0) sb.append(", ");
            sb.append(label);
            shown++;
        }
        if (pkgs.size() > shown) sb.append(" +").append(pkgs.size() - shown);
        return pkgs.size() + " enabled: " + sb;
    }

    private void markDirty() {
        app.edit().putBoolean("dirty", true).apply();
        if (pendingBanner != null) pendingBanner.setVisibility(View.VISIBLE);
    }

    private void confirmReboot() {
        RootUtil.softRebootDialog(this, "Soft reboot",
                "The system UI will restart and all apps will close. Continue?", "Soft reboot", "Cancel");
    }

    private void forceStopEnabled() {
        final List<String> pkgs = enabledPackages();
        if (pkgs.isEmpty()) {
            Toast.makeText(this, "No apps enabled", Toast.LENGTH_SHORT).show();
            return;
        }
        new Thread(() -> {
            final RootUtil.Result r = RootUtil.forceStop(pkgs);
            runOnUiThread(() -> Toast.makeText(this,
                    r.code == 0 ? "Force-stopped " + pkgs.size() + " app(s)" : "Failed. Is root granted?",
                    Toast.LENGTH_SHORT).show());
        }).start();
    }

    // ---------------------------------------------------------------- battery

    private void registerBattery() {
        if (batteryReceiver != null) return;
        batteryReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                lastTenths = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
                renderTemp();
            }
        };
        Intent sticky = registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (sticky != null) {
            lastTenths = sticky.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
            renderTemp();
        }
    }

    private void unregisterBattery() {
        if (batteryReceiver == null) return;
        try {
            unregisterReceiver(batteryReceiver);
        } catch (Throwable ignored) {
        }
        batteryReceiver = null;
    }

    private void renderTemp() {
        if (tempView == null) return;
        if (lastTenths <= 0) {
            tempView.setText("Battery: --");
            return;
        }
        float t = lastTenths / 10f;
        int limit = cfg.getInt(Config.THERMAL_LIMIT, Config.LIMIT_DEFAULT);
        boolean hot = t >= limit;
        tempView.setText(String.format(Locale.US, "Battery now: %.1f°C  ·  %s", t, hot ? "Hot" : "Normal"));
        tempView.setTextColor(hot ? Ui.WARN : Ui.SUB);
    }

    // ------------------------------------------------------------------ about

    private View buildAbout() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setGravity(Gravity.CENTER);
        mid.setPadding(Ui.dp(this, 32), 0, Ui.dp(this, 32), 0);
        root.addView(mid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        mid.addView(new LogoView(this), new LinearLayout.LayoutParams(Ui.dp(this, 200), Ui.dp(this, 120)));

        TextView name = Ui.text(this, "HyperFPS", 28, Ui.TEXT, true);
        name.setGravity(Gravity.CENTER);
        name.setPadding(0, Ui.dp(this, 18), 0, 0);
        mid.addView(name);

        String version = "1.0";
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable ignored) {
        }
        TextView ver = Ui.text(this, "Version " + version, 13, Ui.SUB, false);
        ver.setGravity(Gravity.CENTER);
        ver.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 12));
        mid.addView(ver);

        TextView desc = Ui.text(this,
                "Per-app FPS unlocker for HyperOS, with thermal protection and device spoofing.",
                14, Ui.SUB, false);
        desc.setGravity(Gravity.CENTER);
        desc.setPadding(0, 0, 0, Ui.dp(this, 20));
        mid.addView(desc);

        Button tg = Ui.button(this, "Telegram", true);
        tg.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(Config.TELEGRAM_URL)));
            } catch (Throwable t) {
                Toast.makeText(this, "Can't open link", Toast.LENGTH_SHORT).show();
            }
        });
        mid.addView(tg, new LinearLayout.LayoutParams(Ui.dp(this, 200), Ui.dp(this, 48)));

        TextView madeIn = Ui.text(this, "Made in AskzzNote15", 13, Ui.SUB, false);
        madeIn.setGravity(Gravity.CENTER);
        madeIn.setPadding(0, 0, 0, Ui.dp(this, 2));
        root.addView(madeIn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView made = Ui.text(this, "Made with Claude", 13, Ui.SUB, false);
        made.setGravity(Gravity.CENTER);
        made.setPadding(0, 0, 0, Ui.dp(this, 20));
        root.addView(made, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        return root;
    }
}
