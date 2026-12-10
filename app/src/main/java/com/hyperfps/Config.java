package com.hyperfps;

/** Keys and presets shared by the UI app and the Xposed hook. */
public final class Config {
    private Config() {}

    public static final String PKG = "com.hyperfps";
    public static final String PREFS = "config";

    public static final String TELEGRAM_URL = "https://t.me/askzzhypermodule";
    public static final String REPO = "askzzxiaomi1122-tech/HyperFPS";

    // Global keys (must NOT end with ".en", that suffix is reserved for per-app keys)
    public static final String MASTER_EN = "master_enabled";
    public static final String THERMAL_EN = "thermal_enabled";
    public static final String THERMAL_LIMIT = "thermal_limit";
    public static final String GRADUAL_EN = "gradual_enabled";
    public static final String IGNORE_CHARGE = "ignore_charge";
    public static final String NOTIFY_EN = "notify_enabled";
    public static final String LOWBAT_EN = "lowbat_enabled";
    public static final String LOWBAT_LEVEL = "lowbat_level";
    public static final String DEFAULT_FPS_KEY = "default_fps";
    public static final String SMART_EN = "smart_enabled";

    /** Custom device preset: manufacturer, brand, model, device, product, SoC model. */
    public static final String[] CUSTOM_KEYS = {
        "custom_manufacturer", "custom_brand", "custom_model",
        "custom_device", "custom_product", "custom_soc"
    };
    public static final String[] CUSTOM_LABELS = {
        "Manufacturer", "Brand", "Model", "Device", "Product", "SoC model"
    };

    // Per-app keys
    public static String en(String pkg)  { return pkg + ".en"; }
    public static String fps(String pkg) { return pkg + ".fps"; }
    public static String dev(String pkg) { return pkg + ".dev"; }
    public static String rep(String pkg) { return pkg + ".rep"; }
    public static String ov(String pkg)  { return pkg + ".ov"; }
    /** Per-app hot limit override (0 = use global). */
    public static String tl(String pkg)  { return pkg + ".tl"; }
    /** Per-app low-battery level override (0 = use global). */
    public static String bl(String pkg)  { return pkg + ".bl"; }

    public static final int DEFAULT_FPS = 120;
    public static final int[] FPS_OPTIONS = {60, 90, 120, 144, 165};

    public static final int LIMIT_DEFAULT = 42;
    public static final int LIMIT_MIN = 38;
    public static final int LIMIT_MAX = 48;

    public static final int LOWBAT_DEFAULT = 20;
    public static final int LOWBAT_MIN = 10;
    public static final int LOWBAT_MAX = 40;

    /**
     * label, manufacturer, brand, model, device, product, SoC model, hardware.
     * Index 0 = no spoof. The index DEVICES.length is the user's custom preset.
     * Values are from memory, so tweak them if a game doesn't react.
     */
    public static final String[][] DEVICES = {
        {"No spoof", "", "", "", "", "", "", ""},
        {"ASUS ROG Phone 6", "asus", "asus", "ASUS_AI2201", "ASUS_AI2201", "WW_AI2201", "SM8475", "qcom"},
        {"ASUS ROG Phone 8 Pro", "asus", "asus", "ASUS_AI2401_D", "ASUS_AI2401", "WW_AI2401", "SM8650", "qcom"},
        {"Samsung Galaxy S23 Ultra", "samsung", "samsung", "SM-S918B", "dm3q", "dm3qxxx", "SM8550", "qcom"},
        {"Samsung Galaxy S24 Ultra", "samsung", "samsung", "SM-S928B", "e3q", "e3qxxx", "SM8650", "qcom"},
        {"Google Pixel 8 Pro", "Google", "google", "Pixel 8 Pro", "husky", "husky", "Tensor G3", "husky"},
        {"RedMagic 8 Pro", "nubia", "nubia", "NX729J", "NX729J", "NX729J-EEA", "SM8550", "qcom"},
        {"RedMagic 9 Pro", "nubia", "nubia", "NX769J", "NX769J", "NX769J-EEA", "SM8650", "qcom"},
        {"Xiaomi 14 Ultra", "Xiaomi", "Xiaomi", "24030PN60G", "aurora", "aurora_global", "SM8650", "qcom"},
    };

    /** Smart auto profile: FPS cap for the current power state (Float.MAX_VALUE = no cap). */
    public static float smartCap(boolean charging, int level, int lowLevel) {
        if (charging || level < 0) return Float.MAX_VALUE;
        if (level <= lowLevel) return 60f;
        if (level <= 50) return 90f;
        return Float.MAX_VALUE;
    }

    public static String smartName(boolean charging, int level, int lowLevel) {
        if (charging || level < 0) return "Performance";
        if (level <= lowLevel) return "Battery";
        if (level <= 50) return "Balanced";
        return "Performance";
    }

    public static int customIndex() {
        return DEVICES.length;
    }
}
