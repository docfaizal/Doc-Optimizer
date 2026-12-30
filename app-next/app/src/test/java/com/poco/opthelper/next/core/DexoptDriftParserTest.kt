package com.poco.opthelper.next.core

import com.poco.opthelper.next.core.maintain.DexoptDriftParser
import org.junit.Assert.assertEquals
import org.junit.Test

class DexoptDriftParserTest {
    @Test
    fun detectsAppsDriftedFromSpeedOnly() {
        val sample = """
            [com.example.fast]
              path: /data/app/fast/base.apk
                arm64: [status=speed] [reason=cmdline]
            [com.example.drifted]
              path: /data/app/drifted/base.apk
                arm64: [status=speed-profile] [reason=bg-dexopt]
            [com.example.verify]
              path: /data/app/verify/base.apk
                arm64: [status=verify] [reason=install]
            [com.system.ignored]
              path: /system/app/sys.apk
                arm64: [status=verify] [reason=first-boot]
        """.trimIndent()

        val summary = DexoptDriftParser.parse(
            sample,
            onlyPackages = setOf("com.example.fast", "com.example.drifted", "com.example.verify")
        )
        assertEquals(3, summary.totalScanned)
        assertEquals(1, summary.speedCount)
        assertEquals(2, summary.drifted.size)
        assertEquals("com.example.drifted", summary.drifted[0].packageName)
        assertEquals("speed-profile", summary.drifted[0].status)
        assertEquals("com.example.verify", summary.drifted[1].packageName)
    }
}
