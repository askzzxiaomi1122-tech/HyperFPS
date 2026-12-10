package com.hyperfps;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.animation.OvershootInterpolator;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.graphics.Rect;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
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

    /** Set by the requirements check, read by Diagnostics. */
    static boolean moduleOk;

    private static final int REQ_EXPORT = 1001;
    private static final int REQ_IMPORT = 1002;
    private static final int REQ_NOTIF = 5;

    private static class Req {
        TextView status;
        TextView detail;
    }

    private SharedPreferences cfg;
    private SharedPreferences app;
    private FrameLayout host;
    private AuroraView aurora;
    private FrameLayout mainShell;
    private FrameLayout navBar;
    private View navIndicator;
    private View subPage;
    private int lastShownTab = -1;
    private TextView smartView;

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
        Ui.applyTheme(this);

        FrameLayout rootFrame = new FrameLayout(this);
        rootFrame.setBackgroundColor(Ui.BG);
        aurora = new AuroraView(this, false);
        rootFrame.addView(aurora, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        host = new FrameLayout(this);
        rootFrame.addView(host, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(rootFrame);

        if (!app.getBoolean("intro_done", false)) {
            showIntro();
        } else if (app.getInt("seen_code", 0) < versionCode()) {
            showWhatsNew();
        } else {
            showRequirements();
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (aurora != null) aurora.feed(ev);
        return super.dispatchTouchEvent(ev);
    }

    private int versionCode() {
        try {
            return (int) getPackageManager().getPackageInfo(getPackageName(), 0).getLongVersionCode();
        } catch (Throwable t) {
            return 1;
        }
    }

    /** One-time "What's new" after an update; the flow then continues to the requirements check. */
    private void showWhatsNew() {
        host.removeAllViews();
        mainShown = false;
        reqShown = false;
        host.addView(WhatsNew.build(this, currentVersion(), () -> {
            app.edit().putInt("seen_code", versionCode()).apply();
            showRequirements();
        }), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    // -------------------------------------------------------------- sub pages

    private void openSub(View v) {
        closeSub();
        subPage = v;
        if (mainShell != null) mainShell.setVisibility(View.GONE);
        host.addView(v, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        v.setAlpha(0f);
        v.setTranslationX(Ui.dp(this, 40));
        v.animate().alpha(1f).translationX(0f).setDuration(240).start();
    }

    private void closeSub() {
        if (subPage == null) return;
        host.removeView(subPage);
        subPage = null;
        if (mainShell != null) {
            mainShell.setVisibility(View.VISIBLE);
            selectTab(tab);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (app.getBoolean("dnd_on", false) && !OverlayService.running) {
            new Thread(() -> OverlayService.restoreDnd(this)).start();
        }
        HyperWidget.refresh(this);
        if (mainShown) {
            if (subPage == null) selectTab(tab);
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
        if (subPage != null) {
            if (!(subPage instanceof Ui.Sub) || !((Ui.Sub) subPage).back()) closeSub();
        } else if (mainShown && tab != 0) {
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
        fab.setBackground(Ui.accentGlass(this, 40));
        fab.setElevation(Ui.dp(this, 4));
        Ui.press(fab);
        ImageView arrow = Ui.icon(this, R.drawable.ic_arrow_forward, 0xFFFFFFFF, 28);
        FrameLayout.LayoutParams ap = new FrameLayout.LayoutParams(Ui.dp(this, 28), Ui.dp(this, 28), Gravity.CENTER);
        fab.addView(arrow, ap);
        fab.setOnClickListener(v -> {
            app.edit().putBoolean("intro_done", true).putInt("seen_code", versionCode()).apply();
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
        moduleOk = module;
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
        lastShownTab = -1;
        subPage = null;

        mainShell = new FrameLayout(this);
        host.addView(mainShell, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        mainShell.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // top bar
        LinearLayout top = Ui.row(this);
        top.setPadding(Ui.dp(this, 22), 0, Ui.dp(this, 12), 0);
        TextView title = Ui.text(this, "HyperFPS", 22, Ui.TEXT, true);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        FrameLayout rebootBtn = Ui.iconButton(this, R.drawable.ic_power, Ui.TEXT, 44);
        rebootBtn.setOnClickListener(v -> confirmReboot());
        top.addView(rebootBtn);
        root.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 60)));

        // content
        contentFrame = new FrameLayout(this);
        root.addView(contentFrame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // floating glass navigation bar
        navBar = new FrameLayout(this);
        navBar.setBackground(new GlassDrawable(this, 34, Ui.light ? 0xE6FFFFFF : 0xB0141A2A,
                Ui.light ? 0xB3FFFFFF : 0x88101524, Ui.light));
        navBar.setElevation(Ui.dp(this, 6));
        navBar.setPadding(Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6));

        navIndicator = new View(this);
        navIndicator.setBackground(new GlassDrawable(this, 30,
                (Ui.ACCENT & 0x00FFFFFF) | 0x66000000, (Ui.ACCENT & 0x00FFFFFF) | 0x33000000, false));
        navBar.addView(navIndicator, new FrameLayout.LayoutParams(10, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.addView(navItem(R.drawable.ic_home, "Home", 0), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        nav.addView(navItem(R.drawable.ic_apps, "Hook Apps", 1), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        nav.addView(navItem(R.drawable.ic_info, "About", 2), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        navBar.addView(nav, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout.LayoutParams np = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 66), Gravity.BOTTOM);
        np.setMargins(Ui.dp(this, 28), 0, Ui.dp(this, 28), Ui.dp(this, 14));
        mainShell.addView(navBar, np);

        navBar.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int inner = (r - l) - navBar.getPaddingLeft() - navBar.getPaddingRight();
            FrameLayout.LayoutParams ip = (FrameLayout.LayoutParams) navIndicator.getLayoutParams();
            int w = inner / 3;
            if (ip.width != w) {
                ip.width = w;
                navIndicator.setLayoutParams(ip);
                moveIndicator(tab, false);
            }
        });

        // hide the floating bar while the keyboard is open
        final View decor = getWindow().getDecorView();
        decor.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            if (navBar == null) return;
            Rect r = new Rect();
            decor.getWindowVisibleDisplayFrame(r);
            boolean kbd = decor.getHeight() - r.bottom > Ui.dp(this, 120);
            navBar.setVisibility(kbd ? View.GONE : View.VISIBLE);
        });

        selectTab(0);
        registerBattery();
    }

    private void moveIndicator(int idx, boolean animate) {
        if (navIndicator == null || navBar == null) return;
        int inner = navBar.getWidth() - navBar.getPaddingLeft() - navBar.getPaddingRight();
        float x = navBar.getPaddingLeft() + idx * (inner / 3f);
        if (animate) {
            navIndicator.animate().translationX(x).setDuration(340)
                    .setInterpolator(new OvershootInterpolator(0.8f)).start();
        } else {
            navIndicator.animate().cancel();
            navIndicator.setTranslationX(x);
        }
    }

    private View navItem(int iconRes, String label, final int idx) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER);
        ImageView ic = Ui.icon(this, iconRes, Ui.SUB, 24);
        TextView t = Ui.text(this, label, 11, Ui.SUB, true);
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
        final boolean changed = idx != lastShownTab;
        lastShownTab = idx;
        tab = idx;
        contentFrame.removeAllViews();
        tempView = null;
        levelView = null;
        smartView = null;
        View page;
        if (idx == 0) {
            page = buildHome();
        } else if (idx == 1) {
            if (appsPage == null) appsPage = new AppsPage(this);
            else appsPage.refresh();
            if (appsPage.getParent() instanceof ViewGroup) ((ViewGroup) appsPage.getParent()).removeView(appsPage);
            page = appsPage;
        } else {
            page = buildAbout();
        }
        contentFrame.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (changed) {
            page.setAlpha(0f);
            page.setTranslationY(Ui.dp(this, 16));
            page.animate().alpha(1f).translationY(0f).setDuration(260).start();
            if (idx == 0) Ui.stagger((ViewGroup) ((ViewGroup) page).getChildAt(0));
        }
        for (int i = 0; i < navItems.size(); i++) {
            View[] v = (View[]) navItems.get(i).getTag();
            boolean sel = i == idx;
            int c = sel ? Ui.ACCENT : Ui.SUB;
            ((ImageView) v[0]).setColorFilter(c);
            ((TextView) v[1]).setTextColor(c);
            v[0].animate().scaleX(sel ? 1.14f : 1f).scaleY(sel ? 1.14f : 1f).setDuration(220).start();
        }
        moveIndicator(idx, changed && navBar != null && navBar.getWidth() > 0);
        renderTemp();
        renderLevel();
        renderSmart();
    }

    // ------------------------------------------------------------------- home

    private TextView section(String title) {
        TextView t = Ui.text(this, title.toUpperCase(Locale.ROOT), 12, Ui.ACCENT, true);
        t.setPadding(Ui.dp(this, 4), Ui.dp(this, 8), 0, Ui.dp(this, 8));
        return t;
    }

    private View buildHome() {
        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 110));
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.addView(col);

        // pending reboot banner
        pendingBanner = Ui.card(this);
        pendingBanner.setBackground(new GlassDrawable(this, 22, Ui.WARN_BG, (Ui.WARN_BG & 0x00FFFFFF) | 0x14000000, Ui.light));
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

        // smart auto profile
        LinearLayout sm = Ui.card(this);
        LinearLayout smr = Ui.row(this);
        LinearLayout smt = new LinearLayout(this);
        smt.setOrientation(LinearLayout.VERTICAL);
        smt.addView(Ui.text(this, "Smart auto profile", 17, Ui.TEXT, true));
        smt.addView(Ui.text(this, "Switches between Performance, Balanced and Battery by itself", 13, Ui.SUB, false));
        smr.addView(smt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch smSw = new Switch(this);
        smSw.setChecked(cfg.getBoolean(Config.SMART_EN, false));
        smSw.setOnCheckedChangeListener((b, on) -> {
            cfg.edit().putBoolean(Config.SMART_EN, on).apply();
            markDirty();
            renderSmart();
        });
        smr.addView(smSw);
        sm.addView(smr);
        smartView = Ui.text(this, "", 13, Ui.ACCENT, true);
        smartView.setPadding(0, Ui.dp(this, 10), 0, 0);
        sm.addView(smartView);
        TextView smHint = Ui.text(this,
                "Charging or above 50%: Performance. 50% or less: Balanced (90 FPS at most). At or below your low battery level: Battery (60 FPS at most). Heat limits stay on. Works live, even while a game runs.",
                12, Ui.SUB, false);
        smHint.setPadding(0, Ui.dp(this, 4), 0, 0);
        sm.addView(smHint);
        col.addView(sm);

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
        Button allGames = Ui.button(this, "Add all games", false);
        allGames.setOnClickListener(v -> AppsPage.addGames(this, () -> selectTab(tab)));
        apps.addView(allGames);
        col.addView(apps);

        // ---- game tools
        col.addView(section("Game tools"));

        LinearLayout gm = Ui.card(this);
        LinearLayout gmr = Ui.row(this);
        LinearLayout gmt = new LinearLayout(this);
        gmt.setOrientation(LinearLayout.VERTICAL);
        gmt.addView(Ui.text(this, "Game monitor", 17, Ui.TEXT, true));
        gmt.addView(Ui.text(this, "Real FPS and CPU, GPU and battery temperatures over your game. Drag it to move, tap it for quick controls. Needs root.",
                13, Ui.SUB, false));
        gmr.addView(gmt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch gmSw = new Switch(this);
        gmSw.setChecked(OverlayService.running);
        gmSw.setOnCheckedChangeListener((b, on) -> toggleOverlay(b, on));
        gmr.addView(gmSw);
        gm.addView(gmr);
        addAppSwitch(gm, "Show overlay", "The FPS and temperature box", "mon_overlay", true);
        addAppSwitch(gm, "Game panel", "Tap the overlay to change the refresh rate, boost or toggle performance mode", "mon_panel", true);
        addAppSwitch(gm, "Record sessions", "Saves FPS and temperature graphs of unlocked apps", "mon_record", true);
        addAppSwitch(gm, "Game DND", "Priority-only Do Not Disturb while an unlocked app is in front. Skipped if you already use DND.", "mon_dnd", false);
        TextView gmHint = Ui.text(this, "These options apply live. The reads come from SurfaceFlinger, so the output can differ between ROMs.",
                12, Ui.SUB, false);
        gmHint.setPadding(0, Ui.dp(this, 10), 0, 0);
        gm.addView(gmHint);
        col.addView(gm);

        LinearLayout ss = Ui.card(this);
        ss.addView(Ui.text(this, "Session stats", 17, Ui.TEXT, true));
        List<Sessions.S> sess = Sessions.load(this);
        TextView ssSub = Ui.text(this, sess.isEmpty() ? "No sessions recorded yet"
                : sess.size() + " sessions. Latest: " + sess.get(0).label + ", " + sess.get(0).avg + " FPS average",
                13, Ui.SUB, false);
        ssSub.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 8));
        ss.addView(ssSub);
        Button ssBtn = Ui.button(this, "Open session stats", false);
        ssBtn.setOnClickListener(v -> openSub(new StatsPage(this, this::closeSub)));
        ss.addView(ssBtn);
        col.addView(ss);

        // ---- limits
        col.addView(section("Limits"));

        tempView = Ui.text(this, "Battery: --", 13, Ui.SUB, false);
        col.addView(limitCard("Limit when hot",
                "Drops unlocked apps to 60 FPS while the battery is hot",
                Config.THERMAL_EN, false,
                Config.THERMAL_LIMIT, Config.LIMIT_DEFAULT, Config.LIMIT_MIN, Config.LIMIT_MAX,
                "Limit at ", "°C", tempView));

        levelView = Ui.text(this, "Battery: --", 13, Ui.SUB, false);
        col.addView(limitCard("Limit on low battery",
                "Drops unlocked apps to 60 FPS when the battery is low and not charging",
                Config.LOWBAT_EN, false,
                Config.LOWBAT_LEVEL, Config.LOWBAT_DEFAULT, Config.LOWBAT_MIN, Config.LOWBAT_MAX,
                "Limit at or below ", "%", levelView));

        LinearLayout opts = Ui.card(this);
        opts.addView(Ui.text(this, "Limit options", 17, Ui.TEXT, true));
        addSwitch(opts, "Gradual throttling", "Steps down 120 → 90 → 60 as it heats up", Config.GRADUAL_EN, false, true);
        addSwitch(opts, "Ignore limits while charging", "Keep the full FPS when plugged in", Config.IGNORE_CHARGE, false, true);
        addSwitch(opts, "Notify when limited", "Post a notification when a game is limited or back to normal", Config.NOTIFY_EN, false, false);
        col.addView(opts);

        // ---- FPS and display
        col.addView(section("FPS and display"));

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

        LinearLayout di = Ui.card(this);
        di.addView(Ui.text(this, "Display", 17, Ui.TEXT, true));
        TextView diText = Ui.text(this, displayInfo(), 13, Ui.SUB, false);
        diText.setPadding(0, Ui.dp(this, 4), 0, 0);
        di.addView(diText);
        col.addView(di);

        // custom device
        LinearLayout cd = Ui.card(this);
        cd.addView(Ui.text(this, "Custom device", 17, Ui.TEXT, true));
        TextView cdSub = Ui.text(this, "Your own spoof preset. Pick \"Custom\" in an app's settings to use it. Empty fields are left alone.",
                13, Ui.SUB, false);
        cdSub.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 6));
        cd.addView(cdSub);
        for (int i = 0; i < Config.CUSTOM_KEYS.length; i++) {
            cd.addView(field(Config.CUSTOM_LABELS[i], Config.CUSTOM_KEYS[i]));
        }
        col.addView(cd);

        // ---- root tools
        col.addView(section("Root tools"));

        // temperatures
        LinearLayout tc = Ui.card(this);
        tc.addView(Ui.text(this, "Temperatures", 17, Ui.TEXT, true));
        final TextView tcText = Ui.text(this, "Tap Read now to check CPU and GPU temperature.", 13, Ui.SUB, false);
        tcText.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 8));
        tc.addView(tcText);
        Button tcBtn = Ui.button(this, "Read now", false);
        tcBtn.setOnClickListener(v -> new Thread(() -> {
            final float[] t = RootUtil.readTempsOnce();
            runOnUiThread(() -> tcText.setText(String.format(Locale.US, "CPU %s  ·  GPU %s  ·  Battery %s",
                    t[0] < 0 ? "--" : String.format(Locale.US, "%.1f°C", t[0]),
                    t[1] < 0 ? "--" : String.format(Locale.US, "%.1f°C", t[1]),
                    lastTenths <= 0 ? "--" : String.format(Locale.US, "%.1f°C", lastTenths / 10f))));
        }).start());
        tc.addView(tcBtn);
        col.addView(tc);

        // refresh rate lock
        LinearLayout rl = Ui.card(this);
        rl.addView(Ui.text(this, "Lock refresh rate", 17, Ui.TEXT, true));
        TextView rlSub = Ui.text(this, "Experimental. Forces the whole system to one refresh rate through system settings. Off restores the defaults.",
                13, Ui.SUB, false);
        rlSub.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 8));
        rl.addView(rlSub);
        final int[] lockVals = {0, 60, 90, 120, 144, 165};
        List<String> lockLabels = new ArrayList<>();
        lockLabels.add("Off (restore)");
        for (int i = 1; i < lockVals.length; i++) lockLabels.add(lockVals[i] + " Hz");
        final Spinner lockSp = new Spinner(this);
        lockSp.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, lockLabels));
        lockSp.setSelection(Math.min(app.getInt("lock", 0), lockVals.length - 1));
        rl.addView(lockSp);
        Button rlBtn = Ui.button(this, "Apply", false);
        rlBtn.setOnClickListener(v -> {
            final int pos = lockSp.getSelectedItemPosition();
            app.edit().putInt("lock", pos).apply();
            new Thread(() -> {
                final RootUtil.Result r = RootUtil.lockRefresh(lockVals[pos]);
                runOnUiThread(() -> Toast.makeText(this,
                        r.code == 0 ? (pos == 0 ? "Restored" : "Locked to " + lockVals[pos] + " Hz") : "Failed. Is root granted?",
                        Toast.LENGTH_SHORT).show());
            }).start();
        });
        rl.addView(rlBtn);
        col.addView(rl);

        // performance mode (custom commands)
        LinearLayout pm = Ui.card(this);
        LinearLayout pmr = Ui.row(this);
        LinearLayout pmt = new LinearLayout(this);
        pmt.setOrientation(LinearLayout.VERTICAL);
        pmt.addView(Ui.text(this, "Performance mode", 17, Ui.TEXT, true));
        pmt.addView(Ui.text(this, "Runs your own root commands to turn a performance mode (like Game Turbo's) on or off.",
                13, Ui.SUB, false));
        pmr.addView(pmt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch pmSw = new Switch(this);
        pmSw.setChecked(app.getBoolean("perf_state", false));
        pmSw.setOnCheckedChangeListener((b, on) -> togglePerf(b, on));
        pmr.addView(pmSw);
        pm.addView(pmr);
        TextView pmHint = Ui.text(this, "There's no verified public setting for Game Turbo, so use Find to see what your ROM exposes, then set the commands.",
                12, Ui.SUB, false);
        pmHint.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 4));
        pm.addView(pmHint);
        LinearLayout pmBtns = new LinearLayout(this);
        pmBtns.setOrientation(LinearLayout.HORIZONTAL);
        Button pmEdit = Ui.button(this, "Set commands", false);
        pmEdit.setOnClickListener(v -> editPerfCommands());
        pmBtns.addView(pmEdit, halfParams(true));
        Button pmFind = Ui.button(this, "Find", false);
        pmFind.setOnClickListener(v -> findPerfSettings());
        pmBtns.addView(pmFind, halfParams(false));
        pm.addView(pmBtns);
        col.addView(pm);

        // boost
        LinearLayout bo = Ui.card(this);
        bo.addView(Ui.text(this, "Boost", 17, Ui.TEXT, true));
        TextView boSub = Ui.text(this, "Closes background apps and frees RAM before you play. Also in the icon's long-press menu.",
                13, Ui.SUB, false);
        boSub.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 8));
        bo.addView(boSub);
        Button boBtn = Ui.button(this, "Boost now", false);
        boBtn.setOnClickListener(v -> new Thread(() -> {
            final RootUtil.Result r = RootUtil.boost();
            runOnUiThread(() -> Toast.makeText(this, r.code == 0 ? "Boost done" : "Boost failed. Is root granted?",
                    Toast.LENGTH_SHORT).show());
        }).start());
        bo.addView(boBtn);
        col.addView(bo);

        // ---- data
        col.addView(section("Data and tools"));

        LinearLayout bk = Ui.card(this);
        bk.addView(Ui.text(this, "Backup", 17, Ui.TEXT, true));
        TextView bkSub = Ui.text(this, "Save your settings to a file, or restore them from a file or a shared config", 13, Ui.SUB, false);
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
        Button clip = Ui.button(this, "Import from clipboard", false);
        clip.setOnClickListener(v -> importFromClipboard());
        bk.addView(clip);
        col.addView(bk);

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

        LinearLayout dg = Ui.card(this);
        dg.addView(Ui.text(this, "Diagnostics", 17, Ui.TEXT, true));
        TextView dgSub = Ui.text(this, "Checks the module, root, settings and every unlocked app, and tells you why something did not apply.",
                13, Ui.SUB, false);
        dgSub.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 8));
        dg.addView(dgSub);
        Button dgBtn = Ui.button(this, "Run diagnostics", false);
        dgBtn.setOnClickListener(v -> openSub(new DiagPage(this, this::closeSub)));
        dg.addView(dgBtn);
        col.addView(dg);

        LinearLayout wd = Ui.card(this);
        wd.addView(Ui.text(this, "Home screen widget", 17, Ui.TEXT, true));
        TextView wdSub = Ui.text(this, "Shows the master switch, battery temperature and active profile. Tap it to switch on or off.",
                13, Ui.SUB, false);
        wdSub.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 8));
        wd.addView(wdSub);
        Button wdBtn = Ui.button(this, "Add widget", false);
        wdBtn.setOnClickListener(v -> addWidget());
        wd.addView(wdBtn);
        col.addView(wd);

        // appearance
        LinearLayout ap = Ui.card(this);
        ap.addView(Ui.text(this, "Appearance", 17, Ui.TEXT, true));
        TextView apSub = Ui.text(this, "Theme", 13, Ui.SUB, false);
        apSub.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 10));
        ap.addView(apSub);
        LinearLayout apRow = new LinearLayout(this);
        apRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] apNames = {"System", "Dark", "Light"};
        final TextView[] apChips = new TextView[apNames.length];
        int curTheme = app.getInt("theme", 0);
        for (int i = 0; i < apNames.length; i++) {
            final int idx = i;
            TextView chip = Ui.text(this, apNames[i], 13, Ui.SUB, true);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            cp.setMargins(Ui.dp(this, 3), 0, Ui.dp(this, 3), 0);
            chip.setOnClickListener(v -> {
                app.edit().putInt("theme", idx).commit();
                recreate();
            });
            apChips[i] = chip;
            apRow.addView(chip, cp);
        }
        paintChipsIdx(apChips, curTheme);
        ap.addView(apRow);
        col.addView(ap);

        return sv;
    }

    private LinearLayout.LayoutParams halfParams(boolean first) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1f);
        lp.setMargins(first ? 0 : Ui.dp(this, 4), Ui.dp(this, 4), first ? Ui.dp(this, 4) : 0, Ui.dp(this, 4));
        return lp;
    }

    /** A labelled switch row that stores a boolean setting. */
    private void addSwitch(LinearLayout card, String title, String sub, final String key, boolean def, final boolean dirty) {
        LinearLayout r = Ui.row(this);
        r.setPadding(0, Ui.dp(this, 12), 0, 0);
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.addView(Ui.text(this, title, 15, Ui.TEXT, true));
        t.addView(Ui.text(this, sub, 12, Ui.SUB, false));
        r.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this);
        sw.setChecked(cfg.getBoolean(key, def));
        sw.setOnCheckedChangeListener((b, on) -> {
            cfg.edit().putBoolean(key, on).apply();
            if (dirty) markDirty();
            if (on && Config.NOTIFY_EN.equals(key)) requestNotifPerm();
        });
        r.addView(sw);
        card.addView(r);
    }

    /** Like addSwitch, but stores the value in the app's private prefs (live options, no soft reboot). */
    private void addAppSwitch(LinearLayout card, String title, String sub, final String key, boolean def) {
        LinearLayout r = Ui.row(this);
        r.setPadding(0, Ui.dp(this, 12), 0, 0);
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.addView(Ui.text(this, title, 15, Ui.TEXT, true));
        t.addView(Ui.text(this, sub, 12, Ui.SUB, false));
        r.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this);
        sw.setChecked(app.getBoolean(key, def));
        sw.setOnCheckedChangeListener((b, on) -> app.edit().putBoolean(key, on).apply());
        r.addView(sw);
        card.addView(r);
    }

    private void addWidget() {
        try {
            AppWidgetManager wm = AppWidgetManager.getInstance(this);
            if (wm.isRequestPinAppWidgetSupported()) {
                wm.requestPinAppWidget(new ComponentName(this, HyperWidget.class), null, null);
                return;
            }
        } catch (Throwable ignored) {
        }
        Toast.makeText(this, "Long-press your home screen, open Widgets and pick HyperFPS.", Toast.LENGTH_LONG).show();
    }

    private void renderSmart() {
        if (smartView == null) return;
        if (!cfg.getBoolean(Config.SMART_EN, false)) {
            smartView.setText("Off");
            smartView.setTextColor(Ui.SUB);
            return;
        }
        if (lastLevel < 0) {
            smartView.setText("Waiting for the battery level...");
            return;
        }
        int low = cfg.getInt(Config.LOWBAT_LEVEL, Config.LOWBAT_DEFAULT);
        smartView.setTextColor(Ui.ACCENT);
        smartView.setText("Right now: " + Config.smartName(lastCharging, lastLevel, low)
                + (lastCharging ? " (charging)" : " (" + lastLevel + "%)"));
    }

    /** A text field that stores a string setting as you type. */
    private EditText field(String label, final String key) {
        EditText et = new EditText(this);
        et.setHint(label);
        et.setHintTextColor(Ui.SUB);
        et.setTextColor(Ui.TEXT);
        et.setSingleLine(true);
        et.setText(cfg.getString(key, ""));
        et.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));
        et.setBackground(Ui.input(this));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, Ui.dp(this, 6), 0, 0);
        et.setLayoutParams(lp);
        et.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                cfg.edit().putString(key, s.toString().trim()).apply();
            }
        });
        return et;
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
            chips[i].setBackground(Ui.chipBg(this, sel, 14));
            chips[i].setTextColor(sel ? 0xFFFFFFFF : Ui.SUB);
        }
    }

    private void paintChipsIdx(TextView[] chips, int selectedIdx) {
        for (int i = 0; i < chips.length; i++) {
            boolean sel = i == selectedIdx;
            chips[i].setBackground(Ui.chipBg(this, sel, 14));
            chips[i].setTextColor(sel ? 0xFFFFFFFF : Ui.SUB);
        }
    }

    // ------------------------------------------------------------ root features

    private void requestNotifPerm() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
        }
    }

    private void toggleOverlay(android.widget.CompoundButton b, boolean on) {
        if (!on) {
            stopService(new Intent(this, OverlayService.class));
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            b.setChecked(false);
            Toast.makeText(this, "Allow \"Display over other apps\" for HyperFPS, then turn this on again.",
                    Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
            return;
        }
        requestNotifPerm();
        startForegroundService(new Intent(this, OverlayService.class));
    }

    private void togglePerf(final android.widget.CompoundButton b, final boolean on) {
        final String cmd = app.getString(on ? "perf_on" : "perf_off", "").trim();
        if (cmd.isEmpty()) {
            b.setOnCheckedChangeListener(null);
            b.setChecked(!on);
            b.setOnCheckedChangeListener((x, v) -> togglePerf(x, v));
            Toast.makeText(this, "Set the " + (on ? "on" : "off") + " command first", Toast.LENGTH_SHORT).show();
            return;
        }
        new Thread(() -> {
            final RootUtil.Result r = RootUtil.su(cmd);
            runOnUiThread(() -> {
                if (r.code == 0) {
                    app.edit().putBoolean("perf_state", on).apply();
                    Toast.makeText(this, on ? "Performance mode on" : "Performance mode off", Toast.LENGTH_SHORT).show();
                } else {
                    b.setOnCheckedChangeListener(null);
                    b.setChecked(!on);
                    b.setOnCheckedChangeListener((x, v) -> togglePerf(x, v));
                    Toast.makeText(this, "Command failed (exit " + r.code + ")", Toast.LENGTH_LONG).show();
                }
            });
        }).start();
    }

    private void editPerfCommands() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 24), Ui.dp(this, 12), Ui.dp(this, 24), 0);

        TextView l1 = new TextView(this);
        l1.setText("Command to turn ON (runs as root)");
        box.addView(l1);
        final EditText on = new EditText(this);
        on.setText(app.getString("perf_on", ""));
        on.setHint("e.g. settings put system some_key 1");
        box.addView(on);

        TextView l2 = new TextView(this);
        l2.setText("Command to turn OFF");
        l2.setPadding(0, Ui.dp(this, 12), 0, 0);
        box.addView(l2);
        final EditText off = new EditText(this);
        off.setText(app.getString("perf_off", ""));
        off.setHint("e.g. settings put system some_key 0");
        box.addView(off);

        new AlertDialog.Builder(this)
                .setTitle("Performance mode commands")
                .setView(box)
                .setPositiveButton("Save", (d, w) -> app.edit()
                        .putString("perf_on", on.getText().toString().trim())
                        .putString("perf_off", off.getText().toString().trim())
                        .apply())
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void findPerfSettings() {
        Toast.makeText(this, "Searching...", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            final RootUtil.Result r = RootUtil.discoverPerf();
            runOnUiThread(() -> {
                ScrollView sv = new ScrollView(this);
                TextView t = new TextView(this);
                t.setTextIsSelectable(true);
                t.setTextSize(11);
                t.setTypeface(android.graphics.Typeface.MONOSPACE);
                t.setPadding(Ui.dp(this, 20), Ui.dp(this, 12), Ui.dp(this, 20), Ui.dp(this, 12));
                t.setText(r.out.trim().isEmpty() ? "Nothing found (is root granted?)" : r.out.trim());
                sv.addView(t);
                new AlertDialog.Builder(this)
                        .setTitle("Performance related settings")
                        .setView(sv)
                        .setPositiveButton("Close", null)
                        .show();
            });
        }).start();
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
        e.putBoolean(Config.GRADUAL_EN, p != 0);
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
                if (v instanceof Boolean || v instanceof Integer || v instanceof String) s.put(e.getKey(), v);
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
            importJson(new String(bos.toByteArray(), StandardCharsets.UTF_8));
        } catch (Exception e) {
            Toast.makeText(this, "Import failed", Toast.LENGTH_SHORT).show();
        }
    }

    private void importFromClipboard() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData cd = cm.getPrimaryClip();
            if (cd == null || cd.getItemCount() == 0 || cd.getItemAt(0).getText() == null) {
                Toast.makeText(this, "Clipboard is empty", Toast.LENGTH_SHORT).show();
                return;
            }
            importJson(cd.getItemAt(0).getText().toString());
        } catch (Exception e) {
            Toast.makeText(this, "Import failed", Toast.LENGTH_SHORT).show();
        }
    }

    /** Applies a HyperFPS backup or shared config. Only known value types are accepted. */
    private void importJson(String text) {
        try {
            JSONObject root = new JSONObject(text);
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
                } else if (v instanceof String && k.startsWith("custom_") && ((String) v).length() <= 100) {
                    e.putString(k, (String) v);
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
        renderSmart();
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

    private String currentVersion() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable ignored) {
            return "1.50";
        }
    }

    private static int num(String s) {
        try {
            return Integer.parseInt(s.replaceAll("[^0-9]", ""));
        } catch (Exception e) {
            return 0;
        }
    }

    /** Compares dotted versions like 1.01 and 1.02. Returns -1, 0 or 1. */
    private static int cmpVersion(String a, String b) {
        String[] x = a.replaceFirst("^[vV]", "").split("\\.");
        String[] y = b.replaceFirst("^[vV]", "").split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? num(x[i]) : 0;
            int q = i < y.length ? num(y[i]) : 0;
            if (p != q) return p < q ? -1 : 1;
        }
        return 0;
    }

    private void checkUpdate(final TextView out) {
        out.setTextColor(Ui.SUB);
        out.setOnClickListener(null);
        out.setText("Checking...");
        new Thread(() -> {
            String msg = "";
            String link = null;
            int color = Ui.SUB;
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(
                        "https://api.github.com/repos/" + Config.REPO + "/releases/latest").openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                c.setRequestProperty("Accept", "application/vnd.github+json");
                int code = c.getResponseCode();
                if (code == 404) {
                    msg = "No release published yet";
                } else if (code != 200) {
                    msg = "Can't check right now (HTTP " + code + ")";
                } else {
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream()))) {
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                    }
                    JSONObject j = new JSONObject(sb.toString());
                    String tag = j.optString("tag_name");
                    String cur = currentVersion();
                    if (!tag.isEmpty() && cmpVersion(cur, tag) < 0) {
                        msg = "Update available: " + tag + " (tap to open)";
                        link = j.optString("html_url");
                        color = Ui.OK;
                    } else {
                        msg = "You're up to date (" + cur + ")";
                    }
                }
            } catch (Exception e) {
                msg = "Can't check right now";
            }
            final String m = msg;
            final String l = link;
            final int col = color;
            runOnUiThread(() -> {
                out.setText(m);
                out.setTextColor(col);
                if (l != null && !l.isEmpty()) {
                    out.setOnClickListener(v -> {
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(l)));
                        } catch (Throwable ignored) {
                        }
                    });
                }
            });
        }).start();
    }

    private void infoRow(LinearLayout card, String k, String v) {
        LinearLayout r = Ui.row(this);
        r.setPadding(0, Ui.dp(this, 9), 0, Ui.dp(this, 9));
        r.addView(Ui.text(this, k, 14, Ui.SUB, false), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView val = Ui.text(this, v, 14, Ui.TEXT, true);
        val.setGravity(Gravity.END);
        r.addView(val, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f));
        card.addView(r);
    }

    /** About page in the style of HyperOS "About phone": a moving gradient banner, then a list of facts. */
    private View buildAbout() {
        ScrollView sv = new ScrollView(this);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 110));
        sv.addView(col);

        // hero banner: flowing aurora that reacts to touch
        FrameLayout hero = new FrameLayout(this);
        AuroraView heroBg = new AuroraView(this, true);
        hero.addView(heroBg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout hc = new LinearLayout(this);
        hc.setOrientation(LinearLayout.VERTICAL);
        hc.setGravity(Gravity.CENTER);
        hc.setClickable(false);
        LogoView logo = new LogoView(this);
        logo.setHyperColor(0xFFFFFFFF);
        hc.addView(logo, new LinearLayout.LayoutParams(Ui.dp(this, 220), Ui.dp(this, 120)));
        TextView ver = Ui.text(this, "Version " + currentVersion(), 14, 0xFFFFFFFF, true);
        ver.setPadding(Ui.dp(this, 14), Ui.dp(this, 5), Ui.dp(this, 14), Ui.dp(this, 5));
        ver.setBackground(Ui.round(this, 0x33FFFFFF, 14));
        hc.addView(ver);
        TextView tag = Ui.text(this, "Touch the banner", 11, 0xAAFFFFFF, false);
        tag.setPadding(0, Ui.dp(this, 8), 0, 0);
        hc.addView(tag);
        hero.addView(hc, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        col.addView(hero, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 230)));
        // the logo floats gently
        android.animation.ObjectAnimator bob = android.animation.ObjectAnimator.ofFloat(
                logo, View.TRANSLATION_Y, -Ui.dp(this, 5), Ui.dp(this, 5));
        bob.setDuration(2600);
        bob.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        bob.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        bob.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
        bob.start();

        TextView desc = Ui.text(this,
                "Per-app FPS unlocker for HyperOS, with thermal protection, device spoofing and game tools.",
                14, Ui.SUB, false);
        desc.setGravity(Gravity.CENTER);
        desc.setPadding(Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14));
        col.addView(desc);

        // facts, like About phone
        LinearLayout info = Ui.card(this);
        infoRow(info, "Version", currentVersion());
        infoRow(info, "Module", moduleOk ? "Active" : "Not active");
        infoRow(info, "Device", Build.MANUFACTURER + " " + Build.MODEL);
        infoRow(info, "Android", Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")");
        if (!osLabel.isEmpty()) infoRow(info, "HyperOS", osLabel);
        if (!managerLabel.isEmpty()) infoRow(info, "Root", managerLabel);
        col.addView(info);

        Button tg = Ui.button(this, "Telegram", true);
        tg.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(Config.TELEGRAM_URL)));
            } catch (Throwable t) {
                Toast.makeText(this, "Can't open link", Toast.LENGTH_SHORT).show();
            }
        });
        col.addView(tg);

        Button wn = Ui.button(this, "What's new", false);
        wn.setOnClickListener(v -> openSub(WhatsNew.build(this, currentVersion(), this::closeSub)));
        col.addView(wn);

        final TextView upd = Ui.text(this, "", 13, Ui.SUB, false);
        upd.setGravity(Gravity.CENTER);
        upd.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 2));
        Button chk = Ui.button(this, "Check for updates", false);
        chk.setOnClickListener(v -> checkUpdate(upd));
        col.addView(chk);
        col.addView(upd);

        TextView madeIn = Ui.text(this, "Made in AskzzNote15", 13, Ui.SUB, false);
        madeIn.setGravity(Gravity.CENTER);
        madeIn.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 2));
        col.addView(madeIn);

        TextView made = Ui.text(this, "Made with Claude", 13, Ui.SUB, false);
        made.setGravity(Gravity.CENTER);
        col.addView(made);

        return sv;
    }
}
