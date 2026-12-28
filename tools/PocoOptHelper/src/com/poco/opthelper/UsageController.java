package com.poco.opthelper;

import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Usage tab data layer #1: since-last-charge battery, parsed from a single
 * `dumpsys batterystats --charged` pull. This is the app's root advantage -
 * every UID line in the "Estimated power use (mAh)" section is parsed
 * (no sampling, no cap, uid 0/1000 included with special names).
 */
public class UsageController {

    public static class CycleEntry {
        public String packageName;
        public String appName;
        public int uid;
        public double totalMah;
        public double fgMah;
        public double bgMah;
        public double cachedMah;
        public double wakelockMah;
    }

    // fg/bg/cached groups are OPTIONAL: "UID 0: 212 fg: 0.144 ( cpu=..." has no bg:/cached:
    private static final Pattern UID_LINE = Pattern.compile("^UID (u0a(\\d+)|(\\d+)):\\s*([\\d.]+)"
            + "(?: fg:\\s*([\\d.]+))?(?: bg:\\s*([\\d.]+))?(?: cached:\\s*([\\d.]+))?\\s*(.*)$");

    // "Time on battery: 11h 5m 56s 552ms (93.5%) realtime, ..." (verified 2026-11-11)
    private static final Pattern TIME_ON_BATTERY =
            Pattern.compile("^Time on battery:\\s*(.+?)\\s*\\(([\\d.]+)%\\)\\s*realtime");

    // Summary header: "Capacity: 6099, Computed drain: 3062, actual drain: 3171-3232"
    // - Computed drain (mAh) is the whole-cycle device drain (verified 2026-11-11)
    private static final Pattern COMPUTED_DRAIN = Pattern.compile("Computed drain: ([\\d.]+)");

    /** Parse every UID row of the cycle's Estimated power use section, sorted by totalMah desc. */
    public static List<CycleEntry> loadCycleBattery() {
        @SuppressWarnings("unchecked")
        List<CycleEntry> out = (List<CycleEntry>) loadCycleBundle()[0];
        return out;
    }

    /**
     * "Time on battery" realtime string from the same dump's top section,
     * e.g. "11h 5m" (seconds and ms segments dropped). "" when absent.
     */
    public static String cycleOnBatteryLabel() {
        return (String) loadCycleBundle()[1];
    }

    /**
     * Single-pull accessor: ONE "dumpsys batterystats --charged" round trip
     * (~2MB via su) yields the per-UID cycle list, the cycle label, the
     * whole-cycle "Computed drain" total and the cycle's realtime duration
     * in ms. Callers needing more than one of these MUST use this -
     * loadCycleBattery() and cycleOnBatteryLabel() each pull the full dump
     * separately.
     * Returns {List<CycleEntry> sorted by totalMah desc,
     *          String cycleLabel ("" when absent),
     *          double cycleTotalMah (Computed drain, 0.0 when absent),
     *          long cycleRealtimeMs (Time on battery, 0 when absent) -
     *          F20: cycleStart = now - cycleRealtimeMs defines the Usage
     *          tab's one coherent window}.
     */
    public static Object[] loadCycleBundle() {
        List<CycleEntry> out = new ArrayList<>();
        String label = "";
        double cycleTotalMah = 0.0;
        long cycleRealtimeMs = 0L;

        RootShell.CommandResult res = RootShell.run("dumpsys batterystats --charged");
        if (!res.isSuccess() || res.stdout.isEmpty()) return new Object[]{out, label, cycleTotalMah};

        Map<Integer, String> uidMap = InsightsController.uidPackageMap();

        boolean inPower = false;
        for (String line : res.stdout.split("\n")) {
            String t = line.trim();

            if (cycleTotalMah == 0.0) {
                Matcher cm = COMPUTED_DRAIN.matcher(t);
                if (cm.find()) {
                    try { cycleTotalMah = Double.parseDouble(cm.group(1)); } catch (Exception ignored) {}
                }
            }

            if (label.isEmpty()) {
                Matcher tm = TIME_ON_BATTERY.matcher(t);
                if (tm.find()) {
                    // F20: exact realtime ms of the cycle (the tab's window)
                    cycleRealtimeMs = parseDur(tm.group(1).trim());
                    StringBuilder sb = new StringBuilder();
                    for (String tok : tm.group(1).trim().split("\\s+")) {
                        // drop seconds ("56s") and milliseconds ("552ms") segments
                        if (tok.endsWith("s")) continue;
                        if (sb.length() > 0) sb.append(' ');
                        sb.append(tok);
                    }
                    // just-reset cycle ("0s 123ms"): every token ends in s/ms,
                    // so render an honest "0m" instead of empty ("n/a")
                    label = sb.length() > 0 ? sb.toString() : "0m";
                }
            }

            if (t.startsWith("Estimated power use (mAh):")) {
                inPower = true;
                continue;
            }
            if (!inPower) continue;
            if (t.isEmpty()) break; // section ends at first empty line
            if (!t.startsWith("UID ")) continue;

            Matcher m = UID_LINE.matcher(t);
            if (!m.find()) continue;
            String u0a = m.group(1);
            int uidNum = m.group(2) != null ? 10000 + Integer.parseInt(m.group(2))
                                            : Integer.parseInt(m.group(3));
            String rest = m.group(8);

            CycleEntry e = new CycleEntry();
            e.uid = uidNum;
            try { e.totalMah = Double.parseDouble(m.group(4)); } catch (Exception ignored) {}
            try { e.fgMah = Double.parseDouble(m.group(5)); } catch (Exception ignored) {}
            try { e.bgMah = Double.parseDouble(m.group(6)); } catch (Exception ignored) {}
            try { e.cachedMah = Double.parseDouble(m.group(7)); } catch (Exception ignored) {}
            e.wakelockMah = InsightsController.grab(rest, "wakelock=");

            String pkg = uidMap.get(uidNum);
            if (e.totalMah == 0.0 && pkg == null) continue; // unmapped zero-drain uid
            if (pkg == null) pkg = "uid:" + u0a;
            e.packageName = pkg;
            if (uidNum == 1000) e.appName = "Android System (1000)";
            else if (uidNum == 0) e.appName = "Kernel / Root (0)";
            else e.appName = MaintainController.appNameFor(pkg);
            out.add(e);
        }

        Collections.sort(out, new Comparator<CycleEntry>() {
            @Override
            public int compare(CycleEntry a, CycleEntry b) {
                return Double.compare(b.totalMah, a.totalMah);
            }
        });
        return new Object[]{out, label, cycleTotalMah, cycleRealtimeMs};
    }

    // F16 (2026-11-13): the copied grab() was deleted - the single
    // package-visible copy lives in InsightsController.

    // ===== Events-based screen time (UsageStatsManager) ======================
    // F20 (2026-11-14): loadScreenTimeSince (the 2-event RESUMED/PAUSED walk)
    // was DELETED - on HyperOS, MIUI stops activities without PAUSED, so
    // sessions counted open-until-now and screen time inflated. The tab now
    // uses UsageEventEngine (usageDirect's 7-event engine + guardian port).
    // The baseline v2 system was removed with it (window = charge cycle now).

    /**
     * Grant the app's own GET_USAGE_STATS appop via root (the PACKAGE_USAGE_STATS
     * manifest permission alone does not enable the query). Idempotent one-liner,
     * safe to call on every refresh. Off the main thread ONLY.
     */
    public static void ensureUsageAccess() {
        RootShell.run("cmd appops set com.poco.opthelper GET_USAGE_STATS allow");
    }


    /**
     * True when the usage query actually returns at least one bucket
     * (permission + appop in effect). Off the main thread ONLY.
     */
    public static boolean usageAccessWorks() {
        UsageStatsManager usm = (UsageStatsManager)
                AppContextHolder.get().getSystemService("usagestats");
        if (usm == null) return false;

        List<UsageStats> buckets = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY,
                localMidnight(), System.currentTimeMillis());
        return buckets != null && !buckets.isEmpty();
    }

    /** Start of today in local time (HOUR_OF_DAY=0, min/sec/ms zeroed).
     *  Public: MainActivity uses it as the default (no-baseline) screen-time
     *  window start so both layers agree on the window. */
    public static long localMidnight() {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    // ===== Drill-down sources: procstats 24h, uid_io writes, per-pkg detail ==

    // "9h 22m 58s 295ms" (batterystats, spaced) AND "+1h8m55s455ms" (procstats,
    // packed) both parse via one token regex: digits + unit, ms checked first
    // so "523ms" never grabs the bare "m". (verified 2026-11-11 on device)
    private static final Pattern DUR_TOKEN = Pattern.compile("(\\d+)(ms|[dhms])");

    // batterystats detail block header: "  u0a508:" or "  1000:"
    private static final Pattern UID_HEADER =
            Pattern.compile("^\\s*(?:u0a(\\d+)|(\\d+)):\\s*$");

    // "Background for: 1h 20m 5s 381ms " (per-uid detail block; trailing space)
    private static final Pattern BG_FOR =
            Pattern.compile("^Background for:\\s*(.+?)\\s*$");

    // "<key>=<mAh> (<dur>)" inside the Estimated-power UID line's rest, e.g.
    // "screen=129 (57m 14s 573ms)", "wakelock=0.0498 (19s 925ms)"; duration is
    // optional ("cpu:fg=9.09" appears bare). Values kept as exact dump strings.
    private static final Pattern SUB_MAH = Pattern.compile(
            "=([\\d.]+)(?:\\s+\\(([^)]*)\\))?");

    /** {"<mAh>", "<dur>" or null} for exact "<key>=<mAh> (<dur>)" in a UID
     *  line rest, or null when the key is absent. */
    private static String[] subMahParts(String rest, String key) {
        Matcher m = Pattern.compile(Pattern.quote(key) + SUB_MAH.pattern())
                .matcher(rest);
        if (m.find()) return new String[]{m.group(1), m.group(2)};
        return null;
    }

    /** "9h 22m 58s 295ms" -> ms; empty/null/unmatched -> 0. */
    public static long parseDur(String s) {
        long ms = 0;
        if (s == null || s.isEmpty()) return 0;
        Matcher m = DUR_TOKEN.matcher(s);
        while (m.find()) {
            long v = Long.parseLong(m.group(1));
            String u = m.group(2);
            if (u.equals("d")) ms += v * 86400000L;
            else if (u.equals("h")) ms += v * 3600000L;
            else if (u.equals("m")) ms += v * 60000L;
            else if (u.equals("s")) ms += v * 1000L;
            else ms += v; // "ms"
        }
        return ms;
    }

    /** Exact ms -> "1h 8m 55s 455ms" (only non-zero units; 0 -> "0ms"). */
    private static String fmtMs(long ms) {
        if (ms <= 0) return "0ms";
        StringBuilder sb = new StringBuilder();
        long d = ms / 86400000L; ms %= 86400000L;
        long h = ms / 3600000L;  ms %= 3600000L;
        long m = ms / 60000L;    ms %= 60000L;
        long s = ms / 1000L;     ms %= 1000L;
        if (d > 0) sb.append(d).append("d ");
        if (h > 0) sb.append(h).append("h ");
        if (m > 0) sb.append(m).append("m ");
        if (s > 0) sb.append(s).append("s ");
        if (ms > 0 || sb.length() == 0) sb.append(ms).append("ms");
        return sb.toString().trim();
    }

    /** Parsed drill-down fields for one package; the usage-tab culprit card
     *  is the only consumer. Null field = dump had no data for it (the card
     *  renders "no data" / em-dash, never a fake 0.0). */
    public static class PkgDetail {
        public String appName;
        // Estimated-power UID line, verbatim dump strings (null = line absent)
        public String totalMah, fgMah, bgMah;
        // "cpu=" / "cpu:bg=" sub-keys, split into mAh + duration (null = absent)
        public String cpuMah, cpuDur, cpuBgMah, cpuBgDur;
        // per-uid detail block "Background for:", fmtMs-normalized (null = absent)
        public String bgForDur;
        // uid_io writes, humanBytes-rendered (null = no data)
        public String ufsTotal, ufsFg, ufsBg;
    }

    /**
     * Drill-down fields for one package: since-last-charge battery from the
     * Estimated power use UID line (total/fg/bg verbatim + "cpu="/"cpu:bg="
     * sub-keys split into mAh and duration), Background run time from the
     * per-uid detail block, and total UFS write bytes from /proc/uid_io/stats
     * (col order: uid fg_rchar fg_wchar fg_read_bytes fg_write_bytes bg_rchar
     * bg_wchar bg_read_bytes bg_write_bytes fg_fsync bg_fsync - writes = col 5
     * + col 9). uid == -1 -> ufs fields null ("no data") and no battery block.
     * Two single-line RootShell.run pulls, never runScript. Off the main
     * thread ONLY.
     */
    public static PkgDetail loadPkgDetail(String pkg, int uid) {
        PkgDetail d = new PkgDetail();
        d.appName = MaintainController.appNameFor(pkg);

        // 1. batterystats per-uid block + Estimated-power UID line (same pull)
        if (uid > 0) {
            RootShell.CommandResult res = RootShell.run("dumpsys batterystats --charged " + pkg);
            if (res.isSuccess()) {
                String[] lines = res.stdout.split("\n");

                // Estimated power use line: "UID u0a508: 306 fg: 94.2 bg: 4.33
                // cached: 0.731 ( screen=... cpu=... cpu:fg=... cpu:bg=...
                // wakelock=0.0498 (19s 925ms) )" - mAh values kept verbatim.
                for (String line : lines) {
                    Matcher m = UID_LINE.matcher(line.trim());
                    if (!m.find()) continue;
                    int cand = m.group(2) != null
                            ? 10000 + Integer.parseInt(m.group(2))
                            : Integer.parseInt(m.group(3));
                    if (cand != uid) continue;
                    d.totalMah = m.group(4);
                    d.fgMah = m.group(5);
                    d.bgMah = m.group(6);
                    String restv = m.group(8);
                    String[] cpu = subMahParts(restv, "cpu");
                    if (cpu != null) {
                        d.cpuMah = cpu[0];
                        d.cpuDur = cpu[1] != null ? fmtMs(parseDur(cpu[1])) : null;
                    }
                    String[] cpuBg = subMahParts(restv, "cpu:bg");
                    if (cpuBg != null) {
                        d.cpuBgMah = cpuBg[0];
                        d.cpuBgDur = cpuBg[1] != null ? fmtMs(parseDur(cpuBg[1])) : null;
                    }
                    break;
                }

                // per-uid detail block: Background run time
                int blockStart = -1;
                for (int i = 0; i < lines.length; i++) {
                    Matcher h = UID_HEADER.matcher(lines[i]);
                    if (!h.matches()) continue;
                    int cand = h.group(1) != null
                            ? 10000 + Integer.parseInt(h.group(1))   // u0a508 -> 10508
                            : Integer.parseInt(h.group(2));          // "1000:" -> 1000
                    if (cand == uid) { blockStart = i; break; }
                }
                if (blockStart >= 0) {
                    for (int i = blockStart + 1; i < lines.length; i++) {
                        if (UID_HEADER.matcher(lines[i]).matches()) break;
                        Matcher bg = BG_FOR.matcher(lines[i].trim());
                        if (bg.matches()) {
                            d.bgForDur = fmtMs(parseDur(bg.group(1).trim()));
                            break;
                        }
                    }
                }
            }
        }

        // 2. UFS write bytes for this uid (uid 0 rows are real, only -1 means
        //    screen-time-only -> no uid to look up)
        if (uid >= 0) {
            RootShell.CommandResult res = RootShell.run("cat /proc/uid_io/stats");
            long fgW = 0, bgW = 0;
            boolean found = false;
            if (res.isSuccess()) {
                for (String line : res.stdout.split("\n")) {
                    String[] p = line.trim().split("\\s+");
                    if (p.length > 8 && p[0].equals(String.valueOf(uid))) {
                        try {
                            fgW = Long.parseLong(p[4]);
                            bgW = Long.parseLong(p[8]);
                            found = true;
                        } catch (NumberFormatException ignored) {}
                        break;
                    }
                }
            }
            if (found) {
                d.ufsTotal = humanBytes(fgW + bgW);
                d.ufsFg = humanBytes(fgW);
                d.ufsBg = humanBytes(bgW);
            }
        }
        return d;
    }

    /** Display-only byte size; the exact byte counts are printed alongside. */
    private static String humanBytes(long b) {
        if (b >= 1073741824L) return String.format(java.util.Locale.US, "%.2f GB", b / 1073741824.0);
        if (b >= 1048576L) return String.format(java.util.Locale.US, "%.1f MB", b / 1048576.0);
        if (b >= 1024L) return String.format(java.util.Locale.US, "%.1f KB", b / 1024.0);
        return b + " B";
    }
}
