package com.poco.opthelper;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

public class RootCommandReceiver extends BroadcastReceiver {

    private static final String PREF = "drift_guard_prefs";
    private static final String KEY_TOKEN = "exec_root_token";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!"com.poco.opthelper.EXEC_ROOT".equals(intent.getAction())) return;
        String cmd = intent.getStringExtra("cmd");
        if (cmd == null || cmd.isEmpty()) return;
        // Debug triggers: run through the real paths (DriftGuard is
        // exported=false - adb cannot reach it directly).
        if (cmd.equals("__bootreassert")) {
            // Route through the real alarm path: shortService foreground
            // service (same code the +5min alarm triggers after boot).
            Intent svc = new Intent(context, EnforcementService.class)
                    .putExtra("op", EnforcementService.OP_REASSERT);
            context.startForegroundService(svc);
            return;
        }
        if (cmd.equals("__nightsnap")) {
            // F1 (2026-11-13): same path as the 07:00 alarm - one code path.
            Intent svc = new Intent(context, EnforcementService.class)
                    .putExtra("op", EnforcementService.OP_NIGHTSNAPSHOT);
            context.startForegroundService(svc);
            return;
        }
        // F2 (2026-11-13): free-form root exec is gated behind a shared
        // secret - this receiver is exported, and unguarded it let ANY app
        // run arbitrary root commands under this app's uid. The token is
        // shown on the MAINTAIN tab; adb users pass: --es token <value>.
        if (!tokenMatches(context, intent.getStringExtra("token"))) {
            execLog("[EXEC_ROOT] REJECTED (bad or missing token)");
            return;
        }
        new Thread(() -> {
            RootShell.CommandResult res = RootShell.run(cmd);
            execLog("[EXEC_ROOT] exit=" + res.exitCode + " out=" + res.stdout);
        }).start();
    }

    /** One-time random 128-bit hex token (prefs-persisted), shown on the
     *  MAINTAIN tab. Regenerate by clearing app data. */
    public static String getOrCreateToken(Context context) {
        SharedPreferences sp = context.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        String t = sp.getString(KEY_TOKEN, null);
        if (t == null || t.isEmpty()) {
            byte[] raw = new byte[16];
            new java.security.SecureRandom().nextBytes(raw);
            StringBuilder sb = new StringBuilder(32);
            for (byte b : raw) sb.append(String.format("%02x", b));
            t = sb.toString();
            sp.edit().putString(KEY_TOKEN, t).apply();
        }
        return t;
    }

    /** Constant-time compare (java.security.MessageDigest.isEqual) so a bad
     *  caller cannot time-probe the secret byte by byte. */
    private static boolean tokenMatches(Context context, String supplied) {
        if (supplied == null || supplied.isEmpty()) return false;
        return java.security.MessageDigest.isEqual(
                supplied.getBytes(),
                getOrCreateToken(context).getBytes());
    }

    /** Append-only debug log; the payload is base64-wrapped so $, backticks
     *  and newlines in command output can never expand inside the echo
     *  (audit finding #2: the old string-interpolated echo executed stdout).
     *  A trailing newline keeps entries from gluing together. */
    private static void execLog(String line) {
        String b64 = android.util.Base64.encodeToString(
                (line + "\n").getBytes(), android.util.Base64.NO_WRAP);
        RootShell.run("echo " + b64
                + " | base64 -d >> /data/local/tmp/poco_root_exec.log");
    }
}
