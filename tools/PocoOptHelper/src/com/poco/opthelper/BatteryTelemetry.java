package com.poco.opthelper;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.Locale;

public class BatteryTelemetry {

    public static class BatterySnapshot {
        public int currentMa = 0;
        public int voltageMv = 0;
        public double powerMw = 0;
        public double tempC = 0;
        public int levelPercent = 0;
        public int chargeMah = 0;
        public int fullMah = 6099;
        public int cycleCount = 0;
        public String status = "Discharging";
        public String activeDrainRate = "0.0 % / hr";
        public String idleDrainRate = "0.0 % / hr";
        public String sotTime = "Screen-On Time (SOT): 0m";
        public String screenOffTime = "Screen-Off Time: 0m";
        public String deepSleepRatio = "Deep Sleep: 100.0%";
        public String screenOffAwake = "Awake while Screen Off: 0m";

        public boolean isCharging() {
            return "Charging".equalsIgnoreCase(status) || currentMa > 0;
        }
    }

    // F16 (2026-11-13): parseTimeStringToMs deleted - identical semantics
    // already live in UsageController.parseDur ("9h 22m 58s 295ms" -> ms,
    // packed + spaced both handled); callers route there now.

    private static String readSysfsNode(String path) {
        File file = new File(path);
        if (!file.exists()) return "";
        try {
            BufferedReader br = new BufferedReader(new FileReader(file));
            String line = br.readLine();
            br.close();
            return (line != null) ? line.trim() : "";
        } catch (Exception e) {
            return "";
        }
    }

    public static void resetBatteryStats() {
        RootShell.run("dumpsys batterystats --reset-all && dumpsys batterystats --reset");
    }

    public static BatterySnapshot capture() {
        return capture(null, true);
    }

    /** F6 (2026-11-13): the batterystats section costs ~273 ms per pull -
     *  inside a 1.5 s UI loop that was ~18% duty cycle of a heavy binder
     *  dump. Split capture: fast path (sysfs current/voltage/temp/capacity)
     *  runs every tick; the dumpsys batterystats section only refreshes when
     *  the caller says so (10-15 s cadence in MainActivity); between pulls
     *  the previous values carry over untouched. */
    public static BatterySnapshot capture(BatterySnapshot previous, boolean refreshBatterystats) {
        BatterySnapshot snap = new BatterySnapshot();

        // 1. Status & Current Polarity (Handling MediaTek absolute gauge values)
        String statusStr = readSysfsNode("/sys/class/power_supply/battery/status");
        if (statusStr.isEmpty()) {
            statusStr = RootShell.run("cat /sys/class/power_supply/battery/status").stdout.trim();
        }
        if (statusStr.isEmpty()) {
            statusStr = "Discharging";
        }
        snap.status = statusStr;

        String curStr = readSysfsNode("/sys/class/power_supply/battery/current_now");
        if (curStr.isEmpty()) {
            curStr = RootShell.run("cat /sys/class/power_supply/battery/current_now").stdout.trim();
        }
        int rawCurrentMa = 0;
        try {
            long curUa = Long.parseLong(curStr);
            rawCurrentMa = (int) (curUa / 1000);
        } catch (Exception ignored) {}

        if ("Charging".equalsIgnoreCase(snap.status)) {
            snap.currentMa = Math.abs(rawCurrentMa);
        } else if ("Full".equalsIgnoreCase(snap.status)) {
            snap.currentMa = 0;
        } else {
            // Discharging or Not charging
            snap.currentMa = -Math.abs(rawCurrentMa);
        }

        // 2. Voltage Now (microvolts -> mV)
        String voltStr = readSysfsNode("/sys/class/power_supply/battery/voltage_now");
        if (voltStr.isEmpty()) {
            voltStr = RootShell.run("cat /sys/class/power_supply/battery/voltage_now").stdout.trim();
        }
        try {
            long voltUv = Long.parseLong(voltStr);
            snap.voltageMv = (int) (voltUv / 1000);
        } catch (Exception ignored) {}

        // 3. Power calculation (mW = V * I)
        if (snap.voltageMv > 0) {
            snap.powerMw = Math.abs((double) snap.voltageMv * snap.currentMa / 1000.0);
        }

        // 4. Temperature (tenths of C -> C)
        String tempStr = readSysfsNode("/sys/class/power_supply/battery/temp");
        if (tempStr.isEmpty()) {
            tempStr = RootShell.run("cat /sys/class/power_supply/battery/temp").stdout.trim();
        }
        try {
            snap.tempC = Double.parseDouble(tempStr) / 10.0;
        } catch (Exception ignored) {}

        // 5. Capacity Level (%)
        String capStr = readSysfsNode("/sys/class/power_supply/battery/capacity");
        if (capStr.isEmpty()) {
            capStr = RootShell.run("cat /sys/class/power_supply/battery/capacity").stdout.trim();
        }
        try {
            snap.levelPercent = Integer.parseInt(capStr);
        } catch (Exception ignored) {}

        // 6. Charge Counter & Full Capacity (mAh)
        String ccStr = readSysfsNode("/sys/class/power_supply/battery/charge_counter");
        if (ccStr.isEmpty()) {
            ccStr = RootShell.run("cat /sys/class/power_supply/battery/charge_counter").stdout.trim();
        }
        try {
            snap.chargeMah = (int) (Long.parseLong(ccStr) / 1000);
        } catch (Exception ignored) {}

        String fullStr = readSysfsNode("/sys/class/power_supply/battery/charge_full");
        if (fullStr.isEmpty()) {
            fullStr = RootShell.run("cat /sys/class/power_supply/battery/charge_full").stdout.trim();
        }
        try {
            snap.fullMah = (int) (Long.parseLong(fullStr) / 1000);
        } catch (Exception ignored) {}

        // 7. Cycle Count
        String cycleStr = readSysfsNode("/sys/class/power_supply/battery/cycle_count");
        if (cycleStr.isEmpty()) {
            cycleStr = RootShell.run("cat /sys/class/power_supply/battery/cycle_count").stdout.trim();
        }
        try {
            snap.cycleCount = Integer.parseInt(cycleStr);
        } catch (Exception ignored) {}

        // 8. Drain Rates & Durations from dumpsys batterystats
        //    (F6: gated - carries over the previous pull between refreshes)
        if (!refreshBatterystats && previous != null) {
            snap.activeDrainRate = previous.activeDrainRate;
            snap.idleDrainRate = previous.idleDrainRate;
            snap.sotTime = previous.sotTime;
            snap.screenOffTime = previous.screenOffTime;
            snap.deepSleepRatio = previous.deepSleepRatio;
            snap.screenOffAwake = previous.screenOffAwake;
            return snap;
        }
        try {
            RootShell.CommandResult bsRes = RootShell.run("dumpsys batterystats | grep -E 'Time on battery screen off:|Screen on:|Amount discharged while screen on:|Amount discharged while screen off:'");
            if (bsRes.isSuccess() && !bsRes.stdout.isEmpty()) {
                String[] lines = bsRes.stdout.split("\n");

                int screenOnDischarged = 0;
                int screenOffDischarged = 0;
                long screenOnMs = 0;
                long screenOffMs = 0;
                long awakeOffMs = 0;

                for (String l : lines) {
                    String trim = l.trim();
                    if (trim.startsWith("Amount discharged while screen on:")) {
                        try {
                            screenOnDischarged = Integer.parseInt(trim.substring(trim.indexOf(":") + 1).trim());
                        } catch (Exception ignored) {}
                    } else if (trim.startsWith("Amount discharged while screen off:")) {
                        try {
                            screenOffDischarged = Integer.parseInt(trim.substring(trim.indexOf(":") + 1).trim());
                        } catch (Exception ignored) {}
                    } else if (trim.startsWith("Screen on:") && trim.contains("(")) {
                        try {
                            String dur = trim.substring(trim.indexOf("Screen on:") + 10, trim.indexOf("(")).trim();
                            screenOnMs = UsageController.parseDur(dur);
                        } catch (Exception ignored) {}
                    } else if (trim.startsWith("Time on battery screen off:")) {
                        try {
                            int realIdx = trim.indexOf("realtime");
                            int upIdx = trim.indexOf("uptime");
                            int colonIdx = trim.indexOf(":");
                            if (colonIdx != -1 && realIdx != -1 && upIdx != -1) {
                                String realPart = trim.substring(colonIdx + 1, realIdx);
                                String upPart = trim.substring(realIdx + 8, upIdx);
                                screenOffMs = UsageController.parseDur(realPart);
                                awakeOffMs = UsageController.parseDur(upPart);
                            }
                        } catch (Exception ignored) {}
                    }
                }

                // SOT & Screen Off Durations
                long sotMins = screenOnMs / 60000;
                long sotHours = sotMins / 60;
                sotMins = sotMins % 60;
                snap.sotTime = String.format(Locale.US, "Screen-On Time (SOT): %dh %dm", sotHours, sotMins);

                long offMins = screenOffMs / 60000;
                long offHours = offMins / 60;
                offMins = offMins % 60;
                snap.screenOffTime = String.format(Locale.US, "Screen-Off Time: %dh %dm", offHours, offMins);

                // Deep sleep ratio
                if (screenOffMs > 0) {
                    long sleepMs = screenOffMs - awakeOffMs;
                    if (sleepMs < 0) sleepMs = 0;
                    double sleepPct = 100.0 * ((double) sleepMs / screenOffMs);
                    if (sleepPct < 0) sleepPct = 0;
                    if (sleepPct > 100) sleepPct = 100;
                    snap.deepSleepRatio = String.format(Locale.US, "Deep Sleep: %.1f%%", sleepPct);
                } else {
                    snap.deepSleepRatio = "Deep Sleep: 100.0%";
                }

                long awakeMins = awakeOffMs / 60000;
                long awakeHours = awakeMins / 60;
                awakeMins = awakeMins % 60;
                snap.screenOffAwake = String.format(Locale.US, "Awake while Screen Off: %dh %dm", awakeHours, awakeMins);

                // Active Drain Rate (% / hr)
                if (screenOnMs > 60000 && screenOnDischarged > 0) {
                    double sotHrs = screenOnMs / 3600000.0;
                    double activeRate = screenOnDischarged / sotHrs;
                    snap.activeDrainRate = String.format(Locale.US, "%.1f %% / hr", activeRate);
                } else if (screenOnMs > 60000 && screenOnDischarged == 0) {
                    snap.activeDrainRate = "0.0 % / hr (0% drain)";
                } else {
                    snap.activeDrainRate = "0.0 % / hr (Tracking...)";
                }

                // Idle Drain Rate (% / hr)
                if (screenOffMs > 60000 && screenOffDischarged > 0) {
                    double offHrs = screenOffMs / 3600000.0;
                    double idleRate = screenOffDischarged / offHrs;
                    snap.idleDrainRate = String.format(Locale.US, "%.2f %% / hr", idleRate);
                } else if (screenOffMs > 60000 && screenOffDischarged == 0) {
                    snap.idleDrainRate = "0.00 % / hr (0% drain)";
                } else {
                    snap.idleDrainRate = "0.00 % / hr (Tracking...)";
                }
            }
        } catch (Exception ignored) {}

        return snap;
    }
}
