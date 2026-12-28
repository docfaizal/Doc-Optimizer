package com.poco.opthelper;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;

/**
 * Passive enforcement guard:
 *  - PACKAGE_REPLACED: instantly re-freezes AppOps for the updated app
 *    (app updates are the #1 cause of enforcement decay).
 *  - BOOT_COMPLETED: reschedules the periodic drift check.
 *  - DRIFT_ALARM (every 12h, inexact): counts drifted apps; if more than 3,
 *    posts a notification, then re-asserts RESTRICTED buckets (never AppOps
 *    modes - mode changes stay manual via HARDEN NOW).
 *  NO screen-off re-apply: the user frequently toggles the screen during
 *  online consultations and must never be disturbed mid-session.
 */
public class DriftGuard extends BroadcastReceiver {

    public static final String ACTION_DRIFT_ALARM = "com.poco.opthelper.DRIFT_ALARM";
    /** One-shot post-boot harden: MIUI's boot-time pass resets ~50+ AppOps
     *  modes to allow a few seconds AFTER the module's boot apply finishes
     *  (verified 2026-11-08 15:28-15:33). Re-asserting at boot is therefore
     *  pointless - we apply ONCE, BOOT_REASSERT_DELAY after boot, then
     *  census. Any residual drift after that still notifies. */
    public static final String ACTION_BOOT_REASSERT = "com.poco.opthelper.BOOT_REASSERT";
    public static final long BOOT_REASSERT_DELAY_MS = 5 * 60_000L;
    public static final String KEY_BOOT_TIME = "boot_time";
    public static final String APPLY_MARKER = "All Standby Policies Applied Successfully";
    /** Boot-race guard: the module's service.sh overwrites this log at every
     *  boot and appends this exact line after ALL AppOps are applied (~30s).
     *  The boot census must not measure before it appears, or every
     *  not-yet-processed app is falsely counted as drifted. */
    public static final String MODULE_LOG = "/data/local/tmp/poco_appops_standby.log";
    public static final long APPLY_WAIT_MAX_MS = 120_000L;
    public static final long APPLY_WAIT_POLL_MS = 5_000L;
    public static final String CHANNEL_ID = "doc_optimizer_drift";
    public static final String CHANNEL_NAME = "Enforcement Drift Alerts";
    public static final String PREF = "drift_guard_prefs";
    public static final String KEY_LAST_COUNT = "last_drift_count";
    public static final String KEY_LAST_TIME = "last_drift_time";
    public static final int DRIFT_NOTIFY_THRESHOLD = 3;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        final PendingResult pr = goAsync();

        final String action = intent.getAction();
        final String updatedPkg;
        if (Intent.ACTION_PACKAGE_REPLACED.equals(action)) {
            Uri data = intent.getData();
            updatedPkg = data != null ? data.getSchemeSpecificPart() : null;
        } else {
            updatedPkg = null;
        }

        new Thread(() -> {
            try {
                dbgLog("onReceive action=" + action + " pkg=" + updatedPkg);
                if (updatedPkg != null) {
                    handlePackageReplaced(context, updatedPkg);
                } else if (Intent.ACTION_BOOT_COMPLETED.equals(action)) {
                    // Record boot time; NO immediate census. The +5min one-shot
                    // below is the single source of post-boot enforcement, so
                    // a drift notification can never precede the hardened one.
                    context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                            .putLong(KEY_BOOT_TIME, System.currentTimeMillis()).apply();
                    scheduleBootReassert(context);
                    schedule(context);
                    dbgLog("boot: reassert scheduled");
                } else if (ACTION_BOOT_REASSERT.equals(action)) {
                    // Long work must run in the shortService foreground service:
                    // a receiver window (~10s) ANRs and kills the process before
                    // a 60s harden finishes (ANR trace 2026-11-10 23:20:19).
                    startEnforcement(context, EnforcementService.OP_REASSERT);
                } else if (ACTION_NIGHT_SNAPSHOT.equals(action)) {
                    // The snapshot alarm is a one-shot: arm the next 07:00
                    // FIRST (2026-11-12 fix; inexact-repeating no longer does
                    // it) - F1 (2026-11-13): re-arm must precede any work so
                    // a crash mid-snapshot can never kill the chain. The work
                    // itself runs in the shortService (receiver windows are
                    // ~10s; the snapshot pulled two full dumps inline).
                    scheduleNightSnapshot(context);
                    startEnforcement(context, EnforcementService.OP_NIGHTSNAPSHOT);
                    dbgLog("night snapshot: next 07:00 re-armed, work -> service");
                } else if (ACTION_DRIFT_ALARM.equals(action)) {
                    startEnforcement(context, EnforcementService.OP_CENSUS);
                }
            } catch (Exception e) {
                dbgLog("EXC onReceive: " + e);
            } finally {
                pr.finish();
            }
        }).start();
    }

    /** Hands long enforcement work to the shortService foreground service
     *  (receiver windows are ~10s - anything longer gets ANR-killed). */
    private static void startEnforcement(Context context, String op) {
        try {
            Intent svc = new Intent(context, EnforcementService.class).putExtra("op", op);
            context.startForegroundService(svc);
            dbgLog("service started: " + op);
        } catch (Exception e) {
            dbgLog("EXC startEnforcement(" + op + "): " + e);
        }
    }

    /** Debug trail for the enforcement lifecycle (this receiver used to die
     *  silently - broadcast windows are short and catches were blind). */
    private static void dbgLog(String msg) {
        String ts = new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
                .format(new java.util.Date());
        RootShell.run("echo '[" + ts + "] " + msg.replace("'", "")
                + "' >> /data/local/tmp/poco_driftguard.log 2>&1");
    }

    private void handlePackageReplaced(Context context, String pkg) {
        if (pkg == null || pkg.isEmpty()) return;
        // Our own update pi_cancels every alarm we scheduled (2026-11-12
        // 23:10:53: the v1.7.1 install killed both the census and the night
        // snapshot). Re-arm immediately - and never run the restriction path
        // against ourselves.
        if (context.getPackageName().equals(pkg)) {
            schedule(context);
            dbgLog("self-update: alarms re-armed");
            return;
        }
        // Whitelisted apps must never be re-restricted
        if (AppOpsController.isWhitelisted(context, pkg)) return;
        try {
            context.getPackageManager().getPackageInfo(pkg, 0);
        } catch (Exception e) {
            return; // removed, nothing to re-freeze
        }
        AppOpsController.setAppRestricted(pkg, true);
    }

    /** One-shot post-boot harden (HARDEN-NOW equivalent, runs once, ~5 min
     *  after boot, screen state irrelevant - WAKEUP alarm). MIUI's boot-time
     *  reset pass has landed by then, so this sticks (verified 2026-11-08:
     *  manual set holds after the pass, boot-time apply does not). */
    static void handleBootReassert(Context context) {
        try {
            dbgLog("reassert: harden start");
            AppOpsController.applyFullStandbyProfile(context);
            dbgLog("reassert: appops done");
            AppOpsController.reassertRestrictedBuckets(context);
            dbgLog("reassert: buckets done");
            AppOpsController.reassertGmsOps();
            dbgLog("reassert: gms done");

            java.util.List<InsightsController.DriftEntry> drifted =
                    InsightsController.scanDrift(context, AppOpsController.getActiveWhitelist(context));
            context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                    .putInt(KEY_LAST_COUNT, drifted.size())
                    .putLong(KEY_LAST_TIME, System.currentTimeMillis())
                    .putLong(KEY_BOOT_TIME, 0L) // boot window closed
                    .apply();
            dbgLog("reassert: census done, drifted=" + drifted.size());

            if (drifted.size() > DRIFT_NOTIFY_THRESHOLD) {
                StringBuilder sb = new StringBuilder();
                int shown = 0;
                for (InsightsController.DriftEntry d : drifted) {
                    if (shown++ >= 8) break;
                    sb.append("• ").append(d.appName).append(" (").append(d.mode).append(")\n");
                }
                postNotification(context, "Post-boot harden done - " + drifted.size()
                                + " apps still drifted",
                        "Enforcement was re-applied, but something reset these again. "
                                + "Open Doc Optimizer → INSIGHTS → HARDEN NOW:\n\n" + sb);
            } else {
                postNotification(context, "Enforcement hardened after boot",
                        "AppOps modes re-asserted + restricted buckets applied for every "
                                + "non-whitelisted app. (Kernel tweaks, display, Cast block and "
                                + "write jails were applied by the module at boot.)");
            }
        } catch (Exception e) { dbgLog("EXC reassert: " + e); }
    }

    /** One-shot WAKEUP alarm BOOT_REASSERT_DELAY_MS after boot. */
    private static void scheduleBootReassert(Context context) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        Intent i = new Intent(context, DriftGuard.class).setAction(ACTION_BOOT_REASSERT);
        PendingIntent pi = PendingIntent.getBroadcast(context, 1002, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                android.os.SystemClock.elapsedRealtime() + BOOT_REASSERT_DELAY_MS, pi);
    }

    /** Passive drift census. Notifies only; changes nothing. */
    public static void runDriftCheck(Context context) {
        try {
            java.util.List<InsightsController.DriftEntry> drifted =
                    InsightsController.scanDrift(context, AppOpsController.getActiveWhitelist(context));
            context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                    .putInt(KEY_LAST_COUNT, drifted.size())
                    .putLong(KEY_LAST_TIME, System.currentTimeMillis())
                    .apply();

            // Drift notification is SUPPRESSED during the post-boot window:
            // the +5min boot re-assert owns enforcement then, and its
            // "hardened" notification must never be preceded by a drift one
            // (user requirement 2026-11-08).
            long bootTime = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                    .getLong(KEY_BOOT_TIME, 0L);
            boolean inBootWindow = bootTime > 0
                    && (System.currentTimeMillis() - bootTime) < BOOT_REASSERT_DELAY_MS + 60_000L;

            if (drifted.size() > DRIFT_NOTIFY_THRESHOLD && !inBootWindow) {
                StringBuilder sb = new StringBuilder();
                int shown = 0;
                for (InsightsController.DriftEntry d : drifted) {
                    if (shown++ >= 8) break;
                    sb.append("• ").append(d.appName).append(" (").append(d.mode).append(")\n");
                }
                postNotification(context, drifted.size() + " apps drifted from AppOps policy",
                        "Open Doc Optimizer → INSIGHTS → HARDEN NOW to re-assert:\n\n" + sb);
            }

            // Bucket re-assertion at census cadence (user-approved): AppOps
            // modes are durable; MIUI PowerKeeper demotes RESTRICTED buckets,
            // so restore them boot + every 12h. Modes are NOT touched here.
            AppOpsController.reassertRestrictedBuckets(context);
            AppOpsController.reassertGmsOps();
        } catch (Exception e) { dbgLog("EXC driftcheck: " + e); }
    }

    /** Inexact repeating check - negligible cost, never exact-wakes the device. */
    public static void schedule(Context context) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        Intent i = new Intent(context, DriftGuard.class).setAction(ACTION_DRIFT_ALARM);
        PendingIntent pi = PendingIntent.getBroadcast(context, 1001, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        long interval = 12L * 60 * 60 * 1000;
        // triggerAt must be ELAPSED-clock based: passing bare "interval" made the
        // alarm permanently due (uptime is days), flooding the receiver queue.
        am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                android.os.SystemClock.elapsedRealtime() + interval, interval, pi);
        scheduleNightSnapshot(context);
    }

    /** Nightly 07:00 alarm (user-approved 2026-11-10, kept forever per
     *  ruling 2026-11-14): since v1.7.4 (F21) its work is the daily IG
     *  write-jail tmpfs flush + a silent morning notification - the two
     *  stats-file outputs were removed. Battery-drain evidence now lives in
     *  usageDirect data, not /sdcard files.
     *  RTC_WAKEUP is the correct type for wall-clock alarms (the elapsed-
     *  clock bug that bit the 12h alarm does not apply here). */
    public static final String ACTION_NIGHT_SNAPSHOT = "com.poco.opthelper.NIGHT_SNAPSHOT";

    /** One-shot exact 07:00 alarm (same idiom as scheduleBootReassert, rc 1003).
     *  2026-11-12 root cause: the old setInexactRepeating's ~18h batching window
     *  let doze + app-standby defer the alarm indefinitely - it never fired. A
     *  one-shot re-armed by onReceive (self re-arm) is immune to that. */
    private static void scheduleNightSnapshot(Context context) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        Intent i = new Intent(context, DriftGuard.class).setAction(ACTION_NIGHT_SNAPSHOT);
        PendingIntent pi = PendingIntent.getBroadcast(context, 1003, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.set(java.util.Calendar.HOUR_OF_DAY, 7);
        cal.set(java.util.Calendar.MINUTE, 0);
        cal.set(java.util.Calendar.SECOND, 0);
        cal.set(java.util.Calendar.MILLISECOND, 0);
        if (cal.getTimeInMillis() <= System.currentTimeMillis()) {
            cal.add(java.util.Calendar.DAY_OF_YEAR, 1); // next 07:00
        }
        if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
            // Exact-alarm grant denied: a 10-min window is still far tighter
            // than the inexact heuristic. (On this device the grant is held -
            // scheduleBootReassert's exact alarm fires in production.)
            am.setWindow(AlarmManager.RTC_WAKEUP, cal.getTimeInMillis(),
                    10 * 60 * 1000, pi);
            dbgLog("night snapshot: exact denied, armed 10-min window fallback");
        } else {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,
                    cal.getTimeInMillis(), pi);
            dbgLog("night snapshot: exact allow-while-idle armed");
        }
    }

    /** 07:00 snapshot, flush-only since v1.7.4 (F21, ruling 2026-11-14): the
     *  two stats outputs are GONE (no poco_night_log.txt line, no
     *  poco_night_history_<date>.txt - usageDirect data supersedes them, and
     *  this ends the unbounded-file issue). Remaining jobs: the LOAD-BEARING
     *  daily IG write-jail tmpfs flush + a SILENT morning notification
     *  (dedicated low-importance channel, fixed id, never buzzes) so the
     *  user can tell the alarm ran without adb. The exact-alarm re-arm
     *  happens in the receiver BEFORE this work (F1). Runs inside the
     *  EnforcementService (OP_NIGHTSNAPSHOT), never the receiver window. */
    static void handleNightSnapshot(Context context) {
        try {
            android.content.IntentFilter bf = new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED);
            android.content.Intent batt = context.registerReceiver(null, bf);
            int level = batt != null ? batt.getIntExtra("level", -1) : -1;
            // Daily jail flush (user-approved 2026-11-10): deletes the tmpfs
            // CONTENTS (RAM only - no umount, open fds unaffected, IG keeps
            // running). Bounds jailed analytics to ~1 day so the 64MB cap
            // never fills across multi-day soft-reboot stretches.
            RootShell.run("rm -rf '" + MaintainController.dataPrefix()
                    + "/data/data/com.instagram.android/app_analytics/'* 2>/dev/null");
            // Night idle drain (v1.7.5, user request): the anchor recorded at
            // the last Night Doze tap gives the drain from tap to 07:00.
            // Null (no toggle that night) -> falls back to the plain level.
            String drain = NightDrainAnchor.consumeLine();
            postMorningNotification(context, level, drain);
            dbgLog("night snapshot: jail flushed"
                    + (drain != null ? " [" + drain + "]" : "")
                    + (level >= 0 ? " (level=" + level + ")" : ""));
        } catch (Exception e) {
            dbgLog("EXC night: " + e);
        }
    }

    /** F21 silent morning notification: dedicated IMPORTANCE_LOW channel
     *  (no sound, no vibration, no badge, no heads-up), FIXED id 2003 so it
     *  replaces yesterday's and never piles up. One line: level + cycle +
     *  jail-flushed confirmation. */
    private static final String NIGHT_CHANNEL_ID = "doc_optimizer_night";
    private static final String NIGHT_CHANNEL_NAME = "Morning Snapshot (silent)";
    private static final int NIGHT_NOTIFY_ID = 2003;

    private static void postMorningNotification(Context context, int level, String drain) {
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(NIGHT_CHANNEL_ID,
                    NIGHT_CHANNEL_NAME, NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Daily silent confirmation that the 07:00 night snapshot ran");
            ch.setSound(null, null);
            ch.enableVibration(false);
            ch.setShowBadge(false);
            manager.createNotificationChannel(ch);
        }
        StringBuilder text = new StringBuilder();
        if (drain != null && !drain.isEmpty()) {
            // e.g. "night idle drain 4% (243 mAh) since 23:05" or
            // "on charger since 23:05 - no drain figure"
            text.append(drain);
        } else {
            text.append(level >= 0 ? "Battery " + level + "%" : "Battery level unknown");
        }
        text.append(" · IG jail flushed");
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(context, NIGHT_CHANNEL_ID)
                : new Notification.Builder(context)
                        .setPriority(Notification.PRIORITY_LOW);
        b.setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("Night snapshot ran")
                .setContentText(text.toString())
                .setStyle(new Notification.BigTextStyle().bigText(text.toString()))
                .setAutoCancel(true);
        manager.notify(NIGHT_NOTIFY_ID, b.build());
    }

    private static void postNotification(Context context, String title, String msg) {
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("Alerts when apps drift from the AppOps enforcement policy");
            manager.createNotificationChannel(ch);
        }
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(context, CHANNEL_ID)
                : new Notification.Builder(context);
        b.setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle(title)
                .setContentText(msg)
                .setStyle(new Notification.BigTextStyle().bigText(msg))
                .setAutoCancel(true)
                .setPriority(Notification.PRIORITY_HIGH);
        manager.notify(2001, b.build());
    }
}
