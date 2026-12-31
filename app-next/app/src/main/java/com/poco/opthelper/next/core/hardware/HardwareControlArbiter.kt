package com.poco.opthelper.next.core.hardware

import com.poco.opthelper.next.core.atlas.CapabilityProber
import com.poco.opthelper.next.core.atlas.ControlKind
import com.poco.opthelper.next.core.atlas.ControlSpec
import com.poco.opthelper.next.core.atlas.SafetyPolicy
import com.poco.opthelper.next.core.root.RootExecutor
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed class ApplyResult {
    data class Applied(val key: String, val previous: String?, val observed: String) : ApplyResult()
    data class Drifted(val key: String, val requested: String, val observed: String) : ApplyResult()
    data class HalOwned(val key: String, val requested: String, val observed: String) : ApplyResult()
    data class Unsupported(val key: String, val reason: String) : ApplyResult()
    data class Blocked(val key: String, val reason: String) : ApplyResult()
    data class Error(val key: String, val message: String) : ApplyResult()
}

data class AuditEntry(
    val timestampMs: Long,
    val key: String,
    val requested: String,
    val previous: String?,
    val observed: String,
    val outcome: String
)

/**
 * Single serialized write path for ALL hardware, settings, and package mutations.
 * UI screens & ViewModels MUST go through this arbiter - never call root directly.
 */
class HardwareControlArbiter(
    private val root: RootExecutor,
    private val prober: CapabilityProber,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val maxAuditEntries: Int = 200
) {
    private val mutex = Mutex()
    private val auditRing = ArrayDeque<AuditEntry>()
    private val originals = LinkedHashMap<String, String>()

    fun recentAudit(): List<AuditEntry> = auditRing.toList().reversed()
    fun originalValue(key: String): String? = originals[key]

    suspend fun applyControl(
        spec: ControlSpec,
        value: String,
        halOwnedKeys: Set<String> = emptySet()
    ): ApplyResult = mutex.withLock {
        // 1. Hard safety check
        val safety = when (spec.kind) {
            ControlKind.SYSFS_PROC -> SafetyPolicy.checkPath(spec.target)
            ControlKind.GLOBAL_SETTING -> SafetyPolicy.checkGlobalSetting(spec.target, value)
            ControlKind.PACKAGE_OP -> SafetyPolicy.checkPackageMutation(spec.target)
        }
        if (safety is SafetyPolicy.Verdict.Blocked) {
            record(spec.key, value, null, "-", "BLOCKED:${safety.reason}")
            return@withLock ApplyResult.Blocked(spec.key, safety.reason)
        }

        // 2. Runtime capability probe
        val cap = prober.probe(spec)
        if (!cap.writable) {
            record(spec.key, value, null, "absent", "UNSUPPORTED")
            return@withLock ApplyResult.Unsupported(spec.key, "Node missing or not writable: ${spec.target}")
        }

        // 3. Build single safe POSIX script (capture original + apply + read back)
        val escapedVal = value.replace("'", "'\"'\"'")
        val script = when (spec.kind) {
            ControlKind.SYSFS_PROC -> buildString {
                append("PREV=\"\$(tr -d ' \\t\\r\\n' < '${spec.target}' 2>/dev/null)\"\n")
                if (!spec.skipChmod) append("chmod 0644 '${spec.target}' 2>/dev/null || true\n")
                append("printf '%s\\n' '$escapedVal' > '${spec.target}'\n")
                append("RC=\$?\n")
                append("OBS=\"\$(tr -d ' \\t\\r\\n' < '${spec.target}' 2>/dev/null)\"\n")
                append("printf 'PREV=%s\\nOBS=%s\\nRC=%d\\n' \"\$PREV\" \"\$OBS\" \"\$RC\"\n")
            }
            ControlKind.GLOBAL_SETTING -> buildString {
                append("PREV=\"\$(settings get global '${spec.target}' 2>/dev/null | tr -d '\\r\\n')\"\n")
                append("settings put global '${spec.target}' '$escapedVal'\n")
                append("RC=\$?\n")
                append("OBS=\"\$(settings get global '${spec.target}' 2>/dev/null | tr -d '\\r\\n')\"\n")
                append("printf 'PREV=%s\\nOBS=%s\\nRC=%d\\n' \"\$PREV\" \"\$OBS\" \"\$RC\"\n")
            }
            ControlKind.PACKAGE_OP -> return@withLock ApplyResult.Unsupported(
                spec.key,
                "Use setPackageSuspended() for package mutations"
            )
        }

        val res = root.runScript(script, timeoutSeconds = 15L)
        if (!res.isSuccess && !res.output.contains("OBS=")) {
            record(spec.key, value, null, "err", "ERROR:${res.exitCode}")
            return@withLock ApplyResult.Error(spec.key, res.output.trim().ifEmpty { "exit=${res.exitCode}" })
        }

        val prev = extractField(res.output, "PREV")
        val obs = extractField(res.output, "OBS") ?: ""
        if (prev != null && spec.key !in originals) {
            originals[spec.key] = prev
        }

        val result = when {
            obs == value.trim() -> ApplyResult.Applied(spec.key, prev, obs)
            spec.key in halOwnedKeys -> ApplyResult.HalOwned(spec.key, value.trim(), obs)
            else -> ApplyResult.Drifted(spec.key, value.trim(), obs)
        }
        val tag = when (result) {
            is ApplyResult.Applied -> "APPLIED"
            is ApplyResult.HalOwned -> "HAL_OWNED"
            is ApplyResult.Drifted -> "DRIFTED"
            else -> "ERROR"
        }
        record(spec.key, value, prev, obs, tag)
        result
    }

    suspend fun setPackageSuspended(
        packageName: String,
        suspend: Boolean,
        protectedExtras: Set<String> = emptySet()
    ): ApplyResult = mutex.withLock {
        val safety = SafetyPolicy.checkPackageMutation(packageName, protectedExtras)
        if (safety is SafetyPolicy.Verdict.Blocked) {
            record("pkg.$packageName", if (suspend) "suspend" else "unsuspend", null, "-", "BLOCKED")
            return@withLock ApplyResult.Blocked(packageName, safety.reason)
        }
        val cmd = if (suspend) {
            "pm suspend '$packageName' && am force-stop '$packageName'"
        } else {
            "pm unsuspend '$packageName'"
        }
        val res = root.runScript(cmd, timeoutSeconds = 15L)
        if (!res.isSuccess) {
            record("pkg.$packageName", if (suspend) "suspend" else "unsuspend", null, "err", "ERROR")
            return@withLock ApplyResult.Error(packageName, res.output.trim())
        }
        val state = if (suspend) "suspended" else "active"
        record("pkg.$packageName", state, null, state, "APPLIED")
        ApplyResult.Applied("pkg.$packageName", null, state)
    }

    private fun extractField(output: String, name: String): String? =
        output.lineSequence()
            .firstOrNull { it.startsWith("$name=") }
            ?.substringAfter("$name=")
            ?.trim()

    private fun record(key: String, requested: String, previous: String?, observed: String, outcome: String) {
        if (auditRing.size >= maxAuditEntries) auditRing.removeFirst()
        auditRing.addLast(AuditEntry(clockMs(), key, requested, previous, observed, outcome))
    }
}
