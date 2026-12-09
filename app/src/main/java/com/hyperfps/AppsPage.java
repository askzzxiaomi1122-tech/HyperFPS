package com.hyperfps;

import android.app.Activity;
import android.app.AlertDialog;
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
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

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
        head.setPadding(Ui.dp(act, 20), Ui.dp(act, 4), Ui.dp(act, 20), Ui.dp(act, 10));
        addView(head);

        // search
        EditText search = new EditText(act);
        search.setHint("Search apps");
        search.setHintTextColor(Ui.SUB);
        search.setTextColor(Ui.TEXT);
        search.setSingleLine(true);
        search.setPadding(Ui.dp(act, 16), Ui.dp(act, 12), Ui.dp(act, 16), Ui.dp(act, 12));
        search.setBackground(Ui.round(act, Ui.CARD, 14));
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

        ListView list = new ListView(act);
        list.setDivider(null);
        list.setPadding(Ui.dp(act, 16), 0, Ui.dp(act, 16), 0);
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
            filterChips[i].setBackground(Ui.round(act, sel ? Ui.ACCENT : Ui.CHIP, 12));
            filterChips[i].setTextColor(sel ? 0xFFFFFFFF : Ui.SUB);
        }
    }

    @SuppressWarnings("deprecation")
    private static boolean isGame(ApplicationInfo ai) {
        return ai.category == ApplicationInfo.CATEGORY_GAME
                || (ai.flags & ApplicationInfo.FLAG_IS_GAME) != 0;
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

    private String summary(String pkg) {
        if (!sp.getBoolean(Config.en(pkg), false)) return "Off";
        int fps = sp.getInt(Config.fps(pkg), Config.DEFAULT_FPS);
        int dev = sp.getInt(Config.dev(pkg), 0);
        String s = fps + " FPS";
        if (dev > 0 && dev < Config.DEVICES.length) s += " · " + Config.DEVICES[dev][0];
        if (sp.getBoolean(Config.ov(pkg), false)) s += " · counter";
        return s;
    }

    private void showDialog(final AppItem item) {
        final String pkg = item.pkg;

        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(act, 24), Ui.dp(act, 12), Ui.dp(act, 24), 0);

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
        devSp.setAdapter(new ArrayAdapter<>(act, android.R.layout.simple_spinner_dropdown_item, devLabels));
        int devSel = sp.getInt(Config.dev(pkg), 0);
        devSp.setSelection(devSel >= 0 && devSel < devLabels.size() ? devSel : 0);
        box.addView(devSp);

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
        hint.setPadding(0, Ui.dp(act, 8), 0, 0);
        box.addView(hint);

        new AlertDialog.Builder(act)
                .setTitle(item.label)
                .setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    sp.edit()
                            .putBoolean(Config.en(pkg), enable.isChecked())
                            .putInt(Config.fps(pkg), Config.FPS_OPTIONS[fpsSp.getSelectedItemPosition()])
                            .putInt(Config.dev(pkg), devSp.getSelectedItemPosition())
                            .putBoolean(Config.rep(pkg), rep.isChecked())
                            .putBoolean(Config.ov(pkg), ov.isChecked())
                            .apply();
                    Store.app(act).edit().putBoolean("dirty", true).apply();
                    applyFilter();
                    RootUtil.softRebootDialog(act, "Apply changes",
                            "Settings saved for " + item.label + ". Soft reboot now to apply them?",
                            "Soft reboot", "Later");
                })
                .setNegativeButton("Cancel", null)
                .show();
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
            LinearLayout row;
            ImageView icon;
            TextView name;
            TextView sub;
            if (convert == null) {
                row = Ui.row(act);
                row.setPadding(0, Ui.dp(act, 8), 0, Ui.dp(act, 8));

                icon = new ImageView(act);
                row.addView(icon, new LinearLayout.LayoutParams(Ui.dp(act, 44), Ui.dp(act, 44)));

                LinearLayout col = new LinearLayout(act);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setPadding(Ui.dp(act, 14), 0, 0, 0);
                name = Ui.text(act, "", 16, Ui.TEXT, false);
                sub = Ui.text(act, "", 12, Ui.SUB, false);
                col.addView(name);
                col.addView(sub);
                row.addView(col);
                row.setTag(new View[]{icon, name, sub});
            } else {
                row = (LinearLayout) convert;
                View[] v = (View[]) row.getTag();
                icon = (ImageView) v[0];
                name = (TextView) v[1];
                sub = (TextView) v[2];
            }
            AppItem it = shown.get(pos);
            if (it.icon == null) it.icon = it.info.loadIcon(act.getPackageManager());
            icon.setImageDrawable(it.icon);
            name.setText(it.label);
            boolean on = sp.getBoolean(Config.en(it.pkg), false);
            sub.setText(summary(it.pkg) + "  ·  " + it.pkg);
            sub.setTextColor(on ? Ui.ACCENT : Ui.SUB);
            return row;
        }
    }
}
