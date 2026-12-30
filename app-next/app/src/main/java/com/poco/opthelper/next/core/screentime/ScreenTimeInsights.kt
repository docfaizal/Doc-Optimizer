package com.poco.opthelper.next.core.screentime

/**
 * Pure-Kotlin wellbeing & habit calculations derived strictly from UsageEvents.
 * Fixes FrostTime issues:
 *  - Exact transition-package set (never substring `.contains("launcher")`).
 *  - Tracks both Late Night (22:00-23:59) AND After Midnight (00:00-04:59).
 *  - No unused parameters; percentages always bounded in [0f, 1f].
 */
object ScreenTimeInsightsCalculator {
    private const val MIN_SITTING_MS = 15_000L
    private const val SITTING_MERGE_GAP_MS = 60_000L
    private const val FLEETING_MAX_MS = 60_000L

    val DEFAULT_TRANSITION_PACKAGES: Set<String> = setOf(
        "com.android.systemui",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.poco.opthelper.next"
    )

    data class Sitting(val startMs: Long, val endMs: Long) {
        val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
    }

    fun compute(
        intervals: List<ForegroundInterval>,
        hourlyDurationsMs: LongArray,
        totalScreenTimeMs: Long,
        apps: List<AppUsageEntry>,
        transitionPackages: Set<String> = DEFAULT_TRANSITION_PACKAGES
    ): ScreenTimeInsights {
        val sittings = mergeSittings(intervals, transitionPackages)
        val longest = sittings.maxOfOrNull { it.durationMs } ?: 0L
        val typical = medianOf(sittings.map { it.durationMs })
        val gaps = sittings.zipWithNext { a, b -> b.startMs - a.endMs }.filter { it > 0L }
        val typicalGap = medianOf(gaps)

        val lateNightRaw = (22..23).sumOf { hourlyDurationsMs.getOrElse(it) { 0L } }
        val afterMidnightRaw = (0..4).sumOf { hourlyDurationsMs.getOrElse(it) { 0L } }
        val lateNightMs = lateNightRaw.coerceAtMost(totalScreenTimeMs)
        val afterMidnightMs = afterMidnightRaw.coerceAtMost((totalScreenTimeMs - lateNightMs).coerceAtLeast(0L))
        val nightCombinedShare = if (totalScreenTimeMs > 0L) {
            ((lateNightMs + afterMidnightMs).toFloat() / totalScreenTimeMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

        val topAppShare = apps.firstOrNull()?.share?.coerceIn(0f, 1f) ?: 0f
        val fleetingCount = apps.count { it.launchCount == 1 && it.durationMs < FLEETING_MAX_MS }

        return ScreenTimeInsights(
            sittingCount = sittings.size,
            longestSittingMs = longest,
            typicalSittingMs = typical,
            typicalGapMs = typicalGap,
            lateNightMs = lateNightMs,
            afterMidnightMs = afterMidnightMs,
            nightCombinedShare = nightCombinedShare,
            topAppShare = topAppShare,
            fleetingAppCount = fleetingCount
        )
    }

    fun mergeSittings(
        intervals: List<ForegroundInterval>,
        transitionPackages: Set<String> = DEFAULT_TRANSITION_PACKAGES
    ): List<Sitting> {
        if (intervals.isEmpty()) return emptyList()
        val ordered = intervals.sortedBy { it.startMs }
        val result = ArrayList<Sitting>()
        var current: Sitting? = null

        for (iv in ordered) {
            if (iv.packageName in transitionPackages) {
                val open = current
                if (open != null && iv.startMs - open.endMs <= SITTING_MERGE_GAP_MS) {
                    current = open.copy(endMs = maxOf(open.endMs, iv.endMs))
                }
                continue
            }
            val open = current
            when {
                open == null -> current = Sitting(iv.startMs, iv.endMs)
                iv.startMs - open.endMs <= SITTING_MERGE_GAP_MS ->
                    current = open.copy(endMs = maxOf(open.endMs, iv.endMs))
                else -> {
                    if (open.durationMs >= MIN_SITTING_MS) result.add(open)
                    current = Sitting(iv.startMs, iv.endMs)
                }
            }
        }
        current?.let { if (it.durationMs >= MIN_SITTING_MS) result.add(it) }
        return result
    }

    fun medianOf(values: List<Long>): Long {
        if (values.isEmpty()) return 0L
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2L
    }
}
