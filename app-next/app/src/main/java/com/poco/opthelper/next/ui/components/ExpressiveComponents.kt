package com.poco.opthelper.next.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.poco.opthelper.next.core.screentime.HourlyBucket
import com.poco.opthelper.next.ui.theme.AccentOption
import com.poco.opthelper.next.ui.theme.AmoledColors
import kotlin.math.roundToInt

/**
 * Material 3 Expressive-inspired pill switch:
 * - Spring thumb morph (16dp OFF -> 24dp ON)
 * - Inner Check / Close glyph inside thumb
 * - Live AMOLED accent color + crisp haptic feedback
 */
@Composable
fun ExpressiveSwitch(
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary

    val trackColor by animateColorAsState(
        targetValue = if (checked) accent else Color(0xFF1A1A1E),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "trackColor"
    )
    val borderColor by animateColorAsState(
        targetValue = if (checked) accent else AmoledColors.BorderAccent,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "borderColor"
    )
    val thumbColor by animateColorAsState(
        targetValue = if (checked) onAccent else Color(0xFF9A9AA0),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "thumbColor"
    )
    val thumbSize by animateDpAsState(
        targetValue = if (checked) 24.dp else 16.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "thumbSize"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 24.dp else 7.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "thumbOffset"
    )

    Box(
        modifier = Modifier
            .width(52.dp)
            .height(32.dp)
            .clip(CircleShape)
            .background(if (enabled) trackColor else trackColor.copy(alpha = 0.45f))
            .border(1.5.dp, if (enabled) borderColor else borderColor.copy(alpha = 0.45f), CircleShape)
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCheckedChange(!checked)
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(thumbSize)
                .clip(CircleShape)
                .background(thumbColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (checked) Icons.Rounded.Check else Icons.Rounded.Close,
                contentDescription = null,
                tint = if (checked) accent else Color(0xFF1A1A1E),
                modifier = Modifier.size(if (checked) 15.dp else 10.dp)
            )
        }
    }
}

@Composable
fun SwitchRow(
    label: String,
    checked: Boolean?,
    subtitle: String? = null,
    enabled: Boolean = true,
    onToggle: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium, color = AmoledColors.TextPrimary)
            if (!subtitle.isNullOrBlank()) {
                Text(text = subtitle, style = MaterialTheme.typography.labelSmall)
            }
        }
        ExpressiveSwitch(
            checked = checked == true,
            enabled = enabled && checked != null,
            onCheckedChange = onToggle
        )
    }
}

@Composable
fun AnimatedAmoledCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            ),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = AmoledColors.Card),
        border = BorderStroke(1.dp, AmoledColors.Border)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content
        )
    }
}

@Composable
fun AccentPickerRow(
    selected: AccentOption,
    onSelect: (AccentOption) -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val rows = AccentOption.entries.chunked(4)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                rowItems.forEach { option ->
                    val isSelected = option == selected
                    val ringColor = if (isSelected) Color(option.argbHex) else AmoledColors.Border
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(option)
                            }
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .border(if (isSelected) 2.dp else 1.dp, ringColor, CircleShape)
                                .padding(4.dp)
                                .clip(CircleShape)
                                .background(Color(option.argbHex)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = option.displayName,
                                    tint = Color.Black,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                        Text(
                            text = option.displayName.split(" ").last(),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSelected) Color(option.argbHex) else AmoledColors.TextMuted,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun HourlyBandChart(
    buckets: List<HourlyBucket>,
    selectedHour: Int?,
    onSelectHour: (Int) -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    val haptics = LocalHapticFeedback.current

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(92.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            buckets.forEach { bucket ->
                val targetFrac = if (bucket.durationMs > 0L) bucket.barFraction.coerceAtLeast(0.08f) else 0.03f
                val animFrac by animateFloatAsState(
                    targetValue = targetFrac,
                    animationSpec = tween(durationMillis = 360),
                    label = "bar_${bucket.hour}"
                )
                val isSel = selectedHour == bucket.hour
                val barColor = when {
                    isSel -> accent
                    bucket.durationMs <= 0L -> Color(0xFF1A1A1E)
                    else -> accent.copy(alpha = 0.55f)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectHour(bucket.hour)
                        },
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(animFrac)
                            .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                            .background(barColor)
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            listOf("00", "06", "12", "18", "23").forEach { lbl ->
                Text(text = lbl, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
fun PreviewSliderRow(
    label: String,
    currentValue: Int?,
    range: IntRange,
    stepSize: Int = 1,
    defaultOem: Int,
    onApply: (Int) -> Unit
) {
    val startVal = (currentValue ?: defaultOem).coerceIn(range.first, range.last)
    var preview by remember(currentValue) { mutableFloatStateOf(startVal.toFloat()) }
    val previewInt = ((preview / stepSize).roundToInt() * stepSize).coerceIn(range.first, range.last)
    val accent = MaterialTheme.colorScheme.primary

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium, color = AmoledColors.TextPrimary)
            Text(
                text = "cur: ${currentValue ?: "-"}  →  $previewInt",
                style = MaterialTheme.typography.labelSmall,
                color = if (previewInt != currentValue) accent else AmoledColors.TextMuted
            )
        }
        Slider(
            value = preview,
            onValueChange = { preview = it },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = Color(0xFF1F1F24)
            )
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { onApply(previewInt) },
                enabled = previewInt != currentValue,
                border = BorderStroke(1.dp, if (previewInt != currentValue) accent else AmoledColors.Border),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = accent)
            ) {
                Text("Apply $previewInt")
            }
            OutlinedButton(
                onClick = {
                    preview = defaultOem.toFloat()
                    onApply(defaultOem)
                },
                border = BorderStroke(1.dp, AmoledColors.Border),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = AmoledColors.TextSecondary)
            ) {
                Text("OEM ($defaultOem)")
            }
        }
    }
}
