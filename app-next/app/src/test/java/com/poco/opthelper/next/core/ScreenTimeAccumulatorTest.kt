package com.poco.opthelper.next.core

import com.poco.opthelper.next.core.screentime.ScreenTimeAccumulator
import com.poco.opthelper.next.core.screentime.ScreenTimeRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ScreenTimeAccumulatorTest {
    private val ist = ZoneId.of("Asia/Kolkata")

    @Test
    fun slicesIstMidnightProperlyWithoutUtcBleed() {
        // 2026-12-30 IST full day
        val day = LocalDate.of(2026, 12, 30)
        val range = ScreenTimeRange.forLocalDate(day, ist, nowMs = day.plusDays(1).atStartOfDay(ist).toInstant().toEpochMilli())
        val acc = ScreenTimeAccumulator(range.startMs, range.endMs, ist)

        // Session from 23:50 Dec 29 IST to 00:20 Dec 30 IST (only 20 min belongs to Dec 30!)
        val dec29_2350 = day.minusDays(1).atTime(23, 50).atZone(ist).toInstant().toEpochMilli()
        val dec30_0020 = day.atTime(0, 20).atZone(ist).toInstant().toEpochMilli()
        acc.onEvent(ScreenTimeAccumulator.ACTIVITY_RESUMED, "com.example.reader", dec29_2350)
        acc.onEvent(ScreenTimeAccumulator.ACTIVITY_PAUSED, "com.example.reader", dec30_0020)
        acc.finish()

        assertEquals(20L * 60_000L, acc.appDurationsMs["com.example.reader"])
        assertEquals(20L * 60_000L, acc.hourlyDurationsMs[0])
        assertEquals(0L, acc.hourlyDurationsMs[5]) // Must NOT split at 05:30 AM IST (UTC midnight)
    }

    @Test
    fun closesSessionOnScreenOffAndTracksPerHourLaunches() {
        val day = LocalDate.of(2026, 12, 30)
        val endMs = day.plusDays(1).atStartOfDay(ist).toInstant().toEpochMilli()
        val range = ScreenTimeRange.forLocalDate(day, ist, nowMs = endMs)
        val acc = ScreenTimeAccumulator(range.startMs, range.endMs, ist)

        val t1000 = day.atTime(10, 0).atZone(ist).toInstant().toEpochMilli()
        val t1010 = day.atTime(10, 10).atZone(ist).toInstant().toEpochMilli()
        val t1500 = day.atTime(15, 0).atZone(ist).toInstant().toEpochMilli()
        val t1505 = day.atTime(15, 5).atZone(ist).toInstant().toEpochMilli()

        acc.onEvent(ScreenTimeAccumulator.ACTIVITY_RESUMED, "com.example.chat", t1000)
        // Screen off closes session even without ACTIVITY_PAUSED
        acc.onEvent(ScreenTimeAccumulator.SCREEN_NON_INTERACTIVE, "", t1010)
        // App resumed while screen off must NOT count
        acc.onEvent(ScreenTimeAccumulator.ACTIVITY_RESUMED, "com.example.ghost", t1010 + 60_000L)
        // Wake & unlock at 15:00
        acc.onEvent(ScreenTimeAccumulator.KEYGUARD_HIDDEN, "", t1500)
        acc.onEvent(ScreenTimeAccumulator.ACTIVITY_RESUMED, "com.example.chat", t1500)
        acc.onEvent(ScreenTimeAccumulator.DEVICE_SHUTDOWN, "", t1505)
        acc.finish()

        assertEquals(15L * 60_000L, acc.appDurationsMs["com.example.chat"])
        assertNull(acc.appDurationsMs["com.example.ghost"])
        assertEquals(1, acc.hourlyAppLaunches[10]["com.example.chat"])
        assertEquals(1, acc.hourlyAppLaunches[15]["com.example.chat"])
        assertEquals(2, acc.appLaunchCounts["com.example.chat"])
        assertEquals(1, acc.unlockCount)
    }

    @Test
    fun ignoresLateActivityStoppedFromPreviousActivityWithinSameApp() {
        // B1 regression test: Activity A pauses -> Activity B resumes -> Activity A stops late!
        val day = LocalDate.of(2026, 12, 30)
        val endMs = day.plusDays(1).atStartOfDay(ist).toInstant().toEpochMilli()
        val range = ScreenTimeRange.forLocalDate(day, ist, nowMs = endMs)
        val acc = ScreenTimeAccumulator(range.startMs, range.endMs, ist)

        val t0 = day.atTime(12, 0).atZone(ist).toInstant().toEpochMilli()
        acc.onEvent(ScreenTimeAccumulator.ACTIVITY_RESUMED, "com.example.app", t0, "com.example.app.ActivityA")
        acc.onEvent(ScreenTimeAccumulator.ACTIVITY_PAUSED, "com.example.app", t0 + 10_000L, "com.example.app.ActivityA")
        acc.onEvent(ScreenTimeAccumulator.ACTIVITY_RESUMED, "com.example.app", t0 + 10_100L, "com.example.app.ActivityB")
        // Late STOPPED for ActivityA MUST NOT close ActivityB's 10-minute session!
        acc.onEvent(ScreenTimeAccumulator.ACTIVITY_STOPPED, "com.example.app", t0 + 10_400L, "com.example.app.ActivityA")
        acc.onEvent(ScreenTimeAccumulator.ACTIVITY_PAUSED, "com.example.app", t0 + 610_100L, "com.example.app.ActivityB")
        acc.finish()

        assertEquals(610_000L, acc.appDurationsMs["com.example.app"])
        // Switching activities within the same package counts as 1 app open, not 2
        assertEquals(1, acc.appLaunchCounts["com.example.app"])
    }

    @Test
    fun excludesHomeLauncherAndKeepsExactSeconds() {
        val day = LocalDate.of(2026, 12, 30)
        val endMs = day.plusDays(1).atStartOfDay(ist).toInstant().toEpochMilli()
        val range = ScreenTimeRange.forLocalDate(day, ist, nowMs = endMs)
        val acc = ScreenTimeAccumulator(
            range.startMs,
            range.endMs,
            ist,
            ScreenTimeAccumulator.DEFAULT_EXCLUDED + "com.mi.android.globallauncher"
        )

        val t0 = day.atTime(9, 0).atZone(ist).toInstant().toEpochMilli()
        acc.onEvent(ScreenTimeAccumulator.SCREEN_INTERACTIVE, "", t0)
        acc.onEvent(ScreenTimeAccumulator.ACTIVITY_RESUMED, "com.example.quick", t0)
        acc.onEvent(ScreenTimeAccumulator.ACTIVITY_RESUMED, "com.mi.android.globallauncher", t0 + 3_200L)
        acc.onEvent(ScreenTimeAccumulator.ACTIVITY_RESUMED, "com.example.quick", t0 + 60_000L)
        acc.onEvent(ScreenTimeAccumulator.ACTIVITY_PAUSED, "com.example.quick", t0 + 64_500L)
        acc.finish()

        assertEquals(7_700L, acc.appDurationsMs["com.example.quick"])
        assertNull(acc.appDurationsMs["com.mi.android.globallauncher"])
        assertEquals(2, acc.appLaunchCounts["com.example.quick"])
    }
}
