package com.hyperfps;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import android.widget.FrameLayout;

/** The "Hook Apps" tab: search, filter and configure the apps HyperFPS should unlock. */
public class AppsPage extends LinearLayout {

    private static final int MODE_ALL = 0;
    private static final int MODE_GAMES = 1;
    private static final int MODE_ENABLED = 2;

    private static class AppItem {
        String label;
        String pkg;
        Drawable icon;
        ApplicationInfo info;
        boolean game;
    }

    private final Activity act;
    private final SharedPreferences sp;
    private final List<AppItem> all = new ArrayList<>();
    private final List<AppItem> shown = new ArrayList<>();
    private AppAdapter adapter;
    private String query = "";
    private int mode = MODE_ALL;
    private TextView[] filterChips;
    private TextView gamesHint;
    private Button addAllBtn;

    public AppsPage(Activity a) {
        super(a);
        act = a;
        sp = Store.config(a);
        setOrientation(VERTICAL);
        build();
        loadApps();
    }

    /** Re-applies the filter, e.g. after returning to this tab. */
    void refresh() {
        applyFilter();
    }

    private void build() {
        TextView head = Ui.text(act, "Hook Apps", 20, Ui.TEXT, true);
        head.setPadding(Ui.dp(act, 22), Ui.dp(act, 4), Ui.dp(act, 20), Ui.dp(act, 10));
        addView(head);

        // search
        EditText search = new EditText(act);
        search.setHint("Search apps");
        search.setHintTextColor(Ui.SUB);
        search.setTextColor(Ui.TEXT);
        search.setSingleLine(true);
        search.setPadding(Ui.dp(act, 18), Ui.dp(act, 12), Ui.dp(act, 18), Ui.dp(act, 12));
        search.setBackground(Ui.glass(act, 18));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                query = s.toString().trim().toLowerCase(Locale.ROOT);
                applyFilter();
            }
        });
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        searchLp.setMargins(Ui.dp(act, 16), 0, Ui.dp(act, 16), Ui.dp(act, 8));
        addView(search, searchLp);

        // filter chips: All / Games / Enabled
        LinearLayout chipRow = new LinearLayout(act);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] names = {"All", "Games", "Enabled"};
        filterChips = new TextView[names.length];
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView chip = Ui.text(act, names[i], 13, Ui.SUB, true);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(0, Ui.dp(act, 9), 0, Ui.dp(act, 9));
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            cp.setMargins(Ui.dp(act, 3), 0, Ui.dp(act, 3), 0);
            chip.setOnClickListener(v -> {
                mode = idx;
                paintChips();
                applyFilter();
            });
            filterChips[i] = chip;
            chipRow.addView(chip, cp);
        }
        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipLp.setMargins(Ui.dp(act, 13), 0, Ui.dp(act, 13), Ui.dp(act, 4));
        addView(chipRow, chipLp);
        paintChips();

        gamesHint = Ui.text(act, "Uses each app's own category, so some games may be missing. Use All to find them.",
                11, Ui.SUB, false);
        gamesHint.setPadding(Ui.dp(act, 16), 0, Ui.dp(act, 16), Ui.dp(act, 6));
        gamesHint.setVisibility(View.GONE);
        addView(gamesHint);

        addAllBtn = Ui.button(act, "Add all games", false);
        addAllBtn.setOnClickListener(v -> addGames(act, this::refreshAfterAdd));
        LinearLayout.LayoutParams aab = (LinearLayout.LayoutParams) addAllBtn.getLayoutParams();
        aab.setMargins(Ui.dp(act, 16), 0, Ui.dp(act, 16), Ui.dp(act, 6));
        addAllBtn.setVisibility(View.GONE);
        addView(addAllBtn);

        ListView list = new ListView(act);
        list.setDivider(null);
        list.setPadding(Ui.dp(act, 16), 0, Ui.dp(act, 16), Ui.bottomPad(act));
        list.setClipToPadding(false);
        adapter = new AppAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> showDialog(shown.get(pos)));
        addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private void paintChips() {
        for (int i = 0; i < filterChips.length; i++) {
            boolean sel = i == mode;
            filterChips[i].setBackground(Ui.chipBg(act, sel, 14));
            filterChips[i].setTextColor(sel ? 0xFFFFFFFF : Ui.SUB);
        }
    }

    /** Package name fragments of well-known game publishers, for games that don't declare a category. */
    private static final String[] KNOWN = {
            "com.mobile.legends", "com.tencent.ig", "com.tencent.tmgp", "com.pubg", "com.garena", "com.dts.freefire",
            "com.miHoYo", "com.HoYoverse", "com.activision", "com.supercell", "com.roblox", "com.mojang",
            "com.netease", "com.proximabeta", "com.levelinfinite", "com.epicgames", "com.riotgames", "com.kiloo",
            "com.gameloft", "com.king.", "com.ubisoft", "com.moonton", "com.lilithgames", "com.hypergryph"
    };

    @SuppressWarnings("deprecation")
    static boolean isGame(ApplicationInfo ai) {
        if (ai.category == ApplicationInfo.CATEGORY_GAME || (ai.flags & ApplicationInfo.FLAG_IS_GAME) != 0) return true;
        for (String k : KNOWN) if (ai.packageName.startsWith(k)) return true;
        return false;
    }

    private void refreshAfterAdd() {
        applyFilter();
    }

    /** Finds every installed game and, after a confirmation, enables it with the default FPS. */
    static void addGames(final Activity act, final Runnable after) {
        new Thread(() -> {
            PackageManager pm = act.getPackageManager();
            SharedPreferences sp = Store.config(act);
            final List<String> todo = new ArrayList<>();
            for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
                if (ai.packageName.equals(act.getPackageName())) continue;
                if (pm.getLaunchIntentForPackage(ai.packageName) == null) continue;
                if (!isGame(ai)) continue;
                if (sp.getBoolean(Config.en(ai.packageName), false)) continue;
                todo.add(ai.packageName);
            }
            act.runOnUiThread(() -> {
                if (todo.isEmpty()) {
                    Toast.makeText(act, "No new games found. Every detected game is already enabled.", Toast.LENGTH_LONG).show();
                    return;
                }
                final int fps = sp.getInt(Config.DEFAULT_FPS_KEY, Config.DEFAULT_FPS);
                new AlertDialog.Builder(act)
                        .setTitle("Add all games")
                        .setMessage("Enable " + todo.size() + " game(s) at " + fps + " FPS with the default settings? "
                                + "You can fine tune each one in Hook Apps.")
                        .setPositiveButton("Add", (d, w) -> {
                            SharedPreferences.Editor e = sp.edit();
                            for (String p : todo) {
                                e.putBoolean(Config.en(p), true);
                                if (!sp.contains(Config.fps(p))) e.putInt(Config.fps(p), fps);
                            }
                            e.apply();
                            Store.app(act).edit().putBoolean("dirty", true).apply();
                            if (after != null) after.run();
                            RootUtil.softRebootDialog(act, "Apply changes",
                                    "Added " + todo.size() + " game(s). Soft reboot now to apply?", "Soft reboot", "Later");
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            });
        }).start();
    }

    private void loadApps() {
        new Thread(() -> {
            PackageManager pm = act.getPackageManager();
            List<AppItem> out = new ArrayList<>();
            for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
                if (ai.packageName.equals(act.getPackageName())) continue;
                if (pm.getLaunchIntentForPackage(ai.packageName) == null) continue;
                AppItem it = new AppItem();
                it.info = ai;
                it.pkg = ai.packageName;
                it.label = String.valueOf(pm.getApplicationLabel(ai));
                it.game = isGame(ai);
                out.add(it);
            }
            Collections.sort(out, (a, b) -> a.label.compareToIgnoreCase(b.label));
            act.runOnUiThread(() -> {
                all.clear();
                all.addAll(out);
                applyFilter();
            });
        }).start();
    }

    private void applyFilter() {
        gamesHint.setVisibility(mode == MODE_GAMES ? View.VISIBLE : View.GONE);
        addAllBtn.setVisibility(mode == MODE_GAMES ? View.VISIBLE : View.GONE);
        shown.clear();
        for (AppItem it : all) {
            if (mode == MODE_GAMES && !it.game) continue;
            if (mode == MODE_ENABLED && !sp.getBoolean(Config.en(it.pkg), false)) continue;
            if (query.isEmpty()
                    || it.label.toLowerCase(Locale.ROOT).contains(query)
                    || it.pkg.toLowerCase(Locale.ROOT).contains(query)) {
                shown.add(it);
            }
        }
        // Enabled apps first.
        Collections.sort(shown, (a, b) -> {
            boolean ea = sp.getBoolean(Config.en(a.pkg), false);
            boolean eb = sp.getBoolean(Config.en(b.pkg), false);
            if (ea != eb) return ea ? -1 : 1;
            return a.label.compareToIgnoreCase(b.label);
        });
        adapter.notifyDataSetChanged();
    }

    private String deviceName(int dev) {
        if (dev > 0 && dev < Config.DEVICES.length) return Config.DEVICES[dev][0];
        if (dev == Config.customIndex()) return "Custom";
        return "";
    }

    private String summary(String pkg) {
        if (!sp.getBoolean(Config.en(pkg), false)) return "Off";
        int fps = sp.getInt(Config.fps(pkg), Config.DEFAULT_FPS);
        String s = fps + " FPS";
        String dn = deviceName(sp.getInt(Config.dev(pkg), 0));
        if (!dn.isEmpty()) s += " · " + dn;
        if (sp.getBoolean(Config.ov(pkg), false)) s += " · counter";
        return s;
    }

    /** "Last applied: 120 FPS at 16:32", or empty if the app never reported. */
    private String statusText(String pkg) {
        String st = Store.app(act).getString("st." + pkg, null);
        if (st == null) return "";
        try {
            String[] p = st.split("\\|");
            String time = new SimpleDateFormat("HH:mm", Locale.US).format(new Date(Long.parseLong(p[1])));
            String extra = p.length > 2 && !p[2].isEmpty() && !p[2].equals("normal") ? " (" + p[2] + ")" : "";
            return "Last applied: " + p[0] + " FPS at " + time + extra;
        } catch (Exception e) {
            return "";
        }
    }

    private void showDialog(final AppItem item) {
        final String pkg = item.pkg;

        ScrollView sv = new ScrollView(act);
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(act, 24), Ui.dp(act, 12), Ui.dp(act, 24), 0);
        sv.addView(box);

        String status = statusText(pkg);
        if (!status.isEmpty()) {
            TextView st = new TextView(act);
            st.setText(status);
            st.setTextSize(12);
            st.setPadding(0, 0, 0, Ui.dp(act, 8));
            box.addView(st);
        }

        final Switch enable = new Switch(act);
        enable.setText("Unlock this app");
        enable.setChecked(sp.getBoolean(Config.en(pkg), false));
        box.addView(enable);

        box.addView(label("Target FPS"));
        final Spinner fpsSp = new Spinner(act);
        List<String> fpsLabels = new ArrayList<>();
        int fpsSel = 0;
        int curFps = sp.getInt(Config.fps(pkg), sp.getInt(Config.DEFAULT_FPS_KEY, Config.DEFAULT_FPS));
        for (int i = 0; i < Config.FPS_OPTIONS.length; i++) {
            fpsLabels.add(Config.FPS_OPTIONS[i] + " FPS");
            if (Config.FPS_OPTIONS[i] == curFps) fpsSel = i;
        }
        fpsSp.setAdapter(new ArrayAdapter<>(act, android.R.layout.simple_spinner_dropdown_item, fpsLabels));
        fpsSp.setSelection(fpsSel);
        box.addView(fpsSp);

        box.addView(label("Spoof device (unlocks in-game FPS options)"));
        final Spinner devSp = new Spinner(act);
        List<String> devLabels = new ArrayList<>();
        for (String[] d : Config.DEVICES) devLabels.add(d[0]);
        devLabels.add("Custom (set in Home)");
        devSp.setAdapter(new ArrayAdapter<>(act, android.R.layout.simple_spinner_dropdown_item, devLabels));
        int devSel = sp.getInt(Config.dev(pkg), 0);
        devSp.setSelection(devSel >= 0 && devSel < devLabels.size() ? devSel : 0);
        box.addView(devSp);

        box.addView(label("Hot limit for this app"));
        final Spinner tlSp = new Spinner(act);
        List<String> tlLabels = new ArrayList<>();
        tlLabels.add("Use global");
        for (int v = Config.LIMIT_MIN; v <= Config.LIMIT_MAX; v++) tlLabels.add(v + "°C");
        tlSp.setAdapter(new ArrayAdapter<>(act, android.R.layout.simple_spinner_dropdown_item, tlLabels));
        int tl = sp.getInt(Config.tl(pkg), 0);
        tlSp.setSelection(tl >= Config.LIMIT_MIN && tl <= Config.LIMIT_MAX ? tl - Config.LIMIT_MIN + 1 : 0);
        box.addView(tlSp);

        box.addView(label("Low battery level for this app"));
        final Spinner blSp = new Spinner(act);
        List<String> blLabels = new ArrayList<>();
        blLabels.add("Use global");
        for (int v = Config.LOWBAT_MIN; v <= Config.LOWBAT_MAX; v += 5) blLabels.add(v + "%");
        blSp.setAdapter(new ArrayAdapter<>(act, android.R.layout.simple_spinner_dropdown_item, blLabels));
        int bl = sp.getInt(Config.bl(pkg), 0);
        blSp.setSelection(bl >= Config.LOWBAT_MIN && bl <= Config.LOWBAT_MAX ? (bl - Config.LOWBAT_MIN) / 5 + 1 : 0);
        box.addView(blSp);

        final CheckBox rep = new CheckBox(act);
        rep.setText("Report this refresh rate to the app");
        rep.setChecked(sp.getBoolean(Config.rep(pkg), false));
        box.addView(rep);

        final CheckBox ov = new CheckBox(act);
        ov.setText("Show FPS counter on screen");
        ov.setChecked(sp.getBoolean(Config.ov(pkg), false));
        box.addView(ov);

        TextView hint = new TextView(act);
        hint.setText("The display's real maximum can't be exceeded. The counter follows the app's own UI frame rate, and may not show in apps that draw straight to the screen.");
        hint.setTextSize(12);
        hint.setPadding(0, Ui.dp(act, 8), 0, Ui.dp(act, 4));
        box.addView(hint);

        Button restart = new Button(act);
        restart.setAllCaps(false);
        restart.setText("Restart and launch app");
        restart.setOnClickListener(v -> restartAndLaunch(pkg));
        box.addView(restart);

        new AlertDialog.Builder(act)
                .setTitle(item.label)
                .setView(sv)
                .setPositiveButton("Save", (d, w) -> {
                    int tlVal = tlSp.getSelectedItemPosition() == 0 ? 0
                            : Config.LIMIT_MIN + tlSp.getSelectedItemPosition() - 1;
                    int blVal = blSp.getSelectedItemPosition() == 0 ? 0
                            : Config.LOWBAT_MIN + (blSp.getSelectedItemPosition() - 1) * 5;
                    sp.edit()
                            .putBoolean(Config.en(pkg), enable.isChecked())
                            .putInt(Config.fps(pkg), Config.FPS_OPTIONS[fpsSp.getSelectedItemPosition()])
                            .putInt(Config.dev(pkg), devSp.getSelectedItemPosition())
                            .putInt(Config.tl(pkg), tlVal)
                            .putInt(Config.bl(pkg), blVal)
                            .putBoolean(Config.rep(pkg), rep.isChecked())
                            .putBoolean(Config.ov(pkg), ov.isChecked())
                            .apply();
                    Store.app(act).edit().putBoolean("dirty", true).apply();
                    applyFilter();
                    RootUtil.softRebootDialog(act, "Apply changes",
                            "Settings saved for " + item.label + ". Soft reboot now to apply them?",
                            "Soft reboot", "Later");
                })
                .setNeutralButton("Share", (d, w) -> shareConfig(item))
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Force-stops the app as root, then opens it again so the saved settings take effect. */
    private void restartAndLaunch(final String pkg) {
        final Intent launch = act.getPackageManager().getLaunchIntentForPackage(pkg);
        if (launch == null) {
            Toast.makeText(act, "Can't launch this app", Toast.LENGTH_SHORT).show();
            return;
        }
        new Thread(() -> {
            final RootUtil.Result r = RootUtil.forceStop(Collections.singletonList(pkg));
            act.runOnUiThread(() -> {
                if (r.code != 0) {
                    Toast.makeText(act, "Force-stop failed. Is root granted?", Toast.LENGTH_SHORT).show();
                    return;
                }
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                act.startActivity(launch);
            });
        }).start();
    }

    /** Shares this app's settings as a HyperFPS backup JSON, which others can import from the clipboard. */
    private void shareConfig(AppItem item) {
        try {
            String[] keys = {Config.en(item.pkg), Config.fps(item.pkg), Config.dev(item.pkg), Config.rep(item.pkg),
                    Config.ov(item.pkg), Config.tl(item.pkg), Config.bl(item.pkg)};
            JSONObject s = new JSONObject();
            for (String k : keys) {
                Object v = sp.getAll().get(k);
                if (v instanceof Boolean || v instanceof Integer) s.put(k, v);
            }
            JSONObject root = new JSONObject();
            root.put("app", "HyperFPS");
            root.put("format", 1);
            root.put("settings", s);

            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_TEXT, root.toString());
            act.startActivity(Intent.createChooser(send, "Share config for " + item.label));
        } catch (Exception e) {
            Toast.makeText(act, "Can't share", Toast.LENGTH_SHORT).show();
        }
    }

    private TextView label(String text) {
        TextView t = new TextView(act);
        t.setText(text);
        t.setTextSize(13);
        t.setPadding(0, Ui.dp(act, 14), 0, 0);
        return t;
    }

    private class AppAdapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int i) { return shown.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int pos, View convert, ViewGroup parent) {
            FrameLayout wrap;
            ImageView icon;
            TextView name;
            TextView sub;
            View dot;
            if (convert == null) {
                wrap = new FrameLayout(act);
                wrap.setPadding(0, Ui.dp(act, 4), 0, Ui.dp(act, 4));
                LinearLayout row = Ui.row(act);
                row.setPadding(Ui.dp(act, 14), Ui.dp(act, 10), Ui.dp(act, 14), Ui.dp(act, 10));
                row.setBackground(Ui.glass(act, 20));

                icon = new ImageView(act);
                row.addView(icon, new LinearLayout.LayoutParams(Ui.dp(act, 44), Ui.dp(act, 44)));

                LinearLayout col = new LinearLayout(act);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setPadding(Ui.dp(act, 14), 0, Ui.dp(act, 8), 0);
                name = Ui.text(act, "", 16, Ui.TEXT, false);
                sub = Ui.text(act, "", 12, Ui.SUB, false);
                col.addView(name);
                col.addView(sub);
                row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                dot = new View(act);
                row.addView(dot, new LinearLayout.LayoutParams(Ui.dp(act, 10), Ui.dp(act, 10)));
                wrap.addView(row, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                wrap.setTag(new View[]{icon, name, sub, dot});
            } else {
                wrap = (FrameLayout) convert;
                View[] v = (View[]) wrap.getTag();
                icon = (ImageView) v[0];
                name = (TextView) v[1];
                sub = (TextView) v[2];
                dot = v[3];
            }
            AppItem it = shown.get(pos);
            if (it.icon == null) it.icon = it.info.loadIcon(act.getPackageManager());
            icon.setImageDrawable(it.icon);
            name.setText(it.label);
            name.setTextColor(Ui.TEXT);
            boolean on = sp.getBoolean(Config.en(it.pkg), false);
            sub.setText(summary(it.pkg) + "  ·  " + it.pkg);
            sub.setTextColor(on ? Ui.ACCENT : Ui.SUB);
            dot.setBackground(Ui.oval(on ? Ui.OK : 0x00000000));
            return wrap;
        }
    }
}
