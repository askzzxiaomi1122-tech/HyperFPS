package com.hyperfps;

/** Keys and presets shared by the UI app and the Xposed hook. */
public final class Config {
    private Config() {}

    public static final String PKG = "com.hyperfps";
    public static final String PREFS = "config";

    public static final String TELEGRAM_URL = "https://t.me/askzzhypermodule";

    // Global keys (must NOT end with ".en", that suffix is reserved for per-app keys)
    public static final String MASTER_EN = "master_enabled";
    public static final String THERMAL_EN = "thermal_enabled";
    public static final String THERMAL_LIMIT = "thermal_limit";
    public static final String LOWBAT_EN = "lowbat_enabled";
    public static final String LOWBAT_LEVEL = "lowbat_level";
    public static final String DEFAULT_FPS_KEY = "default_fps";

    // Per-app keys
    public static String en(String pkg)  { return pkg + ".en"; }
    public static String fps(String pkg) { return pkg + ".fps"; }
    public static String dev(String pkg) { return pkg + ".dev"; }
    public static String rep(String pkg) { return pkg + ".rep"; }
    public static String ov(String pkg)  { return pkg + ".ov"; }

    public static final int DEFAULT_FPS = 120;
    public static final int[] FPS_OPTIONS = {60, 90, 120, 144, 165};

    public static final int LIMIT_DEFAULT = 42;
    public static final int LIMIT_MIN = 38;
    public static final int LIMIT_MAX = 48;

    public static final int LOWBAT_DEFAULT = 20;
    public static final int LOWBAT_MIN = 10;
    public static final int LOWBAT_MAX = 40;

    /** label, manufacturer, brand, model, device, product. Index 0 = no spoof. */
    public static final String[][] DEVICES = {
        {"No spoof", "", "", "", "", ""},
        {"ASUS ROG Phone 6", "asus", "asus", "ASUS_AI2201", "ASUS_AI2201", "WW_AI2201"},
        {"Samsung Galaxy S23 Ultra", "samsung", "samsung", "SM-S918B", "dm3q", "dm3qxxx"},
        {"Google Pixel 8 Pro", "Google", "google", "Pixel 8 Pro", "husky", "husky"},
        {"RedMagic 8 Pro", "nubia", "nubia", "NX729J", "NX729J", "NX729J-EEA"},
    };
}
