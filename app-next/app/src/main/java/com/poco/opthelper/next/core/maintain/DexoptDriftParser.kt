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
        val res = root.runScript("cmd package bg-dexopt-job", timeoutSeconds = 60L)
        return res.isSuccess to if (res.timedOut) {
            "Full bg-dexopt still running in background (>60s); re-scan shortly."
        } else {
            res.output.trim().ifEmpty { "Full bg-dexopt exit=${res.exitCode} (${res.elapsedMs}ms)" }
        }
    }

    suspend fun compileDriftedOnly(packages: List<String>): Pair<Int, String> {
        val safe = packages.filter { SafetyPolicy.checkPackageMutation(it) is SafetyPolicy.Verdict.Allowed }
        if (safe.isEmpty()) return 0 to "No eligible drifted packages to compile."
        val start = System.currentTimeMillis()
        var ok = 0
        // Batch in chunks of 10 so each shell call stays well under 60s timeout
        for (chunk in safe.chunked(10)) {
            val script = buildString {
                append("OK=0\n")
                for (pkg in chunk) {
                    append("if cmd package compile -m speed -f '$pkg' >/dev/null 2>&1; then OK=\$((OK+1)); fi\n")
                }
                append("echo \"COMPILED=\$OK\"\n")
            }
            val res = root.runScript(script, timeoutSeconds = 55L)
            val count = Regex("""COMPILED=(\d+)""").find(res.output)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            ok += count
        }
        val elapsed = System.currentTimeMillis() - start
        return ok to "Compiled $ok / ${safe.size} drifted apps to speed in ${elapsed}ms."
    }
}
