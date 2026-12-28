package com.poco.opthelper;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

/**
 * Runs long enforcement work OUTSIDE the broadcast-receiver window.
 *
 * Why this exists (2026-11-10): a broadcast receiver with goAsync gets ~10s
 * before the system ANRs and kills the process - the batched harden (~61s)
 * was killed mid-census (ANR trace anr_2026-11-10-23-20-19, subject:
 * Broadcast of BOOT_REASSERT). A shortService foreground service gets up to
 * 3 minutes and survives the broadcast.
 *
 * Ops (Intent extra "op"):
 *   reassert  - full post-boot harden + census + final notification
 *   census    - passive drift census (notify-only) + bucket re-assert
 *   nightsnap - 07:00 night snapshot work (flush-only since v1.7.4):
 *               IG jail flush + silent morning notify; the exact alarm is
 *               re-armed by the receiver BEFORE this service starts (F1).
 */
public class EnforcementService extends Service {

    public static final String OP_REASSERT = "reassert";
    public static final String OP_CENSUS = "census";
    public static final String OP_NIGHTSNAPSHOT = "nightsnap";
    private static final String CHANNEL_ID = "doc_optimizer_drift";

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String op = intent != null ? intent.getStringExtra("op") : OP_REASSERT;
        if (op == null) op = OP_REASSERT;

        startForegroundWithText("Enforcement running: " + op + "...");

        final String operation = op;
        new Thread(() -> {
            try {
                if (OP_CENSUS.equals(operation)) {
                    DriftGuard.runDriftCheck(this);
                } else if (OP_NIGHTSNAPSHOT.equals(operation)) {
                    DriftGuard.handleNightSnapshot(this);
                } else {
                    DriftGuard.handleBootReassert(this);
                }
            } catch (Exception ignored) {
            } finally {
                stopSelf();
            }
        }).start();
        return START_NOT_STICKY;
    }

    private void startForegroundWithText(String text) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                    "Enforcement Drift Alerts", NotificationManager.IMPORTANCE_HIGH);
            nm.createNotificationChannel(ch);
        }
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("Doc Optimizer")
                .setContentText(text)
                .setOngoing(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(2002, b.build(),
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE);
        } else {
            startForeground(2002, b.build());
        }
    }
}
