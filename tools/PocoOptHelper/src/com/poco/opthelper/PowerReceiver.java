package com.poco.opthelper;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class PowerReceiver extends BroadcastReceiver {

    private static final ExecutorService executor = Executors.newSingleThreadExecutor();

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        String action = intent.getAction();

        if (Intent.ACTION_POWER_DISCONNECTED.equals(action)) {
            executor.execute(() -> {
                // Check current battery level
                Intent batteryStatus = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                int level = -1;
                if (batteryStatus != null) {
                    level = batteryStatus.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                }

                if (level >= 70) {
                    // Reset stats for fresh cycle measurement
                    BatteryTelemetry.resetBatteryStats();
                }
            });
        }
        // F13 (2026-11-13): the ACTION_SCREEN_OFF branch was deleted -
        // that broadcast cannot reach a manifest-declared receiver, so the
        // branch was unreachable dead code.
    }
}
