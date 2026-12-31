package com.poco.opthelper.next.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.poco.opthelper.next.ui.theme.AmoledColors

enum class ControlState(val label: String, val color: Color) {
    APPLIED("APPLIED", AmoledColors.StatusApplied),
    DRIFTED("DRIFTED", AmoledColors.StatusDrifted),
    HAL_OWNED("HAL OWNED", AmoledColors.StatusHalOwned),
    OS_EXEMPT("EXEMPT", AmoledColors.StatusHalOwned),
    UNSUPPORTED("UNSUPPORTED", AmoledColors.StatusUnknown),
    UNKNOWN("UNKNOWN", AmoledColors.StatusUnknown)
}

@Composable
fun AmoledCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = AmoledColors.Card),
        border = BorderStroke(1.dp, AmoledColors.Border)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content
        )
    }
}

@Composable
fun StatusPill(
    state: ControlState,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .background(
                color = state.color.copy(alpha = 0.14f),
                shape = RoundedCornerShape(999.dp)
            )
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = state.label,
            style = MaterialTheme.typography.labelSmall,
            color = state.color,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
fun MetricRow(
    label: String,
    value: String,
    state: ControlState? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = AmoledColors.TextSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                color = AmoledColors.TextPrimary,
                maxLines = 1,
                softWrap = false
            )
            if (state != null) {
                StatusPill(state = state)
            }
        }
    }
}
