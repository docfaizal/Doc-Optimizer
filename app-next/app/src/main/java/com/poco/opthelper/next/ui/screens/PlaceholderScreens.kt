package com.poco.opthelper.next.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.poco.opthelper.next.BuildConfig
import com.poco.opthelper.next.ui.components.AmoledCard
import com.poco.opthelper.next.ui.components.ControlState
import com.poco.opthelper.next.ui.components.MetricRow

@Composable
fun DashboardScreen(onOpenAudit: () -> Unit) {
    ScreenShell(
        title = "Doc Optimizer Next",
        subtitle = "Temp-root track • v${BuildConfig.VERSION_NAME}"
    ) {
        AmoledCard {
            Text("Engine Status", style = MaterialTheme.typography.titleMedium)
            MetricRow("Root Session", "—", ControlState.UNKNOWN)
            MetricRow("GhostLock Engine", "—", ControlState.UNKNOWN)
            MetricRow("Last Re-Assert", "—")
            Text(
                text = "Phase 2 UI shell. Live root reader, CapabilityProber, and HardwareControlArbiter wire up in Phase 3.",
                style = MaterialTheme.typography.bodyMedium
            )
        }
        AmoledCard {
            Text("Telemetry (Honest UNKNOWN)", style = MaterialTheme.typography.titleMedium)
            MetricRow("CPU Clusters", "—")
            MetricRow("GPU Freq / Policy", "—")
            MetricRow("RAM / ZRAM (lz4)", "—")
            MetricRow("Battery Temp / Drain", "—")
        }
        OutlinedButton(onClick = onOpenAudit) {
            Text("Open Audit Log")
        }
    }
}

@Composable
fun StandbyScreen() {
    ScreenShell(title = "AppOps & Standby", subtitle = "Module-led enforcement • HyperOS 3/4") {
        AmoledCard {
            Text("Standby Engine", style = MaterialTheme.typography.titleMedium)
            MetricRow("Whitelist Protected", "—", ControlState.UNKNOWN)
            MetricRow("Restricted Bucket", "—", ControlState.UNKNOWN)
            MetricRow("KSU Manager Safe", "kqvdie.zeykvw.hpbcyd", ControlState.APPLIED)
            Text(
                text = "App-picker, drift scan, and HARDEN NOW button connect in Phase 4.",
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
fun TuningScreen() {
    ScreenShell(title = "Hardware Tuning", subtitle = "Capability-gated • Kernel 6.6.118") {
        AmoledCard {
            Text("HyperOS 3 & VM Defaults", style = MaterialTheme.typography.titleMedium)
            MetricRow("HyperIsland Blur", "0", ControlState.UNKNOWN)
            MetricRow("vm.page-cluster", "0", ControlState.UNKNOWN)
            MetricRow("vm.swappiness", "60", ControlState.UNKNOWN)
            MetricRow("CPU 88% Cap", "—", ControlState.UNKNOWN)
            Text(
                text = "Preview-then-apply sliders, pause, and OEM reset connect in Phase 4. Bypass charging intentionally omitted (unsupported on stock 6.6.118).",
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
fun UsageScreen() {
    ScreenShell(title = "Screen Time & Drain", subtitle = "UsageEvents • Local only") {
        AmoledCard {
            Text("Today / Yesterday", style = MaterialTheme.typography.titleMedium)
            MetricRow("Today Screen Time", "—")
            MetricRow("Yesterday Screen Time", "—")
            MetricRow("Top Background App", "—")
        }
    }
}

@Composable
fun MaintainScreen() {
    ScreenShell(title = "Maintenance", subtitle = "Safe /proc/1/root namespace ops") {
        AmoledCard {
            Text("Tools", style = MaterialTheme.typography.titleMedium)
            MetricRow("Write Jails", "—", ControlState.UNKNOWN)
            MetricRow("Night Doze (07:00)", "—", ControlState.UNKNOWN)
            MetricRow("bg-dexopt", "—")
            MetricRow("HMA-OSS Status", "—", ControlState.UNKNOWN)
        }
    }
}

@Composable
fun AuditScreen(onBack: () -> Unit) {
    ScreenShell(title = "Audit Log", subtitle = "engine_status.json & arbiter.jsonl") {
        AmoledCard {
            Text("Write History", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "No entries read yet. Connected to HardwareControlArbiter in Phase 3.",
                style = MaterialTheme.typography.bodyMedium
            )
        }
        OutlinedButton(onClick = onBack) {
            Text("Back to Dashboard")
        }
    }
}

@Composable
private fun ScreenShell(
    title: String,
    subtitle: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(text = title, style = MaterialTheme.typography.headlineSmall)
        Text(text = subtitle, style = MaterialTheme.typography.bodyMedium)
        content()
    }
}
