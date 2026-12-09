package com.hyperfps;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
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

public class AppsActivity extends Activity {

    private static class AppItem {
        String label;
        String pkg;
        Drawable icon;
        ApplicationInfo info;
    }

    private SharedPreferences sp;
    private final List<AppItem> all = new ArrayList<>();
    private final List<AppItem> shown = new ArrayList<>();
    private AppAdapter adapter;
    private String query = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        sp = Store.config(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        // top bar
        LinearLayout top = Ui.row(this);
        top.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 16), 0);
        FrameLayout back = new FrameLayout(this);
        Ui.ripple(back);
        back.addView(Ui.icon(this, R.drawable.ic_arrow_back, Ui.TEXT, 24),
                new FrameLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24), Gravity.CENTER));
        back.setOnClickListener(v -> finish());
        top.addView(back, new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
        TextView title = Ui.text(this, "Choose apps", 20, Ui.TEXT, true);
        title.setPadding(Ui.dp(this, 8), 0, 0, 0);
        top.addView(title);
        root.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 56)));

        // search
        EditText search = new EditText(this);
        search.setHint("Search apps");
        search.setHintTextColor(Ui.SUB);
        search.setTextColor(Ui.TEXT);
        search.setSingleLine(true);
        search.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 12));
        search.setBackground(Ui.round(this, Ui.CARD, 14));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                query = s.toString().trim().toLowerCase(Locale.ROOT);
                applyFilter();
            }
        });
        LinearLayout.LayoutParams sp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp2.setMargins(Ui.dp(this, 16), 0, Ui.dp(this, 16), Ui.dp(this, 8));
        root.addView(search, sp2);

        ListView list = new ListView(this);
        list.setDivider(null);
        list.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), 0);
        list.setClipToPadding(false);
        adapter = new AppAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> showDialog(shown.get(pos)));
        root.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        loadApps();
    }

    private void loadApps() {
        new Thread(() -> {
            PackageManager pm = getPackageManager();
            List<AppItem> out = new ArrayList<>();
            for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
                if (ai.packageName.equals(getPackageName())) continue;
                if (pm.getLaunchIntentForPackage(ai.packageName) == null) continue;
                AppItem it = new AppItem();
                it.info = ai;
                it.pkg = ai.packageName;
                it.label = String.valueOf(pm.getApplicationLabel(ai));
                out.add(it);
            }
            Collections.sort(out, (a, b) -> a.label.compareToIgnoreCase(b.label));
            runOnUiThread(() -> {
                all.clear();
                all.addAll(out);
                applyFilter();
            });
        }).start();
    }

    private void applyFilter() {
        shown.clear();
        for (AppItem it : all) {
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
        return s;
    }

    private void showDialog(final AppItem item) {
        final String pkg = item.pkg;

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 24), Ui.dp(this, 12), Ui.dp(this, 24), 0);

        final Switch enable = new Switch(this);
        enable.setText("Unlock this app");
        enable.setChecked(sp.getBoolean(Config.en(pkg), false));
        box.addView(enable);

        box.addView(label("Target FPS"));
        final Spinner fpsSp = new Spinner(this);
        List<String> fpsLabels = new ArrayList<>();
        int fpsSel = 0;
        int curFps = sp.getInt(Config.fps(pkg), sp.getInt(Config.DEFAULT_FPS_KEY, Config.DEFAULT_FPS));
        for (int i = 0; i < Config.FPS_OPTIONS.length; i++) {
            fpsLabels.add(Config.FPS_OPTIONS[i] + " FPS");
            if (Config.FPS_OPTIONS[i] == curFps) fpsSel = i;
        }
        fpsSp.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, fpsLabels));
        fpsSp.setSelection(fpsSel);
        box.addView(fpsSp);

        box.addView(label("Spoof device (unlocks in-game FPS options)"));
        final Spinner devSp = new Spinner(this);
        List<String> devLabels = new ArrayList<>();
        for (String[] d : Config.DEVICES) devLabels.add(d[0]);
        devSp.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, devLabels));
        int devSel = sp.getInt(Config.dev(pkg), 0);
        devSp.setSelection(devSel >= 0 && devSel < devLabels.size() ? devSel : 0);
        box.addView(devSp);

        final CheckBox rep = new CheckBox(this);
        rep.setText("Report this refresh rate to the app");
        rep.setChecked(sp.getBoolean(Config.rep(pkg), false));
        box.addView(rep);

        TextView hint = new TextView(this);
        hint.setText("The display's real maximum can't be exceeded.");
        hint.setTextSize(12);
        hint.setPadding(0, Ui.dp(this, 8), 0, 0);
        box.addView(hint);

        new AlertDialog.Builder(this)
                .setTitle(item.label)
                .setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    sp.edit()
                            .putBoolean(Config.en(pkg), enable.isChecked())
                            .putInt(Config.fps(pkg), Config.FPS_OPTIONS[fpsSp.getSelectedItemPosition()])
                            .putInt(Config.dev(pkg), devSp.getSelectedItemPosition())
                            .putBoolean(Config.rep(pkg), rep.isChecked())
                            .apply();
                    Store.app(this).edit().putBoolean("dirty", true).apply();
                    applyFilter();
                    RootUtil.softRebootDialog(this, "Apply changes",
                            "Settings saved for " + item.label + ". Soft reboot now to apply them?",
                            "Soft reboot", "Later");
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private TextView label(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(13);
        t.setPadding(0, Ui.dp(this, 14), 0, 0);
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
                row = Ui.row(AppsActivity.this);
                row.setPadding(0, Ui.dp(AppsActivity.this, 8), 0, Ui.dp(AppsActivity.this, 8));

                icon = new ImageView(AppsActivity.this);
                row.addView(icon, new LinearLayout.LayoutParams(Ui.dp(AppsActivity.this, 44), Ui.dp(AppsActivity.this, 44)));

                LinearLayout col = new LinearLayout(AppsActivity.this);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setPadding(Ui.dp(AppsActivity.this, 14), 0, 0, 0);
                name = Ui.text(AppsActivity.this, "", 16, Ui.TEXT, false);
                sub = Ui.text(AppsActivity.this, "", 12, Ui.SUB, false);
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
            if (it.icon == null) it.icon = it.info.loadIcon(getPackageManager());
            icon.setImageDrawable(it.icon);
            name.setText(it.label);
            boolean on = sp.getBoolean(Config.en(it.pkg), false);
            sub.setText(summary(it.pkg) + "  ·  " + it.pkg);
            sub.setTextColor(on ? Ui.ACCENT : Ui.SUB);
            return row;
        }
    }
}
