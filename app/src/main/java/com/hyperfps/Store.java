package com.hyperfps;

import android.content.Context;
import android.content.SharedPreferences;

final class Store {
    private Store() {}

    /** Settings read by the Xposed hook. World-readable when the module is active. */
    @SuppressWarnings({"deprecation", "WorldReadableFiles"})
    static SharedPreferences config(Context c) {
        try {
            return c.getSharedPreferences(Config.PREFS, Context.MODE_WORLD_READABLE);
        } catch (SecurityException e) {
            return c.getSharedPreferences(Config.PREFS, Context.MODE_PRIVATE);
        }
    }

    /** UI-only state (intro seen, pending reboot flag). */
    static SharedPreferences app(Context c) {
        return c.getSharedPreferences("app", Context.MODE_PRIVATE);
    }
}
