package com.poco.opthelper.next.core.root

import android.util.Base64
import com.poco.opthelper.next.core.atlas.SafetyPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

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
 * Hardened root shell runner.
 * - Never executes fragile inline multiline strings through su/mksh.
 * - Base64-encodes scripts to a temp file under /data/local/tmp/poco_optimizer/state/.
 * - Always terminates su cleanly with exit and enforces a bounded timeout (<= 60s).
 * - Exposes /proc/1/root prefix helper for HyperOS masked /data/data & /data/media ops.
 */
object RootSession : RootExecutor {
    const val INIT_ROOT_PREFIX = "/proc/1/root"
    const val STAGING_DIR = "/data/local/tmp/poco_optimizer/state"
    const val LAST_JOB_FILE = "/data/local/tmp/poco_optimizer/logs/last_job.sh"

    fun dataPathInInitNamespace(absolutePath: String): String {
        val clean = absolutePath.trim()
        return if (clean.startsWith(INIT_ROOT_PREFIX)) clean else "$INIT_ROOT_PREFIX$clean"
    }

    override suspend fun isRootAvailable(): Boolean = withContext(Dispatchers.IO) {
        val res = runScript("id -u", timeoutSeconds = 10L)
        res.isSuccess && res.output.trim() == "0"
    }

    override suspend fun runScript(script: String, timeoutSeconds: Long): RootCommandResult =
        withContext(Dispatchers.IO) {
            val start = System.currentTimeMillis()
            val boundedTimeout = timeoutSeconds.coerceIn(1L, 60L)

            val safety = SafetyPolicy.checkCommand(script)
            if (safety is SafetyPolicy.Verdict.Blocked) {
                return@withContext RootCommandResult(
                    exitCode = -2,
                    output = "BLOCKED_BY_POLICY: ${safety.reason}",
                    timedOut = false,
                    elapsedMs = System.currentTimeMillis() - start
                )
            }

            val lfScript = script.replace("\r\n", "\n").replace("\r", "\n") + "\n"
            val b64 = Base64.encodeToString(lfScript.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            val jobPath = "$STAGING_DIR/.job_${System.nanoTime()}.sh"
            val wrapper = buildString {
                append("mkdir -p $STAGING_DIR 2>/dev/null; ")
                append("echo '$b64' | base64 -d > $jobPath; ")
                append("cp -f $jobPath $LAST_JOB_FILE 2>/dev/null; ")
                append("sh $jobPath 2>&1; ")
                append("RC=\$?; rm -f $jobPath 2>/dev/null; exit \$RC\n")
            }

            var process: Process? = null
            try {
                process = ProcessBuilder("su").redirectErrorStream(true).start()
                process.outputStream.use { os ->
                    os.write(wrapper.toByteArray(Charsets.UTF_8))
                    os.flush()
                }
                val outBuf = ByteArrayOutputStream()
                val readerThread = Thread {
                    try {
                        process.inputStream.copyTo(outBuf)
                    } catch (_: Exception) {
                    }
                }
                readerThread.start()
                val finished = process.waitFor(boundedTimeout, TimeUnit.SECONDS)
                if (!finished) {
                    process.destroyForcibly()
                    readerThread.join(1000L)
                    // Clean up timed-out temp job file (B6 hygiene)
                    try {
                        ProcessBuilder("su", "-c", "rm -f $jobPath 2>/dev/null").start().waitFor(3L, TimeUnit.SECONDS)
                    } catch (_: Exception) {}
                    return@withContext RootCommandResult(
                        exitCode = -1,
                        output = outBuf.toString(Charsets.UTF_8.name()),
                        timedOut = true,
                        elapsedMs = System.currentTimeMillis() - start
                    )
                }
                readerThread.join(2000L)
                RootCommandResult(
                    exitCode = process.exitValue(),
                    output = outBuf.toString(Charsets.UTF_8.name()),
                    timedOut = false,
                    elapsedMs = System.currentTimeMillis() - start
                )
            } catch (e: Exception) {
                process?.destroyForcibly()
                RootCommandResult(
                    exitCode = -3,
                    output = "ROOT_EXEC_ERROR: ${e.message ?: e.javaClass.simpleName}",
                    timedOut = false,
                    elapsedMs = System.currentTimeMillis() - start
                )
            }
        }
}
