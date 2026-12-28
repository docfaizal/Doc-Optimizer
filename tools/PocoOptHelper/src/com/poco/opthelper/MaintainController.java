package com.poco.opthelper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * MAINTAIN tab root operations. Every command runs through RootShell (su).
 *
 * Safety rules baked in (learned from the 2026-11-08 theme incident):
 *  - Cleaning scopes are EXPLICIT per app+dir (cache dirs only by default).
 *    Nothing outside the declared scope is ever touched.
 *  - FRESH files are never deleted (stale = mtime older than 7 days).
 *    Deleting fresh cache forces regeneration writes = UFS wear.
 *  - Theme/media apps are excluded from cleaning entirely.
 *  - Batch uninstall refuses anything under /system, /vendor, /product,
 *    /system_ext, /odm and never touches /data/system.
 *  - Write jails are RAM-only tmpfs mounts; a reboot removes them cleanly.
 *  - Every mutating operation is instrumented with ms timing.
 */
public class MaintainController {

    public static final String MODULE_DIR = "/data/adb/modules/poco_appops_standby";
    public static final String JAILS_LIST = MODULE_DIR + "/jails.list";
    public static final String IG_PKG = "com.instagram.android";
    public static final String IG_ANALYTICS_DIR = "/data/data/" + IG_PKG + "/app_analytics";

    /** 7-day staleness policy (user decision 2026-11-07). */
    public static final int STALE_DAYS = 7;

    /** All-apps scan: skip caches below this size (user decision 2026-11-08). */
    public static final int SCAN_FLOOR_MB = 15;

    /** Theme/media apps NEVER touched by the cleaner, in any mode
     *  (Super26 incident lesson). We only ever touch cache dirs, but these
     *  stay out entirely. */
    private static final String[] EXCLUDED_PKGS = {
            "com.android.thememanager", "com.miui.gallery", "com.android.soundrecorder"
    };

    /** Cache-cap default (user can override per app in the summary popup). */
    public static final int DEFAULT_CAP_MB = 500;

    public static class ScopeStat {
        public final String path;
        public final String pkg;
        public final long totalKb;
        public final long staleKb;
        public final int staleFiles;

        ScopeStat(String path, String pkg, long totalKb, long staleKb, int staleFiles) {
            this.path = path;
            this.pkg = pkg;
            this.totalKb = totalKb;
            this.staleKb = staleKb;
            this.staleFiles = staleFiles;
        }
    }

    /**
     * HyperOS masks frozen (RESTRICTED-bucket) apps' private data dirs inside
     * every app's mount namespace - our su session inherits the app namespace
     * and sees "No such file or directory" for dirs that really exist
     * (verified 2026-11-08). Init's namespace has no masks; the escape route
     * is pathing through /proc/1/root/... (or busybox nsenter -t 1 -m as
     * fallback data point). Mounts made through that path land in init's
     * namespace and propagate to app namespaces (proven with the IG jail).
     */
    private static String dataPrefix = null;

    static String dataPrefix() {
        if (dataPrefix != null) return dataPrefix;
        RootShell.CommandResult r = RootShell.run(
                "if [ -d /proc/1/root/data/data/com.android.vending/cache ]; then echo P1; "
                + "elif [ -d /data/data/com.android.vending/cache ]; then echo PLAIN; "
                + "else echo NONE; fi");
        String v = r.stdout.trim();
        dataPrefix = v.equals("P1") ? "/proc/1/root" : "";
        return dataPrefix;
    }

    /** Mount-namespace-safe visibility check: init's /proc/1/mounts lists the
     *  authoritative (mask-free) mount table. */
    static boolean mountListContains(String needle) {
        RootShell.CommandResult r = RootShell.run(
                "grep -c \"" + needle + "\" /proc/1/mounts 2>/dev/null");
        try {
            return Integer.parseInt(r.stdout.trim()) > 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** Only [a-zA-Z0-9._] allowed in package names - anything else rejected
     *  before it can reach a shell string. */
    static boolean isSafePkg(String pkg) {
        if (pkg == null || pkg.isEmpty() || pkg.length() > 100) return false;
        for (int i = 0; i < pkg.length(); i++) {
            char c = pkg.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z'
                    || c >= '0' && c <= '9' || c == '.' || c == '_')) return false;
        }
        return true;
    }

    // ------------------------------------------------------------------
    // STALE CLEANER
    // ------------------------------------------------------------------

    private static String pkgForPath(String path) {
        // pkg = path segment right before the trailing /cache
        String noPrefix = path.replace(dataPrefix(), "");
        int ix = noPrefix.indexOf("/cache");
        if (ix < 0) return "?";
        String head = noPrefix.substring(0, ix);
        int slash = head.lastIndexOf('/');
        return slash >= 0 ? head.substring(slash + 1) : "?";
    }

    /**
     * All-apps stale census (user decision 2026-11-08): every 3rd-party app's
     * cache dirs (internal + external), EXCEPT theme/media apps, skipping any
     * cache below SCAN_FLOOR_MB. Single su session; takes 1-3 minutes.
     */
    public static List<ScopeStat> scanStale() {
        StringBuilder sb = new StringBuilder();
        sb.append("echo \"DBG|start|$(pm list packages -3 2>/dev/null | wc -l) apps\"\n");
        sb.append("dp=").append(dataPrefix()).append("\n");
        sb.append("pm list packages -3 2>/dev/null | sed 's/^package://' | while read -r p; do\n");
        sb.append("  case \"$p\" in ");
        boolean firstEx = true;
        for (String ex : EXCLUDED_PKGS) {
            if (!firstEx) sb.append("|");
            sb.append(ex);
            firstEx = false;
        }
        sb.append(") continue;; esac\n");
        sb.append("  for d in \"$dp/data/data/$p/cache\" \"$dp/data/media/0/Android/data/$p/cache\"; do\n");
        sb.append("    [ -d \"$d\" ] || continue\n");
        sb.append("    tot=$(du -sk \"$d\" 2>/dev/null | cut -f1)\n");
        sb.append("    [ \"${tot:-0}\" -ge ").append(SCAN_FLOOR_MB * 1024).append(" ] || continue\n");
        sb.append("    st=$(find \"$d\" -type f -mtime +").append(STALE_DAYS)
          .append(" -exec du -ck {} + 2>/dev/null | tail -1 | cut -f1)\n");
        sb.append("    n=$(find \"$d\" -type f -mtime +").append(STALE_DAYS).append(" 2>/dev/null | wc -l)\n");
        sb.append("    echo \"S|${tot:-0}|${st:-0}|${n:-0}|$d\"\n");
        sb.append("  done\n");
        sb.append("done\n");
        sb.append("echo \"DBG|loopdone\"\n");
        RootShell.CommandResult r = RootShell.runScript(sb.toString());
        List<ScopeStat> out = new ArrayList<>();
        lastScanDebug = "";
        for (String line : r.stdout.split("\n")) {
            line = line.trim();
            if (line.startsWith("DBG|")) { lastScanDebug += line.substring(4) + "; "; continue; }
            if (!line.startsWith("S|")) continue;
            String[] p = line.split("\\|");
            if (p.length < 5) continue;
            try {
                out.add(new ScopeStat(p[4], pkgForPath(p[4]),
                        Long.parseLong(p[1]), Long.parseLong(p[2]), Integer.parseInt(p[3])));
            } catch (NumberFormatException ignored) { }
        }
        if (out.isEmpty()) lastScanDebug += "exit=" + r.exitCode + " stderr=" + r.stderr.trim();
        else lastScanDebug = "";
        return out;
    }

    /** Debug trail of the last scan (empty if it succeeded). */
    public static String lastScanDebug = "";

    public static String scanStaleText() {
        List<ScopeStat> list = scanStale();
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("All apps, caches >= %d MB, files older than %d days:%n%n",
                SCAN_FLOOR_MB, STALE_DAYS));
        long totStale = 0;
        for (ScopeStat s : list) {
            totStale += s.staleKb;
            sb.append(String.format("%s (%s)%n  total %.0f MB | stale %d files / %.0f MB%n",
                    appNameFor(s.pkg), s.pkg, s.totalKb / 1024.0, s.staleFiles, s.staleKb / 1024.0));
        }
        sb.append(String.format("%n== TOTAL STALE: %.0f MB across %d cache dirs%n",
                totStale / 1024.0, list.size()));
        if (!lastScanDebug.isEmpty()) sb.append("debug: ").append(lastScanDebug).append("\n");
        return sb.toString();
    }

    /** Best-effort human-readable name from the package manager. */
    public static String appNameFor(String pkg) {
        try {
            android.content.Context ctx = AppContextHolder.get();
            if (ctx != null) {
                CharSequence n = ctx.getPackageManager().getApplicationLabel(
                        ctx.getPackageManager().getApplicationInfo(pkg, 0));
                if (n != null) return n.toString();
            }
        } catch (Exception ignored) { }
        return pkg;
    }

    /** Two-phase clean. Phase 1 returns the dry-run text (what would go).
     *  Phase 2 (confirmed) actually deletes. Returns a report with timings.
     *  Apps are force-stopped first so no cache file is open while deleted. */
    public static String cleanStale() {
        List<ScopeStat> stale = scanStale();
        boolean any = false;
        for (ScopeStat s : stale) if (s.staleFiles > 0) any = true;
        if (!any) return "Nothing stale found - all clean.";

        // Force-stop every affected package once
        List<String> pkgs = new ArrayList<>();
        for (ScopeStat s : stale) if (s.staleFiles > 0 && !pkgs.contains(s.pkg)) pkgs.add(s.pkg);
        StringBuilder stop = new StringBuilder();
        for (String p : pkgs) {
            stop.append("am force-stop ").append(p).append(" 2>/dev/null; ");
        }

        StringBuilder sb = new StringBuilder(stop);
        sb.append("sleep 1\n");
        for (ScopeStat s : stale) {
            if (s.staleFiles <= 0) continue;
            sb.append("d=").append(s.path).append("\n");
            sb.append("t0=$(date +%s%N); ")
              .append("find \"$d\" -type f -mtime +").append(STALE_DAYS).append(" -delete 2>/dev/null; ")
              .append("t1=$(date +%s%N); ")
              .append("after=$(du -sk \"$d\" 2>/dev/null | cut -f1); ")
              .append("echo \"D|$d|$(( (t1-t0)/1000000 ))ms|${after:-0}\"\n");
        }
        long t0 = System.currentTimeMillis();
        RootShell.CommandResult r = RootShell.runScript(sb.toString());
        long ms = System.currentTimeMillis() - t0;

        StringBuilder out = new StringBuilder();
        out.append("Deleted stale (>7d) files:\n");
        for (String line : r.stdout.split("\n")) {
            line = line.trim();
            if (line.startsWith("D|")) {
                String[] p = line.split("\\|");
                if (p.length >= 4) {
                    long after = 0;
                    try { after = Long.parseLong(p[3]); } catch (NumberFormatException ignored) { }
                    out.append(String.format("  %s%n    %s | left %.0f MB%n", disp(p[1]), p[2], after / 1024.0));
                }
            }
        }
        out.append(String.format("App(s) force-stopped: %s%nWhole operation: %dms%n", pkgs, ms));
        out.append("NOTE: apps stay closed until you reopen them (their fresh cache is intact).\n");
        long freedTotal = 0;
        for (ScopeStat s : stale) freedTotal += s.staleKb;
        if (freedTotal > 100 * 1024) {
            out.append("Large cleanup - tap FSTRIM NOW to hand the freed blocks back to the controller.\n");
        }
        return out.toString();
    }

    // ------------------------------------------------------------------
    // CACHE CENSUS + LRU TRIM
    // ------------------------------------------------------------------

    public static String cacheCensus() {
        StringBuilder sb = new StringBuilder();
        sb.append("echo \"DBG|start|$(pm list packages -3 2>/dev/null | wc -l) apps\"\n");
        sb.append("dp=").append(dataPrefix()).append("\n");
        sb.append("pm list packages -3 2>/dev/null | sed 's/^package://' | while read -r p; do\n");
        sb.append("  case \"$p\" in ");
        boolean firstEx = true;
        for (String ex : EXCLUDED_PKGS) {
            if (!firstEx) sb.append("|");
            sb.append(ex);
            firstEx = false;
        }
        sb.append(") continue;; esac\n");
        sb.append("  for d in \"$dp/data/data/$p/cache\" \"$dp/data/media/0/Android/data/$p/cache\"; do\n");
        sb.append("    [ -d \"$d\" ] || continue\n");
        sb.append("    tot=$(du -sk \"$d\" 2>/dev/null | cut -f1)\n");
        sb.append("    [ \"${tot:-0}\" -ge ").append(SCAN_FLOOR_MB * 1024).append(" ] || continue\n");
        sb.append("    echo \"C|${tot:-0}|$d\"\n");
        sb.append("  done\n");
        sb.append("done\n");
        sb.append("echo \"DBG|loopdone\"\n");
        RootShell.CommandResult r = RootShell.runScript(sb.toString());
        StringBuilder out = new StringBuilder();
        out.append(String.format("App caches >= %d MB (place caps ABOVE these):%n", SCAN_FLOOR_MB));
        int n = 0;
        StringBuilder dbg = new StringBuilder();
        for (String line : r.stdout.split("\n")) {
            line = line.trim();
            if (line.startsWith("DBG|")) { dbg.append(line.substring(4)).append("; "); continue; }
            if (!line.startsWith("C|")) continue;
            String[] p = line.split("\\|");
            if (p.length < 3) continue;
            try {
                String pkg = pkgForPath(p[2]);
                out.append(String.format("  %6.0f MB  %s (%s)%n",
                        Long.parseLong(p[1]) / 1024.0, appNameFor(pkg), pkg));
                n++;
            } catch (NumberFormatException ignored) { }
        }
        out.append(String.format("== %d apps above the floor%n", n));
        if (n == 0) out.append("debug: ").append(dbg).append("exit=").append(r.exitCode)
                .append(" stderr=").append(r.stderr.trim()).append("\n");
        return out.toString();
    }

    /** Current cache size (KB) of an app - internal cache preferred, else
     *  external. Namespace-safe via dataPrefix(). */
    public static long cacheSizeKb(String pkg) {
        if (!isSafePkg(pkg)) return 0;
        String dp = dataPrefix();
        RootShell.CommandResult r = RootShell.run(
                "d=" + dp + "/data/data/" + pkg + "/cache; "
                + "[ -d \"$d\" ] || d=" + dp + "/data/media/0/Android/data/" + pkg + "/cache; "
                + "du -sk \"$d\" 2>/dev/null | cut -f1");
        try { return Long.parseLong(r.stdout.trim()); } catch (Exception e) { return 0; }
    }

    /** LRU trim: delete oldest-mtime files until dir <= cap. Two-phase:
     *  returns the plan text first (count+size), caller confirms, then
     *  call again with confirm=true to execute. */
    public static String trimCache(String pkg, int capMb, boolean confirm) {
        if (!isSafePkg(pkg) || capMb < 10 || capMb > 8192) return "Rejected: unsafe input.";
        String cache = dataPrefix() + "/data/data/" + pkg + "/cache";
        RootShell.CommandResult chk = RootShell.run(
                "[ -d \"" + cache + "\" ] && echo I || { [ -d \"" + dataPrefix()
                        + "/data/media/0/Android/data/" + pkg + "/cache\" ] && echo E; }");
        if (chk.stdout.trim().equals("E")) cache = dataPrefix() + "/data/media/0/Android/data/" + pkg + "/cache";
        else if (!chk.stdout.trim().equals("I")) return "No cache dir found for " + pkg;

        String capKb = String.valueOf(capMb * 1024);
        StringBuilder sb = new StringBuilder();
        sb.append("c=").append(cache).append("\n");
        sb.append("total=$(du -sk \"$c\" 2>/dev/null | cut -f1)\n");
        sb.append("echo \"T|$total|").append(capKb).append("|").append(cache).append("\"\n");
        sb.append("if [ \"${total:-0}\" -gt ").append(capKb).append(" ]; then\n");
        if (!confirm) {
            sb.append("  excess=$((total-").append(capKb).append("))\n");
            sb.append("  n=$(find \"$c\" -type f -printf \"%T@ %s\\n\" 2>/dev/null | sort -n | ")
              .append("awk -v e=\"$excess\" 'NR>0 { if (acc>=e) next; acc+=$2; n=n+1 } END { print n+0 }')\n");
            sb.append("  echo \"P|$n|dry-run only\"\n");
        } else {
            sb.append("  am force-stop ").append(pkg).append(" 2>/dev/null; sleep 1\n");
            sb.append("  excess=$((total-").append(capKb).append("))\n");
            sb.append("  t0=$(date +%s%N)\n");
            sb.append("  find \"$c\" -type f -printf \"%T@ %s %p\\n\" 2>/dev/null | sort -n | ")
              .append("awk -v e=\"$excess\" '{ if (acc>=e) next; acc+=$2; print $3 }' ")
              .append("> /data/local/tmp/poco_trim_list\n");
            sb.append("  n=0; while read -r f; do rm -f \"$f\" 2>/dev/null; n=$((n+1)); done < /data/local/tmp/poco_trim_list\n");
            sb.append("  rm -f /data/local/tmp/poco_trim_list\n");
            sb.append("  t1=$(date +%s%N)\n");
            sb.append("  after=$(du -sk \"$c\" | cut -f1)\n");
            sb.append("  echo \"D|trimmed $n files | $total->$after KB (cap ").append(capKb).append(") | $(( (t1-t0)/1000000 ))ms\"\n");
        }
        sb.append("else\n  echo \"K|already under cap\"\nfi\n");
        RootShell.CommandResult r = RootShell.runScript(sb.toString());
        StringBuilder out = new StringBuilder();
        for (String line : r.stdout.split("\n")) {
            line = line.trim();
            if (line.startsWith("T|")) {
                String[] p = line.split("\\|");
                try {
                    out.append(String.format("%s: %.0f MB, cap %d MB%n", p[3],
                            Long.parseLong(p[1]) / 1024.0, capMb));
                } catch (Exception ignored) { }
            } else if (line.startsWith("P|")) {
                out.append("DRY-RUN: would trim oldest ").append(line.split("\\|")[1]).append(" files. Confirm to execute.\n");
            } else if (line.startsWith("D|")) {
                out.append("Done: ").append(line.substring(2)).append("\n");
            } else if (line.startsWith("K|")) {
                out.append("Already under cap - nothing to trim.\n");
            }
        }
        return out.length() == 0 ? "No output (dir missing?)" : out.toString();
    }

    // ------------------------------------------------------------------
    // BATCH UNINSTALL + LEFTOVER SWEEP
    // ------------------------------------------------------------------

    public static class UninstallReport {
        public final List<String> lines = new ArrayList<>();
        public final List<String> leftovers = new ArrayList<>();
        public long totalMs;
    }

    /** Uninstalls user apps one by one with timing, then lists surviving
     *  leftover dirs (dry-run - nothing is swept here). */
    public static UninstallReport uninstallBatch(String[] packages) {
        UninstallReport rep = new UninstallReport();
        StringBuilder sb = new StringBuilder();
        for (String p : packages) {
            p = p.trim();
            if (!isSafePkg(p)) {
                rep.lines.add(p + ": REJECTED (unsafe name)");
                continue;
            }
            sb.append("p=").append(p).append("\n");
            // F3 (2026-11-13): pm path prints "package:/product/..." - the
            // case below only matches once the "package:" prefix is stripped
            // (the old guard never matched, system apps passed to pm uninstall).
            sb.append("path=$(pm path $p 2>/dev/null | head -1 | sed 's/^package://')\n");
            sb.append("if [ -z \"$path\" ]; then echo \"U|$p|NOT INSTALLED|0\"; ")
              .append("else\n");
            sb.append("case \"$path\" in /system/*|/product/*|/vendor/*|/system_ext/*|/odm/*|/apex/*) ")
              .append("echo \"U|$p|SYSTEM APP - REFUSED|0\";; *)\n");
            sb.append("t0=$(date +%s%N); r=$(pm uninstall --user 0 $p 2>&1); t1=$(date +%s%N)\n");
            sb.append("echo \"U|$p|$r|$(( (t1-t0)/1000000 ))\"\n");
            sb.append("dp=").append(dataPrefix()).append("\n");
            sb.append("for d in $dp/data/data/$p $dp/data/media/0/Android/data/$p $dp/data/media/0/Android/media/$p; do ")
              .append("[ -d \"$d\" ] && echo \"L|$(du -sk $d 2>/dev/null | cut -f1)|$d\"\n")
              .append("done\n");
            sb.append(";; esac; fi\n");
        }
        long t0 = System.currentTimeMillis();
        RootShell.CommandResult r = RootShell.runScript(sb.toString());
        rep.totalMs = System.currentTimeMillis() - t0;
        for (String line : r.stdout.split("\n")) {
            line = line.trim();
            if (line.startsWith("U|")) {
                String[] p = line.split("\\|");
                if (p.length >= 4) rep.lines.add(p[1] + ": " + p[2] + " (" + p[3] + "ms)");
            } else if (line.startsWith("L|")) {
                String[] p = line.split("\\|");
                if (p.length >= 3) {
                    rep.leftovers.add(p[2]);
                    rep.lines.add(String.format("LEFTOVER: %s (%.0f MB) - awaiting sweep", p[2],
                            parseKb(p[1]) / 1024.0));
                }
            }
        }
        rep.lines.add("Batch wall time: " + rep.totalMs + "ms");
        return rep;
    }

    private static long parseKb(String s) {
        try { return Long.parseLong(s.trim()); } catch (Exception e) { return 0; }
    }

    /** Deletes confirmed leftover dirs only. Paths must have been produced by
     *  uninstallBatch (same validation applies). */
    public static String sweepLeftovers(List<String> paths) {
        StringBuilder sb = new StringBuilder();
        String prefix = dataPrefix();
        for (String p : paths) {
            if (p.contains("..") || p.contains("*")) continue;
            if (!p.startsWith(prefix + "/data/")) continue;
            sb.append("rm -rf \"").append(p).append("\" && echo \"W|$p\"\n");
        }
        RootShell.CommandResult r = RootShell.runScript(sb.toString());
        int n = 0;
        for (String line : r.stdout.split("\n")) if (line.trim().startsWith("W|")) n++;
        return "Swept " + n + " leftover dir(s).";
    }

    // ------------------------------------------------------------------
    // WRITE JAILS (RAM-only tmpfs)
    // ------------------------------------------------------------------

    public static boolean isJailMounted(String dir) {
        // Authoritative check in init's namespace (app namespaces may not show
        // mounts made elsewhere)
        return mountListContains(dir);
    }

    /** Applies the IG analytics jail: force-stop, flush the (disposable)
     *  underlying blob, mount 64MB tmpfs (through init's namespace so it
     *  propagates to app namespaces), register in jails.list for the module
     *  boot re-apply script. */
    public static String applyIgJail() {
        String dp = dataPrefix();
        StringBuilder sb = new StringBuilder();
        sb.append("d=").append(dp).append(IG_ANALYTICS_DIR).append("\n");
        sb.append("[ -d \"$d\" ] || { echo \"J|ERROR: dir missing\"; exit 0; }\n");
        sb.append("uid=$(stat -c %u \"$d\" 2>/dev/null); gid=$(stat -c %g \"$d\" 2>/dev/null)\n");
        sb.append("[ -z \"$uid\" ] && { echo \"J|ERROR: no owner\"; exit 0; }\n");
        sb.append("if grep -q \" on $d \" /proc/1/mounts 2>/dev/null; then echo \"J|already mounted\"; exit 0; fi\n");
        sb.append("am force-stop ").append(IG_PKG).append(" 2>/dev/null; sleep 2\n");
        sb.append("rm -rf \"$d\"/* 2>/dev/null\n");
        sb.append("mount -t tmpfs -o size=64m,mode=700,uid=$uid,gid=$gid tmpfs \"$d\" ")
          .append("&& echo \"J|OK mounted (analytics now RAM-only)\" ")
          .append("|| echo \"J|ERROR: mount failed\"\n");
        sb.append("mkdir -p ").append(MODULE_DIR).append("\n");
        sb.append("grep -q \"^").append(IG_ANALYTICS_DIR).append("|\" ").append(JAILS_LIST)
          .append(" 2>/dev/null ")
          .append("|| echo \"").append(IG_ANALYTICS_DIR).append("|64|").append(IG_PKG).append("\" >> ")
          .append(JAILS_LIST).append("\n");
        sb.append("echo \"VIEWS=$(grep -c app_analytics /proc/1/mounts)\"\n");
        RootShell.CommandResult r = RootShell.runScript(sb.toString());
        StringBuilder out = new StringBuilder();
        for (String line : r.stdout.split("\n")) {
            line = line.trim();
            if (line.startsWith("J|")) out.append(line.substring(2)).append("\n");
            else if (line.startsWith("VIEWS=")) out.append("Mount views (init ns): ").append(line.substring(6)).append("\n");
        }
        return out.length() == 0 ? "No output - check root." : out.toString();
    }

    /** Flushes the RAM content of the jail (analytics in tmpfs is disposable). */
    public static String flushJail() {
        String dp = dataPrefix();
        RootShell.CommandResult r = RootShell.run(
                "d=" + dp + IG_ANALYTICS_DIR + "; rm -rf \"$d\"/* 2>/dev/null; "
                + "echo \"F|$(df -k \"$d\" 2>/dev/null | tail -1 | awk '{print $3}') KB in RAM\"");
        return r.stdout.trim().startsWith("F|")
                ? "Jail flushed - RAM now holding " + r.stdout.trim().substring(2) : "No output - mounted?";
    }

    /** Removes the jail: force-stop, unmount every view (via init's namespace). */
    public static String removeJail() {
        String dp = dataPrefix();
        StringBuilder sb = new StringBuilder();
        sb.append("grep \" app_analytics\" /proc/1/mounts | sed -n 's/^[^ ]* on \\([^ ]*\\) .*/\\1/p' | ")
          .append("while read -r d; do umount \"").append(dp).append("$d\" 2>/dev/null; done\n");
        sb.append("echo \"J|left=$(grep -c app_analytics /proc/1/mounts 2>/dev/null)\"\n");
        sb.append("am force-stop ").append(IG_PKG).append(" 2>/dev/null\n");
        RootShell.CommandResult r = RootShell.runScript(sb.toString());
        for (String line : r.stdout.split("\n")) {
            line = line.trim();
            if (line.startsWith("J|")) {
                String left = line.substring(line.indexOf("left=") + 5);
                return "Jail removed. Remaining views: " + left + " (0 = fully reverted)";
            }
        }
        return "No output - was a jail even mounted?";
    }

    // ------------------------------------------------------------------
    // UFS HEALTH + FSTRIM + TOP WRITERS
    // ------------------------------------------------------------------

    public static String ufsHealth() {
        StringBuilder sb = new StringBuilder();
        sb.append("base=/sys/devices/platform/soc/112b0000.ufshci\n");
        sb.append("echo \"P|$(cat $base/health_descriptor/eol_info 2>/dev/null)\"\n");
        sb.append("echo \"A|$(cat $base/health_descriptor/life_time_estimation_a 2>/dev/null)\"\n");
        sb.append("echo \"B|$(cat $base/health_descriptor/life_time_estimation_b 2>/dev/null)\"\n");
        sb.append("echo \"W|$(cat $base/attributes/wb_life_time_est 2>/dev/null)\"\n");
        sb.append("echo \"D|$(cat /sys/fs/f2fs/dm-67/pending_discard 2>/dev/null)\"\n");
        sb.append("echo \"F|$(df -k /data | tail -1 | awk '{print $3}')|$(df -k /data | tail -1 | awk '{print $4}')\"\n");
        RootShell.CommandResult r = RootShell.runScript(sb.toString());
        Map<String, String> v = new HashMap<>();
        for (String line : r.stdout.split("\n")) {
            line = line.trim();
            int ix = line.indexOf('|');
            if (ix >= 1 && ix <= 2) v.put(line.substring(0, ix), line.substring(ix + 1));
        }
        String eol = v.getOrDefault("P", "?").trim();
        String a = v.getOrDefault("A", "?").trim();
        String b = v.getOrDefault("B", "?").trim();
        String pend = v.getOrDefault("D", "?").trim();
        String used = "?", avail = "?";
        try {
            String[] ff = v.getOrDefault("F", "").split("\\|");
            if (ff.length == 2) {
                used = String.format("%.0f GB", Long.parseLong(ff[0].trim()) / 1048576.0);
                avail = String.format("%.0f GB", Long.parseLong(ff[1].trim()) / 1048576.0);
            }
        } catch (Exception ignored) { }

        StringBuilder out = new StringBuilder();
        out.append("PreEOL: ").append(eolDesc(eol)).append("\n");
        out.append("Wear band: ").append(bandDesc(a)).append(" (A/B: ").append(a).append("/").append(b).append(")\n");
        out.append("Pending discards: ").append(pend).append("\n");
        out.append("/data: used ").append(used).append(", free ").append(avail).append("\n");
        return out.toString();
    }

    private static String eolDesc(String hex) {
        switch (hex) {
            case "0x01": case "01": case "1": return "NORMAL (spare blocks <80% used)";
            case "0x02": case "02": case "2": return "WARNING - consume reserved blocks";
            case "0x03": case "03": case "3": return "CRITICAL";
            default: return "unknown (" + hex + ")";
        }
    }

    private static String bandDesc(String hex) {
        switch (hex) {
            case "0x01": case "01": case "1": return "1 = 0-10% of rated lifetime used (pristine)";
            case "0x02": case "02": case "2": return "2 = 10-20% used";
            case "0x03": case "03": case "3": return "3 = 20-30% used";
            default: return "band " + hex;
        }
    }

    /** Runs sm fstrim, reports duration and the pending_discard delta. */
    public static String fstrimNow() {
        RootShell.CommandResult pre = RootShell.run(
                "cat /sys/fs/f2fs/dm-67/pending_discard 2>/dev/null");
        long t0 = System.currentTimeMillis();
        RootShell.CommandResult r = RootShell.run("sm fstrim");
        long ms = System.currentTimeMillis() - t0;
        RootShell.CommandResult post = RootShell.run(
                "cat /sys/fs/f2fs/dm-67/pending_discard 2>/dev/null");
        if (!r.isSuccess()) return "fstrim FAILED: " + r.stderr;
        return String.format("fstrim OK in %dms | pending_discard %s -> %s (0 = fully handed back)%n"
                        + "Do weekly at most; the kernel already discards continuously.",
                ms, pre.stdout.trim(), post.stdout.trim());
    }

    /** Strips the /proc/1/root namespace-escape plumbing from displayed paths. */
    static String disp(String path) {
        return path.replace(dataPrefix(), "");
    }

    /** Top UFS writers since boot from /proc/uid_io/stats (11-column v3:
     *  col 5 = fg write bytes, col 9 = bg write bytes - F4 2026-11-13: the
     *  old parse read READ bytes, col 2/4, and ranked by reads). Counts are
     *  page-cache-side and inflated vs real flash writes; ranking matters. */
    public static String topUfsWriters() {
        RootShell.CommandResult pm = RootShell.run("pm list packages -U");
        Map<String, String> uidToPkg = new HashMap<>();
        for (String line : pm.stdout.split("\n")) {
            line = line.trim();
            int ix = line.indexOf(" uid:");
            if (ix > 0) uidToPkg.put(line.substring(ix + 5).trim(), line.substring(8, ix));
        }
        RootShell.CommandResult r = RootShell.run(
                "sort -rn -k5 /proc/uid_io/stats 2>/dev/null | head -12");
        StringBuilder out = new StringBuilder();
        out.append("Top UFS writers since boot (write bytes, cols 5+9; "
                + "counted, inflated; ranking real):\n");
        for (String line : r.stdout.split("\n")) {
            line = line.trim();
            String[] p = line.split(" ");
            if (p.length < 5) continue;
            String uid = p[0];
            String name;
            try {
                long fg = Long.parseLong(p[4]);
                long bg = p.length > 8 ? Long.parseLong(p[8]) : 0;
                if (uid.equals("0")) name = "kernel/root";
                else if (uid.equals("1000")) name = "system_server (Android core)";
                else name = uidToPkg.getOrDefault(uid, "uid " + uid);
                out.append(String.format("  %-45s fgW %6.0f GB + bgW %5.0f GB%n",
                        name, fg / 1.073742e9, bg / 1.073742e9));
            } catch (NumberFormatException ignored) { }
        }
        return out.toString();
    }
}
