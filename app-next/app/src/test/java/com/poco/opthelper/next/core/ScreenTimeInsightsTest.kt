package com.poco.opthelper.next.core

import com.poco.opthelper.next.core.screentime.AppUsageEntry
import com.poco.opthelper.next.core.screentime.ForegroundInterval
import com.poco.opthelper.next.core.screentime.ScreenTimeInsightsCalculator
import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenTimeInsightsTest {
    @Test
    fun mergesViaExactLauncherAndCountsAfterMidnight() {
        val t0 = 1_000_000L
        val intervals = listOf(
            ForegroundInterval("com.example.a", t0, t0 + 120_000L),
            ForegroundInterval("com.mi.android.globallauncher", t0 + 120_000L, t0 + 130_000L),
            ForegroundInterval("com.example.gamelauncher", t0 + 130_000L, t0 + 250_000L),
            // 10-minute gap -> separate sitting
            ForegroundInterval("com.example.b", t0 + 850_000L, t0 + 910_000L)
        )
        val hourly = LongArray(24)
        hourly[23] = 60_000L
        hourly[1] = 120_000L
        hourly[14] = 120_000L

        val apps = listOf(
            AppUsageEntry("com.example.gamelauncher", "GameLauncher", 120_000L, 0.4f, 1),
            AppUsageEntry("com.example.a", "AppA", 120_000L, 0.4f, 2),
            AppUsageEntry("com.example.quick", "Quick", 30_000L, 0.1f, 1)
        )

        val insights = ScreenTimeInsightsCalculator.compute(
            intervals = intervals,
            hourlyDurationsMs = hourly,
            totalScreenTimeMs = 300_000L,
            apps = apps,
            transitionPackages = ScreenTimeInsightsCalculator.DEFAULT_TRANSITION_PACKAGES + "com.mi.android.globallauncher"
        )

        // Merged into 2 sittings (250s and 60s), NOT dropping com.example.gamelauncher!
        assertEquals(2, insights.sittingCount)
        assertEquals(250_000L, insights.longestSittingMs)
        assertEquals(600_000L, insights.typicalGapMs)
        assertEquals(60_000L, insights.lateNightMs)
        assertEquals(120_000L, insights.afterMidnightMs)
        assertEquals(0.6f, insights.nightCombinedShare, 0.001f)
        // Quick app opened once < 60s is fleeting; GameLauncher was 120s so not fleeting
        assertEquals(1, insights.fleetingAppCount)
    }
}
