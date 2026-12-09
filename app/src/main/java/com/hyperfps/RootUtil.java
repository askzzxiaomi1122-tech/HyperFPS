package com.hyperfps;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.List;
import java.util.concurrent.TimeUnit;

final class RootUtil {
    private RootUtil() {}

    static class Result {
        final int code;
        final String out;

        Result(int code, String out) {
            this.code = code;
            this.out = out == null ? "" : out;
        }
    }

    /** Runs a shell command as root. Blocks, so call it off the main thread. */
    static Result su(String command) {
        try {
            Process p = new ProcessBuilder("su", "-c", command).redirectErrorStream(true).start();
            StringBuilder sb = new StringBuilder();
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
            if (!p.waitFor(20, TimeUnit.SECONDS)) {
                p.destroy();
                return new Result(-1, sb.toString());
            }
            return new Result(p.exitValue(), sb.toString());
        } catch (Exception e) {
            return new Result(-1, "");
        }
    }

    static boolean hasRoot() {
        Result r = su("id");
        return r.code == 0 && r.out.contains("uid=0");
    }

    /** Best-effort name of the installed root solution. */
    static String managerName() {
        Result r = su("[ -d /data/adb/ksu ] && echo ksu; [ -d /data/adb/ap ] && echo apatch; [ -d /data/adb/magisk ] && echo magisk");
        String o = r.out;
        if (o.contains("ksu")) return "KernelSU";
        if (o.contains("apatch")) return "APatch";
        if (o.contains("magisk")) return "Magisk";
        return "Unknown";
    }

    /** Reads a system property (no root needed). */
    static String prop(String key) {
        try {
            Process p = new ProcessBuilder("getprop", key).redirectErrorStream(true).start();
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line = r.readLine();
            p.waitFor(3, TimeUnit.SECONDS);
            return line == null ? "" : line.trim();
        } catch (Exception e) {
            return "";
        }
    }

    /** Soft reboot: restarts zygote (and so system_server and every app) without rebooting the kernel. */
    static Result softReboot() {
        return su("setprop ctl.restart zygote || killall zygote");
    }

    static Result forceStop(List<String> packages) {
        StringBuilder sb = new StringBuilder();
        for (String p : packages) sb.append("am force-stop ").append(p).append("; ");
        return su(sb.toString());
    }

    /** Frees RAM: kills cached background processes and drops file caches. */
    static Result boost() {
        return su("am kill-all; sync; echo 3 > /proc/sys/vm/drop_caches");
    }

    /**
     * Locks the system refresh rate range. 0 restores the defaults.
     * The two AOSP keys are standard; miui_refresh_rate is a Xiaomi key and may do nothing on some builds.
     */
    static Result lockRefresh(int hz) {
        if (hz <= 0) {
            return su("settings delete system min_refresh_rate; settings delete system peak_refresh_rate; "
                    + "settings delete secure miui_refresh_rate");
        }
        return su("settings put system min_refresh_rate " + hz + "; settings put system peak_refresh_rate " + hz
                + "; settings put secure miui_refresh_rate " + hz);
    }

    /** Lists settings and properties that look performance related, so the user can find their ROM's keys. */
    static Result discoverPerf() {
        return su("for ns in system secure global; do settings list $ns 2>/dev/null"
                + " | grep -i -E 'game|perf|turbo|boost|refresh' | sed \"s/^/$ns: /\"; done;"
                + " echo '--- props ---'; getprop | grep -i -E 'powmode|perf|turbo|gamebooster|refresh'");
    }

    /** Parses thermal zone lines of the form "type value" and returns {cpu, gpu} in degrees C (-1 if unknown). */
    static float[] parseTemps(String out) {
        float cpu = -1;
        float gpu = -1;
        for (String line : out.split("\n")) {
            String[] p = line.trim().split("\\s+");
            if (p.length < 2) continue;
            String type = p[0].toLowerCase();
            float v;
            try {
                v = Float.parseFloat(p[p.length - 1]);
            } catch (NumberFormatException e) {
                continue;
            }
            if (v > 1000f) v /= 1000f;
            if (v <= 0f || v > 150f) continue;
            if (type.contains("cpu")) cpu = Math.max(cpu, v);
            else if (type.contains("gpu")) gpu = Math.max(gpu, v);
        }
        return new float[]{cpu, gpu};
    }

    private static final String TEMP_CMD =
            "for z in /sys/class/thermal/thermal_zone*; do echo \"$(cat $z/type 2>/dev/null) $(cat $z/temp 2>/dev/null)\"; done";

    static float[] readTemps(RootShell sh) {
        return parseTemps(sh.exec(TEMP_CMD));
    }

    static float[] readTempsOnce() {
        return parseTemps(su(TEMP_CMD).out);
    }

    static void softRebootNow(final Activity a) {
        // commit() (not apply()) so the flag is on disk before the app gets killed by the reboot
        Store.app(a).edit().putBoolean("dirty", false).commit();
        Toast.makeText(a, "Soft rebooting...", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                Result r = softReboot();
                if (r.code != 0) {
                    Store.app(a).edit().putBoolean("dirty", true).apply();
                    a.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(a, "Soft reboot failed. Is root granted?", Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }).start();
    }

    static void softRebootDialog(final Activity a, String title, String message, String yes, String no) {
        new AlertDialog.Builder(a)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(yes, (d, w) -> softRebootNow(a))
                .setNegativeButton(no, null)
                .show();
    }
}
