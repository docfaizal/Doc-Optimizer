package com.poco.opthelper.next.core

import com.poco.opthelper.next.core.appops.AppOpsDriftParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
        assertEquals(0, summary.osExempt.size)
        assertEquals(2, summary.drifted.size)
        assertEquals("com.example.active", summary.drifted[0].packageName)
        assertEquals(listOf("bucket=10"), summary.drifted[0].reasons)
        assertEquals("com.example.drift", summary.drifted[1].packageName)
        assertEquals(listOf("RUN_ANY_BG=allow"), summary.drifted[1].reasons)
    }

    @Test
    fun classifiesDozeExemptAndWidgetAppsSeparatelyWhenOpsAreEnforced() {
        val raw = """
            com.miui.weather2|WAKE_LOCK: ignore|RUN_IN_BACKGROUND: ignore|RUN_ANY_IN_BACKGROUND: ignore|5
            moe.shizuku.privileged.api|WAKE_LOCK: ignore|RUN_IN_BACKGROUND: ignore|RUN_ANY_IN_BACKGROUND: ignore|5
            io.github.docfaizal.amoledweather|WAKE_LOCK: ignore|RUN_IN_BACKGROUND: ignore|RUN_ANY_IN_BACKGROUND: ignore|10
            com.stuff.todo|WAKE_LOCK: ignore|RUN_IN_BACKGROUND: ignore|RUN_ANY_IN_BACKGROUND: ignore|10
            com.widget.badop|WAKE_LOCK: ignore|RUN_IN_BACKGROUND: ignore|RUN_ANY_IN_BACKGROUND: allow|10
            com.new.app|WAKE_LOCK: ignore|RUN_IN_BACKGROUND: allow|RUN_ANY_IN_BACKGROUND: allow|10
        """.trimIndent()

        val summary = AppOpsDriftParser.parse(
            rawOutput = raw,
            whitelist = emptySet(),
            dozeExemptPkgs = setOf("com.miui.weather2", "moe.shizuku.privileged.api"),
            widgetPkgs = setOf("io.github.docfaizal.amoledweather", "com.stuff.todo", "com.widget.badop"),
            enforcedThisSession = setOf("com.miui.weather2", "moe.shizuku.privileged.api", "io.github.docfaizal.amoledweather", "com.stuff.todo", "com.widget.badop")
        )

        assertEquals(4, summary.osExempt.size)
        assertEquals(2, summary.drifted.size)
        // Newly installed app sorts first and is tagged isNewInstall
        assertEquals("com.new.app", summary.drifted[0].packageName)
        assertTrue(summary.drifted[0].isNewInstall)
        assertTrue(summary.drifted[0].summary.startsWith("NEW APP"))
        // Widget app with an ALLOW op must STILL be flagged DRIFTED
        assertEquals("com.widget.badop", summary.drifted[1].packageName)
        assertEquals(listOf("RUN_ANY_BG=allow", "bucket=10"), summary.drifted[1].reasons)
    }

    @Test
    fun separatesTemporaryUserAndNotificationCooldownsFromRealDrift() {
        val raw = """
            com.whatsapp|ignore|ignore|ignore|10|u-si
            com.linkedin.android|ignore|ignore|ignore|10|u-mb
            in.mobility.bharatTaxi|ignore|ignore|ignore|20|u-ns
            com.bad.allow|allow|ignore|ignore|10|u-si
            com.mystery.active|ignore|ignore|ignore|10|f
        """.trimIndent()

        val summary = AppOpsDriftParser.parse(
            rawOutput = raw,
            whitelist = emptySet(),
            labelResolver = {
                when (it) {
                    "in.mobility.bharatTaxi" -> "Bharat Taxi"
                    "com.linkedin.android" -> "LinkedIn"
                    "com.whatsapp" -> "WhatsApp"
                    else -> it.substringAfterLast('.')
                }
            }
        )

        assertEquals(3, summary.cooldown.size)
        assertEquals("Bharat Taxi", summary.cooldown[0].appName)
        assertEquals("FCM notification cooldown (bucket=20)", summary.cooldown[0].reason)
        assertEquals("LinkedIn", summary.cooldown[1].appName)
        assertEquals("WhatsApp", summary.cooldown[2].appName)
        assertEquals(2, summary.drifted.size)
        // Any ALLOW op stays strictly red DRIFTED even during u-si cooldown
        assertTrue(summary.drifted.any { it.packageName == "com.bad.allow" })
        assertTrue(summary.drifted.any { it.packageName == "com.mystery.active" })
    }
}
