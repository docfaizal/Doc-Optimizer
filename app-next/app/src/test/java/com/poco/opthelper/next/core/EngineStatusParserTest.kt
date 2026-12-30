package com.poco.opthelper.next.core

import com.poco.opthelper.next.core.root.EngineItemStatus
import com.poco.opthelper.next.core.root.EngineStatusParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class EngineStatusParserTest {
    @Test
    fun parsesValidEngineStatusJson() {
        val json = """
            {
              "schemaVersion": 1,
              "track": "temproot",
              "phase": "BOOT_SETTLED",
              "timestamp": "2026-12-30T12:30:00Z",
              "bootId": "abc-123",
              "kernel": "6.6.118",
              "selinuxEnforce": "1",
              "dryRun": false,
              "elapsedMs": 47000,
              "counts": {"applied":2,"drifted":0,"halOwned":1,"unsupported":0,"unknown":0},
              "items": [
                {"key":"vm.page-cluster","status":"APPLIED","expected":"0","observed":"0"},
                {"key":"cpufreq.policy7_max","status":"HAL_OWNED","expected":"<=2860000","observed":"3250000"},
                {"key":"global.support_dynamic_island_blur","status":"APPLIED","expected":"0","observed":"0"}
              ]
            }
        """.trimIndent()

        val parsed = EngineStatusParser.parse(json)
        assertNotNull(parsed)
        assertEquals("temproot", parsed!!.track)
        assertEquals("BOOT_SETTLED", parsed.phase)
        assertEquals(2, parsed.counts.applied)
        assertEquals(1, parsed.counts.halOwned)
        assertEquals(3, parsed.items.size)
        assertEquals(EngineItemStatus.HAL_OWNED, parsed.items[1].status)
    }

    @Test
    fun returnsNullOnMalformedJson() {
        assertNull(EngineStatusParser.parse("not json"))
        assertNull(EngineStatusParser.parse("{}"))
    }
}
