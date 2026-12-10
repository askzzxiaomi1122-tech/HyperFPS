package com.hyperfps;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.BatteryManager;
import android.widget.RemoteViews;

import java.util.Locale;

/** Home screen widget: master switch state, battery temperature and the active profile. */
public class HyperWidget extends AppWidgetProvider {
    static final String ACT_TOGGLE = "com.hyperfps.WIDGET_TOGGLE";

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        m.updateAppWidget(ids, build(c));
    }

    @Override
    public void onReceive(Context c, Intent i) {
        if (ACT_TOGGLE.equals(i.getAction())) {
            SharedPreferences sp = Store.config(c);
            boolean on = !sp.getBoolean(Config.MASTER_EN, true);
            sp.edit().putBoolean(Config.MASTER_EN, on).apply();
            // The hook reads settings when an app starts, so running apps need a restart.
            Store.app(c).edit().putBoolean("dirty", true).apply();
            refresh(c);
            return;
        }
        super.onReceive(c, i);
    }

    static void refresh(Context c) {
        try {
            AppWidgetManager m = AppWidgetManager.getInstance(c);
            int[] ids = m.getAppWidgetIds(new ComponentName(c, HyperWidget.class));
            if (ids != null && ids.length > 0) m.updateAppWidget(ids, build(c));
        } catch (Throwable ignored) {
        }
    }

    private static RemoteViews build(Context c) {
        SharedPreferences cfg = Store.config(c);
        boolean on = cfg.getBoolean(Config.MASTER_EN, true);
        RemoteViews rv = new RemoteViews(c.getPackageName(), R.layout.widget);

        rv.setTextViewText(R.id.w_state, on ? "On" : "Off");
        rv.setTextColor(R.id.w_state, on ? 0xFF4CD08A : 0xFF9AA0A6);

        String tempText = "--";
        String prof;
        Intent b = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int level = -1;
        boolean charging = false;
        if (b != null) {
            int t = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
            int l = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int s = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            if (l >= 0 && s > 0) level = l * 100 / s;
            charging = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
            if (t > 0) tempText = String.format(Locale.US, "%.1f°C", t / 10f);
            if (level >= 0) tempText += "  ·  " + level + "%";
        }
        rv.setTextViewText(R.id.w_temp, tempText);

        if (!on) {
            prof = "Paused  ·  tap to turn on";
        } else if (cfg.getBoolean(Config.SMART_EN, false)) {
            int low = cfg.getInt(Config.LOWBAT_LEVEL, Config.LOWBAT_DEFAULT);
            prof = "Smart: " + Config.smartName(charging, level, low) + "  ·  tap to turn off";
        } else {
            String[] names = {"Performance", "Balanced", "Battery"};
            int p = Store.app(c).getInt("profile", -1);
            prof = (p >= 0 && p < names.length ? names[p] : "Manual") + "  ·  tap to turn off";
        }
        rv.setTextViewText(R.id.w_prof, prof);

        Intent toggle = new Intent(c, HyperWidget.class).setAction(ACT_TOGGLE);
        rv.setOnClickPendingIntent(R.id.w_root,
                PendingIntent.getBroadcast(c, 0, toggle, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        rv.setOnClickPendingIntent(R.id.w_title,
                PendingIntent.getActivity(c, 1, new Intent(c, MainActivity.class),
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        return rv;
    }
}
