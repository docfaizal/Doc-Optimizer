package com.poco.opthelper;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.BatteryManager;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Night idle-drain anchor (v1.7.5, user request 2026-11-14): snapshot the
 * battery the moment Night Doze engages (QS tile OR FORCE DEEP DOZE button -
 * last toggle wins, user ruling), so the 07:00 silent notification can
 * report the drain across the night window, e.g.
 * "night idle drain 4% (243 mAh) since 23:05".
 *
 * Cost: ONE tiny prefs write per engage, one per consume. No periodic work,
 * no files, no alarms - the 07:00 snapshot alarm does the consuming.
 */
public final class NightDrainAnchor {

    private static final String PREF = "night_drain_anchor";

    private NightDrainAnchor() {}

    /** Called on every Night Doze engage (last toggle wins). Best-effort. */
    public static void record() {
        try {
            Context ctx = AppContextHolder.get();
            Intent batt = ctx.registerReceiver(null,
                    new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            int level = batt != null ? batt.getIntExtra("level", -1) : -1;
            SharedPreferences sp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE);
            sp.edit()
                    .putLong("ts", System.currentTimeMillis())
                    .putInt("level", level)
                    .putLong("counterUah", readChargeCounterUah())
                    .apply();
        } catch (Exception ignored) {
        }
    }

    /**
     * Drain line for the 07:00 notification; clears the anchor (one-shot).
     * Null when there was no anchor that night. "on charger" when the phone
     * ended the night plugged in (drain meaningless then).
     */
    public static String consumeLine() {
        try {
            Context ctx = AppContextHolder.get();
            SharedPreferences sp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE);
            long ts = sp.getLong("ts", 0);
            if (ts == 0) return null;
            int aLevel = sp.getInt("level", -1);
            long aCounter = sp.getLong("counterUah", -1);
            sp.edit().clear().apply();

            Intent batt = ctx.registerReceiver(null,
                    new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            int status = batt != null ? batt.getIntExtra("status", -1) : -1;
            int level = batt != null ? batt.getIntExtra("level", -1) : -1;
            if (status == BatteryManager.BATTERY_STATUS_CHARGING
                    || status == BatteryManager.BATTERY_STATUS_FULL) {
                return "on charger since " + since(ts) + " - no drain figure";
            }
            if (aLevel < 0 || level < 0) return null;

            int drainPct = Math.max(0, aLevel - level);
            StringBuilder sb = new StringBuilder("night idle drain ");
            if (aCounter >= 0) {
                long counter = readChargeCounterUah();
                if (counter >= 0 && aCounter > counter) {
                    sb.append(String.format(Locale.US, "%.0f mAh", (aCounter - counter) / 1000.0));
                    if (drainPct > 0) sb.append(" (").append(drainPct).append("%)");
                } else if (drainPct > 0) {
                    sb.append(drainPct).append("%");
                } else {
                    sb.append("0% (0 mAh)");
                }
            } else {
                sb.append(drainPct).append("%");
            }
            sb.append(" since ").append(since(ts));
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    private static String since(long ts) {
        return new SimpleDateFormat("HH:mm", Locale.US).format(new Date(ts));
    }

    /** Fuel-gauge charge counter in uAh (sysfs, world-readable here); -1 if absent. */
    private static long readChargeCounterUah() {
        try {
            File f = new File("/sys/class/power_supply/battery/charge_counter");
            if (!f.exists()) return -1;
            BufferedReader br = new BufferedReader(new FileReader(f));
            String line = br.readLine();
            br.close();
            return line != null ? Long.parseLong(line.trim()) : -1;
        } catch (Exception e) {
            return -1;
        }
    }
}
