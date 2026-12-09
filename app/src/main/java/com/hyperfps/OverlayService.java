package com.hyperfps;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Real FPS overlay. It reads the foreground app's layer from SurfaceFlinger as root,
 * so it also works for games that render on their own. Output formats can differ between ROMs.
 */
public class OverlayService extends Service {
    static volatile boolean running;

    private static final String CHANNEL = "overlay";
    private static final Pattern FOCUS = Pattern.compile("u\\d+\\s+([\\w.]+)/");

    private final Handler ui = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private TextView tv;
    private WindowManager.LayoutParams lp;
    private volatile boolean stop;
    private volatile RootShell shell;
    private Thread worker;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "STOP".equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (running) return START_NOT_STICKY;

        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Overlay", NotificationManager.IMPORTANCE_LOW));
        PendingIntent stopIntent = PendingIntent.getService(this, 0,
                new Intent(this, OverlayService.class).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent openIntent = PendingIntent.getActivity(this, 1,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_apps)
                .setContentTitle("HyperFPS overlay is running")
                .setContentText("Tap to open, or stop it from here")
                .setContentIntent(openIntent)
                .addAction(new Notification.Action.Builder(null, "Stop", stopIntent).build())
                .setOngoing(true)
                .build();
        startForeground(1, n);

        running = true;
        stop = false;
        addOverlay();
        startWorker();
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        stop = true;
        RootShell s = shell;
        if (s != null) s.close();
        if (worker != null) worker.interrupt();
        if (tv != null && wm != null) {
            try {
                wm.removeView(tv);
            } catch (Throwable ignored) {
            }
        }
        super.onDestroy();
    }

    private void addOverlay() {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        tv = new TextView(this);
        tv.setText("FPS --");
        tv.setTextColor(0xFF7CFFB2);
        tv.setTextSize(12);
        tv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tv.setBackgroundColor(0xB0000000);
        int px = Ui.dp(this, 8);
        tv.setPadding(px, px / 2, px, px / 2);

        lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = Ui.dp(this, 16);
        lp.y = Ui.dp(this, 80);

        // drag to move
        tv.setOnTouchListener(new View.OnTouchListener() {
            int startX, startY;
            float touchX, touchY;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = lp.x;
                        startY = lp.y;
                        touchX = e.getRawX();
                        touchY = e.getRawY();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        lp.x = startX + (int) (e.getRawX() - touchX);
                        lp.y = startY + (int) (e.getRawY() - touchY);
                        try {
                            wm.updateViewLayout(tv, lp);
                        } catch (Throwable ignored) {
                        }
                        return true;
                    default:
                        return false;
                }
            }
        });

        try {
            wm.addView(tv, lp);
        } catch (Throwable t) {
            Toast.makeText(this, "Overlay permission missing", Toast.LENGTH_LONG).show();
            stopSelf();
        }
    }

    private void startWorker() {
        worker = new Thread(() -> {
            RootShell sh = RootShell.open();
            if (sh == null) {
                ui.post(() -> {
                    Toast.makeText(this, "Overlay needs root", Toast.LENGTH_LONG).show();
                    stopSelf();
                });
                return;
            }
            shell = sh;

            String fgPkg = "";
            String layer = "";
            float cpu = -1;
            float gpu = -1;
            int tick = 0;

            while (!stop) {
                try {
                    if (tick % 3 == 0) {
                        Matcher m = FOCUS.matcher(sh.exec("dumpsys window | grep -m1 mCurrentFocus"));
                        if (m.find()) {
                            String p = m.group(1);
                            if (!p.equals(fgPkg)) {
                                fgPkg = p;
                                layer = "";
                            }
                        }
                        if (layer.isEmpty() && !fgPkg.isEmpty()) layer = pickLayer(sh, fgPkg);
                    }
                    if (tick % 2 == 0) {
                        float[] t = RootUtil.readTemps(sh);
                        cpu = t[0];
                        gpu = t[1];
                    }

                    float fps = layer.isEmpty() ? -1f : measure(sh, layer);
                    if (fps < 0f) layer = "";

                    final String text = buildText(fps, cpu, gpu);
                    ui.post(() -> {
                        if (tv != null) tv.setText(text);
                    });
                } catch (Throwable ignored) {
                }
                tick++;
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException e) {
                    break;
                }
            }
            sh.close();
        });
        worker.start();
    }

    private String buildText(float fps, float cpu, float gpu) {
        StringBuilder sb = new StringBuilder();
        sb.append(fps < 0f ? "FPS --" : String.format(Locale.US, "FPS %d", Math.round(fps)));
        sb.append("\nCPU ").append(cpu < 0f ? "--" : String.format(Locale.US, "%.0f°", cpu));
        sb.append("  GPU ").append(gpu < 0f ? "--" : String.format(Locale.US, "%.0f°", gpu));
        Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b != null) {
            int t = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
            int l = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            sb.append("\nBAT ").append(l < 0 ? "--" : l + "%");
            if (t > 0) sb.append(String.format(Locale.US, "  %.1f°", t / 10f));
        }
        return sb.toString();
    }

    /** Picks the SurfaceFlinger layer that belongs to the foreground app. Games usually draw into a SurfaceView. */
    private static String pickLayer(RootShell sh, String pkg) {
        String best = "";
        int bestScore = -1;
        for (String raw : sh.exec("dumpsys SurfaceFlinger --list").split("\n")) {
            String line = raw.trim();
            if (line.isEmpty() || !line.contains(pkg)) continue;
            if (line.startsWith("Background for") || line.startsWith("Bounds for") || line.startsWith("Task=")) continue;
            int score = 1;
            if (line.contains(pkg + "/")) score = 2;
            if (line.contains("SurfaceView")) score = 3;
            if (score > bestScore) {
                bestScore = score;
                best = line;
            }
        }
        return best;
    }

    /** Frames per second of a layer from `dumpsys SurfaceFlinger --latency`. Returns -1 if it can't be read. */
    private static float measure(RootShell sh, String layer) {
        String out = sh.exec("dumpsys SurfaceFlinger --latency '" + layer.replace("'", "'\\''") + "'");
        String[] lines = out.split("\n");
        if (lines.length < 2) return -1f;

        long[] ts = new long[lines.length];
        int n = 0;
        for (int i = 1; i < lines.length; i++) {
            String[] c = lines[i].trim().split("\\s+");
            if (c.length < 3) continue;
            try {
                long v = Long.parseLong(c[1]);
                if (v > 0 && v < Long.MAX_VALUE / 2) ts[n++] = v;
            } catch (NumberFormatException ignored) {
            }
        }
        if (n < 2) return n == 0 ? -1f : 0f;

        long max = 0;
        long min = Long.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            max = Math.max(max, ts[i]);
            min = Math.min(min, ts[i]);
        }
        // nothing new for 2 seconds: the screen is static
        if (System.nanoTime() - max > 2_000_000_000L) return 0f;

        long cutoff = max - 1_000_000_000L;
        int count = 0;
        for (int i = 0; i < n; i++) if (ts[i] > cutoff) count++;
        if (count >= n) {
            long span = max - min;
            return span <= 0 ? 0f : (n - 1) * 1e9f / span;
        }
        return count;
    }
}
