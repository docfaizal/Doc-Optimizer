package com.poco.opthelper.next.core.atlas

/**
 * Capability descriptors for Poco X7 Pro (rodin / mt6899 / kernel 6.6.118).
 * Bypass charging is intentionally omitted (unsupported on stock 6.6.118).
 */
enum class ControlKind { SYSFS_PROC, GLOBAL_SETTING, PACKAGE_OP }

data class ControlSpec(
    val key: String,
    val label: String,
    val kind: ControlKind,
    val target: String,
    val skipChmod: Boolean = false
)

data class CapabilityResult(
    val key: String,
    val target: String,
    val readable: Boolean,
    val writable: Boolean
)

interface NodeProbeBackend {
    fun exists(path: String): Boolean
    fun readable(path: String): Boolean
    fun writable(path: String): Boolean
}

object ControlRegistry {
    val VM_PAGE_CLUSTER = ControlSpec(
        key = "vm.page-cluster",
        label = "Swap Page Cluster",
        kind = ControlKind.SYSFS_PROC,
        target = "/proc/sys/vm/page-cluster",
        skipChmod = true
    )
    val VM_SWAPPINESS = ControlSpec(
        key = "vm.swappiness",
        label = "RAM ZRAM Swappiness",
        kind = ControlKind.SYSFS_PROC,
        target = "/proc/sys/vm/swappiness",
        skipChmod = true
    )
    val VM_VFS_CACHE_PRESSURE = ControlSpec(
        key = "vm.vfs_cache_pressure",
        label = "VFS Cache Pressure",
        kind = ControlKind.SYSFS_PROC,
        target = "/proc/sys/vm/vfs_cache_pressure",
        skipChmod = true
    )
    val CPU_POLICY0_MAX = ControlSpec(
        key = "cpufreq.policy0_max",
        label = "Little Cluster Cap",
        kind = ControlKind.SYSFS_PROC,
        target = "/sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq"
    )
    val CPU_POLICY4_MAX = ControlSpec(
        key = "cpufreq.policy4_max",
        label = "Mid Cluster Cap",
        kind = ControlKind.SYSFS_PROC,
        target = "/sys/devices/system/cpu/cpufreq/policy4/scaling_max_freq"
    )
    val CPU_POLICY7_MAX = ControlSpec(
        key = "cpufreq.policy7_max",
        label = "Prime Cluster Cap",
        kind = ControlKind.SYSFS_PROC,
        target = "/sys/devices/system/cpu/cpufreq/policy7/scaling_max_freq"
    )
    val DYNAMIC_ISLAND_BLUR = ControlSpec(
        key = "global.support_dynamic_island_blur",
        label = "HyperIsland Blur",
        kind = ControlKind.GLOBAL_SETTING,
        target = "support_dynamic_island_blur"
    )
    val WINDOW_BLURS = ControlSpec(
        key = "global.disable_window_blurs",
        label = "Disable Window Blurs",
        kind = ControlKind.GLOBAL_SETTING,
        target = "disable_window_blurs"
    )

    val ALL_CONTROLS: List<ControlSpec> = listOf(
        DYNAMIC_ISLAND_BLUR,
        WINDOW_BLURS,
        VM_PAGE_CLUSTER,
        VM_SWAPPINESS,
        VM_VFS_CACHE_PRESSURE,
        CPU_POLICY0_MAX,
        CPU_POLICY4_MAX,
        CPU_POLICY7_MAX
    )
}

class CapabilityProber(private val backend: NodeProbeBackend) {
    fun probe(spec: ControlSpec): CapabilityResult {
        return when (spec.kind) {
            ControlKind.GLOBAL_SETTING, ControlKind.PACKAGE_OP ->
                CapabilityResult(spec.key, spec.target, readable = true, writable = true)
            ControlKind.SYSFS_PROC -> {
                if (!backend.exists(spec.target)) {
                    CapabilityResult(spec.key, spec.target, readable = false, writable = false)
                } else {
                    CapabilityResult(
                        key = spec.key,
                        target = spec.target,
                        readable = backend.readable(spec.target),
                        writable = backend.writable(spec.target)
                    )
                }
            }
        }
    }

    fun probeAll(specs: List<ControlSpec> = ControlRegistry.ALL_CONTROLS): Map<String, CapabilityResult> =
        specs.associate { it.key to probe(it) }
}
