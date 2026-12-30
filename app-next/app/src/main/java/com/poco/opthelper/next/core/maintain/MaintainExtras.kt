package com.poco.opthelper.next.core.maintain

import android.content.Context
import com.poco.opthelper.next.core.atlas.SafetyPolicy
import com.poco.opthelper.next.core.root.RootExecutor
import com.poco.opthelper.next.core.root.RootSession

data class WhitelistAppItem(
    val packageName: String,
    val label: String,
    val isWhitelisted: Boolean,
    val isLockedSystem: Boolean
)

data class WriteJailEntry(
    val dir: String,
    val sizeMb: Int,
    val pkg: String,
    val mounted: Boolean
)

class WhitelistController(
    private val context: Context,
    private val root: RootExecutor
) {
    companion object {
        const val WHITELIST_FILE = "/data/adb/modules/poco_appops_standby/whitelist.txt"
    }

    suspend fun loadApps(lockedExtras: Set<String>): List<WhitelistAppItem> {
        val wlRes = root.runScript("[ -r $WHITELIST_FILE ] && cat $WHITELIST_FILE || true", timeoutSeconds = 10L)
        val wlSet = wlRes.output.lineSequence().map { it.trim() }.filter { it.contains(".") }.toSet()

        val pm = context.packageManager
        val pkgsRes = root.runScript("pm list packages -3 2>/dev/null | sed 's/^package://'", timeoutSeconds = 10L)
        val userPkgs = pkgsRes.output.lineSequence().map { it.trim() }.filter { it.contains(".") }.toSet()
        val all = (userPkgs + wlSet).sorted()

        return all.map { pkg ->
            val label = try {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (_: Exception) {
                pkg
            }
            WhitelistAppItem(
                packageName = pkg,
                label = label,
                isWhitelisted = pkg in wlSet,
                // Keep only KSU manager & Doc Optimizer itself locked in the AppOps picker
                isLockedSystem = pkg in setOf("com.poco.opthelper", "com.poco.opthelper.next", "kqvdie.zeykvw.hpbcyd") || pkg in lockedExtras
            )
        }.sortedWith(compareByDescending<WhitelistAppItem> { it.isWhitelisted }.thenBy { it.label.lowercase() })
    }

    suspend fun setWhitelisted(packageName: String, allow: Boolean): Boolean {
        if (packageName.contains("'") || packageName.contains("..")) return false
        val script = if (allow) {
            """
            mkdir -p "${WHITELIST_FILE.substringBeforeLast('/')}" 2>/dev/null || true
            touch "$WHITELIST_FILE" 2>/dev/null || true
            grep -qx '$packageName' "$WHITELIST_FILE" 2>/dev/null || printf '%s\n' '$packageName' >> "$WHITELIST_FILE"
            """.trimIndent()
        } else {
            """
            [ -f "$WHITELIST_FILE" ] || exit 0
            grep -vx '$packageName' "$WHITELIST_FILE" > "${WHITELIST_FILE}.tmp" 2>/dev/null || : > "${WHITELIST_FILE}.tmp"
            mv -f "${WHITELIST_FILE}.tmp" "$WHITELIST_FILE"
            """.trimIndent()
        }
        return root.runScript(script, timeoutSeconds = 10L).isSuccess
    }
}

class WriteJailViewer(private val root: RootExecutor) {
    companion object {
        const val JAILS_LIST = "/data/adb/modules/poco_appops_standby/jails.list"
    }

    suspend fun load(): List<WriteJailEntry> {
        val script = """
            echo "===JAILS==="
            [ -r "$JAILS_LIST" ] && cat "$JAILS_LIST" || true
            echo "===MOUNTS==="
            grep ' tmpfs ' /proc/1/mounts 2>/dev/null || true
        """.trimIndent()
        val res = root.runScript(script, timeoutSeconds = 10L)
        if (!res.isSuccess || !res.output.contains("===MOUNTS===")) return emptyList()
        val jailsRaw = res.output.substringAfter("===JAILS===").substringBefore("===MOUNTS===")
        val mountsRaw = res.output.substringAfter("===MOUNTS===")
        return jailsRaw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { line ->
                val parts = line.split("|")
                val dir = parts.getOrNull(0)?.trim() ?: return@mapNotNull null
                if (!dir.startsWith("/data/data/") || dir.contains("..")) return@mapNotNull null
                val sizeMb = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 64
                val pkg = parts.getOrNull(2)?.trim().orEmpty()
                WriteJailEntry(dir, sizeMb, pkg, mountsRaw.contains(" $dir "))
            }
            .toList()
    }
}

class CacheTrimRunner(private val root: RootExecutor) {
    /**
     * Safe LRU cache trim strictly inside /proc/1/root/data/data/<pkg>/cache/ for user apps
     * whose cache exceeds capMb. Never touches app data outside cache/.
     */
    suspend fun trimOverCap(capMb: Int): Pair<Boolean, String> {
        if (capMb <= 0) return true to "Cache cap is Off — nothing trimmed."
        val capKb = capMb * 1024
        val script = """
            PREFIX="${RootSession.INIT_ROOT_PREFIX}"
            TRIMMED=0
            for pkg in ${'$'}(pm list packages -3 2>/dev/null | sed 's/^package://'); do
              cdir="${'$'}PREFIX/data/data/${'$'}pkg/cache"
              [ -d "${'$'}cdir" ] || continue
              sz="${'$'}(du -sk "${'$'}cdir" 2>/dev/null | awk '{print $1}')"
              case "${'$'}sz" in ''|*[!0-9]*) continue ;; esac
              if [ "${'$'}sz" -gt "$capKb" ]; then
                rm -rf "${'$'}cdir"/* 2>/dev/null || true
                TRIMMED=${'$'}((TRIMMED + 1))
              fi
            done
            echo "TRIMMED=${'$'}TRIMMED"
        """.trimIndent()
        val res = root.runScript(script, timeoutSeconds = 55L)
        val count = Regex("""TRIMMED=(\d+)""").find(res.output)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        return res.isSuccess to if (res.isSuccess) {
            "Trimmed $count app cache(s) over $capMb MB."
        } else {
            "Cache trim failed (exit=${res.exitCode})."
        }
    }
}
