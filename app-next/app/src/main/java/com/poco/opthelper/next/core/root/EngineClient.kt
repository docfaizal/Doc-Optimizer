package com.poco.opthelper.next.core.root

/**
 * Zero-dependency pure-Kotlin parser for engine_status.json written by harden.sh.
 * Kept free of org.json so JVM unit tests run without Robolectric or Android stubs.
 */
enum class EngineItemStatus {
    APPLIED, DRIFTED, HAL_OWNED, UNSUPPORTED, UNKNOWN;

    companion object {
        fun fromRaw(raw: String?): EngineItemStatus = when (raw?.trim()?.uppercase()) {
            "APPLIED" -> APPLIED
            "DRIFTED" -> DRIFTED
            "HAL_OWNED" -> HAL_OWNED
            "UNSUPPORTED" -> UNSUPPORTED
            else -> UNKNOWN
        }
    }
}

data class EngineItem(
    val key: String,
    val status: EngineItemStatus,
    val expected: String,
    val observed: String
)

data class EngineCounts(
    val applied: Int,
    val drifted: Int,
    val halOwned: Int,
    val unsupported: Int,
    val unknown: Int
)

data class EngineStatus(
    val schemaVersion: Int,
    val track: String,
    val phase: String,
    val timestamp: String,
    val bootId: String,
    val kernel: String,
    val selinuxEnforce: String,
    val dryRun: Boolean,
    val elapsedMs: Long,
    val counts: EngineCounts,
    val items: List<EngineItem>
)

object EngineStatusParser {
    private val STRING_FIELD = { key: String ->
        Regex(""""$key"\s*:\s*"((?:[^"\\]|\\.)*)"""")
    }
    private val INT_FIELD = { key: String ->
        Regex(""""$key"\s*:\s*(-?\d+)""")
    }
    private val BOOL_FIELD = { key: String ->
        Regex(""""$key"\s*:\s*(true|false)""")
    }
    private val ITEM_REGEX = Regex(
        """\{\s*"key"\s*:\s*"((?:[^"\\]|\\.)*)"\s*,\s*"status"\s*:\s*"((?:[^"\\]|\\.)*)"\s*,\s*"expected"\s*:\s*"((?:[^"\\]|\\.)*)"\s*,\s*"observed"\s*:\s*"((?:[^"\\]|\\.)*)"\s*\}"""
    )

    private fun unescape(raw: String): String =
        raw.replace("\\\"", "\"").replace("\\\\", "\\")

    fun parse(json: String): EngineStatus? {
        val text = json.trim()
        if (!text.startsWith("{") || !text.endsWith("}")) return null
        val schema = INT_FIELD("schemaVersion").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        val items = ITEM_REGEX.findAll(text).map { m ->
            EngineItem(
                key = unescape(m.groupValues[1]),
                status = EngineItemStatus.fromRaw(unescape(m.groupValues[2])),
                expected = unescape(m.groupValues[3]),
                observed = unescape(m.groupValues[4])
            )
        }.toList()

        val counts = EngineCounts(
            applied = INT_FIELD("applied").find(text)?.groupValues?.get(1)?.toIntOrNull()
                ?: items.count { it.status == EngineItemStatus.APPLIED },
            drifted = INT_FIELD("drifted").find(text)?.groupValues?.get(1)?.toIntOrNull()
                ?: items.count { it.status == EngineItemStatus.DRIFTED },
            halOwned = INT_FIELD("halOwned").find(text)?.groupValues?.get(1)?.toIntOrNull()
                ?: items.count { it.status == EngineItemStatus.HAL_OWNED },
            unsupported = INT_FIELD("unsupported").find(text)?.groupValues?.get(1)?.toIntOrNull()
                ?: items.count { it.status == EngineItemStatus.UNSUPPORTED },
            unknown = INT_FIELD("unknown").find(text)?.groupValues?.get(1)?.toIntOrNull()
                ?: items.count { it.status == EngineItemStatus.UNKNOWN }
        )

        return EngineStatus(
            schemaVersion = schema,
            track = unescape(STRING_FIELD("track").find(text)?.groupValues?.get(1) ?: "unknown"),
            phase = unescape(STRING_FIELD("phase").find(text)?.groupValues?.get(1) ?: "UNKNOWN"),
            timestamp = unescape(STRING_FIELD("timestamp").find(text)?.groupValues?.get(1) ?: "unknown"),
            bootId = unescape(STRING_FIELD("bootId").find(text)?.groupValues?.get(1) ?: "unknown"),
            kernel = unescape(STRING_FIELD("kernel").find(text)?.groupValues?.get(1) ?: "unknown"),
            selinuxEnforce = unescape(STRING_FIELD("selinuxEnforce").find(text)?.groupValues?.get(1) ?: "unknown"),
            dryRun = BOOL_FIELD("dryRun").find(text)?.groupValues?.get(1)?.toBoolean() ?: false,
            elapsedMs = INT_FIELD("elapsedMs").find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 0L,
            counts = counts,
            items = items
        )
    }
}

class EngineClient(private val root: RootExecutor) {
    companion object {
        const val HARDEN_SCRIPT = "/data/adb/modules/poco_appops_standby/scripts/harden.sh"
        const val STATUS_JSON = "/data/local/tmp/poco_optimizer/state/engine_status.json"
    }

    suspend fun readStatus(): EngineStatus? {
        val res = root.runScript("[ -r $STATUS_JSON ] && cat $STATUS_JSON || true", timeoutSeconds = 10L)
        if (!res.isSuccess || res.output.isBlank()) return null
        return EngineStatusParser.parse(res.output)
    }

    suspend fun runHarden(mode: String): RootCommandResult {
        val flag = when (mode) {
            "boot", "now", "delta", "status" -> "--$mode"
            else -> "--status"
        }
        return root.runScript("sh $HARDEN_SCRIPT $flag", timeoutSeconds = 55L)
    }
}
