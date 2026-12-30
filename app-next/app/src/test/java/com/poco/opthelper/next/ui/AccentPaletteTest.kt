package com.poco.opthelper.next.ui

import com.poco.opthelper.next.ui.theme.AccentOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccentPaletteTest {
    @Test
    fun providesEightUniqueAccentColorsWithSafeDefault() {
        assertEquals(8, AccentOption.entries.size)
        val keys = AccentOption.entries.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
        assertTrue(AccentOption.fromKey("nonexistent") == AccentOption.WHITE)
        assertEquals(AccentOption.TEAL, AccentOption.fromKey("teal"))
    }
}
