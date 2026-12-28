package com.poco.opthelper;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;

public class HardwareTelemetry {

    public static class HardwareSnapshot {
        public int freqLittleMhz = 0;
        public int freqBigMhz = 0;
        public int freqPrimeMhz = 0;
        public String governor = "sugov_ext";
        public String uclampMax = "25.0%";
        public String refreshMode = "Dynamic (60Hz - 120Hz)";
        public String thermalStatus = "Normal / Cool";
    }

    private static String readSysfs(String path) {
        File file = new File(path);
        if (!file.exists()) return "";
        try (BufferedReader br = new BufferedReader(new FileReader(file))) {
            String line = br.readLine();
            return (line != null) ? line.trim() : "";
        } catch (Exception e) {
            return "";
        }
    }

    public static HardwareSnapshot capture() {
        HardwareSnapshot snap = new HardwareSnapshot();

        // 1. Little Cluster (Core 0)
        String freq0 = readSysfs("/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq");
        try {
            snap.freqLittleMhz = Integer.parseInt(freq0) / 1000;
        } catch (Exception ignored) {}

        // 2. Big Cluster (Core 4)
        String freq4 = readSysfs("/sys/devices/system/cpu/cpu4/cpufreq/scaling_cur_freq");
        try {
            snap.freqBigMhz = Integer.parseInt(freq4) / 1000;
        } catch (Exception ignored) {}

        // 3. Prime Cluster (Core 7)
        String freq7 = readSysfs("/sys/devices/system/cpu/cpu7/cpufreq/scaling_cur_freq");
        try {
            snap.freqPrimeMhz = Integer.parseInt(freq7) / 1000;
        } catch (Exception ignored) {}

        // 4. Governor
        String gov = readSysfs("/sys/devices/system/cpu/cpu0/cpufreq/scaling_governor");
        if (!gov.isEmpty()) {
            snap.governor = gov;
        }

        // 5. Background Clamp
        String uclamp = readSysfs("/dev/cpuctl/background/cpu.uclamp.max");
        if (!uclamp.isEmpty()) {
            try {
                double val = Double.parseDouble(uclamp);
                snap.uclampMax = String.format("%.1f%%", val);
            } catch (Exception e) {
                snap.uclampMax = uclamp;
            }
        }

        return snap;
    }
}
