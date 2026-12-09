package com.hyperfps;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;

/** A persistent root shell, so polling commands don't spawn a new `su` every time. */
final class RootShell {
    private static final String MARK = "__HFPS_END__";

    private final Process p;
    private final OutputStream os;
    private final BufferedReader br;
    private boolean dead;

    private RootShell(Process p) {
        this.p = p;
        this.os = p.getOutputStream();
        this.br = new BufferedReader(new InputStreamReader(p.getInputStream()));
    }

    /** Opens a root shell, or returns null if root isn't available. */
    static RootShell open() {
        try {
            Process p = new ProcessBuilder("su").redirectErrorStream(true).start();
            RootShell s = new RootShell(p);
            String out = s.exec("id");
            if (out.contains("uid=0")) return s;
            s.close();
        } catch (Exception ignored) {
        }
        return null;
    }

    /** Runs a command and returns everything it printed. Blocks until it finishes. */
    synchronized String exec(String cmd) {
        if (dead) return "";
        try {
            os.write((cmd + "\necho " + MARK + "\n").getBytes());
            os.flush();
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                if (line.equals(MARK)) return sb.toString();
                sb.append(line).append('\n');
            }
            dead = true;
            return sb.toString();
        } catch (IOException e) {
            dead = true;
            return "";
        }
    }

    void close() {
        dead = true;
        try {
            os.write("exit\n".getBytes());
            os.flush();
        } catch (Exception ignored) {
        }
        p.destroy();
    }
}
