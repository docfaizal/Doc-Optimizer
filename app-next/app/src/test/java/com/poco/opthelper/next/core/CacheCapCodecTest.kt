package com.poco.opthelper.next.core

import com.poco.opthelper.next.core.maintain.CacheCapCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CacheCapCodecTest {
    @Test
    fun roundTripsValidCapsAndRejectsInvalid() {
        for (cap in CacheCapCodec.ALLOWED_CAPS_MB) {
            assertEquals(cap, CacheCapCodec.decode(CacheCapCodec.encode(cap)))
        }
        assertNull(CacheCapCodec.decode("default_cap_mb=999"))
        assertNull(CacheCapCodec.decode(""))
        assertNull(CacheCapCodec.decode(null))
    }
}
