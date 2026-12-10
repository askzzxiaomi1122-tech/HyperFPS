package com.hyperfps;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

/**
 * Receives status broadcasts from hooked apps: stores the last applied FPS per app,
 * and optionally posts a notification when a limit kicks in or ends.
 */
public class StatusReceiver extends BroadcastReceiver {
    private static final String CHANNEL = "limits";

    @Override
    public void onReceive(Context c, Intent i) {
        String pkg = i.getStringExtra("pkg");
        if (pkg == null || pkg.length() > 200) return;
        float fps = i.getFloatExtra("fps", 0f);
        String reason = i.getStringExtra("reason");
        boolean notify = i.getBooleanExtra("notify", false);

        String safeReason = reason == null ? "" : reason.replace("|", "/");
        Store.app(c).edit().putString("st." + pkg,
                Math.round(fps) + "|" + System.currentTimeMillis() + "|" + safeReason).apply();

        if (notify && Store.config(c).getBoolean(Config.NOTIFY_EN, false)) {
            post(c, pkg, Math.round(fps), reason == null ? "" : reason);
        }
    }

    private void post(Context c, String pkg, int fps, String reason) {
        try {
            String label = pkg;
            try {
                PackageManager pm = c.getPackageManager();
                label = String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
            } catch (PackageManager.NameNotFoundException ignored) {
            }
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "FPS limits", NotificationManager.IMPORTANCE_LOW));
            String text = label + ": " + fps + " FPS" + (reason.isEmpty() ? "" : " (" + reason + ")");
            Notification n = new Notification.Builder(c, CHANNEL)
                    .setSmallIcon(R.drawable.ic_apps)
                    .setContentTitle("HyperFPS")
                    .setContentText(text)
                    .setAutoCancel(true)
                    .build();
            nm.notify(pkg.hashCode(), n);
        } catch (Throwable ignored) {
        }
    }
}
