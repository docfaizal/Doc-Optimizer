package com.poco.opthelper.next.core.maintain

import com.poco.opthelper.next.core.atlas.SafetyPolicy
import com.poco.opthelper.next.core.root.RootExecutor

data class DexoptEntry(
    val packageName: String,
    val status: String,
    val reason: String
) {
    val isSpeed: Boolean get() = status == "speed"
    val isDrifted: Boolean get() = !isSpeed
}

data class DexoptSummary(
    val totalScanned: Int,
    val speedCount: Int,
    val drifted: List<DexoptEntry>
)

/**
 * Pure-Kotlin parser for `dumpsys package dexopt` output.
 * Identifies packages whose primary arm64/isa dexopt status drifted from `speed`.
 */
object DexoptDriftParser {
    private val PKG_HEADER = Regex("""^\s*\[([a-zA-Z0-9_.]+)]\s*$""")
    private val STATUS_LINE = Regex("""status=([a-zA-Z0-9_-]+)""")
    private val REASON_LINE = Regex("""reason=([a-zA-Z0-9_-]+)""")

    fun parse(dumpOutput: String, onlyPackages: Set<String>? = null): DexoptSummary {
        var currentPkg: String? = null
        val bestByPkg = LinkedHashMap<String, DexoptEntry>()

        for (rawLine in dumpOutput.lineSequence()) {
            val header = PKG_HEADER.find(rawLine)
            if (header != null) {
                currentPkg = header.groupValues[1]
                continue
            }
            val pkg = currentPkg ?: continue
            if (onlyPackages != null && pkg !in onlyPackages) continue
            if (!rawLine.contains("[status=")) continue
            // Skip secondary/split entries if primary base entry already captured
            if (pkg in bestByPkg && rawLine.contains("secondary")) continue

            val status = STATUS_LINE.find(rawLine)?.groupValues?.get(1) ?: continue
            val reason = REASON_LINE.find(rawLine)?.groupValues?.get(1) ?: "unknown"
            // Prefer keeping primary base entry (first seen) unless it was empty
            if (pkg !in bestByPkg) {
                bestByPkg[pkg] = DexoptEntry(pkg, status, reason)
            }
        }

        val all = bestByPkg.values.toList()
        val drifted = all.filter { it.isDrifted }.sortedBy { it.packageName }
        return DexoptSummary(
            totalScanned = all.size,
            speedCount = all.count { it.isSpeed },
            drifted = drifted
        )
    }
}

class DexoptController(private val root: RootExecutor) {
    suspend fun scanDriftedUserApps(): DexoptSummary? {
        val script = """
            PKGS="${'$'}(pm list packages -3 2>/dev/null | sed 's/^package://' | tr '\n' ' ')"
            echo "===USER_PKGS==="
            echo "${'$'}PKGS"
            echo "===DEXOPT==="
            dumpsys package dexopt 2>/dev/null | grep -E '^[[:space:]]*\[[a-zA-Z0-9_.]+\][[:space:]]*$|\[status='
        """.trimIndent()
        val res = root.runScript(script, timeoutSeconds = 30L)
        if (!res.isSuccess || !res.output.contains("===DEXOPT===")) return null

        val userPart = res.output.substringAfter("===USER_PKGS===").substringBefore("===DEXOPT===")
        val userPkgs = userPart.split(Regex("\\s+")).filter { it.contains(".") }.toSet()
        val dexPart = res.output.substringAfter("===DEXOPT===")
        return DexoptDriftParser.parse(dexPart, onlyPackages = userPkgs.ifEmpty { null })
    }

    suspend fun runFullBgDexopt(): Pair<Boolean, String> {
        // Detached execution (B6): never killed by the 60s root timeout
        val logFile = "/data/local/tmp/poco_optimizer/logs/dexopt.log"
        val doneFile = "/data/local/tmp/poco_optimizer/state/dexopt.done"
        val launch = """
            mkdir -p /data/local/tmp/poco_optimizer/logs /data/local/tmp/poco_optimizer/state 2>/dev/null
            rm -f "$doneFile" "$logFile" 2>/dev/null
            setsid sh -c 'cmd package bg-dexopt-job > "$logFile" 2>&1; echo $? > "$doneFile"' </dev/null >/dev/null 2>&1 &
            echo "STARTED"
        """.trimIndent()
        val res = root.runScript(launch, timeoutSeconds = 10L)
        if (!res.isSuccess) return false to "Could not start bg-dexopt job."
        return pollDone(doneFile, logFile, "Full bg-dexopt")
    }

    suspend fun compileDriftedOnly(packages: List<String>): Pair<Int, String> {
        val safe = packages.filter { SafetyPolicy.checkPackageMutation(it) is SafetyPolicy.Verdict.Allowed }
        if (safe.isEmpty()) return 0 to "No eligible drifted packages to compile."
        val start = System.currentTimeMillis()
        val logFile = "/data/local/tmp/poco_optimizer/logs/dexopt.log"
        val doneFile = "/data/local/tmp/poco_optimizer/state/dexopt.done"
        val listFile = "/data/local/tmp/poco_optimizer/state/dexopt_targets.txt"
        val writeTargets = buildString {
            append("mkdir -p /data/local/tmp/poco_optimizer/logs /data/local/tmp/poco_optimizer/state 2>/dev/null\n")
            append("rm -f \"$doneFile\" \"$logFile\" 2>/dev/null\n")
            append(": > \"$listFile\"\n")
            for (pkg in safe) {
                append("printf '%s\\n' '$pkg' >> \"$listFile\"\n")
            }
            append("setsid sh -c 'OK=0; while read -r p; do [ -z \"\$p\" ] && continue; if cmd package compile -m speed -f \"\$p\" >/dev/null 2>&1; then OK=\$((OK+1)); fi; done < \"$listFile\"; echo \"COMPILED=\$OK\" > \"$logFile\"; echo 0 > \"$doneFile\"' </dev/null >/dev/null 2>&1 &\n")
            append("echo STARTED\n")
        }
        val launchRes = root.runScript(writeTargets, timeoutSeconds = 15L)
        if (!launchRes.isSuccess) return 0 to "Could not launch drifted compile job."
        val (_, msg) = pollDone(doneFile, logFile, "Drifted compile")
        val logOut = root.runScript("[ -r '$logFile' ] && cat '$logFile' || true", timeoutSeconds = 8L).output
        val count = Regex("""COMPILED=(\d+)""").find(logOut)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val elapsed = System.currentTimeMillis() - start
        return count to if (count > 0) "Compiled $count / ${safe.size} drifted apps to speed (${elapsed}ms)." else msg
    }

    private suspend fun pollDone(doneFile: String, logFile: String, label: String): Pair<Boolean, String> {
        // Bounded poll in 3s steps (max ~3 min total; never a single sleep > 60s)
        for (i in 0 until 60) {
            kotlinx.coroutines.delay(3_000L)
            val chk = root.runScript("[ -f '$doneFile' ] && cat '$doneFile' || echo RUNNING", timeoutSeconds = 8L)
            val state = chk.output.trim()
            if (state != "RUNNING" && state.isNotEmpty()) {
                val tail = root.runScript("[ -r '$logFile' ] && tail -n 3 '$logFile' || true", timeoutSeconds = 8L).output.trim()
                return (state == "0") to "$label finished (rc=$state). $tail".trim()
            }
        }
        return true to "$label still running in background — re-scan in a minute."
    }
}
