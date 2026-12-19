package com.vvce.tremortracker.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vvce.tremortracker.TremorTrackerApp
import com.vvce.tremortracker.data.local.entity.TestSessionEntity
import com.vvce.tremortracker.data.model.TestType
import com.vvce.tremortracker.data.model.TremorClassification
import com.vvce.tremortracker.ml.ModelLifecycleState
import com.vvce.tremortracker.ui.components.MetricCard
import com.vvce.tremortracker.ui.theme.ClinicalTeal
import com.vvce.tremortracker.ui.theme.SignalCoral
import com.vvce.tremortracker.ui.theme.SignalEmerald
import com.vvce.tremortracker.ui.theme.TremorTheme
import com.vvce.tremortracker.ui.viewmodel.MainViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ProgressScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier,
    userEmail: String? = null,
    onToggleBackgroundMonitor: (Boolean) -> Unit = {},
    onSignOut: () -> Unit = {}
) {
    val colors = TremorTheme.colors
    val app = LocalContext.current.applicationContext as TremorTrackerApp
    val shareAiHistory by app.aiPrivacyPreferences.shareHistoryEnabled.collectAsState()
    val isDarkMode by app.themePreferences.isDarkMode.collectAsState()
    val bgMonitorEnabled by app.backgroundMonitorPreferences.isEnabled.collectAsState()
    val bgMonitorStatus by app.backgroundMonitorPreferences.statusText.collectAsState()
    val totalCount by viewModel.sessionCount.collectAsState()
    val allSessions by viewModel.allSessions.collectAsState()
    val sensorStatus by viewModel.sensorStatus.collectAsState()

    var showClearConfirmDialog by remember { mutableStateOf(false) }
    var showSignOutDialog by remember { mutableStateOf(false) }
    var showInfoDetails by remember { mutableStateOf(false) }
    var showTechnicalControls by remember { mutableStateOf(false) }

    val peakFreqs = remember(allSessions) {
        allSessions.mapNotNull { s -> s.dominantFrequencyHz?.takeIf { it.isFinite() && it > 0f } }
    }
    val avgPeakHz = if (peakFreqs.isNotEmpty()) peakFreqs.average().toFloat() else null
    val rhythmicCount = remember(allSessions) {
        allSessions.count { it.classification == TremorClassification.RHYTHMIC_MOTION }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header prioritizing user tracking & saved assessment records
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                    Text(
                        text = "SAVED ASSESSMENT RECORDS",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.brandBlue,
                        letterSpacing = 1.2.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Diagnostics",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                }

                IconButton(
                    onClick = { showInfoDetails = !showInfoDetails },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = "About diagnostics data",
                        tint = colors.brandBlue,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        item {
            AnimatedVisibility(visible = showInfoDetails) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceElevated)
                        .border(1.dp, colors.brandBlue.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                ) {
                    Text(
                        text = "Shows a summary of your saved tests stored on this phone and synced to your private Supabase account. This app does not provide a medical diagnosis.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        lineHeight = 17.sp
                    )
                }
            }
        }

        // User Longitudinal Summary KPIs from Room DB
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricCard(
                    title = "Total Trials",
                    value = totalCount.toString(),
                    subtitle = "Saved Records",
                    modifier = Modifier.weight(1f)
                )
                MetricCard(
                    title = "Avg Peak Hz",
                    value = avgPeakHz?.let { String.format(Locale.US, "%.1f", it) } ?: "--",
                    unit = if (avgPeakHz != null) "Hz" else "",
                    subtitle = "Across Trials",
                    accentColor = colors.brandBlue,
                    modifier = Modifier.weight(1f)
                )
                MetricCard(
                    title = "Rhythmic 3–8",
                    value = rhythmicCount.toString(),
                    subtitle = "DSP Flagged",
                    accentColor = if (rhythmicCount > 0) SignalCoral else ClinicalTeal,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Protocol Summary Breakdown (Real Room DB Data)
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.surface)
                    .border(1.dp, colors.border, RoundedCornerShape(16.dp))
                    .padding(16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "PROTOCOL SUMMARY",
                            style = MaterialTheme.typography.labelSmall,
                            color = ClinicalTeal,
                            letterSpacing = 1.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "$totalCount total",
                            fontSize = 11.sp,
                            color = colors.textMuted
                        )
                    }

                    ProtocolBreakdownRow(
                        title = "Resting Trials",
                        sessions = allSessions.filter { it.testType == TestType.RESTING },
                        totalCount = totalCount,
                        accent = ClinicalTeal
                    )
                    ProtocolBreakdownRow(
                        title = "Postural Trials",
                        sessions = allSessions.filter { it.testType == TestType.POSTURAL },
                        totalCount = totalCount,
                        accent = SignalCoral
                    )
                    ProtocolBreakdownRow(
                        title = "Daily Monitor",
                        sessions = allSessions.filter { it.testType == TestType.CONTINUOUS_MONITOR },
                        totalCount = totalCount,
                        accent = colors.brandBlue
                    )
                }
            }
        }

        // Saved Tracking & Assessment Records from Room DB
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.surface)
                    .border(1.dp, colors.border, RoundedCornerShape(16.dp))
                    .padding(16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "RECENT ASSESSMENT RECORDS",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.brandBlue,
                        letterSpacing = 1.sp,
                        fontWeight = FontWeight.Bold
                    )

                    if (allSessions.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.surfaceInset)
                                .padding(14.dp)
                        ) {
                            Text(
                                text = "No saved assessment records in local storage yet. Complete a guided trial to record your tracking history.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textMuted,
                                lineHeight = 17.sp
                            )
                        }
                    } else {
                        allSessions.take(8).forEach { session ->
                            DiagnosticRecordRow(
                                session = session,
                                onClick = { viewModel.openSessionDetail(session) }
                            )
                        }
                    }
                }
            }
        }

        // Separate Technical Status & Database Management (Collapsed by default)
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.surface)
                    .border(1.dp, colors.border, RoundedCornerShape(14.dp))
                    .padding(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showTechnicalControls = !showTechnicalControls },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Device, Storage & Data Controls",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textPrimary
                            )
                            Text(
                                text = "Local Room database & hardware info",
                                fontSize = 11.sp,
                                color = colors.textMuted
                            )
                        }
                        Icon(
                            imageVector = if (showTechnicalControls) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = "Toggle technical details",
                            tint = colors.textMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    AnimatedVisibility(visible = showTechnicalControls) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            HorizontalDivider(color = colors.border, thickness = 1.dp)

                            val accelText = sensorStatus.accelerometerInfo?.name ?: if (sensorStatus.hasAccelerometer) "Present" else "Not available"
                            val gyroText = sensorStatus.gyroscopeInfo?.name ?: if (sensorStatus.hasGyroscope) "Present" else "Not available"
                            val modelText = when (val st = viewModel.modelLifecycleState) {
                                is ModelLifecycleState.Ready -> st.modelDescription
                                is ModelLifecycleState.ModelFileNotFound -> "Model asset not found"
                                is ModelLifecycleState.SchemaMismatch -> "Schema mismatch: ${st.reason}"
                                is ModelLifecycleState.InitializationError -> "Init error: ${st.message}"
                                is ModelLifecycleState.Uninitialized -> "Uninitialized"
                            }

                            Text(
                                text = "Accelerometer: $accelText",
                                fontSize = 11.sp,
                                color = colors.textMuted
                            )
                            Text(
                                text = "Gyroscope: $gyroText",
                                fontSize = 11.sp,
                                color = colors.textMuted
                            )
                            Text(
                                text = "On-Device Model: $modelText",
                                fontSize = 11.sp,
                                color = colors.textMuted
                            )
                            Text(
                                text = "Storage: Local SQLite (Room) + private Supabase sync.",
                                fontSize = 11.sp,
                                color = colors.textMuted
                            )

                            if (totalCount > 0) {
                                HorizontalDivider(color = colors.border, thickness = 1.dp)

                // Background Duty-Cycled Monitor Toggle (2 min scan every 10 min)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            tint = if (bgMonitorEnabled) colors.brandBlue else colors.textMuted,
                            modifier = Modifier.size(18.dp)
                        )
                        Column {
                            Text(
                                text = "Background Tremor Monitor",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = bgMonitorStatus,
                                fontSize = 11.sp,
                                color = colors.textMuted
                            )
                        }
                    }
                    Switch(
                        checked = bgMonitorEnabled,
                        onCheckedChange = onToggleBackgroundMonitor,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = colors.brandBlue,
                            uncheckedThumbColor = colors.textMuted,
                            uncheckedTrackColor = colors.border
                        )
                    )
                }

                OutlinedButton(
                                    onClick = { showClearConfirmDialog = true },
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = null,
                                        tint = SignalCoral,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text("Clear All Saved Sessions ($totalCount)", color = SignalCoral, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Account, Theme & Sign Out Section at bottom of Diagnostics
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.surface)
                    .border(1.dp, colors.border, RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "SETTINGS & ACCOUNT",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.brandBlue,
                    letterSpacing = 1.2.sp,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = null,
                        tint = ClinicalTeal,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = userEmail ?: "Signed in",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Synced with Supabase cloud storage",
                            fontSize = 11.sp,
                            color = colors.textMuted
                        )
                    }
                }

                HorizontalDivider(color = colors.border, thickness = 1.dp)

                // Light / Dark Mode Switch
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DarkMode,
                            contentDescription = null,
                            tint = if (isDarkMode) colors.brandBlue else colors.textMuted,
                            modifier = Modifier.size(18.dp)
                        )
                        Column {
                            Text(
                                text = "Dark Mode",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (isDarkMode) "Dark clinical theme active" else "Light clinical theme active",
                                fontSize = 11.sp,
                                color = colors.textMuted
                            )
                        }
                    }
                    Switch(
                        checked = isDarkMode,
                        onCheckedChange = { app.themePreferences.setDarkMode(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = colors.brandBlue,
                            uncheckedThumbColor = colors.textMuted,
                            uncheckedTrackColor = colors.border
                        )
                    )
                }

                HorizontalDivider(color = colors.border, thickness = 1.dp)

                // Tracker AI Data Sharing Toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = if (shareAiHistory) SignalEmerald else colors.textMuted,
                            modifier = Modifier.size(18.dp)
                        )
                        Column {
                            Text(
                                text = "Share history with Tracker AI",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (shareAiHistory) {
                                    "Allowed — AI reads your saved cloud sessions"
                                } else {
                                    "Private — AI answers general questions only"
                                },
                                fontSize = 11.sp,
                                color = colors.textMuted
                            )
                        }
                    }
                    Switch(
                        checked = shareAiHistory,
                        onCheckedChange = { app.aiPrivacyPreferences.setShareHistory(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = SignalEmerald,
                            uncheckedThumbColor = colors.textMuted,
                            uncheckedTrackColor = colors.border
                        )
                    )
                }

                HorizontalDivider(color = colors.border, thickness = 1.dp)

                // Background Duty-Cycled Monitor Toggle (2 min scan every 10 min)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            tint = if (bgMonitorEnabled) colors.brandBlue else colors.textMuted,
                            modifier = Modifier.size(18.dp)
                        )
                        Column {
                            Text(
                                text = "Background Tremor Monitor",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = bgMonitorStatus,
                                fontSize = 11.sp,
                                color = colors.textMuted
                            )
                        }
                    }
                    Switch(
                        checked = bgMonitorEnabled,
                        onCheckedChange = onToggleBackgroundMonitor,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = colors.brandBlue,
                            uncheckedThumbColor = colors.textMuted,
                            uncheckedTrackColor = colors.border
                        )
                    )
                }

                OutlinedButton(
                    onClick = { showSignOutDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = colors.surfaceInset,
                        contentColor = SignalCoral
                    )
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Logout,
                        contentDescription = null,
                        tint = SignalCoral,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("Sign Out", color = SignalCoral, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
            }
        }
    }

    if (showSignOutDialog) {
        AlertDialog(
            onDismissRequest = { showSignOutDialog = false },
            containerColor = colors.surface,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary,
            title = { Text("Sign Out") },
            text = {
                Text(
                    text = if (!userEmail.isNullOrBlank()) {
                        "Signed in as $userEmail.\n\nAre you sure you want to sign out?"
                    } else {
                        "Are you sure you want to sign out?"
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSignOutDialog = false
                        onSignOut()
                    }
                ) {
                    Text("Sign Out", color = SignalCoral, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutDialog = false }) {
                    Text("Cancel", color = colors.textMuted)
                }
            }
        )
    }

    if (showClearConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showClearConfirmDialog = false },
            title = { Text("Clear All Sessions?") },
            text = { Text("This will permanently delete all $totalCount recorded sessions and raw sensor frames from the local device database.") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.clearAllSessions()
                        showClearConfirmDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SignalCoral)
                ) {
                    Text("Clear All")
                }
            },
            dismissButton = {
                HorizontalDivider(color = colors.border, thickness = 1.dp)

                // Background Duty-Cycled Monitor Toggle (2 min scan every 10 min)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            tint = if (bgMonitorEnabled) colors.brandBlue else colors.textMuted,
                            modifier = Modifier.size(18.dp)
                        )
                        Column {
                            Text(
                                text = "Background Tremor Monitor",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = bgMonitorStatus,
                                fontSize = 11.sp,
                                color = colors.textMuted
                            )
                        }
                    }
                    Switch(
                        checked = bgMonitorEnabled,
                        onCheckedChange = onToggleBackgroundMonitor,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = colors.brandBlue,
                            uncheckedThumbColor = colors.textMuted,
                            uncheckedTrackColor = colors.border
                        )
                    )
                }

                OutlinedButton(onClick = { showClearConfirmDialog = false }) {
                    Text("Cancel")
                }
            },
            containerColor = colors.surface
        )
    }
}

@Composable
private fun ProtocolBreakdownRow(
    title: String,
    sessions: List<TestSessionEntity>,
    totalCount: Int,
    accent: Color
) {
    val colors = TremorTheme.colors
    val count = sessions.size
    val fraction = if (totalCount > 0) (count.toFloat() / totalCount).coerceIn(0f, 1f) else 0f
    val peaks = sessions.mapNotNull { it.dominantFrequencyHz?.takeIf { f -> f.isFinite() && f > 0f } }
    val avgPeak = if (peaks.isNotEmpty()) String.format(Locale.US, "%.1f Hz avg", peaks.average()) else "--"

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = title, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary, fontWeight = FontWeight.Medium)
            Text(text = "$count trials • $avgPeak", fontSize = 11.sp, color = colors.textMuted)
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(colors.surfaceInset)
        ) {
            if (fraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(accent)
                )
            }
        }
    }
}

@Composable
private fun DiagnosticRecordRow(
    session: TestSessionEntity,
    onClick: () -> Unit
) {
    val colors = TremorTheme.colors
    val timeText = remember(session.timestamp) {
        SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(session.timestamp))
    }
    val peakText = session.dominantFrequencyHz?.takeIf { it.isFinite() && it > 0f }
        ?.let { String.format(Locale.US, "%.1f Hz", it) } ?: "--"
    val powerText = session.tremorBandPower?.takeIf { it.isFinite() && it >= 0f }
        ?.let { String.format(Locale.US, "%.3g (m/s²)²", it) } ?: "--"

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.surfaceInset)
            .border(1.dp, colors.border, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(10.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = session.testType.displayName,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
                Text(
                    text = timeText,
                    fontSize = 10.sp,
                    color = colors.textMuted
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = session.classification?.title ?: "DSP unavailable",
                    fontSize = 11.sp,
                    color = colors.textSecondary
                )
                Text(
                    text = "$peakText • $powerText",
                    fontSize = 11.sp,
                    color = colors.brandBlue,
                    fontWeight = FontWeight.Medium
                )
            }

            session.mlPredictedLabel?.let { mlLabel ->
                val isElevated = (session.mlElevatedProbability ?: 0f) >= 0.5f
                val probPct = session.mlElevatedProbability?.let { String.format(Locale.US, "%.0f%%", it * 100f) } ?: "--"
                Text(
                    text = "Cohort Model: $mlLabel ($probPct elevated prob)",
                    fontSize = 10.sp,
                    color = if (isElevated) SignalCoral else SignalEmerald
                )
            }

            if (session.notes.isNotBlank()) {
                Text(
                    text = "Note: ${session.notes}",
                    fontSize = 10.sp,
                    color = colors.textMuted
                )
            }
        }
    }
}
