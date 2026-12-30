package com.poco.opthelper.next.core.maintain

import android.content.Context
import com.poco.opthelper.next.core.root.RootExecutor

/**
 * Pure-Kotlin serializer/parser for persistent cache_cap.cfg.
 * Fixes the old app's full-reboot forgetfulness by persisting the cap to BOTH
 * SharedPreferences AND /data/local/tmp/poco_optimizer/state/cache_cap.cfg (F2FS /data).
 */
object CacheCapCodec {
    val ALLOWED_CAPS_MB: List<Int> = listOf(0, 50, 100, 200, 500) // 0 = Off

    fun encode(defaultCapMb: Int): String = "default_cap_mb=$defaultCapMb\n"

    fun decode(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val v = Regex("""default_cap_mb=(\d+)""").find(raw)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        return if (v in ALLOWED_CAPS_MB) v else null
    }
}

class CacheCapStore(
    context: Context,
    private val root: RootExecutor
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadLocal(): Int = prefs.getInt(KEY_DEFAULT_CAP_MB, DEFAULT_CAP_MB)
        .takeIf { it in CacheCapCodec.ALLOWED_CAPS_MB } ?: DEFAULT_CAP_MB

    suspend fun loadWithRebootRecovery(): Int {
        val local = prefs.getInt(KEY_DEFAULT_CAP_MB, -1)
        val res = root.runScript("[ -r $CAP_CFG_FILE ] && cat $CAP_CFG_FILE || true", timeoutSeconds = 8L)
        val fromDisk = CacheCapCodec.decode(res.output)
        return when {
            fromDisk != null && local != fromDisk -> {
                prefs.edit().putInt(KEY_DEFAULT_CAP_MB, fromDisk).apply()
                fromDisk
            }
            local in CacheCapCodec.ALLOWED_CAPS_MB -> local
            else -> DEFAULT_CAP_MB
        }
    }

    suspend fun save(capMb: Int): Boolean {
        val safe = if (capMb in CacheCapCodec.ALLOWED_CAPS_MB) capMb else DEFAULT_CAP_MB
        prefs.edit().putInt(KEY_DEFAULT_CAP_MB, safe).apply()
        val encoded = CacheCapCodec.encode(safe).trim()
        val script = "mkdir -p ${CAP_CFG_FILE.substringBeforeLast('/')} 2>/dev/null; " +
            "printf '%s\\n' '$encoded' > $CAP_CFG_FILE"
        val res = root.runScript(script, timeoutSeconds = 10L)
        return res.isSuccess
    }

    companion object {
        const val CAP_CFG_FILE = "/data/local/tmp/poco_optimizer/state/cache_cap.cfg"
        private const val PREFS_NAME = "doc_optimizer_maintain"
        private const val KEY_DEFAULT_CAP_MB = "default_cache_cap_mb"
        private const val DEFAULT_CAP_MB = 100
    }
}
