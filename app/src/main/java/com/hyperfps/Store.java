package com.hyperfps;

import android.content.Context;
import android.content.SharedPreferences;

final class Store {
    private Store() {}

    /** Settings read by the Xposed hook. World-readable when the module is active. */
    @SuppressWarnings({"deprecation", "WorldReadableFiles"})
    static SharedPreferences config(Context c) {
        try {
            SharedPreferences sp = c.getSharedPreferences(Config.PREFS, Context.MODE_WORLD_READABLE);
            worldReadable = true;
            return sp;
        } catch (SecurityException e) {
            worldReadable = false;
            return c.getSharedPreferences(Config.PREFS, Context.MODE_PRIVATE);
        }
    }

    /** False when the settings file had to fall back to private mode (hooks can't read it then). */
    static volatile boolean worldReadable = true;

    /** UI-only state (intro seen, pending reboot flag). */
    static SharedPreferences app(Context c) {
        return c.getSharedPreferences("app", Context.MODE_PRIVATE);
    }
}
