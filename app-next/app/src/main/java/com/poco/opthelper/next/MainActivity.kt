package com.poco.opthelper.next

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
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
import kotlinx.coroutines.delay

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

    // System back button / edge-swipe returns cleanly from Audit to Home
    BackHandler(enabled = current == Destination.Audit) {
        current = Destination.Dashboard
    }

    // Auto-dismiss status pill 3.5s after a non-busy operation finishes
    LaunchedEffect(ui.statusMessage, ui.busy) {
        if (!ui.busy && !ui.statusMessage.isNullOrBlank()) {
            delay(3500L)
            vm.clearMessage()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AmoledColors.Black)
            .statusBarsPadding()
    ) {
        AnimatedContent(
            targetState = current,
            transitionSpec = {
                val forward = targetState.ordinal >= initialState.ordinal
                val inSlide = slideInHorizontally(tween(220)) { if (forward) it / 16 else -it / 16 }
                val outSlide = slideOutHorizontally(tween(180)) { if (forward) -it / 16 else it / 16 }
                (fadeIn(tween(220)) + inSlide) togetherWith (fadeOut(tween(160)) + outSlide)
            },
            label = "screenTransition",
            modifier = Modifier.fillMaxSize()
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

        // Modern floating status feedback pill (above the floating bottom nav pill)
        val showPill = ui.busy || !ui.statusMessage.isNullOrBlank()
        val isError = !ui.busy && (ui.statusMessage?.contains("fail", ignoreCase = true) == true)
        AnimatedVisibility(
            visible = showPill,
            enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 2 },
            exit = fadeOut(tween(180)) + slideOutVertically(tween(200)) { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(
                    start = 18.dp,
                    end = 18.dp,
                    bottom = if (current.showInBottomBar) 88.dp else 20.dp
                )
        ) {
            val pillColor = if (isError) Color(0xFF2B1214) else Color(0xFF14181A)
            val strokeColor = if (isError) Color(0xFFF87171).copy(alpha = 0.55f) else primary.copy(alpha = 0.45f)
            val iconTint = if (isError) Color(0xFFF87171) else primary
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = pillColor,
                border = BorderStroke(1.dp, strokeColor),
                shadowElevation = 8.dp,
                modifier = Modifier
                    .clickable(enabled = !ui.busy) { vm.clearMessage() }
                    .pointerInput(ui.busy, ui.statusMessage) {
                        if (!ui.busy) {
                            detectHorizontalDragGestures { _, dragAmount ->
                                if (kotlin.math.abs(dragAmount) > 24f) vm.clearMessage()
                            }
                        }
                    }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (ui.busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = primary
                        )
                    } else {
                        Icon(
                            imageVector = if (isError) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = iconTint,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Text(
                        text = ui.statusMessage.orEmpty().ifBlank { "Working..." },
                        style = MaterialTheme.typography.labelMedium,
                        color = AmoledColors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Sleek floating pill bottom navigation bar (6 tabs, icons-only)
        if (current.showInBottomBar) {
            Surface(
                shape = RoundedCornerShape(32.dp),
                color = Color(0xFF121212),
                border = BorderStroke(1.dp, AmoledColors.Border.copy(alpha = 0.9f)),
                shadowElevation = 12.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 14.dp)
                    .fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .height(58.dp)
                        .padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Destination.bottomBarItems.forEach { dest ->
                        val selected = current == dest
                        val bgColor by animateColorAsState(
                            targetValue = if (selected) primary else Color.Transparent,
                            animationSpec = tween(200),
                            label = "navPillBg"
                        )
                        val tint by animateColorAsState(
                            targetValue = if (selected) onPrimary else AmoledColors.TextMuted,
                            animationSpec = tween(200),
                            label = "navPillTint"
                        )
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(bgColor)
                                .clickable {
                                    if (!selected) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        current = dest
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = dest.icon,
                                contentDescription = dest.label,
                                tint = tint,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
