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

enum class KillJailStatus(val label: String) {
    JAILED("JAILED"),
    PENDING("PENDING"),
    REFUSED_SYS("SYS UID"),
    REFUSED_WL("WHITELISTED"),
    ABSENT("NOT INSTALLED")
}

data class KillListEntry(
    val packageName: String,
    val label: String,
    val uid: Int?,
    val status: KillJailStatus
)

class KillListController(
    private val context: Context,
    private val root: RootExecutor
) {
    companion object {
        const val KILL_LIST_FILE = "/data/adb/modules/poco_appops_standby/killlist.txt"
        const val WHITELIST_FILE = "/data/adb/modules/poco_appops_standby/whitelist.txt"
        const val SCRIPT_04 = "/data/adb/modules/poco_appops_standby/scripts/04-killlist-jail.sh"
    }

    private fun labelOf(pkg: String): String {
        val pm = context.packageManager
        return try {
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString().ifBlank { pkg.substringAfterLast('.') }
        } catch (_: Exception) {
            pkg.substringAfterLast('.')
        }
    }

    suspend fun load(): List<KillListEntry> {
        val script = """
            echo "===KILL==="
            [ -r "$KILL_LIST_FILE" ] && cat "$KILL_LIST_FILE" || true
            echo "===WL==="
            [ -r "$WHITELIST_FILE" ] && cat "$WHITELIST_FILE" || true
            echo "===UIDS==="
            pm list packages -U 2>/dev/null | sed -n 's/^package:\([^ ]*\) uid:\([0-9]*\).*/\1|\2/p' || true
            echo "===IPT4==="
            iptables -S OUTPUT 2>/dev/null | grep ' -j DROP' | grep -v '224\.0\.0\.251' | sed -n 's/.*--uid-owner \([0-9]*\).*/\1/p' | sort -u || true
            echo "===IPT6==="
            ip6tables -S OUTPUT 2>/dev/null | grep ' -j DROP' | grep -v 'ff02::fb' | sed -n 's/.*--uid-owner \([0-9]*\).*/\1/p' | sort -u || true
        """.trimIndent()
        val res = root.runScript(script, timeoutSeconds = 12L)
        if (!res.isSuccess || !res.output.contains("===IPT6===")) return emptyList()

        fun section(a: String, b: String): List<String> =
            res.output.substringAfter(a).substringBefore(b)
                .lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toList()

        val killPkgs = section("===KILL===", "===WL===").filter { it.contains(".") }.distinct()
        val wlSet = section("===WL===", "===UIDS===").filter { it.contains(".") }.toSet()
        val uidMap = section("===UIDS===", "===IPT4===").mapNotNull { line ->
            val p = line.substringBefore("|")
            val u = line.substringAfter("|").toIntOrNull()
            if (p.contains(".") && u != null) p to u else null
        }.toMap()
        val ipt4 = section("===IPT4===", "===IPT6===").mapNotNull { it.toIntOrNull() }.toSet()
        val ipt6 = res.output.substringAfter("===IPT6===").lineSequence()
            .map { it.trim().toIntOrNull() }.filterNotNull().toSet()

        return killPkgs.map { pkg ->
            val uid = uidMap[pkg]
            val status = when {
                pkg in wlSet -> KillJailStatus.REFUSED_WL
                uid == null -> KillJailStatus.ABSENT
                uid < 10000 -> KillJailStatus.REFUSED_SYS
                uid in ipt4 && uid in ipt6 -> KillJailStatus.JAILED
                else -> KillJailStatus.PENDING
            }
            KillListEntry(pkg, labelOf(pkg), uid, status)
        }.sortedWith(compareBy<KillListEntry> {
            when (it.status) {
                KillJailStatus.JAILED -> 0
                KillJailStatus.PENDING -> 1
                KillJailStatus.REFUSED_SYS, KillJailStatus.REFUSED_WL -> 2
                KillJailStatus.ABSENT -> 3
            }
        }.thenBy { it.label.lowercase() })
    }

    suspend fun loadAddableApps(existingKillList: Set<String>): List<Pair<String, String>> {
        val script = """
            echo "===WL==="
            [ -r "$WHITELIST_FILE" ] && cat "$WHITELIST_FILE" || true
            echo "===USER==="
            pm list packages -3 -U 2>/dev/null | sed -n 's/^package:\([^ ]*\) uid:\([0-9]*\).*/\1|\2/p' || true
        """.trimIndent()
        val res = root.runScript(script, timeoutSeconds = 10L)
        if (!res.isSuccess || !res.output.contains("===USER===")) return emptyList()
        val wlSet = res.output.substringAfter("===WL===").substringBefore("===USER===")
            .lineSequence().map { it.trim() }.filter { it.contains(".") }.toSet()
        return res.output.substringAfter("===USER===").lineSequence()
            .mapNotNull { line ->
                val pkg = line.trim().substringBefore("|")
                val uid = line.trim().substringAfter("|").toIntOrNull()
                if (pkg.contains(".") && uid != null && uid >= 10000 && pkg !in wlSet && pkg !in existingKillList) {
                    pkg to labelOf(pkg)
                } else null
            }
            .sortedBy { it.second.lowercase() }
            .toList()
    }

    suspend fun addPackage(pkg: String): Pair<Boolean, String> {
        if (pkg.contains("'") || pkg.contains("..") || !pkg.contains(".")) {
            return false to "Invalid package name."
        }
        val script = """
            if [ -f "$WHITELIST_FILE" ] && grep -qx '$pkg' "$WHITELIST_FILE" 2>/dev/null; then
              echo "ERR=WHITELISTED"; exit 0
            fi
            UID_VAL="${'$'}(pm list packages -U 2>/dev/null | grep "package:$pkg " | grep -oE 'uid:[0-9]+' | cut -d: -f2 | head -n 1)"
            if [ -n "${'$'}UID_VAL" ] && [ "${'$'}UID_VAL" -lt 10000 ]; then
              echo "ERR=SYS_UID"; exit 0
            fi
            mkdir -p "${KILL_LIST_FILE.substringBeforeLast('/')}" 2>/dev/null || true
            touch "$KILL_LIST_FILE" 2>/dev/null || true
            grep -qx '$pkg' "$KILL_LIST_FILE" 2>/dev/null || printf '%s\n' '$pkg' >> "$KILL_LIST_FILE"
            if [ -n "${'$'}UID_VAL" ]; then
              iptables -C OUTPUT -m owner --uid-owner "${'$'}UID_VAL" -j DROP 2>/dev/null || iptables -I OUTPUT -m owner --uid-owner "${'$'}UID_VAL" -j DROP
              ip6tables -C OUTPUT -m owner --uid-owner "${'$'}UID_VAL" -j DROP 2>/dev/null || ip6tables -I OUTPUT -m owner --uid-owner "${'$'}UID_VAL" -j DROP
              echo "OK=JAILED"
            else
              echo "OK=SAVED_ABSENT"
            fi
        """.trimIndent()
        val res = root.runScript(script, timeoutSeconds = 12L)
        return when {
            res.output.contains("ERR=WHITELISTED") -> false to "${labelOf(pkg)} is whitelisted - jail refused."
            res.output.contains("ERR=SYS_UID") -> false to "${labelOf(pkg)} is a system UID - jail refused."
            res.output.contains("OK=JAILED") -> true to "Network-jailed ${labelOf(pkg)}."
            res.output.contains("OK=SAVED_ABSENT") -> true to "Added ${labelOf(pkg)} to killlist."
            else -> false to "Failed to jail ${labelOf(pkg)}."
        }
    }

    suspend fun removePackage(pkg: String): Pair<Boolean, String> {
        if (pkg.contains("'") || pkg.contains("..") || !pkg.contains(".")) {
            return false to "Invalid package name."
        }
        val script = """
            if [ -f "$KILL_LIST_FILE" ]; then
              grep -vx '$pkg' "$KILL_LIST_FILE" > "${KILL_LIST_FILE}.tmp" 2>/dev/null || : > "${KILL_LIST_FILE}.tmp"
              mv -f "${KILL_LIST_FILE}.tmp" "$KILL_LIST_FILE"
            fi
            UID_VAL="${'$'}(pm list packages -U 2>/dev/null | grep "package:$pkg " | grep -oE 'uid:[0-9]+' | cut -d: -f2 | head -n 1)"
            if [ -n "${'$'}UID_VAL" ] && [ "${'$'}UID_VAL" -ge 10000 ]; then
              iptables -D OUTPUT -m owner --uid-owner "${'$'}UID_VAL" -j DROP 2>/dev/null || true
              ip6tables -D OUTPUT -m owner --uid-owner "${'$'}UID_VAL" -j DROP 2>/dev/null || true
            fi
            echo "OK=REMOVED"
        """.trimIndent()
        val res = root.runScript(script, timeoutSeconds = 12L)
        return (res.isSuccess && res.output.contains("OK=REMOVED")) to "Removed ${labelOf(pkg)} from Network Hard-Jail."
    }

    suspend fun reapplyAll(): Boolean =
        root.runScript("sh $SCRIPT_04", timeoutSeconds = 20L).isSuccess
}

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

    suspend fun removeEntry(dir: String): Boolean {
        if (!dir.startsWith("/data/data/") || dir.contains("'") || dir.contains("..")) return false
        val script = """
            [ -f "$JAILS_LIST" ] || exit 0
            grep -v "^$dir|" "$JAILS_LIST" > "${JAILS_LIST}.tmp" 2>/dev/null || : > "${JAILS_LIST}.tmp"
            mv -f "${JAILS_LIST}.tmp" "$JAILS_LIST"
        """.trimIndent()
        return root.runScript(script, timeoutSeconds = 10L).isSuccess
    }
}

class CacheTrimRunner(private val root: RootExecutor) {
    /**
     * Safe LRU cache trim strictly inside /proc/1/root/data/data/<pkg>/cache/ for user apps
     * whose cache exceeds capMb. Never touches app data outside cache/.
     */
    suspend fun trimOverCap(capMb: Int): Pair<Boolean, String> {
        if (capMb <= 0) return true to "Cache cap is Off - nothing trimmed."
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
