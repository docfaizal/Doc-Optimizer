package com.poco.opthelper.next.core.appops

import com.poco.opthelper.next.core.atlas.SafetyPolicy
import com.poco.opthelper.next.core.root.RootExecutor

data class DriftedAppEntry(
    val packageName: String,
    val reasons: List<String>,
    val isNewInstall: Boolean = false
) {
    val summary: String get() = buildString {
        if (isNewInstall) append("NEW APP • ")
        append(reasons.joinToString(", "))
    }
}

data class ExemptAppEntry(
    val packageName: String,
    val reason: String
)

data class AppOpsAuditSummary(
    val totalUserApps: Int,
    val whitelistedCount: Int,
    val enforcedCount: Int,
    val drifted: List<DriftedAppEntry>,
    val osExempt: List<ExemptAppEntry> = emptyList()
)

/**
 * Pure-Kotlin parser for batched AppOps + standby-bucket verification lines.
 * Format per line: `PKG|WL_MODE|RIB_MODE|RAIB_MODE|BUCKET`
 *
 * Apps whose 3 background AppOps are all enforced (`ignore`) but whose standby
 * bucket is pinned low by Android (bucket=5 Doze-exempt or bucket=10 with a
 * bound home-screen widget) are reported under `osExempt` instead of `drifted`.
 */
object AppOpsDriftParser {
    fun parse(
        rawOutput: String,
        whitelist: Set<String>,
        dozeExemptPkgs: Set<String> = emptySet(),
        widgetPkgs: Set<String> = emptySet(),
        enforcedThisSession: Set<String> = emptySet()
    ): AppOpsAuditSummary {
        var total = 0
        var enforced = 0
        val drifted = ArrayList<DriftedAppEntry>()
        val osExempt = ArrayList<ExemptAppEntry>()
        val hasSessionList = enforcedThisSession.isNotEmpty()

        for (rawLine in rawOutput.lineSequence()) {
            val line = rawLine.trim()
            if (!line.contains("|")) continue
            val parts = line.split("|")
            if (parts.size < 5) continue
            val pkg = parts[0].trim()
            if (!pkg.contains(".") || pkg in whitelist) continue
            total++

            val wl = parts[1].trim()
            val rib = parts[2].trim()
            val raib = parts[3].trim()
            val bucket = parts[4].trim().toIntOrNull()

            val opReasons = ArrayList<String>()
            if (wl.contains("allow")) opReasons.add("WAKE_LOCK=allow")
            if (rib.contains("allow")) opReasons.add("RUN_IN_BG=allow")
            if (raib.contains("allow")) opReasons.add("RUN_ANY_BG=allow")

            val isNew = hasSessionList && pkg !in enforcedThisSession

            if (opReasons.isNotEmpty()) {
                if (bucket != null && bucket <= 30) opReasons.add("bucket=$bucket")
                drifted.add(DriftedAppEntry(pkg, opReasons, isNewInstall = isNew))
            } else if (bucket != null && bucket <= 30) {
                when {
                    bucket == 5 || pkg in dozeExemptPkgs ->
                        osExempt.add(ExemptAppEntry(pkg, "Doze-exempt (bucket=$bucket)"))
                    pkg in widgetPkgs ->
                        osExempt.add(ExemptAppEntry(pkg, "Active widget (bucket=$bucket)"))
                    else ->
                        drifted.add(DriftedAppEntry(pkg, listOf("bucket=$bucket"), isNewInstall = isNew))
                }
            } else {
                enforced++
            }
        }

        return AppOpsAuditSummary(
            totalUserApps = total + whitelist.size,
            whitelistedCount = whitelist.size,
            enforcedCount = enforced,
            drifted = drifted.sortedWith(compareByDescending<DriftedAppEntry> { it.isNewInstall }.thenBy { it.packageName }),
            osExempt = osExempt.sortedBy { it.packageName }
        )
    }
}

class AppOpsDriftScanner(private val root: RootExecutor) {
    companion object {
        const val WHITELIST_FILE = "/data/adb/modules/poco_appops_standby/whitelist.txt"
        const val ENFORCED_STATE_FILE = "/data/local/tmp/poco_optimizer/state/appops_enforced.list"
    }

    suspend fun scan(): AppOpsAuditSummary? {
        val script = """
            WL_FILE="$WHITELIST_FILE"
            ENF_FILE="$ENFORCED_STATE_FILE"
            echo "===WL==="
            [ -r "${'$'}WL_FILE" ] && cat "${'$'}WL_FILE" || true
            echo "===DOZE_WL==="
            dumpsys deviceidle whitelist 2>/dev/null | grep '^user,' | cut -d',' -f2 || true
            echo "===WIDGETS==="
            dumpsys appwidget 2>/dev/null | awk '/^Widgets:/{f=1} /^Hosts:/{f=0} f' | sed -n 's/.*ComponentInfo{\([^/]*\)\/.*/\1/p' | sort -u || true
            echo "===ENFORCED==="
            CUR_BOOT="${'$'}(tr -d '\r\n' < /proc/sys/kernel/random/boot_id 2>/dev/null || true)"
            if [ -r "${'$'}ENF_FILE" ] && [ -n "${'$'}CUR_BOOT" ]; then
              HDR="${'$'}(head -n 1 "${'$'}ENF_FILE" 2>/dev/null | tr -d '\r\n')"
              if [ "${'$'}HDR" = "#boot_id=${'$'}CUR_BOOT" ]; then
                tail -n +2 "${'$'}ENF_FILE" 2>/dev/null || true
              fi
            fi
            echo "===APPS==="
            for p in ${'$'}(pm list packages -3 2>/dev/null | sed 's/^package://'); do
              [ -z "${'$'}p" ] && continue
              if [ -r "${'$'}WL_FILE" ] && grep -qx "${'$'}p" "${'$'}WL_FILE" 2>/dev/null; then continue; fi
              WL="${'$'}(cmd appops get "${'$'}p" WAKE_LOCK 2>/dev/null | head -n 1 | tr '\n|' '  ')"
              RIB="${'$'}(cmd appops get "${'$'}p" RUN_IN_BACKGROUND 2>/dev/null | head -n 1 | tr '\n|' '  ')"
              RAIB="${'$'}(cmd appops get "${'$'}p" RUN_ANY_IN_BACKGROUND 2>/dev/null | head -n 1 | tr '\n|' '  ')"
              BK="${'$'}(am get-standby-bucket "${'$'}p" 2>/dev/null | head -n 1 | tr -d ' \t\r\n')"
              echo "${'$'}p|${'$'}WL|${'$'}RIB|${'$'}RAIB|${'$'}BK"
            done
        """.trimIndent()

        val res = root.runScript(script, timeoutSeconds = 55L)
        if (!res.isSuccess || !res.output.contains("===APPS===")) return null
        fun section(start: String, end: String): Set<String> {
            if (!res.output.contains(start) || !res.output.contains(end)) return emptySet()
            return res.output.substringAfter(start).substringBefore(end)
                .lineSequence().map { it.trim() }.filter { it.contains(".") && !it.startsWith("#") }.toSet()
        }
        val wlSet = section("===WL===", "===DOZE_WL===")
        val dozeSet = section("===DOZE_WL===", "===WIDGETS===")
        val widgetSet = section("===WIDGETS===", "===ENFORCED===")
        val enforcedSet = section("===ENFORCED===", "===APPS===")
        val appLines = res.output.substringAfter("===APPS===")
        return AppOpsDriftParser.parse(appLines, wlSet, dozeSet, widgetSet, enforcedSet)
    }

    suspend fun reRestrictDrifted(packages: List<String>): Pair<Int, String> {
        val safe = packages.filter { SafetyPolicy.checkPackageMutation(it) is SafetyPolicy.Verdict.Allowed }
        if (safe.isEmpty()) return 0 to "No drifted apps to re-restrict."
        val script = buildString {
            append("FIXED=0\n")
            append("ENF_FILE=\"$ENFORCED_STATE_FILE\"\n")
            append("mkdir -p \"/data/local/tmp/poco_optimizer/state\" 2>/dev/null || true\n")
            append("CUR_BOOT=\"\$(tr -d '\\r\\n' < /proc/sys/kernel/random/boot_id 2>/dev/null || true)\"\n")
            append("if [ -n \"\$CUR_BOOT\" ]; then\n")
            append("  HDR=\"\$(head -n 1 \"\$ENF_FILE\" 2>/dev/null | tr -d '\\r\\n')\"\n")
            append("  if [ \"\$HDR\" != \"#boot_id=\$CUR_BOOT\" ]; then printf '#boot_id=%s\\n' \"\$CUR_BOOT\" > \"\$ENF_FILE\"; fi\n")
            append("fi\n")
            for (pkg in safe) {
                append("cmd appops set '$pkg' WAKE_LOCK ignore 2>/dev/null || true\n")
                append("cmd appops set '$pkg' RUN_IN_BACKGROUND ignore 2>/dev/null || true\n")
                append("cmd appops set '$pkg' RUN_ANY_IN_BACKGROUND ignore 2>/dev/null || true\n")
                append("cmd appops set '$pkg' BOOT_COMPLETED ignore 2>/dev/null || true\n")
                append("am set-standby-bucket '$pkg' restricted 2>/dev/null || true\n")
                append("am set-inactive '$pkg' true 2>/dev/null || true\n")
                append("grep -qx '$pkg' \"\$ENF_FILE\" 2>/dev/null || echo '$pkg' >> \"\$ENF_FILE\"\n")
                append("FIXED=\$((FIXED + 1))\n")
            }
            append("echo \"FIXED=\$FIXED\"\n")
        }
        val res = root.runScript(script, timeoutSeconds = 55L)
        val count = Regex("""FIXED=(\d+)""").find(res.output)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        return count to "Re-restricted $count / ${safe.size} drifted app(s)."
    }
}
