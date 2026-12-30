package com.poco.opthelper.next.core.telemetry

import com.poco.opthelper.next.core.root.RootExecutor
import java.util.Locale

data class BatteryDrainReport(
    val screenOnMs: Long? = null,
    val screenOffMs: Long? = null,
    val awakeScreenOffMs: Long? = null,
    val screenOnDischargedPct: Int? = null,
    val screenOffDischargedPct: Int? = null
) {
    val deepSleepPct: Double?
        get() = if (screenOffMs != null && screenOffMs > 0L && awakeScreenOffMs != null) {
            (100.0 * (screenOffMs - awakeScreenOffMs).coerceAtLeast(0L) / screenOffMs.toDouble())
                .coerceIn(0.0, 100.0)
        } else {
            null
        }

    val activeDrainPctPerHr: Double?
        get() = if (screenOnMs != null && screenOnMs > 60_000L && screenOnDischargedPct != null) {
            screenOnDischargedPct.toDouble() / (screenOnMs.toDouble() / 3_600_000.0)
        } else {
            null
        }

    val idleDrainPctPerHr: Double?
        get() = if (screenOffMs != null && screenOffMs > 60_000L && screenOffDischargedPct != null) {
            screenOffDischargedPct.toDouble() / (screenOffMs.toDouble() / 3_600_000.0)
        } else {
            null
        }

    fun formatDuration(ms: Long?): String {
        if (ms == null || ms < 0L) return "—"
        val totalMin = ms / 60_000L
        val h = totalMin / 60L
        val m = totalMin % 60L
        return if (h > 0L) "${h}h ${m}m" else "${m}m"
    }

    fun formatRate(rate: Double?, decimals: Int): String =
        if (rate == null) "—" else String.format(Locale.US, "%.${decimals}f %%/hr", rate)

    fun formatDeepSleep(): String =
        if (deepSleepPct == null) "—" else String.format(Locale.US, "%.1f%%", deepSleepPct)
}

/**
 * Pure-Kotlin parser for `dumpsys batterystats` drain & deep-sleep lines.
 * Honest UNKNOWN (null) whenever a value is absent — never fakes 100% deep sleep.
 */
object BatteryStatsParser {
    private val DUR_TOKEN = Regex("""(\d+)\s*(ms|d|h|m|s)""")

    fun parseDurationMs(raw: String): Long? {
        var total = 0L
        var found = false
        for (m in DUR_TOKEN.findAll(raw)) {
            val n = m.groupValues[1].toLongOrNull() ?: continue
            total += when (m.groupValues[2]) {
                "d" -> n * 86_400_000L
                "h" -> n * 3_600_000L
                "m" -> n * 60_000L
                "s" -> n * 1_000L
                "ms" -> n
                else -> 0L
            }
            found = true
        }
        return if (found) total else null
    }

    fun parse(dumpOutput: String): BatteryDrainReport {
        var screenOnMs: Long? = null
        var screenOffMs: Long? = null
        var awakeOffMs: Long? = null
        var onDischarged: Int? = null
        var offDischarged: Int? = null

        for (rawLine in dumpOutput.lineSequence()) {
            val line = rawLine.trim()
            when {
                line.startsWith("Amount discharged while screen on:") -> {
                    onDischarged = line.substringAfter(":").trim().toIntOrNull()
                }
                line.startsWith("Amount discharged while screen off:") -> {
                    offDischarged = line.substringAfter(":").trim().toIntOrNull()
                }
                line.startsWith("Screen on:") && line.contains("(") -> {
                    val durPart = line.substringAfter("Screen on:").substringBefore("(").trim()
                    screenOnMs = parseDurationMs(durPart)
                }
                line.startsWith("Time on battery screen off:") -> {
                    val realIdx = line.indexOf("realtime")
                    val upIdx = line.indexOf("uptime")
                    val colonIdx = line.indexOf(':')
                    if (colonIdx != -1 && realIdx != -1 && upIdx != -1) {
                        val realPart = line.substring(colonIdx + 1, realIdx)
                        val upPart = line.substring(realIdx + 8, upIdx)
                        screenOffMs = parseDurationMs(realPart)
                        awakeOffMs = parseDurationMs(upPart)
                    }
                }
            }
        }

        return BatteryDrainReport(
            screenOnMs = screenOnMs,
            screenOffMs = screenOffMs,
            awakeScreenOffMs = awakeOffMs,
            screenOnDischargedPct = onDischarged,
            screenOffDischargedPct = offDischarged
        )
    }
}

class BatteryStatsReader(private val root: RootExecutor) {
    suspend fun read(): BatteryDrainReport {
        val script = "dumpsys batterystats 2>/dev/null | grep -E 'Time on battery screen off:|Screen on:|Amount discharged while screen on:|Amount discharged while screen off:' | head -n 10"
        val res = root.runScript(script, timeoutSeconds = 15L)
        if (!res.isSuccess || res.output.isBlank()) return BatteryDrainReport()
        return BatteryStatsParser.parse(res.output)
    }
}
