package com.hyperfps;

import android.app.Activity;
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

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

public class MainActivity extends Activity {

    /** Hooked by the module itself; returns true once LSPosed has loaded it into this app. */
    static boolean isActive() {
        return false;
    }

    private static final int REQ_EXPORT = 1001;
    private static final int REQ_IMPORT = 1002;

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
    private TextView levelView;
    private AppsPage appsPage;
    private BroadcastReceiver batteryReceiver;
    private int lastTenths = -1;
    private int lastLevel = -1;
    private boolean lastCharging = false;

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

    @Override
    public void onBackPressed() {
        if (mainShown && tab != 0) {
            selectTab(0);
        } else {
            super.onBackPressed();
        }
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
        nav.addView(navItem(R.drawable.ic_apps, "Hook Apps", 1), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        nav.addView(navItem(R.drawable.ic_info, "About", 2), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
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
        levelView = null;
        View page;
        if (idx == 0) {
            page = buildHome();
        } else if (idx == 1) {
            if (appsPage == null) appsPage = new AppsPage(this);
            else appsPage.refresh();
            page = appsPage;
        } else {
            page = buildAbout();
        }
        contentFrame.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        for (int i = 0; i < navItems.size(); i++) {
            View[] v = (View[]) navItems.get(i).getTag();
            int c = i == idx ? Ui.ACCENT : Ui.SUB;
            ((ImageView) v[0]).setColorFilter(c);
            ((TextView) v[1]).setTextColor(c);
        }
        renderTemp();
        renderLevel();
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
        Button pbDismiss = Ui.button(this, "Dismiss", false);
        pbDismiss.setOnClickListener(v -> {
            app.edit().putBoolean("dirty", false).commit();
            pendingBanner.setVisibility(View.GONE);
        });
        pendingBanner.addView(pbDismiss);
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

        // profile
        LinearLayout pf = Ui.card(this);
        pf.addView(Ui.text(this, "Profile", 17, Ui.TEXT, true));
        TextView pfSub = Ui.text(this, "One tap sets FPS and limits for all enabled apps", 13, Ui.SUB, false);
        pfSub.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 10));
        pf.addView(pfSub);
        LinearLayout pfRow = new LinearLayout(this);
        pfRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] pfNames = {"Performance", "Balanced", "Battery"};
        final TextView[] pfChips = new TextView[pfNames.length];
        for (int i = 0; i < pfNames.length; i++) {
            final int idx = i;
            TextView chip = Ui.text(this, pfNames[i], 13, Ui.SUB, true);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            cp.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
            chip.setOnClickListener(v -> applyProfile(idx));
            pfChips[i] = chip;
            pfRow.addView(chip, cp);
        }
        paintChipsIdx(pfChips, app.getInt("profile", -1));
        pf.addView(pfRow);
        col.addView(pf);

        // apps
        LinearLayout apps = Ui.card(this);
        apps.addView(Ui.text(this, "Apps to unlock", 17, Ui.TEXT, true));
        List<String> en = enabledPackages();
        TextView appsSub = Ui.text(this, appsSummary(en), 13, Ui.SUB, false);
        appsSub.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 10));
        apps.addView(appsSub);
        Button choose = Ui.button(this, "Open Hook Apps", true);
        choose.setOnClickListener(v -> selectTab(1));
        apps.addView(choose);
        col.addView(apps);

        // thermal
        tempView = Ui.text(this, "Battery: --", 13, Ui.SUB, false);
        col.addView(limitCard("Limit to 60 FPS when hot",
                "Drops unlocked apps back to 60 FPS while the battery is hot",
                Config.THERMAL_EN, false,
                Config.THERMAL_LIMIT, Config.LIMIT_DEFAULT, Config.LIMIT_MIN, Config.LIMIT_MAX,
                "Limit at ", "°C", tempView));

        // low battery
        levelView = Ui.text(this, "Battery: --", 13, Ui.SUB, false);
        col.addView(limitCard("Limit to 60 FPS on low battery",
                "Drops unlocked apps back to 60 FPS when the battery is low and not charging",
                Config.LOWBAT_EN, false,
                Config.LOWBAT_LEVEL, Config.LOWBAT_DEFAULT, Config.LOWBAT_MIN, Config.LOWBAT_MAX,
                "Limit at or below ", "%", levelView));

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

        // backup
        LinearLayout bk = Ui.card(this);
        bk.addView(Ui.text(this, "Backup", 17, Ui.TEXT, true));
        TextView bkSub = Ui.text(this, "Save your settings to a file, or restore them from one", 13, Ui.SUB, false);
        bkSub.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 10));
        bk.addView(bkSub);
        LinearLayout bkRow = new LinearLayout(this);
        bkRow.setOrientation(LinearLayout.HORIZONTAL);
        Button exp = Ui.button(this, "Export", false);
        exp.setOnClickListener(v -> startExport());
        bkRow.addView(exp, halfParams(true));
        Button imp = Ui.button(this, "Import", false);
        imp.setOnClickListener(v -> startImport());
        bkRow.addView(imp, halfParams(false));
        bk.addView(bkRow);
        col.addView(bk);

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

    private LinearLayout.LayoutParams halfParams(boolean first) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1f);
        lp.setMargins(first ? 0 : Ui.dp(this, 4), Ui.dp(this, 4), first ? Ui.dp(this, 4) : 0, Ui.dp(this, 4));
        return lp;
    }

    /** A card with an on/off switch and a slider that stores an int setting. */
    private LinearLayout limitCard(String title, String sub,
                                   final String enKey, boolean enDef,
                                   final String valKey, int valDef, final int min, int max,
                                   final String prefix, final String unit, TextView status) {
        LinearLayout card = Ui.card(this);
        LinearLayout r = Ui.row(this);
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.addView(Ui.text(this, title, 17, Ui.TEXT, true));
        t.addView(Ui.text(this, sub, 13, Ui.SUB, false));
        r.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this);
        sw.setChecked(cfg.getBoolean(enKey, enDef));
        sw.setOnCheckedChangeListener((b, on) -> {
            cfg.edit().putBoolean(enKey, on).apply();
            markDirty();
        });
        r.addView(sw);
        card.addView(r);

        int val = cfg.getInt(valKey, valDef);
        final TextView label = Ui.text(this, prefix + val + unit, 14, Ui.TEXT, false);
        label.setPadding(0, Ui.dp(this, 14), 0, 0);
        card.addView(label);

        SeekBar sb = new SeekBar(this);
        sb.setMax(max - min);
        sb.setProgress(val - min);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                int v = p + min;
                label.setText(prefix + v + unit);
                if (fromUser) {
                    cfg.edit().putInt(valKey, v).apply();
                    renderTemp();
                    renderLevel();
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {}

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                markDirty();
            }
        });
        card.addView(sb);
        card.addView(status);
        return card;
    }

    private void paintChips(TextView[] chips, int selectedFps) {
        for (int i = 0; i < chips.length; i++) {
            boolean sel = Config.FPS_OPTIONS[i] == selectedFps;
            chips[i].setBackground(Ui.round(this, sel ? Ui.ACCENT : Ui.CHIP, 12));
            chips[i].setTextColor(sel ? 0xFFFFFFFF : Ui.SUB);
        }
    }

    private void paintChipsIdx(TextView[] chips, int selectedIdx) {
        for (int i = 0; i < chips.length; i++) {
            boolean sel = i == selectedIdx;
            chips[i].setBackground(Ui.round(this, sel ? Ui.ACCENT : Ui.CHIP, 12));
            chips[i].setTextColor(sel ? 0xFFFFFFFF : Ui.SUB);
        }
    }

    // ---------------------------------------------------------------- profiles

    /** Highest panel refresh rate, rounded (falls back to 60). */
    @SuppressWarnings("deprecation")
    private int panelMax() {
        int max = 60;
        try {
            Display d = getWindowManager().getDefaultDisplay();
            for (Display.Mode m : d.getSupportedModes()) max = Math.max(max, Math.round(m.getRefreshRate()));
        } catch (Throwable ignored) {
        }
        return max;
    }

    private int bestOption(int cap) {
        int best = Config.FPS_OPTIONS[0];
        for (int o : Config.FPS_OPTIONS) if (o <= cap) best = o;
        return best;
    }

    /** 0 = Performance, 1 = Balanced, 2 = Battery. */
    private void applyProfile(int p) {
        int max = panelMax();
        int fps;
        int limit;
        boolean lowOn;
        int lowLevel;
        if (p == 0) {
            fps = bestOption(max);
            limit = 46;
            lowOn = false;
            lowLevel = Config.LOWBAT_DEFAULT;
        } else if (p == 1) {
            fps = bestOption(Math.min(max, 90));
            limit = 42;
            lowOn = true;
            lowLevel = 20;
        } else {
            fps = Config.FPS_OPTIONS[0];
            limit = 40;
            lowOn = true;
            lowLevel = 30;
        }

        SharedPreferences.Editor e = cfg.edit();
        for (String pkg : enabledPackages()) e.putInt(Config.fps(pkg), fps);
        e.putInt(Config.DEFAULT_FPS_KEY, fps);
        e.putBoolean(Config.THERMAL_EN, true);
        e.putInt(Config.THERMAL_LIMIT, limit);
        e.putBoolean(Config.LOWBAT_EN, lowOn);
        e.putInt(Config.LOWBAT_LEVEL, lowLevel);
        e.apply();

        app.edit().putInt("profile", p).apply();
        markDirty();
        selectTab(tab);
        Toast.makeText(this, "Profile applied (" + fps + " FPS). Soft reboot to apply.", Toast.LENGTH_SHORT).show();
    }

    // ------------------------------------------------------------ backup/restore

    private void startExport() {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/json");
        i.putExtra(Intent.EXTRA_TITLE, "hyperfps-backup.json");
        startActivityForResult(i, REQ_EXPORT);
    }

    private void startImport() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        startActivityForResult(i, REQ_IMPORT);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        if (requestCode == REQ_EXPORT) doExport(u);
        else if (requestCode == REQ_IMPORT) doImport(u);
    }

    private void doExport(Uri u) {
        try {
            JSONObject root = new JSONObject();
            root.put("app", "HyperFPS");
            root.put("format", 1);
            JSONObject s = new JSONObject();
            for (Map.Entry<String, ?> e : cfg.getAll().entrySet()) {
                Object v = e.getValue();
                if (v instanceof Boolean || v instanceof Integer) s.put(e.getKey(), v);
            }
            root.put("settings", s);
            try (OutputStream os = getContentResolver().openOutputStream(u, "wt")) {
                os.write(root.toString(2).getBytes(StandardCharsets.UTF_8));
            }
            Toast.makeText(this, "Backup saved", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Export failed", Toast.LENGTH_SHORT).show();
        }
    }

    private void doImport(Uri u) {
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            try (InputStream is = getContentResolver().openInputStream(u)) {
                byte[] buf = new byte[4096];
                int n;
                while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
            }
            JSONObject root = new JSONObject(new String(bos.toByteArray(), StandardCharsets.UTF_8));
            JSONObject s = root.optJSONObject("settings");
            if (s == null || !"HyperFPS".equals(root.optString("app"))) {
                Toast.makeText(this, "Not a HyperFPS backup", Toast.LENGTH_SHORT).show();
                return;
            }
            SharedPreferences.Editor e = cfg.edit();
            int count = 0;
            Iterator<String> it = s.keys();
            while (it.hasNext()) {
                String k = it.next();
                if (k.length() > 200) continue;
                Object v = s.get(k);
                if (v instanceof Boolean) {
                    e.putBoolean(k, (Boolean) v);
                    count++;
                } else if (v instanceof Number) {
                    e.putInt(k, ((Number) v).intValue());
                    count++;
                }
            }
            e.apply();
            markDirty();
            selectTab(tab);
            Toast.makeText(this, "Imported " + count + " settings. Soft reboot to apply.", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "Import failed", Toast.LENGTH_SHORT).show();
        }
    }

    // ----------------------------------------------------------------- helpers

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
                parseBattery(i);
            }
        };
        Intent sticky = registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (sticky != null) parseBattery(sticky);
    }

    private void unregisterBattery() {
        if (batteryReceiver == null) return;
        try {
            unregisterReceiver(batteryReceiver);
        } catch (Throwable ignored) {
        }
        batteryReceiver = null;
    }

    private void parseBattery(Intent i) {
        lastTenths = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
        int lvl = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        lastLevel = (lvl >= 0 && scale > 0) ? lvl * 100 / scale : -1;
        lastCharging = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        renderTemp();
        renderLevel();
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

    private void renderLevel() {
        if (levelView == null) return;
        if (lastLevel < 0) {
            levelView.setText("Battery: --");
            return;
        }
        int limit = cfg.getInt(Config.LOWBAT_LEVEL, Config.LOWBAT_DEFAULT);
        boolean low = !lastCharging && lastLevel <= limit;
        String state = lastCharging ? "Charging" : (low ? "Low" : "Normal");
        levelView.setText(String.format(Locale.US, "Battery now: %d%%  ·  %s", lastLevel, state));
        levelView.setTextColor(low ? Ui.WARN : Ui.SUB);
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

        String version = "1.01";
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
