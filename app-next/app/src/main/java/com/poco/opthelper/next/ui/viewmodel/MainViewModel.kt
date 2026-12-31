package com.poco.opthelper.next.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.poco.opthelper.next.core.appops.AppOpsAuditSummary
import com.poco.opthelper.next.core.appops.AppOpsDriftScanner
import com.poco.opthelper.next.core.atlas.CapabilityProber
import com.poco.opthelper.next.core.atlas.ControlRegistry
import com.poco.opthelper.next.core.atlas.NodeProbeBackend
import com.poco.opthelper.next.core.hardware.AuditEntry
import com.poco.opthelper.next.core.hardware.HardwareControlArbiter
import com.poco.opthelper.next.core.maintain.CacheCapStore
import com.poco.opthelper.next.core.maintain.CacheTrimRunner
import com.poco.opthelper.next.core.maintain.DexoptController
import com.poco.opthelper.next.core.maintain.DexoptSummary
import com.poco.opthelper.next.core.maintain.WhitelistAppItem
import com.poco.opthelper.next.core.maintain.WhitelistController
import com.poco.opthelper.next.core.maintain.WriteJailEntry
import com.poco.opthelper.next.core.maintain.KillListController
import com.poco.opthelper.next.core.maintain.KillListEntry
import com.poco.opthelper.next.core.maintain.WriteJailViewer
import com.poco.opthelper.next.core.receivers.EngineUpdatedReceiver
import com.poco.opthelper.next.core.root.EngineClient
import com.poco.opthelper.next.core.root.EngineStatus
import com.poco.opthelper.next.core.root.RootSession
import com.poco.opthelper.next.core.screentime.ScreenTimeRange
import com.poco.opthelper.next.core.screentime.ScreenTimeRangeType
import com.poco.opthelper.next.core.screentime.ScreenTimeRepository
import com.poco.opthelper.next.core.screentime.ScreenTimeUiState
import com.poco.opthelper.next.core.switchboard.SwitchboardController
import com.poco.opthelper.next.core.switchboard.SwitchboardState
import com.poco.opthelper.next.core.telemetry.BatteryDrainReport
import com.poco.opthelper.next.core.telemetry.BatteryStatsReader
import com.poco.opthelper.next.core.telemetry.TelemetryReader
import com.poco.opthelper.next.core.telemetry.TelemetrySnapshot
import com.poco.opthelper.next.ui.theme.AccentOption
import com.poco.opthelper.next.ui.theme.AccentStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

data class MainUiState(
    val isRoot: Boolean? = null,
    val busy: Boolean = false,
    val statusMessage: String? = null,
    val engineStatus: EngineStatus? = null,
    val telemetry: TelemetrySnapshot? = null,
    val batteryDrain: BatteryDrainReport = BatteryDrainReport(),
    val appOpsAudit: AppOpsAuditSummary? = null,
    val switchboard: SwitchboardState = SwitchboardState(),
    val probeOutput: String? = null,
    val dexoptSummary: DexoptSummary? = null,
    val cacheCapMb: Int = 100,
    val screenTimeRange: ScreenTimeRangeType = ScreenTimeRangeType.TODAY,
    val screenTimeState: ScreenTimeUiState = ScreenTimeUiState.Loading,
    val auditEntries: List<AuditEntry> = emptyList(),
    val refreshMode60Hz: Boolean = false,
    val whitelistApps: List<WhitelistAppItem> = emptyList(),
    val writeJails: List<WriteJailEntry> = emptyList(),
    val killList: List<KillListEntry> = emptyList(),
    val jailAddableApps: List<Pair<String, String>> = emptyList()
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    // B5 fix: capability cache populated through RootSession (never unprivileged java.io.File on /proc/sys/vm/*)
    private val probedExists = mutableSetOf<String>()
    private val probedReadable = mutableSetOf<String>()
    private val probedWritable = mutableSetOf<String>()
    private val probeBackend = object : NodeProbeBackend {
        override fun exists(path: String): Boolean = path in probedExists
        override fun readable(path: String): Boolean = path in probedReadable
        override fun writable(path: String): Boolean = path in probedWritable
    }

    val accentStore = AccentStore(application)
    private val prober = CapabilityProber(probeBackend)
    private val arbiter = HardwareControlArbiter(RootSession, prober)
    private val engine = EngineClient(RootSession)
    private val telemetryReader = TelemetryReader(RootSession)
    private val batteryStatsReader = BatteryStatsReader(RootSession)
    private val appOpsDriftScanner = AppOpsDriftScanner(RootSession, application)
    private val switchboard = SwitchboardController(RootSession)
    private val dexopt = DexoptController(RootSession)
    private val cacheCapStore = CacheCapStore(application, RootSession)
    private val cacheTrimRunner = CacheTrimRunner(RootSession)
    private val whitelistController = WhitelistController(application, RootSession)
    private val writeJailViewer = WriteJailViewer(RootSession)
    private val killListController = KillListController(application, RootSession)
    val screenTimeRepo = ScreenTimeRepository(application, arbiter)

    private val _ui = MutableStateFlow(MainUiState(cacheCapMb = cacheCapStore.loadLocal()))
    val ui: StateFlow<MainUiState> = _ui.asStateFlow()

    val selectedAccent: StateFlow<AccentOption> = accentStore.selected

    init {
        refreshAll()
        loadScreenTime(ScreenTimeRangeType.TODAY)
        viewModelScope.launch {
            var last = 0L
            EngineUpdatedReceiver.eventSeq.collect { seq ->
                if (seq > last) {
                    last = seq
                    refreshAll()
                }
            }
        }
    }

    private suspend fun refreshRootCapabilities() {
        val paths = ControlRegistry.ALL_CONTROLS
            .filter { it.kind == com.poco.opthelper.next.core.atlas.ControlKind.SYSFS_PROC }
            .map { it.target }
        val script = buildString {
            for (p in paths) {
                append("E=0; R=0; W=0; [ -e '$p' ] && E=1; [ -r '$p' ] && R=1; [ -w '$p' ] && W=1; echo \"$p|\$E|\$R|\$W\"\n")
            }
        }
        val res = RootSession.runScript(script, timeoutSeconds = 10L)
        if (!res.isSuccess) return
        probedExists.clear(); probedReadable.clear(); probedWritable.clear()
        for (line in res.output.lineSequence()) {
            val parts = line.trim().split("|")
            if (parts.size == 4) {
                val p = parts[0]
                if (parts[1] == "1") probedExists.add(p)
                if (parts[2] == "1") probedReadable.add(p)
                if (parts[3] == "1") probedWritable.add(p)
            }
        }
    }

    fun selectAccent(option: AccentOption) {
        accentStore.select(option)
    }

    fun clearMessage() {
        _ui.update { it.copy(statusMessage = null) }
    }

    fun refreshAll() {
        viewModelScope.launch {
            val rootOk = RootSession.isRootAvailable()
            if (!rootOk) {
                _ui.update {
                    it.copy(
                        isRoot = false,
                        busy = false,
                        statusMessage = "Root unavailable — re-run Sesame / GhostLock."
                    )
                }
                return@launch
            }
            // Stage 1: Instant Home paint — only engine status + live CPU/RAM/battery (<200ms)
            val es = engine.readStatus()
            val tel = telemetryReader.readSnapshot()
            _ui.update {
                it.copy(
                    isRoot = true,
                    busy = false,
                    engineStatus = es,
                    telemetry = tel,
                    auditEntries = arbiter.recentAudit()
                )
            }
            // Stage 2: Battery drain KPIs update right behind Stage 1 (non-blocking)
            launch {
                val bat = batteryStatsReader.read()
                _ui.update { it.copy(batteryDrain = bat) }
            }
            // Stage 3: Secondary tab data loads silently in background (never blocks Home!)
            launch {
                refreshRootCapabilities()
                val sb = switchboard.readState()
                val capMb = cacheCapStore.loadWithRebootRecovery()
                val jails = writeJailViewer.load()
                val kl = killListController.load()
                _ui.update {
                    it.copy(
                        switchboard = sb,
                        refreshMode60Hz = sb.refreshMode60Hz ?: it.refreshMode60Hz,
                        cacheCapMb = capMb,
                        writeJails = jails,
                        killList = kl
                    )
                }
            }
            launch {
                val wl = whitelistController.loadApps(emptySet())
                _ui.update { it.copy(whitelistApps = wl) }
            }
        }
    }

    fun runHardenNow() = runBusy("Running engine harden...") {
        val res = engine.runHarden("now")
        val es = engine.readStatus()
        val tel = telemetryReader.readSnapshot()
        _ui.update {
            it.copy(
                engineStatus = es,
                telemetry = tel,
                auditEntries = arbiter.recentAudit(),
                statusMessage = if (res.isSuccess) "Harden complete (${res.elapsedMs}ms)" else "Harden failed: ${res.output.take(120)}"
            )
        }
    }

    fun applyVmControl(key: String, value: Int) = runBusy("Applying $key=$value...") {
        val spec = ControlRegistry.ALL_CONTROLS.firstOrNull { it.key == key } ?: return@runBusy
        val res = arbiter.applyControl(spec, value.toString())
        val tel = telemetryReader.readSnapshot()
        _ui.update {
            it.copy(
                telemetry = tel,
                auditEntries = arbiter.recentAudit(),
                statusMessage = "$key → $value (${res.javaClass.simpleName})"
            )
        }
    }

    fun setDynamicIslandBlur(enabled: Boolean) = runBusy("Updating HyperIsland blur...") {
        val want = if (enabled) "1" else "0"
        val res = arbiter.applyControl(ControlRegistry.DYNAMIC_ISLAND_BLUR, want)
        val tel = telemetryReader.readSnapshot()
        _ui.update {
            it.copy(
                telemetry = tel,
                auditEntries = arbiter.recentAudit(),
                statusMessage = "HyperIsland blur → $want (${res.javaClass.simpleName})"
            )
        }
    }

    fun setRefreshMode(mode60Hz: Boolean) = runBusy("Switching refresh rate...") {
        val ok = switchboard.setRefreshMode(mode60Hz)
        _ui.update {
            it.copy(
                refreshMode60Hz = if (ok) mode60Hz else it.refreshMode60Hz,
                statusMessage = if (ok) "Refresh mode → ${if (mode60Hz) "60Hz Saver" else "Dynamic"}" else "Refresh toggle failed"
            )
        }
    }

    fun toggleSwitch(name: String, target: Boolean) = runBusy("Updating $name...") {
        val ok = when (name) {
            "wifiScan" -> switchboard.setWifiScan(target)
            "castBlocked" -> switchboard.setCastBlocked(target)
            "gmsBodySensors" -> switchboard.setGmsBodySensors(target)
            "location" -> switchboard.setLocation(target)
            "nfc" -> switchboard.setNfc(target)
            "bluetooth" -> switchboard.setBluetooth(target)
            "mobileData" -> switchboard.setMobileData(target)
            else -> false
        }
        val sb = switchboard.readState()
        _ui.update {
            it.copy(
                switchboard = sb,
                statusMessage = if (ok) "$name → ${if (target) "ON" else "OFF"}" else "Failed to update $name"
            )
        }
    }

    fun refreshSwitchboard() {
        if (_ui.value.isRoot != true) return
        viewModelScope.launch {
            val sb = switchboard.readState()
            _ui.update { it.copy(switchboard = sb) }
        }
    }

    fun runProfile(profile: String) = runBusy("Running ${profile.replace('_', ' ')}...") {
        val ok = when (profile) {
            "messaging" -> switchboard.messagingBoost()
            "night_doze" -> switchboard.setNightDoze(true)
            "daily_saver" -> switchboard.dailySaver()
            "exit_doze" -> switchboard.setNightDoze(false)
            else -> false
        }
        val sb = switchboard.readState()
        val msg = when {
            !ok && profile == "night_doze" -> "Night Doze failed (root?)"
            profile == "night_doze" ->
                if (sb.forceIdle == true) "Night Doze ON — deep idle forced (lock screen for best results)"
                else "Night Doze OFF — device back to normal"
            profile == "exit_doze" && ok -> "Night Doze OFF — device back to normal"
            profile == "messaging" && ok -> "Messaging Boost applied"
            profile == "daily_saver" && ok -> "Daily Saver re-applied"
            ok -> "$profile applied"
            else -> "$profile failed"
        }
        _ui.update {
            it.copy(
                switchboard = sb,
                engineStatus = if (profile == "daily_saver") engine.readStatus() else it.engineStatus,
                statusMessage = msg
            )
        }
    }

    fun runInterferenceProbe() = runBusy("Running HyperOS probe...") {
        val out = switchboard.runInterferenceProbe()
        _ui.update { it.copy(probeOutput = out, statusMessage = "Probe complete") }
    }

    fun scanDexoptDrift() = runBusy("Scanning dexopt status...") {
        val sum = dexopt.scanDriftedUserApps()
        _ui.update {
            it.copy(
                dexoptSummary = sum,
                statusMessage = if (sum != null) {
                    "Scanned ${sum.totalScanned} user apps • ${sum.drifted.size} drifted from speed"
                } else {
                    "dexopt scan failed"
                }
            )
        }
    }

    fun compileDriftedDexopt() = runBusy("Compiling drifted apps to speed...") {
        val list = _ui.value.dexoptSummary?.drifted?.map { it.packageName } ?: emptyList()
        val (_, msg) = dexopt.compileDriftedOnly(list)
        val sum = dexopt.scanDriftedUserApps()
        _ui.update { it.copy(dexoptSummary = sum, statusMessage = msg) }
    }

    fun runFullBgDexopt() = runBusy("Running full bg-dexopt...") {
        val (_, msg) = dexopt.runFullBgDexopt()
        val sum = dexopt.scanDriftedUserApps()
        _ui.update { it.copy(dexoptSummary = sum, statusMessage = msg) }
    }

    fun saveCacheCap(capMb: Int) = runBusy("Saving cache cap...") {
        val ok = cacheCapStore.save(capMb)
        _ui.update {
            it.copy(
                cacheCapMb = capMb,
                statusMessage = if (ok) "Cache cap saved persistently: ${if (capMb == 0) "Off" else "$capMb MB"}" else "Saved locally; root persist failed"
            )
        }
    }

    fun runCacheTrimNow() = runBusy("Trimming caches over cap...") {
        val (_, msg) = cacheTrimRunner.trimOverCap(_ui.value.cacheCapMb)
        _ui.update { it.copy(statusMessage = msg) }
    }

    fun loadWhitelistApps() = runBusy("Loading app whitelist...") {
        // Only lock core AppOps/root-manager entries — NOT keyboard/SMS/dialer/launcher
        val apps = whitelistController.loadApps(emptySet())
        _ui.update { it.copy(whitelistApps = apps, statusMessage = "Loaded ${apps.size} apps") }
    }

    fun toggleWhitelistApp(pkg: String, allow: Boolean) = runBusy("Updating whitelist...") {
        val ok = whitelistController.setWhitelisted(pkg, allow)
        val apps = whitelistController.loadApps(emptySet())
        _ui.update {
            it.copy(
                whitelistApps = apps,
                statusMessage = if (ok) "$pkg ${if (allow) "protected" else "unprotected"}" else "Whitelist update failed"
            )
        }
    }

    fun scanAppOpsDrift() = runBusy("Scanning AppOps & standby buckets...") {
        val summary = appOpsDriftScanner.scan()
        _ui.update {
            it.copy(
                appOpsAudit = summary,
                statusMessage = if (summary != null) {
                    val parts = mutableListOf("${summary.enforcedCount} enforced", "${summary.drifted.size} drifted")
                    if (summary.cooldown.isNotEmpty()) parts.add("${summary.cooldown.size} cooldown")
                    if (summary.osExempt.isNotEmpty()) parts.add("${summary.osExempt.size} exempt/widget")
                    "AppOps: " + parts.joinToString(" • ")
                } else {
                    "AppOps scan failed"
                }
            )
        }
    }

    fun reRestrictDriftedApps() = runBusy("Fixing drifted apps...") {
        val prev = _ui.value.appOpsAudit
        val targets = prev?.drifted?.map { it.packageName } ?: emptyList()
        val (_, msg, updated) = appOpsDriftScanner.reRestrictAndVerifyInPlace(targets, prev)
        _ui.update { it.copy(appOpsAudit = updated, statusMessage = msg) }
    }

    fun reRestrictSingleApp(pkg: String) = runBusy("Fixing ${pkg.substringAfterLast('.')}...") {
        val prev = _ui.value.appOpsAudit
        val (_, msg, updated) = appOpsDriftScanner.reRestrictAndVerifyInPlace(listOf(pkg), prev)
        _ui.update { it.copy(appOpsAudit = updated, statusMessage = msg) }
    }

    fun refreshWriteJails() = runBusy("Checking jails...") {
        val jails = writeJailViewer.load()
        val kl = killListController.load()
        _ui.update { it.copy(writeJails = jails, killList = kl, statusMessage = "${kl.size} network • ${jails.size} write jail(s)") }
    }

    fun removeWriteJail(dir: String) = runBusy("Removing write jail...") {
        val ok = writeJailViewer.removeEntry(dir)
        val jails = writeJailViewer.load()
        _ui.update {
            it.copy(
                writeJails = jails,
                statusMessage = if (ok) "Removed write jail (effective on next reboot if mounted)" else "Failed to remove write jail"
            )
        }
    }

    fun loadJailAddableApps() {
        viewModelScope.launch {
            val existing = _ui.value.killList.map { it.packageName }.toSet()
            val list = killListController.loadAddableApps(existing)
            _ui.update { it.copy(jailAddableApps = list) }
        }
    }

    fun addKillListPkg(pkg: String) = runBusy("Jailing ${pkg.substringAfterLast('.')}...") {
        val (_, msg) = killListController.addPackage(pkg)
        val kl = killListController.load()
        val existing = kl.map { it.packageName }.toSet()
        val addable = killListController.loadAddableApps(existing)
        _ui.update { it.copy(killList = kl, jailAddableApps = addable, statusMessage = msg) }
    }

    fun removeKillListPkg(pkg: String) = runBusy("Removing jail...") {
        val (_, msg) = killListController.removePackage(pkg)
        val kl = killListController.load()
        _ui.update { it.copy(killList = kl, statusMessage = msg) }
    }

    fun reapplyKillList() = runBusy("Re-applying network jail rules...") {
        val ok = killListController.reapplyAll()
        val kl = killListController.load()
        _ui.update { it.copy(killList = kl, statusMessage = if (ok) "Network jail rules re-applied" else "Failed to re-apply rules") }
    }

    fun loadScreenTime(type: ScreenTimeRangeType) {
        _ui.update { it.copy(screenTimeRange = type, screenTimeState = ScreenTimeUiState.Loading) }
        viewModelScope.launch {
            val today = LocalDate.now()
            val range = when (type) {
                ScreenTimeRangeType.TODAY -> ScreenTimeRange.forLocalDate(today)
                ScreenTimeRangeType.YESTERDAY -> ScreenTimeRange.forLocalDate(today.minusDays(1))
                ScreenTimeRangeType.LAST_7_DAYS -> ScreenTimeRange.forRollingDays(7)
                ScreenTimeRangeType.LAST_30_DAYS -> ScreenTimeRange.forRollingDays(30)
                ScreenTimeRangeType.CUSTOM -> ScreenTimeRange.forLocalDate(today)
            }
            val result = screenTimeRepo.loadDashboard(range)
            _ui.update { it.copy(screenTimeState = result) }
        }
    }

    fun setAppSuspended(packageName: String, suspend: Boolean) = runBusy("Updating $packageName...") {
        val res = screenTimeRepo.setAppSuspended(packageName, suspend)
        _ui.update {
            it.copy(
                auditEntries = arbiter.recentAudit(),
                statusMessage = "$packageName → ${res.javaClass.simpleName}"
            )
        }
        loadScreenTime(_ui.value.screenTimeRange)
    }

    private fun runBusy(label: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, statusMessage = label) }
            try {
                block()
            } catch (e: Exception) {
                _ui.update { it.copy(statusMessage = "Error: ${e.message ?: e.javaClass.simpleName}") }
            } finally {
                _ui.update { it.copy(busy = false) }
            }
        }
    }
}
