package com.hyperfps;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Typeface;
import android.os.BatteryManager;
import android.os.Build;
import android.view.Choreographer;
import android.view.Display;
import android.view.Gravity;
import android.view.Surface;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;

public class Hook implements IXposedHookLoadPackage {

    private static final String OVERLAY_TAG = "hyperfps_overlay";

    /** Per-process state for the app being hooked. */
    private static class State {
        final String pkg;
        final float target;
        final boolean thermalOn;
        final boolean gradual;
        final int limit;
        final boolean lowBatOn;
        final int lowLevel;
        final boolean ignoreCharge;
        final boolean notify;
        final boolean smart;

        /** 0 = normal, 1 = warm (capped to 90), 2 = hot (capped to 60). */
        volatile int stage;
        volatile boolean lowBat;
        volatile boolean charging;
        volatile float tempC = -1f;
        volatile int level = -1;
        volatile WeakReference<Activity> current;
        boolean registered;

        State(String pkg, float target, boolean thermalOn, boolean gradual, int limit,
              boolean lowBatOn, int lowLevel, boolean ignoreCharge, boolean notify, boolean smart) {
            this.pkg = pkg;
            this.target = target;
            this.thermalOn = thermalOn;
            this.gradual = gradual;
            this.limit = limit;
            this.lowBatOn = lowBatOn;
            this.lowLevel = lowLevel;
            this.ignoreCharge = ignoreCharge;
            this.notify = notify;
            this.smart = smart;
        }

        /** FPS to enforce right now. */
        float eff() {
            float f = target;
            if (smart) f = Math.min(f, Config.smartCap(charging, level, lowLevel));
            if (ignoreCharge && charging) return f;
            if (lowBatOn && lowBat) f = Math.min(f, 60f);
            if (thermalOn) {
                if (stage == 2) f = Math.min(f, 60f);
                else if (stage == 1) f = Math.min(f, 90f);
            }
            return f;
        }

        String reason() {
            if (ignoreCharge && charging) return smart ? "Smart: Performance, charging" : "charging";
            StringBuilder sb = new StringBuilder();
            if (smart) sb.append("Smart: ").append(Config.smartName(charging, level, lowLevel));
            if (thermalOn && stage > 0) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(String.format(Locale.US, "hot %.1f°C", tempC));
            }
            if (!smart && lowBatOn && lowBat) {
                if (sb.length() > 0) sb.append(", ");
                sb.append("battery ").append(level).append("%");
            }
            return sb.length() == 0 ? "normal" : sb.toString();
        }

        /** Re-evaluates the limits from a battery intent. Returns true if the effective FPS changed. */
        boolean update(Intent i) {
            if (i == null) return false;
            float before = eff();

            charging = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
            int lvl = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            if (lvl >= 0 && scale > 0) level = lvl * 100 / scale;
            int tenths = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);

            if (thermalOn && tenths > 0) {
                float c = tenths / 10f;
                tempC = c;
                float hotAt = limit;
                float warmAt = limit - 3;
                if (stage == 2 && c > hotAt - 2) {
                    // stay hot until it cools down a little (hysteresis)
                } else if (c >= hotAt) {
                    stage = 2;
                } else if (gradual && stage >= 1 && c >= warmAt - 2) {
                    stage = 1;
                } else if (gradual && c >= warmAt) {
                    stage = 1;
                } else {
                    stage = 0;
                }
            }
            if (lowBatOn && level >= 0) lowBat = !charging && level <= lowLevel;

            boolean changed = before != eff();
            if (changed) XposedBridge.log("HyperFPS: " + pkg + " -> " + eff() + " fps (" + reason() + ")");
            return changed;
        }

        void watchBattery(Activity a) {
            try {
                Intent sticky = a.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                update(sticky);
                if (registered) return;
                registered = true;
                final State self = this;
                a.getApplicationContext().registerReceiver(new BroadcastReceiver() {
                    @Override
                    public void onReceive(Context c, Intent i) {
                        if (!self.update(i)) return;
                        WeakReference<Activity> ref = self.current;
                        final Activity act = ref == null ? null : ref.get();
                        if (act == null) return;
                        act.runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                applyToWindow(act, self.eff());
                                sendStatus(act, self.pkg, self.eff(), self.reason(), self.notify);
                            }
                        });
                    }
                }, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            } catch (Throwable t) {
                XposedBridge.log(t);
            }
        }
    }

    @Override
    public void handleLoadPackage(LoadPackageParam lpp) {
        final String pkg = lpp.packageName;

        // Let the UI know the module is active.
        if (Config.PKG.equals(pkg)) {
            try {
                XposedHelpers.findAndHookMethod(Config.PKG + ".MainActivity", lpp.classLoader,
                        "isActive", XC_MethodReplacement.returnConstant(true));
            } catch (Throwable t) {
                XposedBridge.log(t);
            }
            return;
        }

        XSharedPreferences prefs = new XSharedPreferences(Config.PKG, Config.PREFS);
        prefs.makeWorldReadable();
        prefs.reload();

        if (!prefs.getBoolean(Config.MASTER_EN, true)) return;
        if (!prefs.getBoolean(Config.en(pkg), false)) return;

        final int fps = prefs.getInt(Config.fps(pkg), Config.DEFAULT_FPS);
        final int dev = prefs.getInt(Config.dev(pkg), 0);
        final boolean rep = prefs.getBoolean(Config.rep(pkg), false);
        final boolean overlay = prefs.getBoolean(Config.ov(pkg), false);

        final boolean smart = prefs.getBoolean(Config.SMART_EN, false);
        final boolean thermalOn = prefs.getBoolean(Config.THERMAL_EN, false) || smart;
        int limit = prefs.getInt(Config.tl(pkg), 0);
        if (limit <= 0) limit = prefs.getInt(Config.THERMAL_LIMIT, Config.LIMIT_DEFAULT);
        final boolean gradual = prefs.getBoolean(Config.GRADUAL_EN, false) || smart;

        final boolean lowBatOn = prefs.getBoolean(Config.LOWBAT_EN, false) || smart;
        int lowLevel = prefs.getInt(Config.bl(pkg), 0);
        if (lowLevel <= 0) lowLevel = prefs.getInt(Config.LOWBAT_LEVEL, Config.LOWBAT_DEFAULT);

        final boolean ignoreCharge = prefs.getBoolean(Config.IGNORE_CHARGE, false) || smart;
        final boolean notify = prefs.getBoolean(Config.NOTIFY_EN, false);

        final State s = new State(pkg, fps, thermalOn, gradual, limit, lowBatOn, lowLevel, ignoreCharge, notify, smart);

        XposedBridge.log("HyperFPS: " + pkg + " -> " + fps + " fps, device=" + dev
                + ", report=" + rep + ", overlay=" + overlay
                + ", thermal=" + thermalOn + "@" + limit + (gradual ? " gradual" : "")
                + ", lowbat=" + lowBatOn + "@" + lowLevel + (smart ? ", smart" : ""));

        // 1) Device spoof, so games unlock their own high-FPS options.
        String[] d = null;
        if (dev > 0 && dev < Config.DEVICES.length) {
            d = Config.DEVICES[dev];
        } else if (dev == Config.customIndex()) {
            d = new String[]{"Custom",
                    prefs.getString(Config.CUSTOM_KEYS[0], ""),
                    prefs.getString(Config.CUSTOM_KEYS[1], ""),
                    prefs.getString(Config.CUSTOM_KEYS[2], ""),
                    prefs.getString(Config.CUSTOM_KEYS[3], ""),
                    prefs.getString(Config.CUSTOM_KEYS[4], ""),
                    prefs.getString(Config.CUSTOM_KEYS[5], ""),
                    ""};
        }
        if (d != null) {
            setBuild("MANUFACTURER", d[1]);
            setBuild("BRAND", d[2]);
            setBuild("MODEL", d[3]);
            setBuild("DEVICE", d[4]);
            setBuild("PRODUCT", d[5]);
            setBuild("SOC_MODEL", d[6]);
            setBuild("HARDWARE", d[7]);
        }

        // 2) Window level: ask the system for this refresh rate / display mode.
        try {
            XposedBridge.hookAllMethods(Activity.class, "onResume", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    Activity a = (Activity) param.thisObject;
                    s.current = new WeakReference<>(a);
                    if (s.thermalOn || s.lowBatOn) s.watchBattery(a);
                    applyToWindow(a, s.eff());
                    sendStatus(a, s.pkg, s.eff(), s.reason(), false);
                    if (overlay) addOverlay(a);
                }
            });
        } catch (Throwable t) {
            XposedBridge.log(t);
        }

        // 3) Surface level: override any frame rate the app tries to set.
        XC_MethodHook frameRateHook = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                for (int i = 0; i < param.args.length; i++) {
                    if (param.args[i] instanceof Float) {
                        param.args[i] = s.eff();
                        break;
                    }
                }
            }
        };
        try {
            XposedBridge.hookAllMethods(Surface.class, "setFrameRate", frameRateHook);
            Class<?> tx = XposedHelpers.findClassIfExists("android.view.SurfaceControl$Transaction", lpp.classLoader);
            if (tx != null) XposedBridge.hookAllMethods(tx, "setFrameRate", frameRateHook);
        } catch (Throwable t) {
            XposedBridge.log(t);
        }

        // 4) Optional: make the app believe the display runs at this rate.
        if (rep) {
            try {
                XposedBridge.hookAllMethods(Display.class, "getRefreshRate", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        param.setResult(s.eff());
                    }
                });
                XposedBridge.hookAllMethods(Display.class, "getSupportedRefreshRates", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        List<Float> list = new ArrayList<>();
                        for (int r : Config.FPS_OPTIONS) if (r <= fps) list.add((float) r);
                        float[] out = new float[list.size()];
                        for (int i = 0; i < out.length; i++) out[i] = list.get(i);
                        param.setResult(out);
                    }
                });
            } catch (Throwable t) {
                XposedBridge.log(t);
            }
        }
    }

    private static void setBuild(String field, String value) {
        if (value == null || value.isEmpty()) return;
        try {
            XposedHelpers.setStaticObjectField(Build.class, field, value);
        } catch (Throwable t) {
            // e.g. SOC_MODEL doesn't exist on older Android
            XposedBridge.log("HyperFPS: can't set Build." + field);
        }
    }

    /** Tells the HyperFPS app what was applied, for the per-app status and the limit notifications. */
    private static void sendStatus(Context c, String pkg, float fps, String reason, boolean notify) {
        try {
            Intent i = new Intent("com.hyperfps.STATUS");
            i.setClassName(Config.PKG, Config.PKG + ".StatusReceiver");
            i.addFlags(0x00000020); // FLAG_INCLUDE_STOPPED_PACKAGES
            i.putExtra("pkg", pkg);
            i.putExtra("fps", fps);
            i.putExtra("reason", reason == null ? "" : reason);
            i.putExtra("notify", notify);
            c.sendBroadcast(i);
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    @SuppressWarnings("deprecation")
    private static void applyToWindow(Activity activity, float fps) {
        try {
            Window w = activity.getWindow();
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.preferredRefreshRate = fps;

            Display d = activity.getWindowManager().getDefaultDisplay();
            Display.Mode cur = d.getMode();
            Display.Mode best = null;
            float bestDiff = Float.MAX_VALUE;
            for (Display.Mode m : d.getSupportedModes()) {
                if (m.getPhysicalWidth() != cur.getPhysicalWidth()
                        || m.getPhysicalHeight() != cur.getPhysicalHeight()) continue;
                float diff = Math.abs(m.getRefreshRate() - fps);
                if (diff < bestDiff) {
                    bestDiff = diff;
                    best = m;
                }
            }
            if (best != null) lp.preferredDisplayModeId = best.getModeId();
            w.setAttributes(lp);
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    /**
     * Small on-screen counter. It counts frames of the app's own UI pipeline (Choreographer),
     * so it follows the refresh rate the app is really being driven at.
     */
    private static void addOverlay(Activity a) {
        try {
            final ViewGroup decor = (ViewGroup) a.getWindow().getDecorView();
            if (decor.findViewWithTag(OVERLAY_TAG) != null) return;

            float density = a.getResources().getDisplayMetrics().density;
            final TextView tv = new TextView(a);
            tv.setTag(OVERLAY_TAG);
            tv.setText("FPS --");
            tv.setTextColor(0xFF7CFFB2);
            tv.setTextSize(12);
            tv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            tv.setBackgroundColor(0x99000000);
            int px = (int) (6 * density);
            tv.setPadding(px, px / 2, px, px / 2);
            tv.setClickable(false);
            tv.setFocusable(false);

            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP | Gravity.START);
            lp.setMargins((int) (24 * density), (int) (24 * density), 0, 0);
            decor.addView(tv, lp);

            Choreographer.getInstance().postFrameCallback(new Choreographer.FrameCallback() {
                long start = 0;
                int frames = 0;

                @Override
                public void doFrame(long frameTimeNanos) {
                    if (!tv.isAttachedToWindow()) return;
                    if (start == 0) start = frameTimeNanos;
                    frames++;
                    long d = frameTimeNanos - start;
                    if (d >= 500000000L) {
                        tv.setText("FPS " + Math.round(frames * 1e9f / d));
                        start = frameTimeNanos;
                        frames = 0;
                    }
                    Choreographer.getInstance().postFrameCallback(this);
                }
            });
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }
}
