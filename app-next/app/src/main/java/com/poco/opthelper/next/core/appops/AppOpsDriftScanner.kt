package com.poco.opthelper.next.core.appops

import com.poco.opthelper.next.core.atlas.SafetyPolicy
import com.poco.opthelper.next.core.root.RootExecutor

data class DriftedAppEntry(
    val packageName: String,
    val reasons: List<String>
) {
    val summary: String get() = reasons.joinToString(", ")
}

data class AppOpsAuditSummary(
    val totalUserApps: Int,
    val whitelistedCount: Int,
    val enforcedCount: Int,
    val drifted: List<DriftedAppEntry>
)

/**
 * Pure-Kotlin parser for batched AppOps + standby-bucket verification lines.
 * Format per line: `PKG|WL_MODE|RIB_MODE|RAIB_MODE|BUCKET`
 */
object AppOpsDriftParser {
    fun parse(rawOutput: String, whitelist: Set<String>): AppOpsAuditSummary {
        var total = 0
        var enforced = 0
        val drifted = ArrayList<DriftedAppEntry>()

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

            val reasons = ArrayList<String>()
            if (wl.contains("allow")) reasons.add("WAKE_LOCK=allow")
            if (rib.contains("allow")) reasons.add("RUN_IN_BG=allow")
            if (raib.contains("allow")) reasons.add("RUN_ANY_BG=allow")
            // HyperOS buckets: 40=RESTRICTED, 45=RARE (acceptable); <=30=ACTIVE/WORKING/FREQUENT (drifted)
            if (bucket != null && bucket <= 30) reasons.add("bucket=$bucket")

            if (reasons.isEmpty()) {
                enforced++
            } else {
                drifted.add(DriftedAppEntry(pkg, reasons))
            }
        }

        return AppOpsAuditSummary(
            totalUserApps = total + whitelist.size,
            whitelistedCount = whitelist.size,
            enforcedCount = enforced,
            drifted = drifted.sortedBy { it.packageName }
        )
    }
}

class AppOpsDriftScanner(private val root: RootExecutor) {
    companion object {
        const val WHITELIST_FILE = "/data/adb/modules/poco_appops_standby/whitelist.txt"
    }

    suspend fun scan(): AppOpsAuditSummary? {
        val script = """
            WL_FILE="$WHITELIST_FILE"
            echo "===WL==="
            [ -r "${'$'}WL_FILE" ] && cat "${'$'}WL_FILE" || true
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
        val wlSet = res.output.substringAfter("===WL===").substringBefore("===APPS===")
            .lineSequence().map { it.trim() }.filter { it.contains(".") }.toSet()
        val appLines = res.output.substringAfter("===APPS===")
        return AppOpsDriftParser.parse(appLines, wlSet)
    }

    suspend fun reRestrictDrifted(packages: List<String>): Pair<Int, String> {
        val safe = packages.filter { SafetyPolicy.checkPackageMutation(it) is SafetyPolicy.Verdict.Allowed }
        if (safe.isEmpty()) return 0 to "No drifted apps to re-restrict."
        val script = buildString {
            append("FIXED=0\n")
            for (pkg in safe) {
                append("cmd appops set '$pkg' WAKE_LOCK ignore 2>/dev/null || true\n")
                append("cmd appops set '$pkg' RUN_IN_BACKGROUND ignore 2>/dev/null || true\n")
                append("cmd appops set '$pkg' RUN_ANY_IN_BACKGROUND ignore 2>/dev/null || true\n")
                append("cmd appops set '$pkg' BOOT_COMPLETED ignore 2>/dev/null || true\n")
                append("am set-standby-bucket '$pkg' restricted 2>/dev/null || true\n")
                append("am set-inactive '$pkg' true 2>/dev/null || true\n")
                append("FIXED=\$((FIXED + 1))\n")
            }
            append("echo \"FIXED=\$FIXED\"\n")
        }
        val res = root.runScript(script, timeoutSeconds = 55L)
        val count = Regex("""FIXED=(\d+)""").find(res.output)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        return count to "Re-restricted $count / ${safe.size} drifted app(s)."
    }
}
