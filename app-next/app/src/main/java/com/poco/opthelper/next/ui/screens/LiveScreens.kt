package com.poco.opthelper.next.ui.screens

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.poco.opthelper.next.BuildConfig
import com.poco.opthelper.next.R
import com.poco.opthelper.next.core.maintain.CacheCapCodec
import com.poco.opthelper.next.core.receivers.NightDozeTileService
import com.poco.opthelper.next.core.root.EngineItemStatus
import com.poco.opthelper.next.core.screentime.DataSource
import com.poco.opthelper.next.core.screentime.ScreenTimeRangeType
import com.poco.opthelper.next.core.screentime.ScreenTimeRepository
import com.poco.opthelper.next.core.screentime.ScreenTimeUiState
import com.poco.opthelper.next.ui.components.AccentPickerRow
import com.poco.opthelper.next.ui.components.AnimatedAmoledCard
import com.poco.opthelper.next.ui.components.ControlState
import com.poco.opthelper.next.ui.components.HourlyBandChart
import com.poco.opthelper.next.ui.components.MetricRow
import com.poco.opthelper.next.ui.components.PreviewSliderRow
import com.poco.opthelper.next.ui.components.StatusPill
import com.poco.opthelper.next.ui.components.SwitchRow
import com.poco.opthelper.next.ui.theme.AccentOption
import com.poco.opthelper.next.ui.theme.AmoledColors
import com.poco.opthelper.next.ui.viewmodel.MainUiState
import com.poco.opthelper.next.ui.viewmodel.MainViewModel
import java.util.Locale

private fun formatDuration(ms: Long): String {
    if (ms <= 0L) return "0m"
    val totalMin = ms / 60_000L
    val h = totalMin / 60L
    val m = totalMin % 60L
    return if (h > 0L) "${h}h ${m}m" else "${m}m"
}

private fun formatFreq(khz: Long?): String =
    if (khz == null || khz <= 0L) "—" else String.format(Locale.US, "%.2f GHz", khz / 1_000_000f)

private fun formatMb(kb: Long?): String =
    if (kb == null || kb < 0L) "—" else "${kb / 1024L} MB"

@Composable
fun DashboardScreen(
    ui: MainUiState,
    accent: AccentOption,
    vm: MainViewModel,
    onOpenAudit: () -> Unit
) {
    val rootBadge = when (ui.isRoot) {
        true -> ControlState.APPLIED to "ROOT: ACTIVE"
        false -> ControlState.DRIFTED to "NO ROOT"
        null -> ControlState.UNKNOWN to "CHECKING"
    }
    val es = ui.engineStatus
    val tel = ui.telemetry

    ScreenShell(
        title = "Doc Optimizer Next",
        subtitle = "Temp-root • v${BuildConfig.VERSION_NAME}",
        trailing = {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    text = rootBadge.second,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (ui.isRoot == true) MaterialTheme.colorScheme.primary else rootBadge.first.color
                )
            }
        }
    ) {
        AnimatedAmoledCard {
            Text("Module-Led Engine", style = MaterialTheme.typography.titleMedium)
            MetricRow(
                "Phase",
                es?.phase ?: "—",
                when (es?.dryRun) {
                    false -> ControlState.APPLIED
                    else -> ControlState.UNKNOWN
                }
            )
            MetricRow("Applied / Drifted", if (es != null) "${es.counts.applied} / ${es.counts.drifted}" else "—")
            MetricRow("HAL Owned", es?.counts?.halOwned?.toString() ?: "—", if ((es?.counts?.halOwned ?: 0) > 0) ControlState.HAL_OWNED else null)
            MetricRow("SELinux Enforce", es?.selinuxEnforce ?: "—")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { vm.runHardenNow() },
                    enabled = !ui.busy && ui.isRoot == true,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) { Text("HARDEN NOW") }
                OutlinedButton(
                    onClick = { vm.refreshAll() },
                    enabled = !ui.busy,
                    border = BorderStroke(1.dp, AmoledColors.Border)
                ) { Text("Refresh", color = AmoledColors.TextPrimary) }
                OutlinedButton(
                    onClick = onOpenAudit,
                    border = BorderStroke(1.dp, AmoledColors.Border)
                ) { Text("Audit", color = AmoledColors.TextPrimary) }
            }
        }

        val bat = ui.batteryDrain
        AnimatedAmoledCard {
            Text("Battery Drain & Deep Sleep", style = MaterialTheme.typography.titleMedium)
            MetricRow("Active Drain Rate", bat.formatRate(bat.activeDrainPctPerHr, 1))
            MetricRow("Idle Drain Rate", bat.formatRate(bat.idleDrainPctPerHr, 2))
            MetricRow("Screen-On Time (SOT)", bat.formatDuration(bat.screenOnMs))
            MetricRow("Screen-Off Time", bat.formatDuration(bat.screenOffMs))
            MetricRow("Deep Sleep", bat.formatDeepSleep())
            MetricRow("Awake while Screen Off", bat.formatDuration(bat.awakeScreenOffMs))
        }

        AnimatedAmoledCard {
            Text("Live Telemetry", style = MaterialTheme.typography.titleMedium)
            tel?.cpuClusters?.forEach { c ->
                MetricRow("${c.name} Cluster", "${formatFreq(c.curKhz)} / ${formatFreq(c.maxKhz)}")
            } ?: MetricRow("CPU Clusters", "—")
            MetricRow("GPU Power Policy", tel?.gpuPowerPolicy ?: "—")
            MetricRow("RAM Available", if (tel?.memAvailableKb != null && tel.memTotalKb != null) "${formatMb(tel.memAvailableKb)} / ${formatMb(tel.memTotalKb)}" else "—")
            MetricRow(
                "ZRAM (${tel?.zram?.algorithm ?: "—"})",
                tel?.zram?.compressionRatio?.let { String.format(Locale.US, "%.2fx ratio", it) } ?: "—"
            )
            MetricRow("Battery", if (tel?.batteryLevelPct != null) "${tel.batteryLevelPct}% • ${tel.batteryTempC ?: "—"}°C" else "—")
        }

        AnimatedAmoledCard {
            Text("Accent Color (8 Options)", style = MaterialTheme.typography.titleMedium)
            AccentPickerRow(selected = accent, onSelect = { vm.selectAccent(it) })
        }
    }
}

@Composable
fun StandbyScreen(ui: MainUiState, vm: MainViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val sb = ui.switchboard
    val accent = MaterialTheme.colorScheme.primary

    // Refresh live Doze / switch states whenever opening Standby or returning from lock screen
    DisposableEffect(lifecycleOwner, ui.isRoot) {
        vm.refreshSwitchboard()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                vm.refreshSwitchboard()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    ScreenShell(title = "Profiles & Switches", subtitle = "Instant + reversible • Manual Night Doze") {
        AnimatedAmoledCard {
            Text("Profiles (One Tap)", style = MaterialTheme.typography.titleMedium)
            OutlinedButton(
                onClick = { vm.runProfile("messaging") },
                enabled = !ui.busy && ui.isRoot == true,
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, AmoledColors.Border)
            ) { Text("MESSAGING BOOST (CONSULTATION)", color = AmoledColors.TextPrimary) }
            OutlinedButton(
                onClick = { vm.runProfile("night_doze") },
                enabled = !ui.busy && ui.isRoot == true,
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, AmoledColors.Border)
            ) { Text("NIGHT DOZE (FORCE DEEP IDLE NOW)", color = AmoledColors.TextPrimary) }
            OutlinedButton(
                onClick = { vm.runProfile("daily_saver") },
                enabled = !ui.busy && ui.isRoot == true,
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, AmoledColors.Border)
            ) { Text("DAILY SAVER (RE-APPLY OPTIMIZED)", color = AmoledColors.TextPrimary) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                OutlinedButton(
                    onClick = {
                        val sbm = context.getSystemService(StatusBarManager::class.java)
                        val cn = ComponentName(context, NightDozeTileService::class.java)
                        sbm?.requestAddTileService(
                            cn,
                            "Night Doze",
                            Icon.createWithResource(context, R.drawable.ic_night_doze_moon),
                            context.mainExecutor
                        ) {}
                    },
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.6f))
                ) { Text("Add Night Doze Tile to Quick Settings", color = accent) }
            }
            Text(
                "Tip: On HyperOS, Night Doze tile lives under Quick Settings → Edit if not pinned yet.",
                style = MaterialTheme.typography.labelSmall
            )
            val dozeLabel = when (sb.forceIdle) {
                true -> "Forced deep idle (${sb.dozeState})"
                false -> "Normal (${sb.dozeState})"
                null -> sb.dozeState
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Doze state: $dozeLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (sb.forceIdle == true) accent else AmoledColors.TextSecondary
                    )
                    if (sb.forceIdle != true && sb.dozeState.equals("ACTIVE", ignoreCase = true)) {
                        Text(
                            "Deep idle engages automatically when screen locks.",
                            style = MaterialTheme.typography.labelSmall,
                            color = AmoledColors.TextMuted
                        )
                    }
                }
                if (sb.forceIdle == true) {
                    Text(
                        "Exit Doze",
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        modifier = Modifier.clickable { vm.runProfile("exit_doze") }
                    )
                }
            }
        }

        AnimatedAmoledCard {
            Text("Individual Switches", style = MaterialTheme.typography.titleMedium)
            SwitchRow(
                label = "WiFi background scanning",
                subtitle = "Drain at weak signal",
                checked = sb.wifiScanOn,
                enabled = !ui.busy,
                onToggle = { vm.toggleSwitch("wifiScan", it) }
            )
            SwitchRow(
                label = "Cast discovery BLOCKED",
                subtitle = "Kernel mDNS kill — NextDNS safe",
                checked = sb.castBlocked,
                enabled = !ui.busy,
                onToggle = { vm.toggleSwitch("castBlocked", it) }
            )
            SwitchRow(
                label = "GMS BODY_SENSORS allowed",
                subtitle = "Fitness apps only",
                checked = sb.gmsBodySensorsAllowed,
                enabled = !ui.busy,
                onToggle = { vm.toggleSwitch("gmsBodySensors", it) }
            )
            SwitchRow(
                label = "Location master",
                subtitle = "GNSS + location stack",
                checked = sb.locationOn,
                enabled = !ui.busy,
                onToggle = { vm.toggleSwitch("location", it) }
            )
            SwitchRow(
                label = "NFC",
                checked = sb.nfcOn,
                enabled = !ui.busy,
                onToggle = { vm.toggleSwitch("nfc", it) }
            )
            SwitchRow(
                label = "Bluetooth",
                checked = sb.bluetoothOn,
                enabled = !ui.busy,
                onToggle = { vm.toggleSwitch("bluetooth", it) }
            )
            SwitchRow(
                label = "Mobile data",
                checked = sb.mobileDataOn,
                enabled = !ui.busy,
                onToggle = { vm.toggleSwitch("mobileData", it) }
            )
        }

        AnimatedAmoledCard {
            Text("HyperOS Interference Probe", style = MaterialTheme.typography.titleMedium)
            Text(
                "Checks PowerKeeper / joyose / Doze and tests one GMS op (ACTIVITY_RECOGNITION ignore).",
                style = MaterialTheme.typography.bodyMedium
            )
            OutlinedButton(
                onClick = { vm.runInterferenceProbe() },
                enabled = !ui.busy && ui.isRoot == true,
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, AmoledColors.Border)
            ) { Text("RUN POKE", color = AmoledColors.TextPrimary) }
            AnimatedVisibility(visible = !ui.probeOutput.isNullOrBlank()) {
                Text(
                    text = ui.probeOutput ?: "",
                    style = MaterialTheme.typography.labelSmall,
                    color = AmoledColors.TextSecondary
                )
            }
        }
    }
}

@Composable
fun AppsScreen(ui: MainUiState, vm: MainViewModel) {
    var showAddPicker by remember { mutableStateOf(false) }
    var addSearch by remember { mutableStateOf("") }
    val accent = MaterialTheme.colorScheme.primary
    val whitelisted = ui.whitelistApps.filter { it.isWhitelisted }
    val nonWhitelisted = ui.whitelistApps.filter { !it.isWhitelisted }
    val audit = ui.appOpsAudit

    ScreenShell(title = "Apps & Whitelist", subtitle = "Protected apps & AppOps drift verification") {
        AnimatedAmoledCard {
            Text("AppOps Enforcement Check", style = MaterialTheme.typography.titleMedium)
            MetricRow("Enforced (No Drift)", audit?.enforcedCount?.toString() ?: "—")
            MetricRow("Whitelisted", whitelisted.size.toString())
            MetricRow(
                "OS-Exempt / Widget",
                audit?.osExempt?.size?.toString() ?: "—",
                if ((audit?.osExempt?.size ?: 0) > 0) ControlState.HAL_OWNED else null
            )
            MetricRow(
                "Drifted Apps",
                audit?.drifted?.size?.toString() ?: "—",
                when {
                    audit == null -> ControlState.UNKNOWN
                    audit.drifted.isEmpty() -> ControlState.APPLIED
                    else -> ControlState.DRIFTED
                }
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { vm.scanAppOpsDrift() },
                    enabled = !ui.busy && ui.isRoot == true,
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = MaterialTheme.colorScheme.onPrimary)
                ) { Text("Scan AppOps") }
                OutlinedButton(
                    onClick = { vm.loadWhitelistApps() },
                    enabled = !ui.busy && ui.isRoot == true,
                    border = BorderStroke(1.dp, AmoledColors.Border)
                ) { Text("Reload List", color = AmoledColors.TextPrimary) }
            }
        }

        AnimatedAmoledCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Whitelisted (${whitelisted.size})", style = MaterialTheme.typography.titleMedium)
                OutlinedButton(
                    onClick = {
                        showAddPicker = !showAddPicker
                        if (showAddPicker && ui.whitelistApps.isEmpty()) vm.loadWhitelistApps()
                    },
                    enabled = !ui.busy && ui.isRoot == true,
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.6f))
                ) { Text(if (showAddPicker) "Done" else "+ Add App", color = accent) }
            }
            if (whitelisted.isEmpty()) {
                Text("No whitelisted apps loaded yet.", style = MaterialTheme.typography.bodyMedium)
            } else {
                whitelisted.forEach { item ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(item.label, style = MaterialTheme.typography.bodyMedium, color = AmoledColors.TextPrimary)
                            Text(item.packageName, style = MaterialTheme.typography.labelSmall)
                        }
                        if (item.isLockedSystem) {
                            StatusPill(ControlState.APPLIED)
                        } else {
                            Text(
                                "Remove",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFF87171),
                                modifier = Modifier.clickable { vm.toggleWhitelistApp(item.packageName, false) }
                            )
                        }
                    }
                }
            }
            AnimatedVisibility(visible = showAddPicker) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = addSearch,
                        onValueChange = { addSearch = it },
                        placeholder = { Text("Search apps to whitelist...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    nonWhitelisted.filter {
                        addSearch.isBlank() || it.label.contains(addSearch, true) || it.packageName.contains(addSearch, true)
                    }.take(25).forEach { item ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(item.label, style = MaterialTheme.typography.bodyMedium, color = AmoledColors.TextPrimary)
                                Text(item.packageName, style = MaterialTheme.typography.labelSmall)
                            }
                            Text(
                                "+ Protect",
                                style = MaterialTheme.typography.labelSmall,
                                color = accent,
                                modifier = Modifier.clickable { vm.toggleWhitelistApp(item.packageName, true) }
                            )
                        }
                    }
                }
            }
        }

        AnimatedAmoledCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Drifted Apps (${audit?.drifted?.size ?: 0})", style = MaterialTheme.typography.titleMedium)
                if (audit != null && audit.drifted.isNotEmpty()) {
                    Button(
                        onClick = { vm.reRestrictDriftedApps() },
                        enabled = !ui.busy && ui.isRoot == true,
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = MaterialTheme.colorScheme.onPrimary)
                    ) { Text("Fix All") }
                }
            }
            when {
                audit == null -> Text("Tap 'Scan AppOps' above to check for drifted apps.", style = MaterialTheme.typography.bodyMedium)
                audit.drifted.isEmpty() -> Text("All non-whitelisted user apps match enforced AppOps & bucket.", style = MaterialTheme.typography.bodyMedium)
                else -> audit.drifted.forEach { d ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(d.packageName.substringAfterLast('.'), style = MaterialTheme.typography.bodyMedium, color = AmoledColors.TextPrimary)
                            Text(d.summary, style = MaterialTheme.typography.labelSmall, color = Color(0xFFF87171))
                        }
                        OutlinedButton(
                            onClick = { vm.reRestrictSingleApp(d.packageName) },
                            enabled = !ui.busy && ui.isRoot == true,
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.6f))
                        ) { Text("Fix", color = accent) }
                    }
                }
            }
        }

        if (audit != null && audit.osExempt.isNotEmpty()) {
            AnimatedAmoledCard {
                Text("OS-Exempt / Active Widgets (${audit.osExempt.size})", style = MaterialTheme.typography.titleMedium)
                Text(
                    "All 3 background AppOps are enforced (ignore). Android keeps these buckets active for Doze exemption or bound home-screen widgets.",
                    style = MaterialTheme.typography.bodyMedium
                )
                audit.osExempt.forEach { e ->
                    MetricRow(e.packageName.substringAfterLast('.'), e.reason, ControlState.HAL_OWNED)
                }
            }
        }
    }
}

@Composable
fun TuningScreen(ui: MainUiState, vm: MainViewModel) {
    val tel = ui.telemetry

    ScreenShell(title = "Hardware Tuning", subtitle = "Preview-then-apply • Kernel 6.6.118") {
        AnimatedAmoledCard {
            Text("RAM / ZRAM Wakeup Tuning (No zram0 rebuild)", style = MaterialTheme.typography.titleMedium)
            PreviewSliderRow(
                label = "vm.swappiness",
                currentValue = tel?.swappiness,
                range = 20..120,
                stepSize = 5,
                defaultOem = 100,
                onApply = { vm.applyVmControl("vm.swappiness", it) }
            )
            PreviewSliderRow(
                label = "vm.page-cluster",
                currentValue = tel?.pageCluster,
                range = 0..4,
                stepSize = 1,
                defaultOem = 3,
                onApply = { vm.applyVmControl("vm.page-cluster", it) }
            )
        }

        AnimatedAmoledCard {
            Text("Display & Visuals", style = MaterialTheme.typography.titleMedium)
            SwitchRow(
                label = "HyperIsland Blur",
                subtitle = "Keep OFF (resets to 1 on reboot; module re-asserts 0)",
                checked = tel?.dynamicIslandBlur?.let { it == 1 },
                enabled = !ui.busy,
                onToggle = { vm.setDynamicIslandBlur(it) }
            )
            SwitchRow(
                label = "60Hz Power Saver",
                subtitle = "OFF = HyperOS Dynamic 60–120Hz",
                checked = ui.refreshMode60Hz,
                enabled = !ui.busy && ui.isRoot == true,
                onToggle = { vm.setRefreshMode(it) }
            )
        }
    }
}

@Composable
fun UsageScreen(
    ui: MainUiState,
    repo: ScreenTimeRepository,
    vm: MainViewModel
) {
    val context: Context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var selectedHour by remember { mutableStateOf<Int?>(null) }
    var search by remember { mutableStateOf("") }
    val accent = MaterialTheme.colorScheme.primary

    // Auto-reload after returning from Usage Access Settings
    DisposableEffect(lifecycleOwner, ui.screenTimeRange) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && ui.screenTimeState is ScreenTimeUiState.NeedsUsageAccess) {
                vm.loadScreenTime(ui.screenTimeRange)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    ScreenShell(title = "Screen Time", subtitle = "Zero-drain UsageEvents instrument (IST-accurate)") {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                ScreenTimeRangeType.TODAY,
                ScreenTimeRangeType.YESTERDAY,
                ScreenTimeRangeType.LAST_7_DAYS,
                ScreenTimeRangeType.LAST_30_DAYS
            ).forEach { rt ->
                FilterChip(
                    selected = ui.screenTimeRange == rt,
                    onClick = {
                        selectedHour = null
                        vm.loadScreenTime(rt)
                    },
                    label = { Text(rt.label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = accent.copy(alpha = 0.2f),
                        selectedLabelColor = accent
                    )
                )
            }
        }

        when (val st = ui.screenTimeState) {
            ScreenTimeUiState.Loading -> AnimatedAmoledCard {
                Text("Reading UsageEvents...", style = MaterialTheme.typography.bodyMedium)
            }
            ScreenTimeUiState.NeedsUsageAccess -> AnimatedAmoledCard {
                Text("Usage Access Required", style = MaterialTheme.typography.titleMedium)
                Text("Grant Usage Access once — zero background services or drain.", style = MaterialTheme.typography.bodyMedium)
                Button(onClick = { context.startActivity(repo.usageAccessSettingsIntent()) }) {
                    Text("Open Usage Access Settings")
                }
            }
            is ScreenTimeUiState.Error -> AnimatedAmoledCard {
                Text("Error", style = MaterialTheme.typography.titleMedium)
                Text(st.message, style = MaterialTheme.typography.bodyMedium)
            }
            is ScreenTimeUiState.Ready -> {
                val d = st.dashboard
                AnimatedAmoledCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                            "Total Screen Time",
                            style = MaterialTheme.typography.labelSmall
                        )
                        if (ui.screenTimeRange == ScreenTimeRangeType.LAST_30_DAYS) {
                            Text(
                                "Android UsageEvents buffer holds ~7–10 days on HyperOS",
                                style = MaterialTheme.typography.labelSmall,
                                color = AmoledColors.TextMuted
                            )
                        }
                            Text(
                                text = formatDuration(d.totalScreenTimeMs),
                                style = MaterialTheme.typography.headlineSmall,
                                color = accent
                            )
                        }
                        if (d.dataSource == DataSource.USAGE_STATS_ESTIMATED) {
                            StatusPill(ControlState.DRIFTED)
                        }
                    }
                    MetricRow("Unlocks / App Opens", "${d.unlockCount} / ${d.appOpenCount}")
                    HourlyBandChart(
                        buckets = d.hourlyBuckets,
                        selectedHour = selectedHour,
                        onSelectHour = { h -> selectedHour = if (selectedHour == h) null else h }
                    )
                    AnimatedVisibility(visible = selectedHour != null) {
                        val b = selectedHour?.let { d.hourlyBuckets.getOrNull(it) }
                        if (b != null) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = String.format(Locale.US, "%02d:00–%02d:59  •  %s  •  %d unlocks", b.hour, b.hour, formatDuration(b.durationMs), b.unlockCount),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accent
                                )
                                if (b.topApps.isEmpty()) {
                                    Text("Screen was off.", style = MaterialTheme.typography.bodyMedium)
                                } else {
                                    b.topApps.take(5).forEach { app ->
                                        MetricRow("${app.appName} (${app.launchCount}×)", formatDuration(app.durationMs))
                                    }
                                }
                            }
                        }
                    }
                }

                AnimatedAmoledCard {
                    Text("Day Insights", style = MaterialTheme.typography.titleMedium)
                    MetricRow("Sittings / Longest", "${d.insights.sittingCount} / ${formatDuration(d.insights.longestSittingMs)}")
                    MetricRow("Typical Sitting / Gap", "${formatDuration(d.insights.typicalSittingMs)} / ${formatDuration(d.insights.typicalGapMs)}")
                    MetricRow("Late Night (22:00–00:00)", formatDuration(d.insights.lateNightMs))
                    MetricRow("After Midnight (00:00–05:00)", formatDuration(d.insights.afterMidnightMs))
                    MetricRow("Night Share / Fleeting Apps", "${(d.insights.nightCombinedShare * 100).toInt()}% / ${d.insights.fleetingAppCount}")
                }

                AnimatedAmoledCard {
                    Text("Apps (${d.apps.size})", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text("Search apps...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    val filtered = d.apps.filter {
                        search.isBlank() || it.appName.contains(search, true) || it.packageName.contains(search, true)
                    }.take(30)
                    filtered.forEach { app ->
                        val bmp = remember(app.packageName) { repo.cachedIcon(app.packageName) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp,
                                        contentDescription = null,
                                        modifier = Modifier.size(30.dp).clip(RoundedCornerShape(8.dp))
                                    )
                                }
                                Column {
                                    Text(app.appName, style = MaterialTheme.typography.bodyMedium, color = AmoledColors.TextPrimary)
                                    Text("${formatDuration(app.durationMs)} • ${app.launchCount} opens", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            if (ui.isRoot == true && !app.isSystemApp) {
                                Text(
                                    text = if (app.isSuspended) "Unfreeze" else "Freeze",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (app.isSuspended) Color(0xFFE0B341) else accent,
                                    modifier = Modifier.clickable { vm.setAppSuspended(app.packageName, !app.isSuspended) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MaintainScreen(ui: MainUiState, vm: MainViewModel) {
    val dx = ui.dexoptSummary
    var showDrifted by remember { mutableStateOf(false) }
    val accent = MaterialTheme.colorScheme.primary

    ScreenShell(title = "Maintenance", subtitle = "Incremental bg-dexopt & persistent cache cap") {
        AnimatedAmoledCard {
            Text("bg-dexopt (Speed Compiler)", style = MaterialTheme.typography.titleMedium)
            MetricRow("Scanned User Apps", dx?.totalScanned?.toString() ?: "—")
            MetricRow("At 'speed'", dx?.speedCount?.toString() ?: "—")
            MetricRow(
                "Drifted from 'speed'",
                dx?.drifted?.size?.toString() ?: "—",
                when {
                    dx == null -> ControlState.UNKNOWN
                    dx.drifted.isEmpty() -> ControlState.APPLIED
                    else -> ControlState.DRIFTED
                }
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { vm.scanDexoptDrift() },
                    enabled = !ui.busy && ui.isRoot == true,
                    border = BorderStroke(1.dp, AmoledColors.Border)
                ) { Text("Scan", color = AmoledColors.TextPrimary) }
                Button(
                    onClick = { vm.compileDriftedDexopt() },
                    enabled = !ui.busy && ui.isRoot == true && (dx?.drifted?.isNotEmpty() == true),
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = MaterialTheme.colorScheme.onPrimary)
                ) { Text("Compile Drifted (${dx?.drifted?.size ?: 0})") }
            }
            OutlinedButton(
                onClick = { vm.runFullBgDexopt() },
                enabled = !ui.busy && ui.isRoot == true,
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, AmoledColors.Border)
            ) { Text("Run Full bg-dexopt (Baseline)", color = AmoledColors.TextSecondary) }
            if (dx != null && dx.drifted.isNotEmpty()) {
                Text(
                    text = if (showDrifted) "Hide drifted apps" else "Show drifted apps (${dx.drifted.size})",
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                    modifier = Modifier.clickable { showDrifted = !showDrifted }
                )
                AnimatedVisibility(visible = showDrifted) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        dx.drifted.take(25).forEach { e ->
                            MetricRow(e.packageName.substringAfterLast('.'), e.status)
                        }
                    }
                }
            }
        }

        AnimatedAmoledCard {
            Text("Cache Trim Cap (Persistent Across Reboots)", style = MaterialTheme.typography.titleMedium)
            Text(
                "Saved in both SharedPreferences & /data/local/tmp/poco_optimizer/state/cache_cap.cfg.",
                style = MaterialTheme.typography.bodyMedium
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                CacheCapCodec.ALLOWED_CAPS_MB.forEach { cap ->
                    FilterChip(
                        selected = ui.cacheCapMb == cap,
                        onClick = { vm.saveCacheCap(cap) },
                        label = { Text(if (cap == 0) "Off" else "$cap MB") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accent.copy(alpha = 0.2f),
                            selectedLabelColor = accent
                        )
                    )
                }
            }
            OutlinedButton(
                onClick = { vm.runCacheTrimNow() },
                enabled = !ui.busy && ui.isRoot == true && ui.cacheCapMb > 0,
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, AmoledColors.Border)
            ) { Text("Run Cache Trim Now (>${ui.cacheCapMb} MB)", color = AmoledColors.TextPrimary) }
        }

        AnimatedAmoledCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Write Jails (${ui.writeJails.size})", style = MaterialTheme.typography.titleMedium)
                OutlinedButton(
                    onClick = { vm.refreshWriteJails() },
                    enabled = !ui.busy && ui.isRoot == true,
                    border = BorderStroke(1.dp, AmoledColors.Border)
                ) { Text("Refresh", color = AmoledColors.TextPrimary) }
            }
            if (ui.writeJails.isEmpty()) {
                Text("No write jails configured in jails.list.", style = MaterialTheme.typography.bodyMedium)
            } else {
                ui.writeJails.forEach { jail ->
                    MetricRow(
                        label = "${jail.pkg.ifEmpty { jail.dir.substringAfterLast('/') }} (${jail.sizeMb} MB)",
                        value = if (jail.mounted) "MOUNTED" else "NOT MOUNTED",
                        state = if (jail.mounted) ControlState.APPLIED else ControlState.DRIFTED
                    )
                }
            }
        }

        AnimatedAmoledCard {
            Text("System Status", style = MaterialTheme.typography.titleMedium)
            MetricRow(
                "HMA-OSS Module",
                ui.switchboard.hmaOssStatus,
                when (ui.switchboard.hmaOssStatus) {
                    "ACTIVE" -> ControlState.APPLIED
                    "DISABLED" -> ControlState.DRIFTED
                    else -> ControlState.UNKNOWN
                }
            )
            MetricRow("KSU Manager Whitelist", "kqvdie.zeykvw.hpbcyd", ControlState.APPLIED)
        }
    }
}

@Composable
fun AuditScreen(ui: MainUiState, onBack: () -> Unit) {
    ScreenShell(
        title = "Audit & Engine Status",
        subtitle = "engine_status.json & HardwareControlArbiter",
        leading = {
            IconButton(onClick = onBack, modifier = Modifier.padding(end = 4.dp)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = AmoledColors.TextPrimary
                )
            }
        }
    ) {
        AnimatedAmoledCard {
            Text("Engine Items (${ui.engineStatus?.items?.size ?: 0})", style = MaterialTheme.typography.titleMedium)
            val items = ui.engineStatus?.items.orEmpty()
            if (items.isEmpty()) {
                Text("No engine_status.json read yet.", style = MaterialTheme.typography.bodyMedium)
            } else {
                items.forEach { item ->
                    MetricRow(
                        label = item.key,
                        value = "${item.observed} (exp ${item.expected})",
                        state = when (item.status) {
                            EngineItemStatus.APPLIED -> ControlState.APPLIED
                            EngineItemStatus.DRIFTED -> ControlState.DRIFTED
                            EngineItemStatus.HAL_OWNED -> ControlState.HAL_OWNED
                            EngineItemStatus.UNSUPPORTED -> ControlState.UNSUPPORTED
                            EngineItemStatus.UNKNOWN -> ControlState.UNKNOWN
                        }
                    )
                }
            }
        }

        AnimatedAmoledCard {
            Text("Recent Arbiter Writes (${ui.auditEntries.size})", style = MaterialTheme.typography.titleMedium)
            if (ui.auditEntries.isEmpty()) {
                Text("No mutations performed in this session.", style = MaterialTheme.typography.bodyMedium)
            } else {
                ui.auditEntries.take(25).forEach { e ->
                    MetricRow("${e.key} → ${e.requested}", e.outcome)
                }
            }
        }
        OutlinedButton(onClick = onBack, border = BorderStroke(1.dp, AmoledColors.Border)) {
            Text("Back to Home", color = AmoledColors.TextPrimary)
        }
    }
}

@Composable
private fun ScreenShell(
    title: String,
    subtitle: String,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leading != null) leading()
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.headlineSmall)
                Text(text = subtitle, style = MaterialTheme.typography.bodyMedium)
            }
            if (trailing != null) trailing()
        }
        content()
    }
}
