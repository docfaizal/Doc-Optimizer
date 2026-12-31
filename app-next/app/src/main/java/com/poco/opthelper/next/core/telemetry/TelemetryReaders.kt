package com.poco.opthelper.next.core.telemetry

import com.poco.opthelper.next.core.root.RootExecutor

/**
 * Isolated read-only telemetry snapshot.
 * Every field is nullable - unreadable/missing nodes report null ("UNKNOWN" / "-"),
 * never fake zeroes or fabricated green states.
 */
data class CpuClusterReading(
    val name: String,
    val curKhz: Long?,
    val maxKhz: Long?
)

data class ZramReading(
    val diskBytes: Long?,
    val origBytes: Long?,
    val comprBytes: Long?,
    val backingDev: String?,
    val algorithm: String?
) {
    val compressionRatio: Float?
        get() = if (origBytes != null && comprBytes != null && comprBytes > 0L) {
            origBytes.toFloat() / comprBytes.toFloat()
        } else {
            null
        }
}

data class TelemetrySnapshot(
    val cpuClusters: List<CpuClusterReading>,
    val gpuPowerPolicy: String?,
    val memAvailableKb: Long?,
    val memTotalKb: Long?,
    val zram: ZramReading,
    val batteryTempC: Float?,
    val batteryLevelPct: Int?,
    val swappiness: Int?,
    val pageCluster: Int?,
    val dynamicIslandBlur: Int?
)

class TelemetryReader(private val root: RootExecutor) {
    suspend fun readSnapshot(): TelemetrySnapshot {
        val script = """
            echo "P0_CUR=$(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_cur_freq 2>/dev/null)"
            echo "P0_MAX=$(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null)"
            echo "P4_CUR=$(cat /sys/devices/system/cpu/cpufreq/policy4/scaling_cur_freq 2>/dev/null)"
            echo "P4_MAX=$(cat /sys/devices/system/cpu/cpufreq/policy4/scaling_max_freq 2>/dev/null)"
            echo "P7_CUR=$(cat /sys/devices/system/cpu/cpufreq/policy7/scaling_cur_freq 2>/dev/null)"
            echo "P7_MAX=$(cat /sys/devices/system/cpu/cpufreq/policy7/scaling_max_freq 2>/dev/null)"
            echo "GPU_PP=$(cat /sys/class/misc/mali0/device/power_policy 2>/dev/null | tr '\n' ' ')"
            echo "MEM_TOT=$(awk '/^MemTotal:/{print $2}' /proc/meminfo 2>/dev/null)"
            echo "MEM_AVL=$(awk '/^MemAvailable:/{print $2}' /proc/meminfo 2>/dev/null)"
            echo "ZRAM_DISK=$(cat /sys/block/zram0/disksize 2>/dev/null)"
            echo "ZRAM_MM=$(cat /sys/block/zram0/mm_stat 2>/dev/null)"
            echo "ZRAM_BD=$(cat /sys/block/zram0/backing_dev 2>/dev/null)"
            echo "ZRAM_ALG=$(cat /sys/block/zram0/comp_algorithm 2>/dev/null)"
            echo "BAT_TEMP=$(cat /sys/class/power_supply/battery/temp 2>/dev/null)"
            echo "BAT_CAP=$(cat /sys/class/power_supply/battery/capacity 2>/dev/null)"
            echo "VM_SW=$(cat /proc/sys/vm/swappiness 2>/dev/null)"
            echo "VM_PC=$(cat /proc/sys/vm/page-cluster 2>/dev/null)"
            echo "DI_BLUR=$(settings get global support_dynamic_island_blur 2>/dev/null)"
        """.trimIndent()

        val res = root.runScript(script, timeoutSeconds = 12L)
        val map = res.output.lineSequence()
            .filter { it.contains("=") }
            .associate { it.substringBefore("=").trim() to it.substringAfter("=").trim() }

        val mmParts = map["ZRAM_MM"]?.split(Regex("\\s+"))?.filter { it.isNotBlank() } ?: emptyList()
        val activeAlg = map["ZRAM_ALG"]?.let { Regex("""\[([^\]]+)]""").find(it)?.groupValues?.get(1) }

        return TelemetrySnapshot(
            cpuClusters = listOf(
                CpuClusterReading("Little", map["P0_CUR"]?.toLongOrNull(), map["P0_MAX"]?.toLongOrNull()),
                CpuClusterReading("Mid", map["P4_CUR"]?.toLongOrNull(), map["P4_MAX"]?.toLongOrNull()),
                CpuClusterReading("Prime", map["P7_CUR"]?.toLongOrNull(), map["P7_MAX"]?.toLongOrNull())
            ),
            gpuPowerPolicy = map["GPU_PP"]?.let { Regex("""\[([^\]]+)]""").find(it)?.groupValues?.get(1) }?.ifBlank { null },
            memAvailableKb = map["MEM_AVL"]?.toLongOrNull(),
            memTotalKb = map["MEM_TOT"]?.toLongOrNull(),
            zram = ZramReading(
                diskBytes = map["ZRAM_DISK"]?.toLongOrNull(),
                origBytes = mmParts.getOrNull(0)?.toLongOrNull(),
                comprBytes = mmParts.getOrNull(1)?.toLongOrNull(),
                backingDev = map["ZRAM_BD"]?.ifBlank { null },
                algorithm = activeAlg
            ),
            batteryTempC = map["BAT_TEMP"]?.toFloatOrNull()?.div(10f),
            batteryLevelPct = map["BAT_CAP"]?.toIntOrNull(),
            swappiness = map["VM_SW"]?.toIntOrNull(),
            pageCluster = map["VM_PC"]?.toIntOrNull(),
            dynamicIslandBlur = map["DI_BLUR"]?.toIntOrNull()
        )
    }
}
