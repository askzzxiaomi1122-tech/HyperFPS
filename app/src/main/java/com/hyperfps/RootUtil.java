package com.hyperfps;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;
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
            if (!p.waitFor(15, TimeUnit.SECONDS)) {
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

    static Result forceStop(java.util.List<String> packages) {
        StringBuilder sb = new StringBuilder();
        for (String p : packages) sb.append("am force-stop ").append(p).append("; ");
        return su(sb.toString());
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
