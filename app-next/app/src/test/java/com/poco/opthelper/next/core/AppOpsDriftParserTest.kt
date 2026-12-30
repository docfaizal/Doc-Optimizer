package com.poco.opthelper.next.core

import com.poco.opthelper.next.core.appops.AppOpsDriftParser
import org.junit.Assert.assertEquals
import org.junit.Test

class AppOpsDriftParserTest {
    @Test
    fun detectsDriftedAppOpsAndBucketWhileIgnoringWhitelisted() {
        val raw = """
            com.example.good|WAKE_LOCK: ignore|RUN_IN_BACKGROUND: ignore|RUN_ANY_IN_BACKGROUND: ignore|40
            com.example.drift|WAKE_LOCK: ignore|RUN_IN_BACKGROUND: ignore|RUN_ANY_IN_BACKGROUND: allow; time=+3d ago|40
            com.example.active|WAKE_LOCK: ignore|RUN_IN_BACKGROUND: ignore|RUN_ANY_IN_BACKGROUND: ignore|10
            org.telegram.plus|WAKE_LOCK: allow|RUN_IN_BACKGROUND: allow|RUN_ANY_IN_BACKGROUND: allow|10
        """.trimIndent()

        val summary = AppOpsDriftParser.parse(raw, setOf("org.telegram.plus"))
        assertEquals(1, summary.whitelistedCount)
        assertEquals(1, summary.enforcedCount)
        assertEquals(2, summary.drifted.size)
        assertEquals("com.example.active", summary.drifted[0].packageName)
        assertEquals(listOf("bucket=10"), summary.drifted[0].reasons)
        assertEquals("com.example.drift", summary.drifted[1].packageName)
        assertEquals(listOf("RUN_ANY_BG=allow"), summary.drifted[1].reasons)
    }
}
