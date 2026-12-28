package com.poco.opthelper;

/**
 * Drain Switchboard: instant, reversible battery-state switches.
 * Every setter writes via RootShell and every getter reads live state -
 * nothing is cached, nothing persists invisibly.
 */
public class Switchboard {

    // ---- WiFi background scanning ---------------------------------------
    public static void setWifiScan(boolean on) {
        RootShell.run("settings put global wifi_scan_always_enabled " + (on ? "1" : "0"));
    }
    public static boolean isWifiScanOn() {
        return "1".equals(RootShell.run("settings get global wifi_scan_always_enabled").stdout.trim());
    }

    // ---- Bluetooth --------------------------------------------------------
    public static void setBluetooth(boolean on) {
        RootShell.run("svc bluetooth " + (on ? "enable" : "disable"));
    }
    public static boolean isBluetoothOn() {
        RootShell.CommandResult r = RootShell.run("settings get global bluetooth_on");
        String v = r.stdout.trim();
        if ("1".equals(v)) return true;
        if ("0".equals(v)) return false;
        return RootShell.run("dumpsys bluetooth_manager").stdout.contains("state: on");
    }

    // ---- Mobile data -------------------------------------------------------
    public static void setMobileData(boolean on) {
        RootShell.run("svc data " + (on ? "enable" : "disable"));
    }
    public static boolean isMobileDataOn() {
        String v = RootShell.run("settings get global mobile_data").stdout.trim();
        return "1".equals(v) || "2".equals(v);
    }

    // ---- Cast / mDNS block (KERNEL-level: GMS cannot undo iptables) -------
    // Matches ONLY multicast destinations (224.0.0.251 / ff02::fb) for GMS's
    // uid - Private DNS (DoT, unicast tcp/853) is completely unaffected.
    public static final String CAST_FLAG = "/data/adb/modules/poco_appops_standby/cast_blocked";

    public static void setCastBlocked(boolean block) {
        StringBuilder sb = new StringBuilder();
        String gmsUid = "$(pm list packages -U | grep 'package:com.google.android.gms ' | grep -oE 'uid:[0-9]+' | cut -d: -f2)";
        if (block) {
            sb.append("touch ").append(CAST_FLAG).append("; ");
            sb.append("[ -n \"").append(gmsUid).append("\" ] && { iptables -C OUTPUT -m owner --uid-owner ")
              .append(gmsUid).append(" -d 224.0.0.251 -j DROP 2>/dev/null || iptables -I OUTPUT -m owner --uid-owner ")
              .append(gmsUid).append(" -d 224.0.0.251 -j DROP; }; ");
            sb.append("[ -n \"").append(gmsUid).append("\" ] && { ip6tables -C OUTPUT -m owner --uid-owner ")
              .append(gmsUid).append(" -d ff02::fb -j DROP 2>/dev/null || ip6tables -I OUTPUT -m owner --uid-owner ")
              .append(gmsUid).append(" -d ff02::fb -j DROP; }");
        } else {
            sb.append("rm -f ").append(CAST_FLAG).append("; ");
            sb.append("[ -n \"").append(gmsUid).append("\" ] && iptables -D OUTPUT -m owner --uid-owner ")
              .append(gmsUid).append(" -d 224.0.0.251 -j DROP 2>/dev/null; ");
            sb.append("[ -n \"").append(gmsUid).append("\" ] && ip6tables -D OUTPUT -m owner --uid-owner ")
              .append(gmsUid).append(" -d ff02::fb -j DROP 2>/dev/null");
        }
        RootShell.run(sb.toString());
    }
    public static boolean isCastBlocked() {
        try {
            return Integer.parseInt(RootShell.run(
                    "iptables -S OUTPUT 2>/dev/null | grep -c '224.0.0.251'").stdout.trim()) > 0;
        } catch (Exception e) { return false; }
    }

    // ---- GMS BODY_SENSORS (pm-level: verified to persist) ------------------
    public static void setBodySensorsAllowed(boolean allow) {
        RootShell.run("pm " + (allow ? "grant" : "revoke")
                + " com.google.android.gms android.permission.BODY_SENSORS");
    }
    public static boolean isBodySensorsAllowed() {
        return RootShell.run("dumpsys package com.google.android.gms")
                .stdout.contains("android.permission.BODY_SENSORS: granted=true");
    }

    // ---- Location master switch (cmd location) -----------------------------
    public static void setLocation(boolean on) {
        RootShell.run("cmd location set-location-enabled " + (on ? "true" : "false"));
    }
    public static boolean isLocationOn() {
        return RootShell.run("cmd location is-location-enabled").stdout.trim().contains("true");
    }

    // ---- NFC ----------------------------------------------------------------
    public static void setNfc(boolean on) {
        RootShell.run("svc nfc " + (on ? "enable" : "disable"));
    }
    public static boolean isNfcOn() {
        // settings global nfc_on is unpopulated on this build - dumpsys is reliable
        return RootShell.run("dumpsys nfc").stdout.contains("mState=on");
    }

    // ---- Night Doze (manual; exits automatically on screen-on/charge) -----
    public static RootShell.CommandResult forceDeepIdle() {
        // Night-drain anchor (v1.7.5): snapshot battery at every engage -
        // last toggle wins (user ruling 2026-11-14); the 07:00 notification
        // consumes it. One tiny prefs write, best-effort.
        NightDrainAnchor.record();
        return RootShell.run("dumpsys deviceidle force-idle deep");
    }
    public static RootShell.CommandResult exitDeepIdle() {
        // 'unforce' is the documented resume-after-force-idle reset (this build
        // has it; disable+enable does NOT clear mForceIdle - verified 2026-11-11).
        return RootShell.run("dumpsys deviceidle unforce");
    }
    /** Cheap ground-truth state probe: "true"/"false", or null if the probe
     *  itself failed (caller falls back to the persisted preference). */
    public static Boolean isForceIdleSet() {
        RootShell.CommandResult r = RootShell.run("dumpsys deviceidle get force");
        if (!r.isSuccess()) return null;
        String s = r.stdout.trim();
        return s.equals("true") ? Boolean.TRUE
             : s.equals("false") ? Boolean.FALSE : null;
    }
    public static void forceNightDoze() {
        forceDeepIdle();
    }
    public static void exitDoze() {
        exitDeepIdle();
    }
    public static boolean isDozeEngaged() {
        String s = RootShell.run("dumpsys deviceidle get deep").stdout.trim();
        return s.contains("IDLE");
    }

    // ---- Profiles -----------------------------------------------------------
    /** One tap before starting a consultation on the laptop: un-idles the
     *  messaging pair so their push pipeline is warm. Harmless to leave on. */
    public static void messagingBoost() {
        RootShell.run("am set-inactive false com.whatsapp; am set-inactive false com.whatsapp.w4b; "
                + "am set-inactive false com.google.android.apps.messaging");
    }

    /** Returns everything to the battery-optimal default state. */
    public static void dailySaver(android.content.Context ctx) {
        setWifiScan(false);
        AppOpsController.applyFullStandbyProfile(ctx);
        AppOpsController.reassertRestrictedBuckets(ctx);
    }

    // ---- HyperOS interference probe (POKE - writes one GMS op) -------------
    // F14 (2026-11-13): the "re-grant check" writes ACTIVITY_RECOGNITION
    // ignore, so the probe is NOT read-only. Relabeled to say so (smallest
    // change that keeps the diagnostic value).
    public static String probeHyperOs() {
        StringBuilder sb = new StringBuilder();
        sb.append("-- PowerKeeper / MIUI battery components (process state) --\n");
        RootShell.CommandResult pk = RootShell.run(
                "ps -A -o USER,PID,TIME,ARGS | grep -E 'powerkeeper|joyose|securitycenter$|miui.daemon' | grep -v grep");
        sb.append(pk.stdout.isEmpty() ? "(none running)\n" : pk.stdout + "\n");
        sb.append("-- PowerKeeper private settings files (read-only listing) --\n");
        RootShell.CommandResult pf = RootShell.run(
                "ls /data/user_de/0/com.miui.powerkeeper/shared_prefs/ 2>/dev/null | head -8");
        sb.append(pf.stdout.isEmpty() ? "(no prefs dir readable)\n" : pf.stdout + "\n");
        sb.append("-- Doze controller right now --\n");
        RootShell.CommandResult di = RootShell.run(
                "dumpsys deviceidle | grep -E 'mState=|mLightState=|mDeepEnabled|mLightEnabled' | head -4");
        sb.append(di.stdout).append("\n");
        sb.append("-- GMS op re-grant check (set ignore, read back) --\n");
        RootShell.run("cmd appops set com.google.android.gms ACTIVITY_RECOGNITION ignore");
        String mode = RootShell.run("cmd appops get com.google.android.gms ACTIVITY_RECOGNITION").stdout.trim();
        sb.append(mode).append("\n");
        sb.append(mode.contains("allow")
                ? ">> RE-GRANTED INSTANTLY: an active component (GMS itself or PowerKeeper) is resetting GMS ops in real time.\n"
                : ">> Mode held - re-granter not active at this moment.\n");
        return sb.toString();
    }
}
