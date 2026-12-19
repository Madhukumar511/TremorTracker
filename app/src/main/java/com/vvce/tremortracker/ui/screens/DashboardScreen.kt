package com.vvce.tremortracker.ui.screens

import android.content.Context
import android.os.BatteryManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vvce.tremortracker.data.local.entity.TestSessionEntity
import com.vvce.tremortracker.data.model.TestType
import com.vvce.tremortracker.ui.components.LiveWaveformCanvas
import com.vvce.tremortracker.ui.components.MetricCard
import com.vvce.tremortracker.ui.components.SessionTrendChart
import com.vvce.tremortracker.ui.theme.ClinicalTeal
import com.vvce.tremortracker.ui.theme.ClinicalTealLight
import com.vvce.tremortracker.ui.theme.SignalAmber
import com.vvce.tremortracker.ui.theme.SignalCoral
import com.vvce.tremortracker.ui.theme.SignalEmerald
import com.vvce.tremortracker.ui.theme.TremorTheme
import com.vvce.tremortracker.ui.viewmodel.MainViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun DashboardScreen(
    viewModel: MainViewModel,
    onNavigateToTest: () -> Unit,
    onOpenSettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = TremorTheme.colors

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "header") {
            BrandHeaderSection(onOpenSettings = onOpenSettings)
        }

        item(key = "hero") {
            HeroMotorMonitorCard(viewModel = viewModel)
        }

        item(key = "protocols") {
            ProtocolSelectionCards(
                onSelectAndStart = { protocol ->
                    viewModel.selectProtocol(protocol)
                    onNavigateToTest()
                }
            )
        }

        item(key = "trend") {
            SessionTrendSection(
                viewModel = viewModel,
                onStartAssessment = onNavigateToTest
            )
        }

        item(key = "waveform") {
            LiveWaveformSection(viewModel = viewModel)
        }

        item(key = "latest") {
            LatestAssessmentSection(viewModel = viewModel)
        }

        item(key = "metrics") {
            MetricsRowSection(viewModel = viewModel)
        }
    }
}

@Composable
private fun SessionTrendSection(
    viewModel: MainViewModel,
    onStartAssessment: () -> Unit
) {
    val allSessions by viewModel.allSessions.collectAsState()
    SessionTrendChart(
        sessions = allSessions,
        onStartAssessment = onStartAssessment
    )
}

@Composable
private fun LatestAssessmentSection(viewModel: MainViewModel) {
    val latestSession by viewModel.latestSession.collectAsState()
    LatestAssessmentCard(
        session = latestSession,
        onInspect = { session -> viewModel.openSessionDetail(session) }
    )
}

@Composable
private fun MetricsRowSection(viewModel: MainViewModel) {
    val sessionCount by viewModel.sessionCount.collectAsState()
    val allSessions by viewModel.allSessions.collectAsState()
    val latestSession by viewModel.latestSession.collectAsState()
    MetricsRow(
        sessionCount = sessionCount,
        allSessions = allSessions,
        latestSession = latestSession
    )
}

@Composable
private fun BrandHeaderSection(onOpenSettings: () -> Unit) {
    val colors = TremorTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            BrainPulseLogo(
                accentBlue = colors.brandBlue,
                accentTeal = ClinicalTealLight,
                modifier = Modifier.size(40.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = colors.textPrimary, fontWeight = FontWeight.Bold)) {
                            append("Tremor")
                        }
                        withStyle(SpanStyle(color = colors.brandBlue, fontWeight = FontWeight.Bold)) {
                            append("Tracker")
                        }
                    },
                    fontSize = 22.sp,
                    letterSpacing = (-0.3).sp
                )
                Text(
                    text = "Monitor • Analyze • Stay Informed",
                    fontSize = 11.sp,
                    color = colors.textMuted,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        IconButton(
            onClick = onOpenSettings,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(colors.surface)
                .border(1.dp, colors.border, CircleShape)
        ) {
            Icon(
                imageVector = Icons.Rounded.Settings,
                contentDescription = "Settings",
                tint = colors.textSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun HeroMotorMonitorCard(viewModel: MainViewModel) {
    val colors = TremorTheme.colors
    val context = LocalContext.current
    var batteryLevel by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(Unit) {
        batteryLevel = withContext(Dispatchers.IO) {
            runCatching {
                val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
                bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 1..100 }
            }.getOrNull()
        }
    }
    val heroGradient = remember(colors.heroStart, colors.heroEnd) {
        Brush.linearGradient(colors = listOf(colors.heroStart, colors.heroEnd))
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(heroGradient)
            .border(1.dp, colors.border, RoundedCornerShape(22.dp))
            .padding(horizontal = 18.dp, vertical = 16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ConnectionStatusBadge(viewModel = viewModel)

                    if (batteryLevel != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.BatteryFull,
                                contentDescription = null,
                                tint = SignalEmerald,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "$batteryLevel%",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textSecondary
                            )
                        }
                    }
                }

                Text(
                    text = "Motor Monitor",
                    fontSize = 23.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = colors.textPrimary
                )

                Text(
                    text = "Track your tremor in real-time",
                    fontSize = 13.sp,
                    color = colors.textMuted
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            HeroPulseGraphic(
                accentBlue = colors.brandBlue,
                accentGreen = colors.brandGreen,
                modifier = Modifier.size(84.dp)
            )
        }
    }
}

@Composable
private fun ConnectionStatusBadge(viewModel: MainViewModel) {
    val colors = TremorTheme.colors
    val sensorStatus by viewModel.sensorStatus.collectAsState()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(if (sensorStatus.isSampling) SignalEmerald else colors.textMuted)
        )
        Text(
            text = if (sensorStatus.isSampling && sensorStatus.currentSamplingRateHz > 0f) {
                String.format(Locale.US, "Connected • %.0f Hz", sensorStatus.currentSamplingRateHz)
            } else if (sensorStatus.isSampling) {
                "Connected"
            } else {
                "Standby"
            },
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (sensorStatus.isSampling) SignalEmerald else colors.textMuted
        )
    }
}

@Composable
private fun LiveWaveformSection(viewModel: MainViewModel) {
    val liveWaveformSamples by viewModel.liveWaveformSamples.collectAsState()
    LiveWaveformCanvas(samples = liveWaveformSamples)
}

@Composable
private fun ProtocolSelectionCards(onSelectAndStart: (TestType) -> Unit) {
    val colors = TremorTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            QuickProtocolCard(
                title = "Resting",
                description = "Palm flat on thigh or lap",
                cta = "Start Resting",
                icon = Icons.Rounded.Bedtime,
                accent = colors.brandBlue,
                cardStart = colors.restingStart,
                cardEnd = colors.restingEnd,
                pillBg = colors.restingPill,
                onClick = { onSelectAndStart(TestType.RESTING) },
                modifier = Modifier.weight(1f)
            )

            QuickProtocolCard(
                title = "Postural",
                description = "Arm held out steadily",
                cta = "Start Postural",
                icon = Icons.Rounded.PanTool,
                accent = colors.brandGreen,
                cardStart = colors.posturalStart,
                cardEnd = colors.posturalEnd,
                pillBg = colors.posturalPill,
                onClick = { onSelectAndStart(TestType.POSTURAL) },
                modifier = Modifier.weight(1f)
            )
        }

        // Daily Continuous Spike Monitor Banner
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(colors.surface)
                .border(1.dp, colors.border, RoundedCornerShape(18.dp))
                .clickable { onSelectAndStart(TestType.CONTINUOUS_MONITOR) }
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.brandBlue.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CalendarMonth,
                            contentDescription = null,
                            tint = colors.brandBlue,
                            modifier = Modifier.size(21.dp)
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Daily Monitor",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colors.brandBlue.copy(alpha = 0.12f))
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = "60s • Artifact Filter",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.brandBlue
                                )
                            }
                        }
                        Text(
                            text = "Capture separating rhythmic 3–8 Hz bursts.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textMuted,
                            lineHeight = 16.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.width(10.dp))

                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(colors.restingPill)
                        .border(1.dp, colors.brandBlue.copy(alpha = 0.25f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Start Daily Monitor",
                        tint = colors.brandBlue,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickProtocolCard(
    title: String,
    description: String,
    cta: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    cardStart: Color,
    cardEnd: Color,
    pillBg: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = TremorTheme.colors
    val cardGradient = remember(cardStart, cardEnd) {
        Brush.verticalGradient(listOf(cardStart, cardEnd))
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(cardGradient)
            .border(1.dp, colors.border, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(19.dp)
                )
            }
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Text(
            text = description,
            fontSize = 12.sp,
            color = colors.textMuted,
            lineHeight = 16.sp,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 40.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(pillBg)
                .padding(vertical = 9.dp, horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = cta,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun LatestAssessmentCard(
    session: TestSessionEntity?,
    onInspect: (TestSessionEntity) -> Unit
) {
    val colors = TremorTheme.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(18.dp))
            .then(if (session != null) Modifier.clickable { onInspect(session) } else Modifier)
            .padding(16.dp)
    ) {
        if (session == null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "LATEST ASSESSMENT",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textMuted,
                    letterSpacing = 1.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "No assessments recorded yet",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary
                )
                Text(
                    text = "Tap Resting, Postural, or Daily Monitor above to record your first session.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textMuted
                )
            }
        } else {
            val timeFormatted = remember(session.timestamp) {
                SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(session.timestamp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "LATEST ASSESSMENT",
                        style = MaterialTheme.typography.labelSmall,
                        color = ClinicalTeal,
                        letterSpacing = 1.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = timeFormatted,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textMuted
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
                            color = colors.textPrimary
                        )
                        Text(
                            text = session.classification?.title ?: "DSP rule unavailable",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textMuted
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
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceInset)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    LatestStat(
                        label = "PEAK HZ",
                        value = session.dominantFrequencyHz
                            ?.takeIf { it.isFinite() && it > 0f }
                            ?.let { String.format(Locale.US, "%.1f Hz", it) }
                            ?: "Unavailable",
                        color = colors.brandBlue,
                        labelColor = colors.textMuted
                    )
                    LatestStat(
                        label = "3–8 HZ POWER",
                        value = session.tremorBandPower
                            ?.takeIf { it.isFinite() && it >= 0f }
                            ?.let { String.format(Locale.US, "%.3g", it) }
                            ?: "Unavailable",
                        color = ClinicalTeal,
                        labelColor = colors.textMuted
                    )
                    LatestStat(
                        label = "CAPTURE",
                        value = String.format(Locale.US, "%d @ %.0fHz", session.sampleCount, session.effectiveSamplingRateHz),
                        color = colors.textPrimary,
                        labelColor = colors.textMuted
                    )
                }

                Text(
                    text = "Tap card to inspect PSD replay & export CSV →",
                    fontSize = 11.sp,
                    color = colors.brandBlue,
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
    color: Color,
    labelColor: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = labelColor, letterSpacing = 0.5.sp)
        Text(value, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = color)
    }
}

@Composable
private fun MetricsRow(
    sessionCount: Int,
    allSessions: List<TestSessionEntity>,
    latestSession: TestSessionEntity?
) {
    val colors = TremorTheme.colors
    val avgPeakHz = remember(allSessions) {
        val peakFreqs = allSessions.mapNotNull { s ->
            s.dominantFrequencyHz?.takeIf { it.isFinite() && it > 0f }
        }
        if (peakFreqs.isNotEmpty()) peakFreqs.average().toFloat() else null
    }
    val latestBandPower = latestSession?.tremorBandPower?.takeIf { it.isFinite() && it >= 0f }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MetricCard(
            title = "Total Trials",
            value = sessionCount.toString(),
            subtitle = "Saved in DB",
            accentColor = SignalAmber,
            icon = Icons.Rounded.EmojiEvents,
            modifier = Modifier.weight(1f)
        )
        MetricCard(
            title = "Avg Peak Hz",
            value = avgPeakHz?.let { String.format(Locale.US, "%.1f", it) } ?: "--",
            unit = if (avgPeakHz != null) "Hz" else "",
            subtitle = "Mean 3–12 Hz",
            accentColor = colors.brandBlue,
            icon = Icons.Rounded.BarChart,
            modifier = Modifier.weight(1f)
        )
        MetricCard(
            title = "Latest Power",
            value = latestBandPower?.let { String.format(Locale.US, "%.3g", it) } ?: "--",
            unit = if (latestBandPower != null) "(m/s²)²" else "",
            subtitle = "3–8 Hz Band",
            accentColor = colors.brandGreen,
            icon = Icons.Rounded.Bolt,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun BrainPulseLogo(
    accentBlue: Color,
    accentTeal: Color,
    modifier: Modifier = Modifier
) {
    val wavePath = remember { Path() }
    val bgBrush = remember(accentBlue, accentTeal) {
        Brush.linearGradient(listOf(accentBlue.copy(alpha = 0.22f), accentTeal.copy(alpha = 0.16f)))
    }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val r = w * 0.42f
        val center = Offset(w * 0.5f, h * 0.5f)

        drawCircle(
            brush = bgBrush,
            radius = r,
            center = center
        )
        drawCircle(
            color = accentBlue,
            radius = r,
            center = center,
            style = Stroke(width = 2.dp.toPx())
        )

        wavePath.reset()
        wavePath.moveTo(w * 0.18f, h * 0.52f)
        wavePath.lineTo(w * 0.32f, h * 0.52f)
        wavePath.lineTo(w * 0.40f, h * 0.30f)
        wavePath.lineTo(w * 0.49f, h * 0.72f)
        wavePath.lineTo(w * 0.58f, h * 0.36f)
        wavePath.lineTo(w * 0.66f, h * 0.56f)
        wavePath.lineTo(w * 0.72f, h * 0.52f)
        wavePath.lineTo(w * 0.82f, h * 0.52f)
        drawPath(
            path = wavePath,
            color = accentBlue,
            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
private fun HeroPulseGraphic(
    accentBlue: Color,
    accentGreen: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.drawWithCache {
            val w = size.width
            val h = size.height
            val center = Offset(w * 0.55f, h * 0.5f)
            val radialBrush = Brush.radialGradient(
                colors = listOf(accentGreen.copy(alpha = 0.26f), accentBlue.copy(alpha = 0.10f), Color.Transparent),
                center = center,
                radius = w * 0.52f
            )
            val pulseBrush = Brush.horizontalGradient(listOf(accentBlue, accentGreen))
            val pulsePath = Path().apply {
                moveTo(0f, h * 0.62f)
                lineTo(w * 0.20f, h * 0.62f)
                lineTo(w * 0.30f, h * 0.38f)
                lineTo(w * 0.40f, h * 0.76f)
                lineTo(w * 0.52f, h * 0.28f)
                lineTo(w * 0.64f, h * 0.68f)
                lineTo(w * 0.76f, h * 0.50f)
                lineTo(w, h * 0.50f)
            }
            val outerStroke = Stroke(width = 1.5.dp.toPx())
            val innerStroke = Stroke(width = 1.8.dp.toPx())
            val pulseStroke = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val dotRadius = 5.dp.toPx()

            onDrawBehind {
                drawCircle(brush = radialBrush, radius = w * 0.52f, center = center)
                drawCircle(color = accentBlue.copy(alpha = 0.35f), radius = w * 0.34f, center = center, style = outerStroke)
                drawCircle(color = accentGreen.copy(alpha = 0.50f), radius = w * 0.22f, center = center, style = innerStroke)
                drawCircle(color = accentGreen, radius = dotRadius, center = center)
                drawPath(path = pulsePath, brush = pulseBrush, style = pulseStroke)
            }
        }
    )
}
