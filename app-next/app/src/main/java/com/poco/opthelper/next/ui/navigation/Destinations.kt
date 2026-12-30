package com.poco.opthelper.next.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.ui.graphics.vector.ImageVector

enum class Destination(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val showInBottomBar: Boolean
) {
    Dashboard("dashboard", "Home", Icons.Rounded.Dashboard, true),
    Standby("standby", "Standby", Icons.Rounded.Shield, true),
    Apps("apps", "Apps", Icons.Rounded.Apps, true),
    Tuning("tuning", "Tuning", Icons.Rounded.Tune, true),
    Usage("usage", "Usage", Icons.Rounded.QueryStats, true),
    Maintain("maintain", "Tools", Icons.Rounded.Build, true),
    Audit("audit", "Audit", Icons.Rounded.History, false);

    companion object {
        val bottomBarItems: List<Destination> = entries.filter { it.showInBottomBar }
    }
}
