package com.poco.opthelper.next.core

import com.poco.opthelper.next.core.telemetry.BatteryStatsParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryStatsParserTest {
    @Test
    fun parsesRealHyperOs3BatteryStatsSample() {
        val sample = """
              Time on battery screen off: 14h 30m 10s 750ms (56.1%) realtime, 57m 31s 914ms (3.7%) uptime
              Screen on: 11h 19m 39s 990ms (43.9%) 126x, Interactive: 11h 22m 43s 257ms (44.1%)
                Amount discharged while screen on: 112
                Amount discharged while screen off: 9
        """.trimIndent()

        val report = BatteryStatsParser.parse(sample)
        assertEquals(112, report.screenOnDischargedPct)
        assertEquals(9, report.screenOffDischargedPct)
        assertEquals(9.88, report.activeDrainPctPerHr!!, 0.1)
        assertEquals(0.62, report.idleDrainPctPerHr!!, 0.05)
        assertEquals(93.4, report.deepSleepPct!!, 0.2)
    }

    @Test
    fun returnsNullDeepSleepWhenNoScreenOffData() {
        val empty = BatteryStatsParser.parse("")
        assertNull(empty.deepSleepPct)
        assertNull(empty.activeDrainPctPerHr)
        assertEquals("-", empty.formatDeepSleep())
    }
}
