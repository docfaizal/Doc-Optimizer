package com.poco.opthelper;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.provider.Settings;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Insights tab backend: parses batterystats for per-app background drain,
 * runs a single-session AppOps drift scan, and manages the opt-in
 * Background Data Lock (netpolicy) + kill-list network jail.
 * All shell work is read-only except the explicitly user-triggered toggles.
 */
public class InsightsController {

    public static final String MODULE_DIR = "/data/adb/modules/poco_appops_standby";
    public static final String FLAG_NETPOLICY = MODULE_DIR + "/netpolicy_enabled";
    public static final String KILL_LIST = MODULE_DIR + "/killlist.txt";

    public static class DrainEntry {
        public String packageName;
        public String appName;
        public int uid;
        public double totalMah;
        public double cpuMah;
        public double bgCpuMah;
        public double wakelockMah;
        public double wifiBgMah;
        public double radioMah;
        public double netRxMb;
        public double netTxMb;
        public boolean whitelisted;
    }

    public static class DriftEntry {
        public String packageName;
        public String appName;
        public String mode;
        public int bucket;
    }

    public static class EnforcementState {
        public boolean netpolicyFlag;   // our opt-in flag file present
        public boolean netpolicyActive; // system Data Saver actually ON
        public int jailRules;           // iptables/ip6tables owner rules present
        public int killListEntries;
        public int whitelistCount;
        public List<DriftEntry> drifted = new ArrayList<>();
    }

    static Map<Integer, String> uidPackageMap() {
        Map<Integer, String> map = new HashMap<>();
        RootShell.CommandResult res = RootShell.run("pm list packages -U");
        if (res.isSuccess()) {
            for (String line : res.stdout.split("\n")) {
                Matcher mp = Pattern.compile("package:(\\S+) uid:(\\d+)").matcher(line.trim());
                if (mp.find()) {
                    map.put(Integer.parseInt(mp.group(2)), mp.group(1));
                }
            }
        }
        return map;
    }

    private static String appLabel(Context ctx, String pkg) {
        try {
            PackageManager pm = ctx.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return pm.getApplicationLabel(ai).toString();
        } catch (Exception e) {
            return pkg;
        }
    }

    // =====================================================================
    // TOP DRAINERS + DATA HOGS (single dumpsys batterystats pull)
    // =====================================================================
    public static List<DrainEntry> loadTopDrainers(Context ctx, Set<String> whitelist) {
        List<DrainEntry> out = new ArrayList<>();
        Map<Integer, String> uidMap = uidPackageMap();

        RootShell.CommandResult res = RootShell.run("dumpsys batterystats");
        if (!res.isSuccess() || res.stdout.isEmpty()) return out;

        boolean inPower = false;
        for (String line : res.stdout.split("\n")) {
            String t = line.trim();
            if (t.startsWith("Estimated power use (mAh):")) {
                inPower = true;
                continue;
            }
            if (!inPower) continue;
            if (t.isEmpty()) break;
            if (!t.startsWith("UID ")) continue;

            // "UID u0a508: 188 fg: 79.4 bg: 24.1 ( cpu=97.0 (...) cpu:bg=19.7 (...) wakelock=0.03 ...)"
            Matcher m = Pattern.compile("^UID (u0a(\\d+)|(\\d+)):\\s*([\\d.]+)(.*)$").matcher(t);
            if (!m.find()) continue;
            String u0a = m.group(1);
            int uidNum = m.group(2) != null ? 10000 + Integer.parseInt(m.group(2)) : Integer.parseInt(m.group(3));
            String rest = m.group(5);

            DrainEntry e = new DrainEntry();
            e.uid = uidNum;
            try { e.totalMah = Double.parseDouble(m.group(4)); } catch (Exception ignored) {}
            e.cpuMah = grab(rest, "cpu=");
            e.bgCpuMah = grab(rest, "cpu:bg=");
            e.wakelockMah = grab(rest, "wakelock=");
            e.wifiBgMah = grab(rest, "wifi:bg=");
            e.radioMah = grab(rest, "mobile_radio=");

            String pkg = uidMap.get(uidNum);
            if (pkg == null) pkg = "uid:" + u0a;
            e.packageName = pkg;
            if (uidNum == 1000) e.appName = "Android System (1000)";
            else if (uidNum == 0) e.appName = "Kernel / Root (0)";
            else e.appName = appLabel(ctx, pkg);
            e.whitelisted = whitelist.contains(pkg);
            out.add(e);
        }

        // Attach per-UID network byte totals from the same dump.
        // F18 (2026-11-13): single pass - walk the lines once tracking the
        // last seen "u0aXXX:" header (the old findEntryForBlock re-scanned
        // the full dump with indexOf per net line: O(n^2)).
        Map<Integer, DrainEntry> byUid = new HashMap<>();
        for (DrainEntry e : out) byUid.put(e.uid, e);
        Pattern net = Pattern.compile("^(Wi-Fi|Mobile) network:\\s*([\\d.]+)(\\wB) received,\\s*([\\d.]+)(\\wB) sent");
        Pattern uidHdr = Pattern.compile("^u0a(\\d+):");
        DrainEntry current = null;
        for (String line : res.stdout.split("\n")) {
            String t = line.trim();
            Matcher uh = uidHdr.matcher(t);
            if (uh.find()) {
                current = byUid.get(10000 + Integer.parseInt(uh.group(1)));
                continue;
            }
            Matcher m = net.matcher(t);
            if (!m.find()) continue;
            // Network lines belong to the nearest preceding "u0aXXX:" block
            DrainEntry e = current;
            if (e == null) continue;
            double rx = parseBytes(m.group(2), m.group(3));
            double tx = parseBytes(m.group(4), m.group(5));
            e.netRxMb += rx;
            e.netTxMb += tx;
        }

        sortDesc(out);
        return out;
    }

    /** F16 (2026-11-13): THE single numeric "key<value>" grabber - shared
     *  with UsageController (package-visible; the duplicated copy there was
     *  deleted). */
    static double grab(String s, String key) {
        Matcher m = Pattern.compile(Pattern.quote(key) + "([\\d.]+)").matcher(s);
        if (m.find()) {
            try { return Double.parseDouble(m.group(1)); } catch (Exception ignored) {}
        }
        return 0;
    }

    private static double parseBytes(String num, String unit) {
        try {
            double v = Double.parseDouble(num);
            switch (unit) {
                case "KB": return v / 1024.0;
                case "MB": return v;
                case "GB": return v * 1024.0;
                default:   return v / (1024.0 * 1024.0);
            }
        } catch (Exception ignored) {}
        return 0;
    }

    private static void sortDesc(List<DrainEntry> list) {
        java.util.Collections.sort(list, (a, b) -> Double.compare(b.totalMah, a.totalMah));
    }

    // =====================================================================
    // DRIFT SCAN (one root session for all third-party apps)
    // =====================================================================
    public static List<DriftEntry> scanDrift(Context ctx, Set<String> whitelist) {
        List<DriftEntry> drifted = new ArrayList<>();
        String cmd = "for p in $(pm list packages -3 | sed 's/package://'); do "
                + "echo \"$p|$(cmd appops get $p RUN_ANY_IN_BACKGROUND 2>/dev/null | head -n1 | sed 's/.*: //;s/;.*//')|"
                + "$(am get-standby-bucket $p 2>/dev/null)\"; done";
        RootShell.CommandResult res = RootShell.run(cmd);
        if (!res.isSuccess() || res.stdout.isEmpty()) return drifted;

        for (String line : res.stdout.split("\n")) {
            String[] parts = line.trim().split("\\|");
            if (parts.length < 3) continue;
            String pkg = parts[0].trim();
            if (pkg.isEmpty() || whitelist.contains(pkg)) continue;

            String mode = parts[1].trim();
            int bucket = -1;
            try { bucket = Integer.parseInt(parts[2].trim()); } catch (Exception ignored) {}

            // Drift is defined by AppOps MODE only. Standby buckets are
            // best-effort: MIUI PowerKeeper recalculates them (verified
            // on-device - modes hold, buckets drift back to 40). Extension
            // APKs are in-process Mihon libraries, never enforcement targets.
            boolean modeOk = "ignore".equals(mode) || mode.isEmpty();
            if (modeOk || AppOpsController.isExempt(pkg)) continue;

            DriftEntry d = new DriftEntry();
            d.packageName = pkg;
            d.appName = appLabel(ctx, pkg);
            d.mode = mode.isEmpty() ? "default" : mode;
            d.bucket = bucket;
            drifted.add(d);
        }
        return drifted;
    }

    // =====================================================================
    // ENFORCEMENT STATE
    // =====================================================================
    public static EnforcementState loadState(Context ctx) {
        EnforcementState s = new EnforcementState();
        Set<String> whitelist = AppOpsController.getActiveWhitelist(ctx);
        s.whitelistCount = whitelist.size();

        s.netpolicyFlag = RootShell.run("[ -f " + FLAG_NETPOLICY + " ]").isSuccess();
        RootShell.CommandResult np = RootShell.run("dumpsys netpolicy");
        if (np.isSuccess()) {
            for (String line : np.stdout.split("\n")) {
                if (line.contains("Restrict background:")) {
                    s.netpolicyActive = line.contains("true");
                    break;
                }
            }
        }

        RootShell.CommandResult j4 = RootShell.run("iptables -S OUTPUT 2>/dev/null | grep -c 'owner --uid-owner'");
        RootShell.CommandResult j6 = RootShell.run("ip6tables -S OUTPUT 2>/dev/null | grep -c 'owner --uid-owner'");
        try { s.jailRules = Integer.parseInt(j4.stdout.trim()); } catch (Exception ignored) {}
        try { s.jailRules += Integer.parseInt(j6.stdout.trim()); } catch (Exception ignored) {}

        List<String> kill = readKillList();
        s.killListEntries = kill.size();

        s.drifted = scanDrift(ctx, whitelist);
        return s;
    }

    // =====================================================================
    // OPT-IN LOCKS
    // =====================================================================
    public static void setNetpolicyLock(Context ctx, boolean enable) {
        if (enable) {
            RootShell.run("echo 1 > " + FLAG_NETPOLICY);
            syncNetpolicyWhitelist(ctx);
            RootShell.run("cmd netpolicy set restrict-background true");
        } else {
            RootShell.run("rm -f " + FLAG_NETPOLICY);
            RootShell.run("cmd netpolicy set restrict-background false");
        }
        RootShell.run("sh " + MODULE_DIR + "/scripts/03-netpolicy-optional.sh >/dev/null 2>&1");
    }

    public static void syncNetpolicyWhitelist(Context ctx) {
        Set<String> whitelist = AppOpsController.getActiveWhitelist(ctx);
        Map<Integer, String> uidMap = uidPackageMap();
        Map<String, Integer> pkgUid = new HashMap<>();
        for (Map.Entry<Integer, String> en : uidMap.entrySet()) pkgUid.put(en.getValue(), en.getKey());

        // F17 (2026-11-13): one script for every whitelist uid - the old loop
        // spawned one su session per package.
        StringBuilder sb = new StringBuilder();
        for (String pkg : whitelist) {
            Integer uid = pkgUid.get(pkg);
            if (uid == null || uid < 10000) continue;
            sb.append("cmd netpolicy add restrict-background-whitelist ")
              .append(uid).append("\n");
        }
        if (sb.length() > 0) RootShell.runScript(sb.toString());
    }

    public static void reapplyModuleScripts() {
        RootShell.run("sh " + MODULE_DIR + "/scripts/03-netpolicy-optional.sh");
        RootShell.run("sh " + MODULE_DIR + "/scripts/04-killlist-jail.sh");
    }

    // =====================================================================
    // KILL-LIST (ships empty; jail refuses system + whitelisted apps)
    // =====================================================================
    public static List<String> readKillList() {
        List<String> out = new ArrayList<>();
        RootShell.CommandResult res = RootShell.run("cat " + KILL_LIST + " 2>/dev/null");
        if (res.isSuccess()) {
            for (String line : res.stdout.split("\n")) {
                String t = line.trim();
                if (!t.isEmpty() && !t.startsWith("#")) out.add(t);
            }
        }
        return out;
    }

    public static void writeKillList(Context ctx, List<String> pkgs) {
        Set<String> whitelist = AppOpsController.getActiveWhitelist(ctx);
        StringBuilder sb = new StringBuilder("# Doc Optimizer network kill-list (STATIC jail - fg included)\n");
        for (String pkg : pkgs) {
            String t = pkg.trim();
            if (t.isEmpty() || whitelist.contains(t)) continue; // interlock
            sb.append(t).append("\n");
        }
        String content = sb.toString();
        // F9 (2026-11-13): multiline shell MUST go through runScript
        // (base64 -> temp file -> sh) - inline heredocs through su stdin are
        // a documented silent-failure hazard on this device (AGENTS.md 5.1).
        String script = "cat << 'EOF' > " + KILL_LIST + "\n" + content
                + "EOF\nchmod 0644 " + KILL_LIST + "\n"
                + "sh " + MODULE_DIR + "/scripts/04-killlist-jail.sh\n";
        RootShell.runScript(script);
    }

    // =====================================================================
    // WIFI METERED (guided - HyperOS CLI needs the network password)
    // =====================================================================
    public static void openWifiSettings(Context ctx) {
        try {
            ctx.startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ignored) {}
    }
}
