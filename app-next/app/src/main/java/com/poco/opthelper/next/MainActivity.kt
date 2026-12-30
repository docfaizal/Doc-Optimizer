package com.poco.opthelper.next

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.poco.opthelper.next.ui.navigation.Destination
import com.poco.opthelper.next.ui.screens.AppsScreen
import com.poco.opthelper.next.ui.screens.AuditScreen
import com.poco.opthelper.next.ui.screens.DashboardScreen
import com.poco.opthelper.next.ui.screens.MaintainScreen
import com.poco.opthelper.next.ui.screens.StandbyScreen
import com.poco.opthelper.next.ui.screens.TuningScreen
import com.poco.opthelper.next.ui.screens.UsageScreen
import com.poco.opthelper.next.ui.theme.AmoledColors
import com.poco.opthelper.next.ui.theme.DocOptimizerTheme
import com.poco.opthelper.next.ui.viewmodel.MainViewModel

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val accent by vm.selectedAccent.collectAsState()
            DocOptimizerTheme(accent = accent) {
                DocOptimizerRoot(vm = vm)
            }
        }
    }
}

@Composable
private fun DocOptimizerRoot(vm: MainViewModel) {
    val ui by vm.ui.collectAsState()
    val accent by vm.selectedAccent.collectAsState()
    val haptics = LocalHapticFeedback.current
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
                            onClick = {
                                if (current != dest) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    current = dest
                                }
                            },
                            icon = { Icon(dest.icon, contentDescription = dest.label) },
                            label = { Text(dest.label, maxLines = 1, softWrap = false) },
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(AmoledColors.Black)
                .padding(padding)
        ) {
            AnimatedVisibility(visible = ui.busy) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = primary,
                    trackColor = AmoledColors.CardElevated
                )
            }
            AnimatedVisibility(visible = !ui.statusMessage.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(AmoledColors.CardElevated)
                        .clickable { vm.clearMessage() }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = ui.statusMessage ?: "",
                        style = MaterialTheme.typography.labelSmall,
                        color = primary,
                        modifier = Modifier.weight(1f)
                    )
                    Text("dismiss", style = MaterialTheme.typography.labelSmall)
                }
            }
            Box(modifier = Modifier.fillMaxSize()) {
                AnimatedContent(
                    targetState = current,
                    transitionSpec = {
                        val forward = targetState.ordinal >= initialState.ordinal
                        val inSlide = slideInHorizontally(tween(220)) { if (forward) it / 16 else -it / 16 }
                        val outSlide = slideOutHorizontally(tween(180)) { if (forward) -it / 16 else it / 16 }
                        (fadeIn(tween(220)) + inSlide) togetherWith (fadeOut(tween(160)) + outSlide)
                    },
                    label = "screenTransition"
                ) { screen ->
                    when (screen) {
                        Destination.Dashboard -> DashboardScreen(ui, accent, vm) { current = Destination.Audit }
                        Destination.Standby -> StandbyScreen(ui, vm)
                        Destination.Apps -> AppsScreen(ui, vm)
                        Destination.Tuning -> TuningScreen(ui, vm)
                        Destination.Usage -> UsageScreen(ui, vm.screenTimeRepo, vm)
                        Destination.Maintain -> MaintainScreen(ui, vm)
                        Destination.Audit -> AuditScreen(ui) { current = Destination.Dashboard }
                    }
                }
            }
        }
    }
}
