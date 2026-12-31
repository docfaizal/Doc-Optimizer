package com.poco.opthelper.next.core.screentime

import java.time.Instant
import java.time.ZoneId

data class ForegroundInterval(
    val packageName: String,
    val startMs: Long,
    val endMs: Long
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
}

/**
 * Pure-Kotlin, JVM-testable UsageEvents state machine.
 * Fixes FrostTime bugs:
 *  - Local-timezone hour/boundary slicing via java.time.ZoneId (no UTC midnight split).
 *  - Explicit screen-interactive & keyguard tracking (no ghost sessions overnight).
 *  - Closes stale foreground stretches on DEVICE_SHUTDOWN (26) / DEVICE_STARTUP (27).
 *  - Accurate per-hour launch counts (not whole-day count copied into every hour).
 *  - Exact transition-package set (caller passes resolved default Home launcher package).
 */
class ScreenTimeAccumulator(
    private val queryStartMs: Long,
    private val queryEndMs: Long,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val excludedSystemPackages: Set<String> = DEFAULT_EXCLUDED
) {
    companion object {
        const val ACTIVITY_RESUMED = 1
        const val ACTIVITY_PAUSED = 2
        const val SCREEN_INTERACTIVE = 15
        const val SCREEN_NON_INTERACTIVE = 16
        const val KEYGUARD_SHOWN = 17
        const val KEYGUARD_HIDDEN = 18
        const val ACTIVITY_STOPPED = 23
        const val DEVICE_SHUTDOWN = 26
        const val DEVICE_STARTUP = 27

        val DEFAULT_EXCLUDED: Set<String> = setOf("android", "com.android.systemui")
    }

    val appDurationsMs = HashMap<String, Long>()
    val appLaunchCounts = HashMap<String, Int>()
    val hourlyDurationsMs = LongArray(24)
    val hourlyAppDurationsMs: Array<HashMap<String, Long>> = Array(24) { HashMap() }
    val hourlyAppLaunches: Array<HashMap<String, Int>> = Array(24) { HashMap() }
    val hourlyUnlocks = IntArray(24)
    val intervals = ArrayList<ForegroundInterval>()

    var unlockCount: Int = 0
        private set
    var appOpenCount: Int = 0
        private set

    private var screenInteractive: Boolean = true
    private var keyguardShowing: Boolean = false
    private var seenScreenEvent: Boolean = false
    private var activePkg: String? = null
    private var activeClass: String? = null
    private var activeStartMs: Long = 0L
    private var lastForegroundPkg: String? = null

    fun onEvent(eventType: Int, packageName: String, timestampMs: Long, className: String = "") {
        when (eventType) {
            SCREEN_INTERACTIVE -> {
                seenScreenEvent = true
                screenInteractive = true
                return
            }
            SCREEN_NON_INTERACTIVE -> {
                seenScreenEvent = true
                closeActive(timestampMs)
                lastForegroundPkg = null
                screenInteractive = false
                return
            }
            KEYGUARD_SHOWN -> {
                seenScreenEvent = true
                closeActive(timestampMs)
                lastForegroundPkg = null
                keyguardShowing = true
                return
            }
            KEYGUARD_HIDDEN -> {
                seenScreenEvent = true
                keyguardShowing = false
                screenInteractive = true
                if (timestampMs in queryStartMs..queryEndMs) {
                    unlockCount++
                    val h = hourOf(timestampMs)
                    hourlyUnlocks[h]++
                }
                return
            }
            DEVICE_SHUTDOWN, DEVICE_STARTUP -> {
                closeActive(timestampMs)
                lastForegroundPkg = null
                return
            }
        }

        if (packageName.isEmpty()) return
        if (packageName in excludedSystemPackages) {
            // Excluded packages (systemui / Home launcher) still close any active app
            // session and break same-package continuation, without counting their own time.
            if (eventType == ACTIVITY_RESUMED) {
                closeActive(timestampMs)
                lastForegroundPkg = null
            }
            return
        }

        when (eventType) {
            ACTIVITY_RESUMED -> {
                closeActive(timestampMs)
                // Only record foreground use while screen is on and unlocked.
                // Before the first SCREEN_* event in the query window, ignore stale
                // pre-midnight ghost resumes (> 60 min before queryStartMs with no screen event).
                val preWindowGhost = !seenScreenEvent && timestampMs < queryStartMs - 60L * 60_000L
                if (screenInteractive && !keyguardShowing && !preWindowGhost) {
                    val samePkgContinuation = packageName == lastForegroundPkg
                    activePkg = packageName
                    activeClass = className
                    activeStartMs = timestampMs
                    lastForegroundPkg = packageName
                    // Count an "app open" only when switching FROM a different package
                    if (!samePkgContinuation && timestampMs in queryStartMs until queryEndMs) {
                        appOpenCount++
                        appLaunchCounts[packageName] = (appLaunchCounts[packageName] ?: 0) + 1
                        val h = hourOf(timestampMs)
                        val hMap = hourlyAppLaunches[h]
                        hMap[packageName] = (hMap[packageName] ?: 0) + 1
                    }
                }
            }
            ACTIVITY_PAUSED, ACTIVITY_STOPPED -> {
                // Only close if BOTH package AND activity class match (avoids late A stopped killing B!)
                val classMatches = className.isEmpty() || activeClass.isNullOrEmpty() || activeClass == className
                if (activePkg == packageName && classMatches) {
                    closeActive(timestampMs)
                }
            }
        }
    }

    fun finish() {
        closeActive(queryEndMs)
    }

    private fun closeActive(atMs: Long) {
        val pkg = activePkg ?: return
        activePkg = null
        activeClass = null
        val from = maxOf(activeStartMs, queryStartMs)
        val to = minOf(atMs, queryEndMs)
        if (to <= from) return

        val total = to - from
        appDurationsMs[pkg] = (appDurationsMs[pkg] ?: 0L) + total
        intervals.add(ForegroundInterval(pkg, from, to))

        var cursor = from
        while (cursor < to) {
            val zdt = Instant.ofEpochMilli(cursor).atZone(zoneId)
            val hour = zdt.hour.coerceIn(0, 23)
            val nextHourStart = zdt.toLocalDate()
                .atTime(hour, 0)
                .plusHours(1)
                .atZone(zoneId)
                .toInstant()
                .toEpochMilli()
            // Guard against DST fold/gap returning <= cursor
            val chunkEnd = if (nextHourStart > cursor) minOf(to, nextHourStart) else to
            val chunk = chunkEnd - cursor
            if (chunk > 0L) {
                hourlyDurationsMs[hour] += chunk
                val perApp = hourlyAppDurationsMs[hour]
                perApp[pkg] = (perApp[pkg] ?: 0L) + chunk
            }
            cursor = chunkEnd
        }
    }

    private fun hourOf(timestampMs: Long): Int =
        Instant.ofEpochMilli(timestampMs).atZone(zoneId).hour.coerceIn(0, 23)
}
