package com.poco.opthelper.next.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.poco.opthelper.next.core.atlas.CapabilityProber
import com.poco.opthelper.next.core.atlas.ControlRegistry
import com.poco.opthelper.next.core.atlas.NodeProbeBackend
import com.poco.opthelper.next.core.hardware.AuditEntry
import com.poco.opthelper.next.core.hardware.HardwareControlArbiter
import com.poco.opthelper.next.core.maintain.CacheCapStore
import com.poco.opthelper.next.core.maintain.DexoptController
import com.poco.opthelper.next.core.maintain.DexoptSummary
import com.poco.opthelper.next.core.root.EngineClient
import com.poco.opthelper.next.core.root.EngineStatus
import com.poco.opthelper.next.core.root.RootSession
import com.poco.opthelper.next.core.screentime.ScreenTimeRange
import com.poco.opthelper.next.core.screentime.ScreenTimeRangeType
import com.poco.opthelper.next.core.screentime.ScreenTimeRepository
import com.poco.opthelper.next.core.screentime.ScreenTimeUiState
import com.poco.opthelper.next.core.switchboard.SwitchboardController
import com.poco.opthelper.next.core.switchboard.SwitchboardState
import com.poco.opthelper.next.core.telemetry.TelemetryReader
import com.poco.opthelper.next.core.telemetry.TelemetrySnapshot
import com.poco.opthelper.next.ui.theme.AccentOption
import com.poco.opthelper.next.ui.theme.AccentStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate

data class MainUiState(
    val isRoot: Boolean? = null,
    val busy: Boolean = false,
    val statusMessage: String? = null,
    val engineStatus: EngineStatus? = null,
    val telemetry: TelemetrySnapshot? = null,
    val switchboard: SwitchboardState = SwitchboardState(),
    val probeOutput: String? = null,
    val dexoptSummary: DexoptSummary? = null,
    val cacheCapMb: Int = 100,
    val screenTimeRange: ScreenTimeRangeType = ScreenTimeRangeType.TODAY,
    val screenTimeState: ScreenTimeUiState = ScreenTimeUiState.Loading,
    val auditEntries: List<AuditEntry> = emptyList(),
    val refreshMode60Hz: Boolean = false
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val probeBackend = object : NodeProbeBackend {
        override fun exists(path: String): Boolean = File(path).exists()
        override fun readable(path: String): Boolean = File(path).canRead()
        override fun writable(path: String): Boolean = File(path).exists()
    }

    val accentStore = AccentStore(application)
    private val prober = CapabilityProber(probeBackend)
    private val arbiter = HardwareControlArbiter(RootSession, prober)
    private val engine = EngineClient(RootSession)
    private val telemetryReader = TelemetryReader(RootSession)
    private val switchboard = SwitchboardController(RootSession)
    private val dexopt = DexoptController(RootSession)
    private val cacheCapStore = CacheCapStore(application, RootSession)
    val screenTimeRepo = ScreenTimeRepository(application, arbiter)

    private val _ui = MutableStateFlow(MainUiState(cacheCapMb = cacheCapStore.loadLocal()))
    val ui: StateFlow<MainUiState> = _ui.asStateFlow()

    val selectedAccent: StateFlow<AccentOption> = accentStore.selected

    init {
        refreshAll()
        loadScreenTime(ScreenTimeRangeType.TODAY)
    }

    fun selectAccent(option: AccentOption) {
        accentStore.select(option)
    }

    fun clearMessage() {
        _ui.update { it.copy(statusMessage = null) }
    }

    fun refreshAll() {
        viewModelScope.launch {
            _ui.update { it.copy(busy = true) }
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
            val es = engine.readStatus()
            val tel = telemetryReader.readSnapshot()
            val sb = switchboard.readState()
            val capMb = cacheCapStore.loadWithRebootRecovery()
            _ui.update {
                it.copy(
                    isRoot = true,
                    busy = false,
                    engineStatus = es,
                    telemetry = tel,
                    switchboard = sb,
                    cacheCapMb = capMb,
                    auditEntries = arbiter.recentAudit()
                )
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

    fun runProfile(profile: String) = runBusy("Running $profile...") {
        val ok = when (profile) {
            "messaging" -> switchboard.messagingBoost()
            "night_doze" -> switchboard.setNightDoze(true)
            "daily_saver" -> switchboard.dailySaver()
            "exit_doze" -> switchboard.setNightDoze(false)
            else -> false
        }
        val sb = switchboard.readState()
        _ui.update {
            it.copy(
                switchboard = sb,
                engineStatus = if (profile == "daily_saver") engine.readStatus() else it.engineStatus,
                statusMessage = if (ok) "$profile applied" else "$profile failed"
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
