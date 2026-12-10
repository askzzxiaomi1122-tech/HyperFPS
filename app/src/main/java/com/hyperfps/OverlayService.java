package com.hyperfps;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Game monitor. One root polling loop that drives:
 * the on-screen FPS overlay (with an optional quick-controls panel), session recording
 * for unlocked apps, and Game DND. Output formats of dumpsys can differ between ROMs.
 */
public class OverlayService extends Service {
    static volatile boolean running;

    private static final String CHANNEL = "overlay";
    private static final Pattern FOCUS = Pattern.compile("u\\d+\\s+([\\w.]+)/");
    private static final int[] HZ = {0, 60, 90, 120, 144, 165};
    private static final int WHITE = 0xFFFFFFFF;
    private static final int MUTED = 0xFFB8C0D0;
    private static final int GREEN = 0xFF7CFFB2;
    private static final int ACCENT = 0xFF5B8CFF;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private LinearLayout box;
    private TextView stats;
    private LinearLayout panel;
    private final TextView[] hzChips = new TextView[HZ.length];
    private TextView perfBtn;
    private TextView dndBtn;
    private WindowManager.LayoutParams lp;
    private volatile boolean stop;
    private volatile RootShell shell;
    private Thread worker;
    private int selectedHz = -1;

    // worker-thread state
    private Sessions.Rec rec;
    private long lastTracked;
    private boolean dndActive;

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
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Game monitor", NotificationManager.IMPORTANCE_LOW));
        PendingIntent stopIntent = PendingIntent.getService(this, 0,
                new Intent(this, OverlayService.class).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent openIntent = PendingIntent.getActivity(this, 1,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_apps)
                .setContentTitle("HyperFPS game monitor is running")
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
        if (worker != null) worker.interrupt();
        if (box != null && wm != null) {
            try {
                wm.removeView(box);
            } catch (Throwable ignored) {
            }
        }
        // The worker's cleanup closes the shell. If it never got that far, close it here.
        if (worker == null && s != null) s.close();
        super.onDestroy();
    }

    // ------------------------------------------------------------------ overlay window

    private TextView chip(String label) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(WHITE);
        t.setTextSize(12);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(this, 10), Ui.dp(this, 7), Ui.dp(this, 10), Ui.dp(this, 7));
        t.setBackground(Ui.round(this, 0x26FFFFFF, 12));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p.setMargins(Ui.dp(this, 2), 0, Ui.dp(this, 2), 0);
        t.setLayoutParams(p);
        return t;
    }

    private void paintChip(TextView t, boolean on) {
        t.setBackground(Ui.round(this, on ? ACCENT : 0x26FFFFFF, 12));
    }

    private void addOverlay() {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        SharedPreferences ap = Store.app(this);

        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 8);
        box.setPadding(pad, pad / 2, pad, pad / 2);
        box.setBackground(new GlassDrawable(this, 14, 0xD0151B2B, 0xC00E121E, false));

        stats = new TextView(this);
        stats.setText("FPS --");
        stats.setTextColor(GREEN);
        stats.setTextSize(12);
        stats.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        box.addView(stats);

        // quick controls, hidden until you tap the stats
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setVisibility(View.GONE);
        panel.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 4));

        TextView l1 = new TextView(this);
        l1.setText("Refresh rate (live, all apps)");
        l1.setTextColor(MUTED);
        l1.setTextSize(11);
        panel.addView(l1);

        LinearLayout hzRow = new LinearLayout(this);
        hzRow.setOrientation(LinearLayout.HORIZONTAL);
        hzRow.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 6));
        selectedHz = Math.min(ap.getInt("lock", 0), HZ.length - 1);
        for (int i = 0; i < HZ.length; i++) {
            final int idx = i;
            TextView c = chip(HZ[i] == 0 ? "Auto" : String.valueOf(HZ[i]));
            paintChip(c, i == selectedHz);
            c.setOnClickListener(v -> setHz(idx));
            hzChips[i] = c;
            hzRow.addView(c);
        }
        panel.addView(hzRow);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        TextView boost = chip("Boost");
        boost.setOnClickListener(v -> new Thread(() -> {
            RootUtil.Result r = RootUtil.boost();
            toast(r.code == 0 ? "Boost done" : "Boost failed");
        }).start());
        actions.addView(boost);

        perfBtn = chip("");
        updatePerfBtn();
        perfBtn.setOnClickListener(v -> togglePerf());
        actions.addView(perfBtn);

        dndBtn = chip("");
        updateDndBtn();
        dndBtn.setOnClickListener(v -> {
            SharedPreferences a = Store.app(this);
            a.edit().putBoolean("mon_dnd", !a.getBoolean("mon_dnd", false)).apply();
            updateDndBtn();
        });
        actions.addView(dndBtn);

        TextView hide = chip("Hide");
        hide.setOnClickListener(v -> panel.setVisibility(View.GONE));
        actions.addView(hide);
        panel.addView(actions);
        box.addView(panel);

        lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = Ui.dp(this, 16);
        lp.y = Ui.dp(this, 80);

        // drag to move, tap the stats to open or close the panel
        final int slop = ViewConfiguration.get(this).getScaledTouchSlop();
        box.setOnTouchListener(new View.OnTouchListener() {
            int startX, startY;
            float touchX, touchY;
            boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = lp.x;
                        startY = lp.y;
                        touchX = e.getRawX();
                        touchY = e.getRawY();
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - touchX;
                        float dy = e.getRawY() - touchY;
                        if (!moved && Math.abs(dx) < slop && Math.abs(dy) < slop) return true;
                        moved = true;
                        lp.x = startX + (int) dx;
                        lp.y = startY + (int) dy;
                        try {
                            wm.updateViewLayout(box, lp);
                        } catch (Throwable ignored) {
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!moved && e.getY() <= stats.getBottom() + box.getPaddingTop()
                                && Store.app(OverlayService.this).getBoolean("mon_panel", true)) {
                            panel.setVisibility(panel.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
                        }
                        return true;
                    default:
                        return false;
                }
            }
        });

        try {
            wm.addView(box, lp);
        } catch (Throwable t) {
            Toast.makeText(this, "Overlay permission missing", Toast.LENGTH_LONG).show();
            stopSelf();
        }
    }

    private void toast(final String s) {
        ui.post(() -> Toast.makeText(this, s, Toast.LENGTH_SHORT).show());
    }

    private void setHz(final int idx) {
        selectedHz = idx;
        Store.app(this).edit().putInt("lock", idx).apply();
        for (int i = 0; i < hzChips.length; i++) paintChip(hzChips[i], i == idx);
        new Thread(() -> {
            RootUtil.Result r = RootUtil.lockRefresh(HZ[idx]);
            toast(r.code != 0 ? "Failed. Is root granted?" : (HZ[idx] == 0 ? "Refresh rate: Auto" : "Locked to " + HZ[idx] + " Hz"));
        }).start();
    }

    private void updatePerfBtn() {
        boolean on = Store.app(this).getBoolean("perf_state", false);
        perfBtn.setText(on ? "Perf on" : "Perf off");
        paintChip(perfBtn, on);
    }

    private void updateDndBtn() {
        boolean on = Store.app(this).getBoolean("mon_dnd", false);
        dndBtn.setText(on ? "DND on" : "DND off");
        paintChip(dndBtn, on);
    }

    private void togglePerf() {
        final SharedPreferences ap = Store.app(this);
        final boolean on = !ap.getBoolean("perf_state", false);
        final String cmd = ap.getString(on ? "perf_on" : "perf_off", "").trim();
        if (cmd.isEmpty()) {
            toast("Set the performance commands in HyperFPS first");
            return;
        }
        new Thread(() -> {
            final RootUtil.Result r = RootUtil.su(cmd);
            ui.post(() -> {
                if (r.code == 0) {
                    ap.edit().putBoolean("perf_state", on).apply();
                    updatePerfBtn();
                } else {
                    Toast.makeText(this, "Command failed (exit " + r.code + ")", Toast.LENGTH_SHORT).show();
                }
            });
        }).start();
    }

    // ------------------------------------------------------------------ worker loop

    private void startWorker() {
        worker = new Thread(() -> {
            RootShell sh = RootShell.open();
            if (sh == null) {
                ui.post(() -> {
                    Toast.makeText(this, "Game monitor needs root", Toast.LENGTH_LONG).show();
                    stopSelf();
                });
                return;
            }
            shell = sh;

            // clean up a Do Not Disturb that an earlier run left on
            if (Store.app(this).getBoolean("dnd_on", false)) leaveDnd(sh);

            SharedPreferences ap = Store.app(this);
            SharedPreferences cfg = Store.config(this);
            String fgPkg = "";
            String layer = "";
            float cpu = -1;
            float gpu = -1;
            int tick = 0;

            try {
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

                        Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                        int batTenths = b == null ? -1 : b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
                        int batLevel = -1;
                        if (b != null) {
                            int l = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                            int s = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                            if (l >= 0 && s > 0) batLevel = l * 100 / s;
                        }

                        boolean tracked = !fgPkg.isEmpty() && cfg.getBoolean(Config.en(fgPkg), false);
                        long now = System.currentTimeMillis();
                        if (tracked) lastTracked = now;

                        // session recording
                        if (ap.getBoolean("mon_record", true)) {
                            if (tracked) {
                                if (rec != null && !rec.pkg.equals(fgPkg)) finishSession(batLevel);
                                if (rec == null) rec = new Sessions.Rec(fgPkg, batLevel);
                                if (fps > 0f) {
                                    float hot = Math.max(cpu, gpu);
                                    if (hot <= 0f && batTenths > 0) hot = batTenths / 10f;
                                    rec.add(fps, Math.max(hot, 0f));
                                }
                            } else if (rec != null && now - lastTracked > 20000) {
                                finishSession(batLevel);
                            }
                        } else if (rec != null) {
                            finishSession(batLevel);
                        }

                        // Game DND
                        boolean wantDnd = ap.getBoolean("mon_dnd", false);
                        if (wantDnd && tracked && !dndActive) enterDnd(sh);
                        else if (dndActive && (!wantDnd || (!tracked && now - lastTracked > 8000))) leaveDnd(sh);

                        final String text = buildText(fps, cpu, gpu, batLevel, batTenths);
                        final boolean show = ap.getBoolean("mon_overlay", true);
                        ui.post(() -> {
                            if (box == null) return;
                            stats.setText(text);
                            box.setVisibility(show ? View.VISIBLE : View.GONE);
                        });

                        if (tick % 30 == 0) HyperWidget.refresh(this);
                    } catch (Throwable ignored) {
                    }
                    tick++;
                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException e) {
                        break;
                    }
                }
            } finally {
                try {
                    finishSession(-1);
                    if (dndActive) leaveDnd(sh);
                } catch (Throwable ignored) {
                }
                sh.close();
            }
        });
        worker.start();
    }

    private void finishSession(int batNow) {
        Sessions.Rec r = rec;
        rec = null;
        if (r == null) return;
        String label = r.pkg;
        try {
            PackageManager pm = getPackageManager();
            label = String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(r.pkg, 0)));
        } catch (Throwable ignored) {
        }
        Sessions.S s = r.finish(label, batNow);
        if (s != null) Sessions.add(this, s);
    }

    // ------------------------------------------------------------------ Game DND

    /** Turns on "Priority only" unless the user already has some Do Not Disturb mode active. */
    private void enterDnd(RootShell sh) {
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm.getCurrentInterruptionFilter() != NotificationManager.INTERRUPTION_FILTER_ALL) return;
            Store.app(this).edit().putBoolean("dnd_on", true).commit();
            if (nm.isNotificationPolicyAccessGranted()) {
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY);
            } else {
                sh.exec("cmd notification set_dnd priority || settings put global zen_mode 1");
            }
            dndActive = true;
        } catch (Throwable ignored) {
        }
    }

    private void leaveDnd(RootShell sh) {
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm.isNotificationPolicyAccessGranted()) {
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL);
            } else {
                sh.exec("cmd notification set_dnd off || settings put global zen_mode 0");
            }
        } catch (Throwable ignored) {
        }
        Store.app(this).edit().putBoolean("dnd_on", false).commit();
        dndActive = false;
    }

    /** Used by the app when the service is gone but Do Not Disturb was left on. Blocks, so call it off the main thread. */
    static void restoreDnd(Context c) {
        try {
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            if (nm.isNotificationPolicyAccessGranted()) {
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL);
            } else {
                RootUtil.su("cmd notification set_dnd off || settings put global zen_mode 0");
            }
        } catch (Throwable ignored) {
        }
        Store.app(c).edit().putBoolean("dnd_on", false).commit();
    }

    // ------------------------------------------------------------------ measuring

    private String buildText(float fps, float cpu, float gpu, int level, int tenths) {
        StringBuilder sb = new StringBuilder();
        sb.append(fps < 0f ? "FPS --" : String.format(Locale.US, "FPS %d", Math.round(fps)));
        if (rec != null) sb.append("  ●");
        sb.append("\nCPU ").append(cpu < 0f ? "--" : String.format(Locale.US, "%.0f°", cpu));
        sb.append("  GPU ").append(gpu < 0f ? "--" : String.format(Locale.US, "%.0f°", gpu));
        sb.append("\nBAT ").append(level < 0 ? "--" : level + "%");
        if (tenths > 0) sb.append(String.format(Locale.US, "  %.1f°", tenths / 10f));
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
