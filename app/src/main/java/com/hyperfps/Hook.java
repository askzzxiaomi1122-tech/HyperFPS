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
        final float target;
        final boolean thermalOn;
        final int limit;
        final boolean lowBatOn;
        final int lowLevel;
        volatile boolean hot;
        volatile boolean lowBat;
        volatile WeakReference<Activity> current;
        boolean registered;

        State(float target, boolean thermalOn, int limit, boolean lowBatOn, int lowLevel) {
            this.target = target;
            this.thermalOn = thermalOn;
            this.limit = limit;
            this.lowBatOn = lowBatOn;
            this.lowLevel = lowLevel;
        }

        /** FPS to enforce right now. */
        float eff() {
            return ((thermalOn && hot) || (lowBatOn && lowBat)) ? 60f : target;
        }

        /** Re-evaluates hot / low-battery from a battery intent. Returns true if the effective state changed. */
        boolean update(Intent i) {
            if (i == null) return false;
            boolean oldHot = hot;
            boolean oldLow = lowBat;

            if (thermalOn) {
                int tenths = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
                if (tenths > 0) {
                    float c = tenths / 10f;
                    if (!hot && c >= limit) hot = true;
                    else if (hot && c <= limit - 2) hot = false;
                }
            }
            if (lowBatOn) {
                int lvl = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                boolean charging = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
                if (lvl >= 0 && scale > 0) {
                    lowBat = !charging && (lvl * 100 / scale) <= lowLevel;
                }
            }

            boolean changed = oldHot != hot || oldLow != lowBat;
            if (changed) {
                XposedBridge.log("HyperFPS: hot=" + hot + " lowBat=" + lowBat + " -> " + eff() + " fps");
            }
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
                        if (act != null) {
                            act.runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    applyToWindow(act, self.eff());
                                }
                            });
                        }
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
        final boolean thermalOn = prefs.getBoolean(Config.THERMAL_EN, false);
        final int limit = prefs.getInt(Config.THERMAL_LIMIT, Config.LIMIT_DEFAULT);
        final boolean lowBatOn = prefs.getBoolean(Config.LOWBAT_EN, false);
        final int lowLevel = prefs.getInt(Config.LOWBAT_LEVEL, Config.LOWBAT_DEFAULT);
        final State s = new State(fps, thermalOn, limit, lowBatOn, lowLevel);

        XposedBridge.log("HyperFPS: " + pkg + " -> " + fps + " fps, device=" + dev
                + ", report=" + rep + ", overlay=" + overlay
                + ", thermal=" + thermalOn + "@" + limit
                + ", lowbat=" + lowBatOn + "@" + lowLevel);

        // 1) Device spoof, so games unlock their own high-FPS options.
        if (dev > 0 && dev < Config.DEVICES.length) {
            String[] d = Config.DEVICES[dev];
            setBuild("MANUFACTURER", d[1]);
            setBuild("BRAND", d[2]);
            setBuild("MODEL", d[3]);
            setBuild("DEVICE", d[4]);
            setBuild("PRODUCT", d[5]);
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
