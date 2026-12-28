package com.poco.opthelper;

import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.InputStreamReader;

public class RootShell {

    public static class CommandResult {
        public final int exitCode;
        public final String stdout;
        public final String stderr;

        public CommandResult(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }

        public boolean isSuccess() {
            return exitCode == 0;
        }
    }

    public static boolean isRootAvailable() {
        CommandResult res = run("id -u");
        return res.isSuccess() && res.stdout.trim().equals("0");
    }

    public static CommandResult run(String command) {
        StringBuilder stdout = new StringBuilder();
        StringBuilder stderr = new StringBuilder();
        int exitCode = -1;

        try {
            Process process = Runtime.getRuntime().exec("su");
            DataOutputStream os = new DataOutputStream(process.getOutputStream());

            // Stream readers on their own threads: waitFor-with-timeout only
            // works if nothing else blocks before it (a hung process must be
            // killable - this hung the post-boot harden 15+ min on 2026-11-10).
            Thread outT = new Thread(() -> {
                try (BufferedReader r = new BufferedReader(
                        new InputStreamReader(process.getInputStream()))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        synchronized (stdout) {
                            if (stdout.length() > 0) stdout.append("\n");
                            stdout.append(line);
                        }
                    }
                } catch (Exception ignored) {}
            });
            Thread errT = new Thread(() -> {
                try (BufferedReader r = new BufferedReader(
                        new InputStreamReader(process.getErrorStream()))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        synchronized (stderr) {
                            if (stderr.length() > 0) stderr.append("\n");
                            stderr.append(line);
                        }
                    }
                } catch (Exception ignored) {}
            });
            outT.start();
            errT.start();

            os.writeBytes(command + "\n");
            os.writeBytes("exit\n");
            os.flush();
            os.close();

            boolean done = process.waitFor(120, java.util.concurrent.TimeUnit.SECONDS);
            if (!done) {
                process.destroyForcibly();
                synchronized (stderr) { stderr.append("TIMEOUT after 120s"); }
                return new CommandResult(-1, stdout.toString(), stderr.toString());
            }
            outT.join(2000);
            errT.join(2000);
            exitCode = process.exitValue();
        } catch (Exception e) {
            stderr.append(e.getMessage());
        }

        return new CommandResult(exitCode, stdout.toString(), stderr.toString());
    }

    /**
     * THE safe entry point for any script longer than a one-liner.
     *
     * Writes the script to a temp file via base64 (byte-exact, immune to
     * every quoting / newline / case-pattern escaping hazard of inline
     * multiline su stdin), executes it with sh, removes the file.
     *
     * Why this exists (rule for all future work on this app - see project
     * AGENTS.md): inline multiline commands through su stdin have repeatedly
     * failed silently on this device (mksh `case` with a leading `|` after
     * `in` killed a whole while-loop with no error surfaced; quote escaping
     * through Java -> su -> mksh is fragile). One command, one hazard class,
     * fixed in one place.
     */
    public static CommandResult runScript(String script) {
        String b64 = android.util.Base64.encodeToString(script.getBytes(), android.util.Base64.NO_WRAP);
        // F12 (2026-11-13): two concurrent jobs within the same 100 s window
        // collided on the same name (millis % 100000). Random 3-digit suffix
        // de-conflicts overlapping jobs.
        String job = "/data/local/tmp/poco_job_"
                + (System.currentTimeMillis() % 100000) + "_"
                + (int) (Math.random() * 900 + 100) + ".sh";
        // stderr merged into stdout: a dying shell must surface its error.
        // A persistent copy of the last job is kept for on-device forensics.
        return run("echo " + b64 + " | base64 -d > " + job + " && cp " + job + " /data/local/tmp/poco_last_job.sh && sh " + job + " 2>&1; __rc=$?; rm -f " + job + "; exit $__rc");
    }
}
