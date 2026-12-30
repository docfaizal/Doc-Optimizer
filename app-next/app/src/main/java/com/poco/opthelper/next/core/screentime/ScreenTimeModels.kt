package com.poco.opthelper.next.core.screentime

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class ScreenTimeRangeType(val label: String) {
    TODAY("Today"),
    YESTERDAY("Yesterday"),
    LAST_7_DAYS("7 Days"),
    LAST_30_DAYS("30 Days"),
    CUSTOM("Custom")
}

enum class DataSource {
    USAGE_EVENTS,
    USAGE_STATS_ESTIMATED
}

data class ScreenTimeRange(
    val type: ScreenTimeRangeType,
    val startMs: Long,
    val endMs: Long,
    val label: String,
    val isLive: Boolean
) {
    companion object {
        fun forLocalDate(date: LocalDate, zone: ZoneId = ZoneId.systemDefault(), nowMs: Long = System.currentTimeMillis()): ScreenTimeRange {
            val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
            val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
            val rawEnd = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val isToday = date == today
            val end = if (isToday) minOf(rawEnd, nowMs) else rawEnd
            val type = when (date) {
                today -> ScreenTimeRangeType.TODAY
                today.minusDays(1) -> ScreenTimeRangeType.YESTERDAY
                else -> ScreenTimeRangeType.CUSTOM
            }
            return ScreenTimeRange(type, start, end.coerceAtLeast(start), date.toString(), isToday)
        }

        fun forRollingDays(days: Int, zone: ZoneId = ZoneId.systemDefault(), nowMs: Long = System.currentTimeMillis()): ScreenTimeRange {
            val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
            val startDate = today.minusDays((days - 1).toLong().coerceAtLeast(0L))
            val start = startDate.atStartOfDay(zone).toInstant().toEpochMilli()
            val type = if (days <= 7) ScreenTimeRangeType.LAST_7_DAYS else ScreenTimeRangeType.LAST_30_DAYS
            return ScreenTimeRange(type, start, nowMs.coerceAtLeast(start), "Last $days days", true)
        }
    }
}

data class AppUsageEntry(
    val packageName: String,
    val appName: String,
    val durationMs: Long,
    val share: Float,
    val launchCount: Int,
    val isSystemApp: Boolean = false,
    val isSuspended: Boolean = false
)

data class HourlyBucket(
    val hour: Int,
    val durationMs: Long,
    val barFraction: Float,
    val unlockCount: Int,
    val topApps: List<AppUsageEntry>
)

data class ScreenTimeInsights(
    val sittingCount: Int,
    val longestSittingMs: Long,
    val typicalSittingMs: Long,
    val typicalGapMs: Long,
    val lateNightMs: Long,         // 22:00 - 23:59 local
    val afterMidnightMs: Long,     // 00:00 - 04:59 local
    val nightCombinedShare: Float, // (lateNight + afterMidnight) / total
    val topAppShare: Float,
    val fleetingAppCount: Int      // opened once and used < 60s
)

data class ScreenTimeDashboard(
    val range: ScreenTimeRange,
    val dataSource: DataSource,
    val totalScreenTimeMs: Long,
    val unlockCount: Int,
    val appOpenCount: Int,
    val hourlyBuckets: List<HourlyBucket>,
    val apps: List<AppUsageEntry>,
    val insights: ScreenTimeInsights
)

sealed interface ScreenTimeUiState {
    data object Loading : ScreenTimeUiState
    data object NeedsUsageAccess : ScreenTimeUiState
    data class Ready(val dashboard: ScreenTimeDashboard) : ScreenTimeUiState
    data class Error(val message: String) : ScreenTimeUiState
}
