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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vvce.tremortracker.data.local.entity.TestSessionEntity
import com.vvce.tremortracker.data.model.TestType
import com.vvce.tremortracker.ui.theme.ClinicalTeal
import com.vvce.tremortracker.ui.theme.ClinicalTealLight
import com.vvce.tremortracker.ui.theme.ElectricCyan
import com.vvce.tremortracker.ui.theme.SignalCoral
import com.vvce.tremortracker.ui.theme.SignalEmerald
import com.vvce.tremortracker.ui.theme.Slate200
import com.vvce.tremortracker.ui.theme.Slate400
import com.vvce.tremortracker.ui.theme.Slate800
import com.vvce.tremortracker.ui.theme.Slate900
import com.vvce.tremortracker.ui.theme.Slate950
import com.vvce.tremortracker.ui.viewmodel.MainViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val allSessions by viewModel.allSessions.collectAsState()
    var filterType by remember { mutableStateOf<TestType?>(null) }
    var sessionToDelete by remember { mutableStateOf<TestSessionEntity?>(null) }

    val filteredSessions = if (filterType == null) {
        allSessions
    } else {
        allSessions.filter { it.testType == filterType }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "SESSION ARCHIVE",
                    style = MaterialTheme.typography.labelSmall,
                    color = ElectricCyan,
                    letterSpacing = 1.2.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Assessment History",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
        }

        // Horizontally scrollable filter chips (prevents wrapping on narrow screens)
        item {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    HistoryFilterChip(
                        label = "All (${allSessions.size})",
                        isSelected = filterType == null,
                        onClick = { filterType = null }
                    )
                }
                item {
                    HistoryFilterChip(
                        label = "Resting (${allSessions.count { it.testType == TestType.RESTING }})",
                        isSelected = filterType == TestType.RESTING,
                        onClick = { filterType = TestType.RESTING }
                    )
                }
                item {
                    HistoryFilterChip(
                        label = "Postural (${allSessions.count { it.testType == TestType.POSTURAL }})",
                        isSelected = filterType == TestType.POSTURAL,
                        onClick = { filterType = TestType.POSTURAL }
                    )
                }
                item {
                    HistoryFilterChip(
                        label = "Daily (${allSessions.count { it.testType == TestType.CONTINUOUS_MONITOR }})",
                        isSelected = filterType == TestType.CONTINUOUS_MONITOR,
                        onClick = { filterType = TestType.CONTINUOUS_MONITOR }
                    )
                }
            }
        }

        if (filteredSessions.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Slate900)
                        .border(1.dp, Slate800, RoundedCornerShape(16.dp))
                        .padding(vertical = 44.dp, horizontal = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Default.DateRange,
                            contentDescription = null,
                            tint = Slate400,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = "No recorded sessions found",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Slate200
                        )
                        Text(
                            text = "Completed trials saved to Room will appear here for inspection.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Slate400
                        )
                    }
                }
            }
        } else {
            items(filteredSessions, key = { it.id }) { session ->
                SessionCard(
                    session = session,
                    onInspectRequest = { viewModel.openSessionDetail(session) },
                    onDeleteRequest = { sessionToDelete = session }
                )
            }
        }
    }

    // Delete Confirmation Dialog
    sessionToDelete?.let { session ->
        AlertDialog(
            onDismissRequest = { sessionToDelete = null },
            title = { Text("Delete Assessment Record?") },
            text = { Text("Are you sure you want to permanently delete this ${session.testType.displayName} trial from local storage?") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteSession(session.id)
                        sessionToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SignalCoral)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { sessionToDelete = null }) {
                    Text("Cancel")
                }
            },
            containerColor = Slate900
        )
    }
}

@Composable
private fun HistoryFilterChip(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (isSelected) ClinicalTeal else Slate900)
            .border(1.dp, if (isSelected) ClinicalTealLight else Slate800, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp)
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            color = if (isSelected) Color.White else Slate200
        )
    }
}

@Composable
private fun SessionCard(
    session: TestSessionEntity,
    onInspectRequest: () -> Unit,
    onDeleteRequest: () -> Unit
) {
    var isExpanded by remember { mutableStateOf(false) }
    val dateFormat = SimpleDateFormat("MMM d, yyyy • HH:mm", Locale.getDefault())
    val formattedDate = dateFormat.format(Date(session.timestamp))

    val badgeColor = when (session.testType) {
        TestType.RESTING -> ClinicalTealLight
        TestType.POSTURAL -> SignalCoral
        TestType.CONTINUOUS_MONITOR -> ElectricCyan
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Slate900)
            .border(1.dp, Slate800, RoundedCornerShape(16.dp))
            .clickable { isExpanded = !isExpanded }
            .padding(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // Header Row: Protocol, Duration, Cohort Outcome Badge & Delete
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = session.testType.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(badgeColor.copy(alpha = 0.16f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "${session.durationSeconds}s",
                            fontSize = 10.sp,
                            color = badgeColor,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                IconButton(
                    onClick = onDeleteRequest,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "Delete",
                        tint = Slate400,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = formattedDate,
                    style = MaterialTheme.typography.labelSmall,
                    color = Slate400
                )
                Text(
                    text = session.classification?.title ?: "DSP pending",
                    style = MaterialTheme.typography.labelSmall,
                    color = Slate200,
                    fontWeight = FontWeight.Medium
                )
            }

            // Primary Metrics Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Slate950)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                SessionStatCol(
                    label = "PEAK HZ",
                    value = session.dominantFrequencyHz?.takeIf { it.isFinite() && it > 0f }
                        ?.let { String.format(Locale.US, "%.1f Hz", it) } ?: "--",
                    valueColor = ElectricCyan
                )
                SessionStatCol(
                    label = "BAND POWER",
                    value = session.tremorBandPower?.takeIf { it.isFinite() && it >= 0f }
                        ?.let { String.format(Locale.US, "%.3g", it) } ?: "--",
                    valueColor = ClinicalTealLight
                )
                SessionStatCol(
                    label = "SAMPLES",
                    value = "${session.sampleCount}",
                    valueColor = Slate200
                )
                SessionStatCol(
                    label = "RATE",
                    value = String.format(Locale.US, "%.0f Hz", session.effectiveSamplingRateHz),
                    valueColor = Slate200
                )
            }

            // Expanded detail section
            AnimatedVisibility(visible = isExpanded) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HorizontalDivider(color = Slate800, thickness = 1.dp)

                    session.mlPredictedLabel?.let { mlLabel ->
                        val isElevated = (session.mlElevatedProbability ?: 0f) >= 0.5f
                        val mlColor = if (isElevated) SignalCoral else SignalEmerald
                        val probStr = session.mlElevatedProbability?.let {
                            String.format(Locale.US, "%.1f%% elevated prob", it * 100f)
                        } ?: ""
                        val winStr = if (session.mlWindowCount != null && session.mlElevatedWindowCount != null) {
                            " • ${session.mlElevatedWindowCount}/${session.mlWindowCount} windows"
                        } else ""
                        Text(
                            text = "Cohort Model (ONNX): $mlLabel ($probStr$winStr)",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = mlColor
                        )
                    }

                    val kinematicParts = buildList {
                        session.rmsAcceleration?.takeIf { it.isFinite() }?.let {
                            add(String.format(Locale.US, "RMS: %.2f m/s²", it))
                        }
                        session.jerk?.takeIf { it.isFinite() }?.let {
                            add(String.format(Locale.US, "Jerk: %.2f m/s³", it))
                        }
                        session.spectralEntropy?.takeIf { it.isFinite() }?.let {
                            add(String.format(Locale.US, "Entropy: %.2f", it))
                        }
                    }
                    if (kinematicParts.isNotEmpty()) {
                        Text(
                            text = kinematicParts.joinToString("  •  "),
                            fontSize = 11.sp,
                            color = Slate200
                        )
                    }

                    if (session.spikeCount != null) {
                        val burdenText = session.tremorBurdenPercent?.let {
                            String.format(Locale.US, " (%.0f%% share)", it)
                        } ?: ""
                        Text(
                            text = "DSP Episodes: ${session.spikeCount} reported$burdenText",
                            fontSize = 11.sp,
                            color = Slate400
                        )
                    }

                    Text(
                        text = "Hardware: ${if (session.hasGyroscopeData) "Gyroscope + Accelerometer Paired" else "Accelerometer Only"} • Pipeline: ${session.processingStatus}",
                        fontSize = 11.sp,
                        color = Slate400
                    )

                    if (session.notes.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Slate950)
                                .padding(10.dp)
                        ) {
                            Text(
                                text = "Notes: ${session.notes}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Slate200
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onInspectRequest,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = "Inspect Signal Replay & Export CSV",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = ElectricCyan
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionStatCol(
    label: String,
    value: String,
    valueColor: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Slate400, letterSpacing = 0.5.sp)
        Text(value, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = valueColor)
    }
}
