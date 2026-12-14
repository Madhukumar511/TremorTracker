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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vvce.tremortracker.data.local.entity.TestSessionEntity
import com.vvce.tremortracker.data.model.TestType
import com.vvce.tremortracker.sensor.SensorStatus
import com.vvce.tremortracker.ui.components.LiveWaveformCanvas
import com.vvce.tremortracker.ui.components.MetricCard
import com.vvce.tremortracker.ui.components.SessionTrendChart
import com.vvce.tremortracker.ui.theme.ClinicalTeal
import com.vvce.tremortracker.ui.theme.ClinicalTealLight
import com.vvce.tremortracker.ui.theme.ElectricCyan
import com.vvce.tremortracker.ui.theme.SignalCoral
import com.vvce.tremortracker.ui.theme.SignalEmerald
import com.vvce.tremortracker.ui.theme.Slate200
import com.vvce.tremortracker.ui.theme.Slate400
import com.vvce.tremortracker.ui.theme.Slate800
import com.vvce.tremortracker.ui.theme.Slate850
import com.vvce.tremortracker.ui.theme.Slate900
import com.vvce.tremortracker.ui.theme.Slate950
import com.vvce.tremortracker.ui.viewmodel.MainViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DashboardScreen(
    viewModel: MainViewModel,
    onNavigateToTest: () -> Unit,
    modifier: Modifier = Modifier
) {
    val latestSession by viewModel.latestSession.collectAsState()
    val allSessions by viewModel.allSessions.collectAsState()
    val sessionCount by viewModel.sessionCount.collectAsState()
    var showOverviewInfo by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Editorial Header + Info Affordance
        item {
            HeaderSection(
                viewModel = viewModel,
                onToggleInfo = { showOverviewInfo = !showOverviewInfo }
            )
        }

        // Concise Info Drawer (Non-diagnostic & pipeline context tucked behind (i))
        item {
            AnimatedVisibility(visible = showOverviewInfo) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Slate850)
                        .border(1.dp, ElectricCyan.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                ) {
                    Text(
                        text = "Tracks hand steadiness using your phone's motion sensors. Shows movement rhythm and trends for personal tracking — not a medical diagnosis.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Slate200,
                        lineHeight = 18.sp
                    )
                }
            }
        }

        // Quick-Start Guided Trials
        item {
            ProtocolSelectionCards(
                onSelectAndStart = { protocol ->
                    viewModel.selectProtocol(protocol)
                    onNavigateToTest()
                }
            )
        }

        // Hero Graph 1: Longitudinal 3-8 Hz Band Power Trend
        item {
            SessionTrendChart(
                sessions = allSessions,
                onStartAssessment = onNavigateToTest
            )
        }

        // Latest Saved Assessment Card
        item {
            LatestAssessmentCard(
                session = latestSession,
                onInspect = { session -> viewModel.openSessionDetail(session) }
            )
        }

        // Hero Graph 2: Real-Time Tri-Axial IMU Waveform (scoped collection avoids recomposing whole screen)
        item {
            LiveWaveformSection(viewModel = viewModel)
        }

        // Longitudinal Metrics Summary from Room DB
        item {
            MetricsRow(
                sessionCount = sessionCount,
                allSessions = allSessions,
                latestSession = latestSession
            )
        }
    }
}

@Composable
private fun LiveWaveformSection(viewModel: MainViewModel) {
    val liveWaveformSamples by viewModel.liveWaveformSamples.collectAsState()
    LiveWaveformCanvas(samples = liveWaveformSamples)
}

@Composable
private fun HeaderSection(
    viewModel: MainViewModel,
    onToggleInfo: () -> Unit
) {
    val sensorStatus by viewModel.sensorStatus.collectAsState()
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
            Text(
                text = "PERSONAL MOTION TRACKING",
                style = MaterialTheme.typography.labelSmall,
                color = ElectricCyan,
                letterSpacing = 1.4.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Motor Monitor",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Active sensor status chip
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (sensorStatus.isSampling) Color(0xFF064E3B).copy(alpha = 0.7f) else Slate850)
                    .border(
                        1.dp,
                        if (sensorStatus.isSampling) SignalEmerald.copy(alpha = 0.6f) else Slate800,
                        RoundedCornerShape(20.dp)
                    )
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (sensorStatus.isSampling) SignalEmerald else Slate400)
                    )
                    Text(
                        text = if (sensorStatus.isSampling && sensorStatus.currentSamplingRateHz > 0f) {
                            String.format(Locale.US, "%.0f Hz IMU", sensorStatus.currentSamplingRateHz)
                        } else if (sensorStatus.isSampling) {
                            "IMU Live"
                        } else {
                            "IMU Standby"
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (sensorStatus.isSampling) SignalEmerald else Slate400
                    )
                }
            }

            IconButton(
                onClick = onToggleInfo,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = "About TremorTracker",
                    tint = ElectricCyan,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun ProtocolSelectionCards(onSelectAndStart: (TestType) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "GUIDED ASSESSMENT",
            style = MaterialTheme.typography.labelSmall,
            color = Slate400,
            letterSpacing = 1.2.sp,
            fontWeight = FontWeight.Bold
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            QuickProtocolCard(
                title = "Resting",
                duration = "15s",
                description = "Palm flat on thigh or lap.",
                cta = "Start Resting",
                accent = ClinicalTealLight,
                onClick = { onSelectAndStart(TestType.RESTING) },
                modifier = Modifier.weight(1f)
            )

            QuickProtocolCard(
                title = "Postural",
                duration = "15s",
                description = "Arm held outstretched steady.",
                cta = "Start Postural",
                accent = SignalCoral,
                onClick = { onSelectAndStart(TestType.POSTURAL) },
                modifier = Modifier.weight(1f)
            )
        }

        // Daily Continuous Spike Monitor Banner
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(Slate900, Slate850)
                    )
                )
                .border(1.dp, ElectricCyan.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                .clickable { onSelectAndStart(TestType.CONTINUOUS_MONITOR) }
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Daily Monitor",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(ElectricCyan.copy(alpha = 0.16f))
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "60s • Artifact Filter",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = ElectricCyan
                            )
                        }
                    }
                    Text(
                        text = "60s continuous capture separating rhythmic 3–8 Hz bursts from gross motion.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Slate400,
                        lineHeight = 16.sp
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(ElectricCyan.copy(alpha = 0.16f))
                        .border(1.dp, ElectricCyan.copy(alpha = 0.45f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Start Daily Monitor",
                        tint = ElectricCyan,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickProtocolCard(
    title: String,
    duration: String,
    description: String,
    cta: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Slate900)
            .border(1.dp, accent.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(accent.copy(alpha = 0.16f))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = duration,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = accent
                    )
                }
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = Slate400,
                fontSize = 11.sp,
                lineHeight = 15.sp
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = cta,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = accent
                )
            }
        }
    }
}

@Composable
private fun LatestAssessmentCard(
    session: TestSessionEntity?,
    onInspect: (TestSessionEntity) -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Slate900)
            .border(1.dp, Slate800, RoundedCornerShape(16.dp))
            .then(if (session != null) Modifier.clickable { onInspect(session) } else Modifier)
            .padding(16.dp)
    ) {
        if (session == null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "LATEST ASSESSMENT",
                    style = MaterialTheme.typography.labelSmall,
                    color = Slate400,
                    letterSpacing = 1.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "No assessments recorded yet",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Slate200
                )
                Text(
                    text = "Tap Resting, Postural, or Daily Monitor above to record your first session.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Slate400
                )
            }
        } else {
            val timeFormatted = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
                .format(Date(session.timestamp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "LATEST ASSESSMENT",
                        style = MaterialTheme.typography.labelSmall,
                        color = ClinicalTealLight,
                        letterSpacing = 1.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = timeFormatted,
                        style = MaterialTheme.typography.labelSmall,
                        color = Slate400
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = session.testType.displayName,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = session.classification?.title ?: "DSP rule unavailable",
                            style = MaterialTheme.typography.bodySmall,
                            color = Slate400
                        )
                    }

                    session.mlPredictedLabel?.let { mlLabel ->
                        val isElevated = (session.mlElevatedProbability ?: 0f) >= 0.5f
                        val mlColor = if (isElevated) SignalCoral else SignalEmerald
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(mlColor.copy(alpha = 0.14f))
                                .border(1.dp, mlColor.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = mlLabel,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = mlColor
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Slate950)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    LatestStat(
                        label = "PEAK HZ",
                        value = session.dominantFrequencyHz
                            ?.takeIf { it.isFinite() && it > 0f }
                            ?.let { String.format(Locale.US, "%.1f Hz", it) }
                            ?: "Unavailable",
                        color = ElectricCyan
                    )
                    LatestStat(
                        label = "3–8 HZ POWER",
                        value = session.tremorBandPower
                            ?.takeIf { it.isFinite() && it >= 0f }
                            ?.let { String.format(Locale.US, "%.3g", it) }
                            ?: "Unavailable",
                        color = ClinicalTealLight
                    )
                    LatestStat(
                        label = "CAPTURE",
                        value = String.format(Locale.US, "%d @ %.0fHz", session.sampleCount, session.effectiveSamplingRateHz),
                        color = Slate200
                    )
                }

                Text(
                    text = "Tap card to inspect PSD replay & export CSV →",
                    fontSize = 11.sp,
                    color = ElectricCyan,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

@Composable
private fun LatestStat(
    label: String,
    value: String,
    color: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Slate400, letterSpacing = 0.5.sp)
        Text(value, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = color)
    }
}

@Composable
private fun MetricsRow(
    sessionCount: Int,
    allSessions: List<TestSessionEntity>,
    latestSession: TestSessionEntity?
) {
    val peakFreqs = allSessions.mapNotNull { s ->
        s.dominantFrequencyHz?.takeIf { it.isFinite() && it > 0f }
    }
    val avgPeakHz = if (peakFreqs.isNotEmpty()) peakFreqs.average().toFloat() else null
    val latestBandPower = latestSession?.tremorBandPower?.takeIf { it.isFinite() && it >= 0f }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MetricCard(
            title = "Total Trials",
            value = sessionCount.toString(),
            subtitle = "Saved in DB",
            modifier = Modifier.weight(1f)
        )
        MetricCard(
            title = "Avg Peak Hz",
            value = avgPeakHz?.let { String.format(Locale.US, "%.1f", it) } ?: "--",
            unit = if (avgPeakHz != null) "Hz" else "",
            subtitle = "Mean 3–12 Hz",
            accentColor = ElectricCyan,
            modifier = Modifier.weight(1f)
        )
        MetricCard(
            title = "Latest Power",
            value = latestBandPower?.let { String.format(Locale.US, "%.3g", it) } ?: "--",
            unit = if (latestBandPower != null) "(m/s²)²" else "",
            subtitle = "3–8 Hz Band",
            accentColor = SignalCoral,
            modifier = Modifier.weight(1f)
        )
    }
}
