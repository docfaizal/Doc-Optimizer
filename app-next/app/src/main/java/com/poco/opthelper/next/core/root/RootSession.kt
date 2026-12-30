package com.poco.opthelper.next.core.root

import com.poco.opthelper.next.core.atlas.SafetyPolicy
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class RootCommandResult(
    val exitCode: Int,
    val output: String,
    val timedOut: Boolean,
    val elapsedMs: Long
) {
    val isSuccess: Boolean get() = exitCode == 0 && !timedOut
}

interface RootExecutor {
    suspend fun runScript(script: String, timeoutSeconds: Long = 30L): RootCommandResult
    suspend fun isRootAvailable(): Boolean
}

/**
 * Persistent libsu-backed root shell runner.
 * - Uses ONE persistent `su` session via topjohnwu/libsu (no repeated `su` forks).
 * - ZERO temp job files written to UFS for routine reads, probes, or toggles.
 * - Still enforces SafetyPolicy before EVERY command and caps timeout at <= 60s.
 * - Exposes /proc/1/root prefix helper for HyperOS masked /data/data & /data/media ops.
 */
object RootSession : RootExecutor {
    const val INIT_ROOT_PREFIX = "/proc/1/root"

    fun dataPathInInitNamespace(absolutePath: String): String {
        val clean = absolutePath.trim()
        return if (clean.startsWith(INIT_ROOT_PREFIX)) clean else "$INIT_ROOT_PREFIX$clean"
    }

    override suspend fun isRootAvailable(): Boolean = withContext(Dispatchers.IO) {
        try {
            val shell = Shell.getShell()
            shell.isRoot
        } catch (_: Exception) {
            false
        }
    }

    override suspend fun runScript(script: String, timeoutSeconds: Long): RootCommandResult =
        withContext(Dispatchers.IO) {
            val start = System.currentTimeMillis()
            val boundedMs = timeoutSeconds.coerceIn(1L, 60L) * 1_000L

            val safety = SafetyPolicy.checkCommand(script)
            if (safety is SafetyPolicy.Verdict.Blocked) {
                return@withContext RootCommandResult(
                    exitCode = -2,
                    output = "BLOCKED_BY_POLICY: ${safety.reason}",
                    timedOut = false,
                    elapsedMs = System.currentTimeMillis() - start
                )
            }

            val lfScript = script.replace("\r\n", "\n").replace("\r", "\n")
            try {
                val res = withTimeoutOrNull(boundedMs) {
                    val out = ArrayList<String>()
                    val err = ArrayList<String>()
                    val execResult = Shell.cmd(lfScript).to(out, err).exec()
                    val combined = buildString {
                        if (out.isNotEmpty()) append(out.joinToString("\n"))
                        if (err.isNotEmpty()) {
                            if (isNotEmpty()) append('\n')
                            append(err.joinToString("\n"))
                        }
                    }
                    RootCommandResult(
                        exitCode = execResult.code,
                        output = combined,
                        timedOut = false,
                        elapsedMs = System.currentTimeMillis() - start
                    )
                }
                res ?: RootCommandResult(
                    exitCode = -1,
                    output = "TIMEOUT after ${boundedMs / 1000L}s",
                    timedOut = true,
                    elapsedMs = System.currentTimeMillis() - start
                )
            } catch (e: Exception) {
                RootCommandResult(
                    exitCode = -3,
                    output = "ROOT_EXEC_ERROR: ${e.message ?: e.javaClass.simpleName}",
                    timedOut = false,
                    elapsedMs = System.currentTimeMillis() - start
                )
            }
        }
}
