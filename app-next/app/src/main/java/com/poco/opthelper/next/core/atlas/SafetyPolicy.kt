package com.poco.opthelper.next.core.atlas

/**
 * Hard safety policy enforcing Poco X7 Pro (rodin) locked-BL & temp-root rules.
 * Runs synchronously before ANY mutation inside HardwareControlArbiter.
 */
object SafetyPolicy {

    private val FORBIDDEN_PATH_PREFIXES = listOf(
        "/system/",
        "/vendor/",
        "/product/",
        "/system_ext/",
        "/odm/",
        "/mi_ext/",
        "/dev/block/",
        "/vbmeta",
        "/metadata/",
        "/proc/sys/vm/drop_caches",
        "/mnt/vendor/protect_f",
        "/mnt/vendor/protect_s"
    )

    private val FORBIDDEN_PATH_EXACT = setOf(
        "/system", "/vendor", "/product", "/system_ext", "/odm", "/mi_ext",
        "/metadata", "/proc/sys/vm/drop_caches", "/dev/block"
    )

    private val FORBIDDEN_COMMAND_PATTERNS = listOf(
        Regex("""mount\s+-o\s+rw""", RegexOption.IGNORE_CASE),
        Regex("""\bremount\b""", RegexOption.IGNORE_CASE),
        Regex("""\bdd\s+if=""", RegexOption.IGNORE_CASE),
        Regex("""/dev/block/""", RegexOption.IGNORE_CASE),
        Regex("""\b(flash_image|bootctl|magiskboot|lptools|superrepack|simg2img|avbctl|mkswap|swapoff)\b""", RegexOption.IGNORE_CASE),
        Regex("""blockdev\s+--setrw""", RegexOption.IGNORE_CASE),
        Regex("""drop_caches""", RegexOption.IGNORE_CASE),
        Regex("""wfc_ims_mode\s*=\s*0""", RegexOption.IGNORE_CASE)
    )

    private val VALID_PACKAGE_REGEX = Regex("""^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+$""")

    val PROTECTED_PACKAGES: Set<String> = setOf(
        "android",
        "com.android.systemui",
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.settings",
        "com.mi.android.globallauncher",
        "com.poco.opthelper",
        "com.poco.opthelper.next",
        "kqvdie.zeykvw.hpbcyd"
    )

    sealed class Verdict {
        data object Allowed : Verdict()
        data class Blocked(val reason: String) : Verdict()
    }

    fun checkPath(rawPath: String): Verdict {
        val path = rawPath.trim()
        if (path.isEmpty() || !path.startsWith("/")) {
            return Verdict.Blocked("Path must be absolute: '$rawPath'")
        }
        if (path.contains("..")) {
            return Verdict.Blocked("Path traversal rejected: '$rawPath'")
        }
        if (path in FORBIDDEN_PATH_EXACT || FORBIDDEN_PATH_PREFIXES.any { path.startsWith(it) }) {
            return Verdict.Blocked("Forbidden path on locked-BL device: '$path'")
        }
        return Verdict.Allowed
    }

    fun checkCommand(rawCommand: String): Verdict {
        val cmd = rawCommand.trim()
        if (cmd.isEmpty()) return Verdict.Blocked("Empty command")
        for (pattern in FORBIDDEN_COMMAND_PATTERNS) {
            if (pattern.containsMatchIn(cmd)) {
                return Verdict.Blocked("Forbidden pattern matched: ${pattern.pattern}")
            }
        }
        return Verdict.Allowed
    }

    fun checkPackageMutation(
        packageName: String,
        protectedExtras: Set<String> = emptySet()
    ): Verdict {
        val pkg = packageName.trim()
        if (!VALID_PACKAGE_REGEX.matches(pkg)) {
            return Verdict.Blocked("Invalid package name: '$packageName'")
        }
        if (pkg in PROTECTED_PACKAGES || pkg in protectedExtras) {
            return Verdict.Blocked("Protected package cannot be restricted/frozen: '$pkg'")
        }
        return Verdict.Allowed
    }

    fun checkGlobalSetting(key: String, value: String): Verdict {
        if (key.trim() == "wfc_ims_mode" && value.trim() == "0") {
            return Verdict.Blocked("wfc_ims_mode=0 kills MediaTek RIL")
        }
        if (!Regex("""^[a-zA-Z0-9_.-]+$""").matches(key.trim())) {
            return Verdict.Blocked("Invalid global setting key: '$key'")
        }
        return Verdict.Allowed
    }
}
