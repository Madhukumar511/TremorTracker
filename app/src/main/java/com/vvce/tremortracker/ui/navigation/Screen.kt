package com.vvce.tremortracker.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.ui.graphics.vector.ImageVector

sealed class Screen(
    val route: String,
    val title: String,
    val icon: ImageVector
) {
    data object Dashboard : Screen("dashboard", "Overview", Icons.Rounded.Home)
    data object GuidedTest : Screen("guided_test", "Assess", Icons.Rounded.PlayArrow)
    data object TremorAi : Screen("tremor_ai", "Tracker AI", Icons.Rounded.AutoAwesome)
    data object History : Screen("history", "History", Icons.Rounded.DateRange)
    data object Progress : Screen("progress", "Diagnostics", Icons.AutoMirrored.Rounded.List)
}
