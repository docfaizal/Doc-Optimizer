package com.poco.opthelper.next.ui.theme

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 8 high-contrast accent options tuned for pure #000000 AMOLED displays.
 * Default is Pure White (monochrome) matching HyperOS 3 AMOLED theme.
 */
enum class AccentOption(
    val key: String,
    val displayName: String,
    val argbHex: Long,
    val onAccentDark: Boolean = true
) {
    WHITE("white", "Pure White", 0xFFFFFFFF),
    TITANIUM("titanium", "Titanium", 0xFFC8C8D0),
    ICE_BLUE("ice_blue", "Ice Blue", 0xFF7CC4FA),
    EMERALD("emerald", "Emerald", 0xFF4ADE80),
    AMBER("amber", "Amber", 0xFFF5B942),
    CORAL("coral", "Coral", 0xFFF87171),
    VIOLET("violet", "Violet", 0xFFB39DFF),
    TEAL("teal", "Teal", 0xFF2DD4BF);

    companion object {
        fun fromKey(key: String?): AccentOption =
            entries.firstOrNull { it.key == key } ?: WHITE
    }
}

class AccentStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _selected = MutableStateFlow(AccentOption.fromKey(prefs.getString(KEY_ACCENT, null)))
    val selected: StateFlow<AccentOption> = _selected.asStateFlow()

    fun select(option: AccentOption) {
        prefs.edit().putString(KEY_ACCENT, option.key).apply()
        _selected.value = option
    }

    companion object {
        private const val PREFS_NAME = "doc_optimizer_ui"
        private const val KEY_ACCENT = "accent_color"
    }
}
