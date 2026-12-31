package com.poco.opthelper.next.core.appops

import android.content.Context
import com.poco.opthelper.next.core.atlas.SafetyPolicy
import com.poco.opthelper.next.core.root.RootExecutor

data class DriftedAppEntry(
    val packageName: String,
    val reasons: List<String>,
    val isNewInstall: Boolean = false,
    val appName: String = packageName
) {
    val summary: String get() = buildString {
        if (isNewInstall) append("NEW APP • ")
        append(reasons.joinToString(", "))
    }
}

data class ExemptAppEntry(
    val packageName: String,
    val reason: String,
    val appName: String = packageName
)

data class AppOpsAuditSummary(
    val totalUserApps: Int,
    val whitelistedCount: Int,
    val enforcedCount: Int,
    val drifted: List<DriftedAppEntry>,
    val osExempt: List<ExemptAppEntry> = emptyList(),
    val cooldown: List<ExemptAppEntry> = emptyList()
)

/**
 * Pure-Kotlin parser for batched AppOps + standby-bucket verification lines.
 * Format per line: `PKG|WL_MODE|RIB_MODE|RAIB_MODE|BUCKET[|REASON]`
 *
 * When all 3 background AppOps are strictly enforced (`ignore`):
 *  - bucket=5 / Doze-exempt or bound home-screen widget -> `osExempt`
 *  - temporary Android interaction/notification cooldown (`u-*`) -> `cooldown`
 * Any app with ANY `allow` op (or low bucket without exemption/cooldown) -> `drifted`.
 */
object AppOpsDriftParser {
    private fun cooldownLabel(reason: String, bucket: Int): String = when {
        reason.startsWith("u-ns") -> "FCM notification cooldown (bucket=$bucket)"
        reason.startsWith("u-si") -> "System interaction cooldown (bucket=$bucket)"
        reason.startsWith("u-mb") || reason.startsWith("u-at") || reason.startsWith("u-iu") ->
            "Recently opened cooldown (bucket=$bucket)"
        else -> "Android cooldown ($reason, bucket=$bucket)"
    }

    fun parse(
        rawOutput: String,
        whitelist: Set<String>,
        dozeExemptPkgs: Set<String> = emptySet(),
        widgetPkgs: Set<String> = emptySet(),
        enforcedThisSession: Set<String> = emptySet(),
        labelResolver: (String) -> String = { it }
    ): AppOpsAuditSummary {
        var total = 0
        var enforced = 0
        val drifted = ArrayList<DriftedAppEntry>()
        val osExempt = ArrayList<ExemptAppEntry>()
        val cooldown = ArrayList<ExemptAppEntry>()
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
            val reason = parts.getOrNull(5)?.trim().orEmpty()
            val appName = labelResolver(pkg)

            val opReasons = ArrayList<String>()
            if (wl.contains("allow")) opReasons.add("WAKE_LOCK=allow")
            if (rib.contains("allow")) opReasons.add("RUN_IN_BG=allow")
            if (raib.contains("allow")) opReasons.add("RUN_ANY_BG=allow")

            val isNew = hasSessionList && pkg !in enforcedThisSession

            if (opReasons.isNotEmpty()) {
                if (bucket != null && bucket <= 30) opReasons.add("bucket=$bucket")
                drifted.add(DriftedAppEntry(pkg, opReasons, isNewInstall = isNew, appName = appName))
            } else if (bucket != null && bucket <= 30) {
                when {
                    bucket == 5 || pkg in dozeExemptPkgs ->
                        osExempt.add(ExemptAppEntry(pkg, "Doze-exempt (bucket=$bucket)", appName = appName))
                    pkg in widgetPkgs ->
                        osExempt.add(ExemptAppEntry(pkg, "Active widget (bucket=$bucket)", appName = appName))
                    reason.startsWith("u-") ->
                        cooldown.add(ExemptAppEntry(pkg, cooldownLabel(reason, bucket), appName = appName))
                    else ->
                        drifted.add(DriftedAppEntry(pkg, listOf("bucket=$bucket"), isNewInstall = isNew, appName = appName))
                }
            } else {
                enforced++
            }
        }

        return AppOpsAuditSummary(
            totalUserApps = total + whitelist.size,
            whitelistedCount = whitelist.size,
            enforcedCount = enforced,
            drifted = drifted.sortedWith(compareByDescending<DriftedAppEntry> { it.isNewInstall }.thenBy { it.appName.lowercase() }),
            osExempt = osExempt.sortedBy { it.appName.lowercase() },
            cooldown = cooldown.sortedBy { it.appName.lowercase() }
        )
    }
}

class AppOpsDriftScanner(
    private val root: RootExecutor,
    private val context: Context? = null
) {
    companion object {
        const val WHITELIST_FILE = "/data/adb/modules/poco_appops_standby/whitelist.txt"
        const val ENFORCED_STATE_FILE = "/data/local/tmp/poco_optimizer/state/appops_enforced.list"
    }

    private fun resolveLabel(pkg: String): String {
        val pm = context?.packageManager ?: return pkg.substringAfterLast('.')
        return try {
            val ai = pm.getApplicationInfo(pkg, 0)
            pm.getApplicationLabel(ai).toString().ifBlank { pkg.substringAfterLast('.') }
        } catch (_: Exception) {
            pkg.substringAfterLast('.')
        }
    }

    suspend fun scan(): AppOpsAuditSummary? {
        // Batched fast scan: single dumpsys appops (~140ms) + single dumpsys usagestats (~120ms)
        // instead of 400+ cmd/am forks. Falls back to cmd appops get only if a package op is omitted.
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
            echo "===PKGS==="
            PKGS="${'$'}(pm list packages -3 2>/dev/null | sed 's/^package://')"
            echo "${'$'}PKGS"
            echo "===OPS==="
            dumpsys appops 2>/dev/null | awk '
              /^    Package /{
                if (pkg != "") printf "%s|%s|%s|%s\n", pkg, wl, rib, raib
                pkg = ${'$'}2; sub(/:$/, "", pkg); wl=""; rib=""; raib=""; next
              }
              pkg != "" && /^      WAKE_LOCK \(/{wl = ${'$'}2; gsub(/[():]/, "", wl); next}
              pkg != "" && /^      RUN_IN_BACKGROUND \(/{rib = ${'$'}2; gsub(/[():]/, "", rib); next}
              pkg != "" && /^      RUN_ANY_IN_BACKGROUND \(/{raib = ${'$'}2; gsub(/[():]/, "", raib); next}
              END { if (pkg != "") printf "%s|%s|%s|%s\n", pkg, wl, rib, raib }
            ' || true
            echo "===BUCKETS==="
            dumpsys usagestats 2>/dev/null | awk '
              /^User 0 App Standby States:/{f=1; next}
              f && /^$/{exit}
              f && /^  package=/{
                p=""; b=""; r=""
                for (i=1; i<=NF; i++) {
                  if (${'$'}i ~ /^package=/) { p=${'$'}i; sub(/^package=/, "", p) }
                  if (${'$'}i ~ /^bucket=/) { b=${'$'}i; sub(/^bucket=/, "", b) }
                  if (${'$'}i ~ /^reason=/) { r=${'$'}i; sub(/^reason=/, "", r) }
                }
                if (p != "" && b != "") printf "%s|%s|%s\n", p, b, r
              }
            ' || true
        """.trimIndent()

        val res = root.runScript(script, timeoutSeconds = 30L)
        if (!res.isSuccess || !res.output.contains("===OPS===")) return null
        fun section(start: String, end: String): Set<String> {
            if (!res.output.contains(start) || !res.output.contains(end)) return emptySet()
            return res.output.substringAfter(start).substringBefore(end)
                .lineSequence().map { it.trim() }.filter { it.contains(".") && !it.startsWith("#") }.toSet()
        }
        val wlSet = section("===WL===", "===DOZE_WL===")
        val dozeSet = section("===DOZE_WL===", "===WIDGETS===")
        val widgetSet = section("===WIDGETS===", "===ENFORCED===")
        val enforcedSet = section("===ENFORCED===", "===PKGS===")
        val userPkgs = section("===PKGS===", "===OPS===")

        val opsMap = HashMap<String, Triple<String, String, String>>(userPkgs.size * 2)
        for (line in res.output.substringAfter("===OPS===").substringBefore("===BUCKETS===").lineSequence()) {
            val parts = line.trim().split("|")
            if (parts.size >= 4 && parts[0].contains(".")) {
                opsMap[parts[0]] = Triple(parts[1], parts[2], parts[3])
            }
        }
        val bucketMap = HashMap<String, Pair<String, String>>(userPkgs.size * 2)
        for (line in res.output.substringAfter("===BUCKETS===").lineSequence()) {
            val parts = line.trim().split("|")
            if (parts.size >= 2 && parts[0].contains(".")) {
                bucketMap[parts[0]] = parts[1] to (parts.getOrNull(2).orEmpty())
            }
        }

        // Targeted fallback ONLY for non-whitelisted user apps missing an explicit op mode in dumpsys
        val missingOps = userPkgs.filter { pkg ->
            pkg !in wlSet && run {
                val t = opsMap[pkg]
                t == null || t.first.isEmpty() || t.second.isEmpty() || t.third.isEmpty()
            }
        }
        if (missingOps.isNotEmpty() && missingOps.size <= 30) {
            val fbScript = buildString {
                for (p in missingOps) {
                    val safe = SafetyPolicy.checkPackageMutation(p) is SafetyPolicy.Verdict.Allowed
                    if (!safe) continue
                    append("WL=\"\$(cmd appops get '$p' WAKE_LOCK 2>/dev/null | head -n 1 | tr '\\n|' '  ')\"\n")
                    append("RIB=\"\$(cmd appops get '$p' RUN_IN_BACKGROUND 2>/dev/null | head -n 1 | tr '\\n|' '  ')\"\n")
                    append("RAIB=\"\$(cmd appops get '$p' RUN_ANY_IN_BACKGROUND 2>/dev/null | head -n 1 | tr '\\n|' '  ')\"\n")
                    append("echo \"$p|\$WL|\$RIB|\$RAIB\"\n")
                }
            }
            if (fbScript.isNotBlank()) {
                val fb = root.runScript(fbScript, timeoutSeconds = 20L)
                for (line in fb.output.lineSequence()) {
                    val parts = line.trim().split("|")
                    if (parts.size >= 4 && parts[0].contains(".")) {
                        opsMap[parts[0]] = Triple(parts[1], parts[2], parts[3])
                    }
                }
            }
        }

        val synthetic = buildString {
            for (p in userPkgs) {
                if (p in wlSet) continue
                val t = opsMap[p] ?: Triple("", "", "")
                val bk = bucketMap[p]
                append(p).append('|')
                    .append(t.first).append('|')
                    .append(t.second).append('|')
                    .append(t.third).append('|')
                    .append(bk?.first.orEmpty()).append('|')
                    .append(bk?.second.orEmpty()).append('\n')
            }
        }
        return AppOpsDriftParser.parse(synthetic, wlSet, dozeSet, widgetSet, enforcedSet, ::resolveLabel)
    }

    /**
     * Re-restricts ONLY the specified drifted packages and re-verifies JUST those
     * packages in place (~0.5–1s), updating the previous audit summary without
     * re-scanning every app on the device.
     */
    suspend fun reRestrictAndVerifyInPlace(
        packages: List<String>,
        previous: AppOpsAuditSummary?
    ): Triple<Int, String, AppOpsAuditSummary?> {
        val safe = packages.distinct().filter { SafetyPolicy.checkPackageMutation(it) is SafetyPolicy.Verdict.Allowed }
        if (safe.isEmpty()) return Triple(0, "No drifted apps to fix.", previous)

        val script = buildString {
            append("FIXED=0\n")
            append("ENF_FILE=\"$ENFORCED_STATE_FILE\"\n")
            append("mkdir -p \"/data/local/tmp/poco_optimizer/state\" 2>/dev/null || true\n")
            append("CUR_BOOT=\"\$(tr -d '\\r\\n' < /proc/sys/kernel/random/boot_id 2>/dev/null || true)\"\n")
            append("if [ -n \"\$CUR_BOOT\" ]; then\n")
            append("  HDR=\"\$(head -n 1 \"\$ENF_FILE\" 2>/dev/null | tr -d '\\r\\n')\"\n")
            append("  if [ \"\$HDR\" != \"#boot_id=\$CUR_BOOT\" ]; then printf '#boot_id=%s\\n' \"\$CUR_BOOT\" > \"\$ENF_FILE\"; fi\n")
            append("fi\n")
            append("echo \"===DOZE_WL===\"\n")
            append("dumpsys deviceidle whitelist 2>/dev/null | grep '^user,' | cut -d',' -f2 || true\n")
            append("echo \"===WIDGETS===\"\n")
            append("dumpsys appwidget 2>/dev/null | awk '/^Widgets:/{f=1} /^Hosts:/{f=0} f' | sed -n 's/.*ComponentInfo{\\([^/]*\\)\\/.*/\\1/p' | sort -u || true\n")
            append("echo \"===VERIFY===\"\n")
            for (pkg in safe) {
                append("cmd appops set '$pkg' WAKE_LOCK ignore 2>/dev/null || true\n")
                append("cmd appops set '$pkg' RUN_IN_BACKGROUND ignore 2>/dev/null || true\n")
                append("cmd appops set '$pkg' RUN_ANY_IN_BACKGROUND ignore 2>/dev/null || true\n")
                append("cmd appops set '$pkg' BOOT_COMPLETED ignore 2>/dev/null || true\n")
                append("am set-standby-bucket '$pkg' restricted 2>/dev/null || true\n")
                append("am set-inactive '$pkg' true 2>/dev/null || true\n")
                append("grep -qx '$pkg' \"\$ENF_FILE\" 2>/dev/null || echo '$pkg' >> \"\$ENF_FILE\"\n")
                append("WL=\"\$(cmd appops get '$pkg' WAKE_LOCK 2>/dev/null | head -n 1 | tr '\\n|' '  ')\"\n")
                append("RIB=\"\$(cmd appops get '$pkg' RUN_IN_BACKGROUND 2>/dev/null | head -n 1 | tr '\\n|' '  ')\"\n")
                append("RAIB=\"\$(cmd appops get '$pkg' RUN_ANY_IN_BACKGROUND 2>/dev/null | head -n 1 | tr '\\n|' '  ')\"\n")
                append("BK=\"\$(am get-standby-bucket '$pkg' 2>/dev/null | head -n 1 | tr -d ' \\t\\r\\n')\"\n")
                append("echo \"$pkg|\$WL|\$RIB|\$RAIB|\$BK|\"\n")
                append("FIXED=\$((FIXED + 1))\n")
            }
            append("echo \"FIXED=\$FIXED\"\n")
        }

        val res = root.runScript(script, timeoutSeconds = 40L)
        if (!res.isSuccess) return Triple(0, "Fix failed (${res.output.take(60)})", previous)
        val count = Regex("""FIXED=(\d+)""").find(res.output)?.groupValues?.get(1)?.toIntOrNull() ?: safe.size

        if (previous == null || !res.output.contains("===VERIFY===")) {
            return Triple(count, "Fixed $count app(s).", previous)
        }

        val dozeSet = res.output.substringAfter("===DOZE_WL===").substringBefore("===WIDGETS===")
            .lineSequence().map { it.trim() }.filter { it.contains(".") }.toSet()
        val widgetSet = res.output.substringAfter("===WIDGETS===").substringBefore("===VERIFY===")
            .lineSequence().map { it.trim() }.filter { it.contains(".") }.toSet()
        val verifyLines = res.output.substringAfter("===VERIFY===").substringBefore("FIXED=")
        val subsetSummary = AppOpsDriftParser.parse(verifyLines, emptySet(), dozeSet, widgetSet, safe.toSet(), ::resolveLabel)

        val touched = safe.toSet()
        val keptDrifted = previous.drifted.filter { it.packageName !in touched }
        val keptExempt = previous.osExempt.filter { it.packageName !in touched }
        val keptCooldown = previous.cooldown.filter { it.packageName !in touched }
        val removedFromDrifted = previous.drifted.size - keptDrifted.size
        val nowStillDrifted = subsetSummary.drifted.size

        val updated = previous.copy(
            enforcedCount = (previous.enforcedCount + (removedFromDrifted - nowStillDrifted - subsetSummary.osExempt.size - subsetSummary.cooldown.size)).coerceAtLeast(0),
            drifted = (keptDrifted + subsetSummary.drifted)
                .sortedWith(compareByDescending<DriftedAppEntry> { it.isNewInstall }.thenBy { it.appName.lowercase() }),
            osExempt = (keptExempt + subsetSummary.osExempt).sortedBy { it.appName.lowercase() },
            cooldown = (keptCooldown + subsetSummary.cooldown).sortedBy { it.appName.lowercase() }
        )
        val label = if (safe.size == 1) resolveLabel(safe.first()) else "$count drifted app(s)"
        val tail = when {
            nowStillDrifted > 0 -> " • $nowStillDrifted still drifted"
            subsetSummary.osExempt.isNotEmpty() -> " • ${subsetSummary.osExempt.size} OS-exempt/widget"
            subsetSummary.cooldown.isNotEmpty() -> " • ${subsetSummary.cooldown.size} cooldown"
            else -> " • verified"
        }
        return Triple(count, "Fixed $label$tail", updated)
    }

    suspend fun reRestrictDrifted(packages: List<String>): Pair<Int, String> {
        val (count, msg, _) = reRestrictAndVerifyInPlace(packages, null)
        return count to msg
    }
}
