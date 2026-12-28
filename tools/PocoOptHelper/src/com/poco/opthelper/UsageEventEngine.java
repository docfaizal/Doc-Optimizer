package com.poco.opthelper;

import android.app.ActivityManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.pm.PackageManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * F20 (2026-11-14): behavior-identical plain-Java port of usageDirect's
 * event engine (upstream v0.8.1 EventLogWrapper.getForegroundStatsByTimestamps
 * + UnmatchedCloseEventGuardian - those files are the spec; the port reads
 * from the source clone at usageDirect-mod/usageDirect, whose master == the
 * APK the device runs). ZERO new dependencies; Calendar-free plain long math.
 *
 * Why the old 2-event walk was wrong (audit 6.1): on HyperOS, MIUI stops and
 * kills activities without emitting ACTIVITY_PAUSED, so sessions counted
 * open-until-now and screen time inflated. This engine handles exactly what
 * usageDirect handles:
 *   1  ACTIVITY_RESUMED   - open a session
 *   2  ACTIVITY_PAUSED    - close it
 *   3  END_OF_DAY         - close it (stats rollover)
 *   4  CONTINUE_PREVIOUS_DAY - open a session (legacy)
 *   23 ACTIVITY_STOPPED   - close it
 *   26 DEVICE_SHUTDOWN    - close ALL open sessions at that timestamp
 *   27 DEVICE_STARTUP     - invalidate all opens + advance the window start
 * plus the 24h-lookback guardian for unmatched closes and a live
 * foreground-process check (importance 100/200) for trailing sessions.
 *
 * Off the main thread ONLY (UsageStatsManager + process list).
 */
public final class UsageEventEngine {

    private UsageEventEngine() {}

    /** Foreground ms per package over [start, end] - aggregate = sum(end-begin),
     *  exactly like upstream aggregateForegroundStats (no clamping). */
    public static Map<String, Long> screenTimeByPackage(long start, long end) {
        Context ctx = AppContextHolder.get();
        UsageStatsManager usm = (UsageStatsManager) ctx.getSystemService("usagestats");
        Map<String, Long> out = new HashMap<>();
        if (usm == null) return out;

        /*
         * Live foreground snapshot (upstream comment): tells True unmatched
         * open events from Faulty ones. Queried up front in case the event
         * walk takes a while. Only when the window reaches the present.
         */
        List<String> foregroundProcesses = new ArrayList<>();
        if (end >= System.currentTimeMillis() - 1500) {
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            List<ActivityManager.RunningAppProcessInfo> processes =
                    am != null ? am.getRunningAppProcesses() : null;
            if (processes != null) {
                for (ActivityManager.RunningAppProcessInfo p : processes) {
                    if (p.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
                            || p.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE) {
                        foregroundProcesses.add(p.processName);
                    }
                }
            }
        }

        UsageEvents events = usm.queryEvents(start, end);
        if (events == null) return out;

        // Components to their last moveToForeground timestamp; entries are
        // KEPT with null values after closing (upstream "Duplicate close /
        // open event" protection - a closed component must not count as
        // "opened before start" for a later unmatched close).
        Map<AppClass, Long> openMap = new HashMap<>();
        List<Stat> stats = new ArrayList<>();

        long windowStart = start; // advances to DEVICE_STARTUP ts (upstream)
        UsageEvents.Event ev = new UsageEvents.Event();
        while (events.hasNextEvent()) {
            if (!events.getNextEvent(ev)) break;
            String pkg = ev.getPackageName();
            if (pkg == null) continue;
            AppClass ac = new AppClass(pkg, ev.getClassName());

            switch (ev.getEventType()) {
                case 1: // ACTIVITY_RESUMED
                case 4: // CONTINUE_PREVIOUS_DAY
                    // Overwrite on Duplicate open event
                    openMap.put(ac, ev.getTimeStamp());
                    break;

                case 2:   // ACTIVITY_PAUSED
                case 3:   // END_OF_DAY
                case 23:  // ACTIVITY_STOPPED
                {
                    Long begin = openMap.get(ac);
                    if (begin != null) {
                        // Open and close events in order
                        openMap.put(ac, null);
                    } else if (!hasPackageKey(openMap, pkg)
                            && guardianTest(usm, ev, windowStart)) {
                        // True unmatched close: the session started before
                        // the window - take the window start as begin
                        begin = windowStart;
                    } else {
                        break; // Faulty unmatched close - dropped silently
                    }
                    // Another component of the same package may have moved to
                    // the foreground in the meantime: close at its begin.
                    long endTs = minOpenBeginForPackage(openMap, pkg, ev.getTimeStamp());
                    stats.add(new Stat(pkg, begin, endTs));
                    break;
                }

                case 26: // DEVICE_SHUTDOWN - treat all opens as closed now
                    for (Map.Entry<AppClass, Long> en : openMap.entrySet()) {
                        if (en.getValue() == null) continue; // not an open event
                        stats.add(new Stat(en.getKey().packageName,
                                en.getValue(), ev.getTimeStamp()));
                        // Set the entire app (all components) to closed
                        for (AppClass k : openMap.keySet()) {
                            if (k.packageName.equals(en.getKey().packageName)) {
                                openMap.put(k, null);
                            }
                        }
                    }
                    break;

                case 27: // DEVICE_STARTUP - invalidate opens, advance start
                    for (AppClass k : openMap.keySet()) {
                        openMap.put(k, null);
                    }
                    // Nothing can have been open longer than a reboot
                    windowStart = ev.getTimeStamp();
                    break;

                default:
                    break; // 5, 6, 7, 18, 19, ... - not part of the model
            }
        }

        // Trailing open sessions: only real if the process is STILL in the
        // foreground right now (True unmatched open); else dropped.
        long now = System.currentTimeMillis();
        for (Map.Entry<AppClass, Long> en : openMap.entrySet()) {
            if (en.getValue() == null) continue;
            for (String process : foregroundProcesses) {
                if (process.contains(en.getKey().packageName)) {
                    stats.add(new Stat(en.getKey().packageName,
                            en.getValue(), Math.min(now, end)));
                    break;
                }
            }
        }

        // No events at all but something is in the foreground: it was used
        // the whole window (valid launchable packages only).
        if (openMap.size() == 0) {
            PackageManager pm = ctx.getPackageManager();
            for (String process : foregroundProcesses) {
                if (pm.getLaunchIntentForPackage(process) != null) {
                    stats.add(new Stat(process, windowStart, Math.min(now, end)));
                }
            }
        }

        // Aggregate per package = sum(end - begin), raw like upstream.
        for (Stat s : stats) {
            Long prev = out.get(s.pkg);
            out.put(s.pkg, (prev == null ? 0L : prev.longValue()) + (s.end - s.begin));
        }
        return out;
    }

    /** True when NO component of the package has an entry yet (upstream's
     *  Duplicate-close guard for the guardian path). */
    private static boolean hasPackageKey(Map<AppClass, Long> openMap, String pkg) {
        for (AppClass k : openMap.keySet()) {
            if (k.packageName.equals(pkg)) return true;
        }
        return false;
    }

    /** Earliest begin among the package's still-open components, else the
     *  event's own timestamp (upstream's OptionalLong.orElse). */
    private static long minOpenBeginForPackage(Map<AppClass, Long> openMap,
                                               String pkg, long eventTs) {
        long min = Long.MAX_VALUE;
        for (Map.Entry<AppClass, Long> en : openMap.entrySet()) {
            if (en.getKey().packageName.equals(pkg)
                    && en.getValue() != null && en.getValue() < min) {
                min = en.getValue();
            }
        }
        return min != Long.MAX_VALUE ? min : eventTs;
    }

    /**
     * Port of UnmatchedCloseEventGuardian.test: validates an unmatched close
     * by scanning [queryStart - 24h, queryStart] - was the package opened
     * since the last DEVICE_STARTUP and not closed again? The original event
     * itself (same timestamp) is ignored.
     */
    private static boolean guardianTest(UsageStatsManager usm,
                                        UsageEvents.Event event, long queryStart) {
        UsageEvents events = usm.queryEvents(queryStart - 86400000L, queryStart);
        if (events == null) return false;

        UsageEvents.Event e = new UsageEvents.Event();
        boolean open = false; // not open until opened
        while (events.hasNextEvent()) {
            if (!events.getNextEvent(e)) break;
            if (e.getEventType() == 27) {
                // All apps count as closed after a startup (per docs)
                open = false;
            }
            if (event.getPackageName().equals(e.getPackageName())) {
                switch (e.getEventType()) {
                    case 1: // ACTIVITY_RESUMED
                    case 4:
                        open = true;
                        break;
                    case 2: // ACTIVITY_PAUSED
                    case 3: // END_OF_DAY
                        if (e.getTimeStamp() == event.getTimeStamp()) {
                            break; // ignore the original event itself
                        }
                        open = false;
                        break;
                    // ACTIVITY_STOPPED(23) deliberately not in the upstream
                    // switch - it does not change the guardian's state.
                }
            }
        }
        return open;
    }

    /** One computed foreground span for a package. */
    private static final class Stat {
        final String pkg;
        final long begin;
        final long end;

        Stat(String pkg, long begin, long end) {
            this.pkg = pkg;
            this.begin = begin;
            this.end = end;
        }
    }

    /** (packageName, className) identity - port of EventLogWrapper.AppClass. */
    private static final class AppClass {
        public final String packageName;
        public final String className;

        AppClass(String packageName, String className) {
            this.packageName = packageName;
            this.className = className;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            AppClass other = (AppClass) o;
            return packageName.equals(other.packageName)
                    && className.equals(other.className);
        }

        @Override
        public int hashCode() {
            return packageName.hashCode() * 31 + className.hashCode();
        }
    }
}
