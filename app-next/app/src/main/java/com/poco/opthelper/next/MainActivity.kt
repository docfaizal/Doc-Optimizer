package com.poco.opthelper.next

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.poco.opthelper.next.ui.navigation.Destination
import com.poco.opthelper.next.ui.screens.AuditScreen
import com.poco.opthelper.next.ui.screens.DashboardScreen
import com.poco.opthelper.next.ui.screens.MaintainScreen
import com.poco.opthelper.next.ui.screens.StandbyScreen
import com.poco.opthelper.next.ui.screens.TuningScreen
import com.poco.opthelper.next.ui.screens.UsageScreen
import com.poco.opthelper.next.ui.theme.AccentStore
import com.poco.opthelper.next.ui.theme.AmoledColors
import com.poco.opthelper.next.ui.theme.DocOptimizerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val accentStore = AccentStore(applicationContext)
        setContent {
            val accent by accentStore.selected.collectAsState()
            DocOptimizerTheme(accent = accent) {
                DocOptimizerRoot()
            }
        }
    }
}

@Composable
private fun DocOptimizerRoot() {
    var current by rememberSaveable { mutableStateOf(Destination.Dashboard) }
    val primary = MaterialTheme.colorScheme.primary
    val onPrimary = MaterialTheme.colorScheme.onPrimary

    Scaffold(
        containerColor = AmoledColors.Black,
        bottomBar = {
            if (current.showInBottomBar) {
                NavigationBar(
                    containerColor = AmoledColors.Black,
                    tonalElevation = 0.dp
                ) {
                    Destination.bottomBarItems.forEach { dest ->
                        NavigationBarItem(
                            selected = current == dest,
                            onClick = { current = dest },
                            icon = { Icon(dest.icon, contentDescription = dest.label) },
                            label = { Text(dest.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = onPrimary,
                                selectedTextColor = primary,
                                indicatorColor = primary,
                                unselectedIconColor = AmoledColors.TextMuted,
                                unselectedTextColor = AmoledColors.TextMuted
                            )
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(AmoledColors.Black)
                .padding(padding)
        ) {
            when (current) {
                Destination.Dashboard -> DashboardScreen(onOpenAudit = { current = Destination.Audit })
                Destination.Standby -> StandbyScreen()
                Destination.Tuning -> TuningScreen()
                Destination.Usage -> UsageScreen()
                Destination.Maintain -> MaintainScreen()
                Destination.Audit -> AuditScreen(onBack = { current = Destination.Dashboard })
            }
        }
    }
}
