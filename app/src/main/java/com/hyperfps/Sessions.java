package com.hyperfps;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Finished play sessions (kept in the app's private prefs, newest first). */
final class Sessions {
    private Sessions() {}

    static final int MAX = 40;
    static final int MIN_SECONDS = 30;
    private static final String KEY = "sessions";

    static class S {
        String pkg;
        String label;
        long start;
        int dur;
        int avg, min, max;
        float tmax;
        int bat0 = -1, bat1 = -1;
        float[] fps = new float[0];
        float[] temp = new float[0];
    }

    /** Collects one-second samples while an unlocked app is in front. */
    static class Rec {
        final String pkg;
        final long start = System.currentTimeMillis();
        final int bat0;
        private final ArrayList<Float> fps = new ArrayList<>();
        private final ArrayList<Float> temp = new ArrayList<>();

        Rec(String pkg, int bat0) {
            this.pkg = pkg;
            this.bat0 = bat0;
        }

        void add(float f, float t) {
            fps.add(f);
            temp.add(t);
        }

        int samples() {
            return fps.size();
        }

        /** Returns null when the session was too short to be useful. */
        S finish(String label, int bat1) {
            int n = fps.size();
            if (n < MIN_SECONDS) return null;
            S s = new S();
            s.pkg = pkg;
            s.label = label;
            s.start = start;
            s.dur = n;
            s.bat0 = bat0;
            s.bat1 = bat1;
            float sum = 0f;
            float mn = Float.MAX_VALUE;
            float mx = 0f;
            float tm = 0f;
            for (int i = 0; i < n; i++) {
                float f = fps.get(i);
                sum += f;
                mn = Math.min(mn, f);
                mx = Math.max(mx, f);
                tm = Math.max(tm, temp.get(i));
            }
            s.avg = Math.round(sum / n);
            s.min = Math.round(mn);
            s.max = Math.round(mx);
            s.tmax = tm;
            s.fps = down(fps, 120);
            s.temp = down(temp, 120);
            return s;
        }
    }

    private static float[] down(List<Float> in, int target) {
        int n = in.size();
        if (n <= target) {
            float[] o = new float[n];
            for (int i = 0; i < n; i++) o[i] = in.get(i);
            return o;
        }
        float[] o = new float[target];
        for (int i = 0; i < target; i++) {
            int a = i * n / target;
            int b = Math.max(a + 1, (i + 1) * n / target);
            float sum = 0f;
            for (int j = a; j < b && j < n; j++) sum += in.get(j);
            o[i] = sum / (b - a);
        }
        return o;
    }

    static synchronized List<S> load(Context c) {
        List<S> out = new ArrayList<>();
        try {
            String raw = Store.app(c).getString(KEY, "[]");
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                S s = new S();
                s.pkg = o.optString("pkg");
                s.label = o.optString("label", s.pkg);
                s.start = o.optLong("start");
                s.dur = o.optInt("dur");
                s.avg = o.optInt("avg");
                s.min = o.optInt("min");
                s.max = o.optInt("max");
                s.tmax = (float) o.optDouble("tmax", 0);
                s.bat0 = o.optInt("bat0", -1);
                s.bat1 = o.optInt("bat1", -1);
                s.fps = floats(o.optJSONArray("fps"));
                s.temp = floats(o.optJSONArray("temp"));
                out.add(s);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static float[] floats(JSONArray a) {
        if (a == null) return new float[0];
        float[] o = new float[a.length()];
        for (int i = 0; i < o.length; i++) o[i] = (float) a.optDouble(i, 0);
        return o;
    }

    private static JSONArray toJson(float[] a, int decimals) {
        JSONArray j = new JSONArray();
        for (float v : a) {
            try {
                double scale = Math.pow(10, decimals);
                j.put(Math.round(v * scale) / scale);
            } catch (Exception ignored) {
            }
        }
        return j;
    }

    static synchronized void add(Context c, S s) {
        try {
            List<S> all = load(c);
            all.add(0, s);
            while (all.size() > MAX) all.remove(all.size() - 1);
            save(c, all);
        } catch (Exception ignored) {
        }
    }

    static synchronized void remove(Context c, long start) {
        List<S> all = load(c);
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).start == start) {
                all.remove(i);
                break;
            }
        }
        save(c, all);
    }

    static synchronized void clear(Context c) {
        Store.app(c).edit().remove(KEY).apply();
    }

    private static void save(Context c, List<S> all) {
        try {
            JSONArray arr = new JSONArray();
            for (S s : all) {
                JSONObject o = new JSONObject();
                o.put("pkg", s.pkg);
                o.put("label", s.label);
                o.put("start", s.start);
                o.put("dur", s.dur);
                o.put("avg", s.avg);
                o.put("min", s.min);
                o.put("max", s.max);
                o.put("tmax", Math.round(s.tmax * 10) / 10.0);
                o.put("bat0", s.bat0);
                o.put("bat1", s.bat1);
                o.put("fps", toJson(s.fps, 0));
                o.put("temp", toJson(s.temp, 1));
                arr.put(o);
            }
            Store.app(c).edit().putString(KEY, arr.toString()).apply();
        } catch (Exception ignored) {
        }
    }
}
