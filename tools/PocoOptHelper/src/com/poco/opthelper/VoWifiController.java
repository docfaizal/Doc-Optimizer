package com.poco.opthelper;

import android.content.Context;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;

public class VoWifiController {

    public static class Status {
        public final String ssid;
        public final boolean isForced;
        public final String modeDescription;

        public Status(String ssid, boolean isForced, String modeDescription) {
            this.ssid = ssid;
            this.isForced = isForced;
            this.modeDescription = modeDescription;
        }
    }

    public static Status getStatus(Context context) {
        String ssid = "Not Connected";
        RootShell.CommandResult ssidRes = RootShell.run("cmd wifi status 2>/dev/null | grep 'Wifi is connected to' | cut -d '\"' -f 2");
        if (ssidRes.isSuccess() && ssidRes.stdout != null && !ssidRes.stdout.trim().isEmpty()) {
            ssid = ssidRes.stdout.trim();
        }

        boolean isForced = false;
        String desc = "NORMAL (CELLULAR-PREF)";

        File stateFile = new File("/data/local/tmp/vowifi_forcer.state");
        if (stateFile.exists()) {
            try (BufferedReader br = new BufferedReader(new FileReader(stateFile))) {
                String line = br.readLine();
                if (line != null && (line.contains("PREF") || line.contains("2"))) {
                    isForced = true;
                    desc = "LOCKED (WIFI-PREFERRED)";
                }
            } catch (Exception ignored) {
            }
        } else {
            RootShell.CommandResult queryRes = RootShell.run("content query --uri content://telephony/siminfo --projection wfc_ims_mode --where '_id=2' 2>/dev/null");
            if (queryRes.isSuccess() && queryRes.stdout != null && queryRes.stdout.contains("wfc_ims_mode=2")) {
                isForced = true;
                desc = "LOCKED (WIFI-PREFERRED)";
            }
        }

        return new Status(ssid, isForced, desc);
    }

    public static boolean toggleVoWifi(boolean force) {
        // F9 (2026-11-13): multiline shell MUST go through runScript
        // (base64 -> temp file -> sh) - inline multiline through su stdin is
        // a documented silent-failure hazard on this device (AGENTS.md 5.1).
        StringBuilder sb = new StringBuilder();
        if (force) {
            sb.append("echo '1' > /data/local/tmp/vowifi_manual_override\n");
            sb.append("echo 'FORCED_WIFI_PREF' > /data/local/tmp/vowifi_forcer.state\n");
            sb.append("content update --uri content://telephony/siminfo --bind wfc_ims_enabled:i:1 --bind wfc_ims_mode:i:2 --bind wfc_ims_roaming_mode:i:2\n");
            sb.append("am broadcast -a com.poco.opthelper.NOTIFY -n com.poco.opthelper/.NotificationReceiver --es title 'VoWiFi Sentinel' --es msg 'VoWiFi Mode: Locked to Wi-Fi Preferred.' 2>/dev/null\n");
        } else {
            sb.append("rm -f /data/local/tmp/vowifi_manual_override\n");
            sb.append("echo 'NORMAL' > /data/local/tmp/vowifi_forcer.state\n");
            sb.append("content update --uri content://telephony/siminfo --bind wfc_ims_enabled:i:1 --bind wfc_ims_mode:i:1\n");
            sb.append("am broadcast -a com.poco.opthelper.NOTIFY -n com.poco.opthelper/.NotificationReceiver --es title 'VoWiFi Sentinel' --es msg 'VoWiFi Mode: Normal (Cellular Preferred) restored.' 2>/dev/null\n");
        }
        RootShell.CommandResult res = RootShell.runScript(sb.toString());
        return res.isSuccess();
    }
}
