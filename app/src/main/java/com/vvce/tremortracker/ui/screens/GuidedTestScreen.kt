package com.vvce.tremortracker.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vvce.tremortracker.data.model.TestType
import com.vvce.tremortracker.dsp.SessionDspResult
import com.vvce.tremortracker.ml.InferenceResult
import com.vvce.tremortracker.ml.MlRuntimeState
import com.vvce.tremortracker.ui.components.LiveWaveformCanvas
import com.vvce.tremortracker.ui.components.MetricCard
import com.vvce.tremortracker.ui.components.ProtocolIllustration
import com.vvce.tremortracker.ui.components.SpectrumBarChart
import com.vvce.tremortracker.ui.components.TremorSpikeReportCard
import com.vvce.tremortracker.ui.theme.ClinicalTeal
import com.vvce.tremortracker.ui.theme.ClinicalTealLight
import com.vvce.tremortracker.ui.theme.SignalAmber
import com.vvce.tremortracker.ui.theme.SignalCoral
import com.vvce.tremortracker.ui.theme.SignalEmerald
import com.vvce.tremortracker.ui.theme.TremorTheme
import com.vvce.tremortracker.ui.viewmodel.GuidedTestUiState
import com.vvce.tremortracker.ui.viewmodel.MainViewModel
import com.vvce.tremortracker.ui.viewmodel.TestPhase
import java.util.Locale
import kotlin.math.round

@Composable
fun GuidedTestScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.testUiState.collectAsState()
    val hasAccelerometer = remember(viewModel) { viewModel.sensorManager.accelerometer != null }
    val haptic = LocalHapticFeedback.current

    LaunchedEffect(uiState.phase, uiState.countdownRemainingSeconds) {
        when (uiState.phase) {
            TestPhase.COUNTDOWN -> haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            TestPhase.ACTIVE_RECORDING,
            TestPhase.RESULT_SUMMARY -> haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            else -> Unit
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        AnimatedContent(
            targetState = uiState.phase,
            transitionSpec = {
                fadeIn(animationSpec = tween(150)) togetherWith fadeOut(animationSpec = tween(110))
            },
            label = "guided_test_phase"
        ) { phase ->
            when (phase) {
                TestPhase.PREPARATION -> {
                    PreparationView(
                        uiState = uiState,
                        hasAccelerometer = hasAccelerometer,
                        onSelectProtocol = { viewModel.selectProtocol(it) },
                        onStartTest = { viewModel.startGuidedTest() }
                    )
                }

                TestPhase.COUNTDOWN -> {
                    CountdownView(
                        seconds = uiState.countdownRemainingSeconds,
                        protocol = uiState.selectedProtocol
                    )
                }

                TestPhase.ACTIVE_RECORDING -> {
                    ActiveRecordingView(
                        uiState = uiState,
                        viewModel = viewModel,
                        onCancel = { viewModel.cancelTest() }
                    )
                }

                TestPhase.ANALYZING -> {
                    AnalyzingView(
                        sampleCount = uiState.samplesCollectedCount,
                        protocol = uiState.selectedProtocol
                    )
                }

                TestPhase.RESULT_SUMMARY -> {
                    ResultSummaryView(
                        uiState = uiState,
                        onNotesChanged = { viewModel.updateNotes(it) },
                        onSaveSession = { viewModel.saveCurrentTestSession() },
                        onDiscard = { viewModel.cancelTest() }
                    )
                }

                TestPhase.INCONCLUSIVE_TRIAL -> {
                    InconclusiveTrialView(
                        uiState = uiState,
                        onRetry = { viewModel.cancelTest() }
                    )
                }
            }
        }
    }
}

@Composable
private fun PreparationView(
    uiState: GuidedTestUiState,
    hasAccelerometer: Boolean,
    onSelectProtocol: (TestType) -> Unit,
    onStartTest: () -> Unit
) {
    val colors = TremorTheme.colors
    val steps = when (uiState.selectedProtocol) {
        TestType.RESTING -> listOf(
            "Sit comfortably with your forearm resting on your lap or a flat table.",
            "Place the phone flat in your relaxed palm facing upward.",
            "Keep still and avoid talking or walking for 15 seconds."
        )
        TestType.POSTURAL -> listOf(
            "Hold your arm horizontally outstretched at chest height.",
            "Grip the phone gently and steadily in your outstretched hand.",
            "Hold the steady posture for the full 15-second trial."
        )
        TestType.CONTINUOUS_MONITOR -> listOf(
            "Keep the phone in your hand, lap, or pocket during normal light activity.",
            "Avoid violent drops or impacts while capturing the 60-second window.",
            "The DSP filter isolates 3–8 Hz bursts and flags gross motion artifacts."
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "STANDARDIZED PROTOCOL",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.brandBlue,
                    letterSpacing = 1.2.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Guided Assessment",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
            }
        }

        // Protocol Selector Tabs
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surface)
                    .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                ProtocolTabButton(
                    title = "Resting",
                    subtitle = "15s • On Lap",
                    isSelected = uiState.selectedProtocol == TestType.RESTING,
                    onClick = { onSelectProtocol(TestType.RESTING) },
                    modifier = Modifier.weight(1f)
                )

                ProtocolTabButton(
                    title = "Postural",
                    subtitle = "15s • Extended",
                    isSelected = uiState.selectedProtocol == TestType.POSTURAL,
                    onClick = { onSelectProtocol(TestType.POSTURAL) },
                    modifier = Modifier.weight(1f)
                )

                ProtocolTabButton(
                    title = "Daily Monitor",
                    subtitle = "60s • Filter",
                    isSelected = uiState.selectedProtocol == TestType.CONTINUOUS_MONITOR,
                    onClick = { onSelectProtocol(TestType.CONTINUOUS_MONITOR) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Posture Guidance Card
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
                            text = uiState.selectedProtocol.displayName,
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.textPrimary
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(ClinicalTeal.copy(alpha = 0.14f))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "${uiState.selectedProtocol.targetDurationSeconds} Seconds",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (colors.isDark) ClinicalTealLight else ClinicalTeal
                            )
                        }
                    }

                    Text(
                        text = uiState.selectedProtocol.instruction,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                        lineHeight = 19.sp
                    )

                    ProtocolIllustration(protocol = uiState.selectedProtocol)

                    steps.forEachIndexed { index, text ->
                        InstructionStep(number = (index + 1).toString(), text = text)
                    }
                }
            }
        }

        // Hardware check alert if accelerometer missing
        if (!hasAccelerometer) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(SignalCoral.copy(alpha = 0.12f))
                        .border(1.dp, SignalCoral.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                ) {
                    Text(
                        text = "Hardware accelerometer not found on this device. Sensor recording cannot start.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SignalCoral
                    )
                }
            }
        }

        // Action CTA
        item {
            Button(
                onClick = onStartTest,
                enabled = hasAccelerometer,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ClinicalTeal,
                    contentColor = Color.White,
                    disabledContainerColor = colors.border,
                    disabledContentColor = colors.textMuted
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Text(
                    text = "Begin ${uiState.selectedProtocol.displayName}",
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun ProtocolTabButton(
    title: String,
    subtitle: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = TremorTheme.colors
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (isSelected) ClinicalTeal else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                color = if (isSelected) Color.White else colors.textSecondary
            )
            Text(
                text = subtitle,
                fontSize = 10.sp,
                color = if (isSelected) Color.White.copy(alpha = 0.9f) else colors.textMuted
            )
        }
    }
}

@Composable
private fun InstructionStep(number: String, text: String) {
    val colors = TremorTheme.colors
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(ClinicalTeal.copy(alpha = if (colors.isDark) 0.2f else 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = number,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = if (colors.isDark) ClinicalTealLight else ClinicalTeal
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textMuted,
            lineHeight = 18.sp
        )
    }
}

@Composable
private fun CountdownView(seconds: Int, protocol: TestType) {
    val colors = TremorTheme.colors
    val trackColor = colors.border
    val arcColor = colors.brandBlue
    val sweepFraction by animateFloatAsState(
        targetValue = (seconds.coerceIn(0, 3)) / 3f,
        label = "countdown_arc"
    )
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Text(
                text = "PREPARE • ${protocol.displayName.uppercase()}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.brandBlue,
                letterSpacing = 1.6.sp,
                fontWeight = FontWeight.Bold
            )

            Box(
                modifier = Modifier.size(156.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    val stroke = 8.dp.toPx()
                    drawArc(
                        color = trackColor,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = Stroke(width = stroke, cap = StrokeCap.Round)
                    )
                    drawArc(
                        color = arcColor,
                        startAngle = -90f,
                        sweepAngle = 360f * sweepFraction,
                        useCenter = false,
                        style = Stroke(width = stroke, cap = StrokeCap.Round)
                    )
                }
                Text(
                    text = seconds.toString(),
                    fontSize = 58.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = colors.textPrimary
                )
            }

            Text(
                text = "Assume posture and hold steady…",
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textSecondary
            )
        }
    }
}

@Composable
private fun ActiveRecordingView(
    uiState: GuidedTestUiState,
    viewModel: MainViewModel,
    onCancel: () -> Unit
) {
    val colors = TremorTheme.colors
    val sensorStatus by viewModel.sensorStatus.collectAsState()
    val samplingRateHz = sensorStatus.currentSamplingRateHz
    val progress by animateFloatAsState(
        targetValue = (uiState.totalTestDurationSeconds - uiState.testRemainingSeconds) /
            uiState.totalTestDurationSeconds.coerceAtLeast(1).toFloat(),
        label = "test_progress"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "RECORDING IN PROGRESS",
                    style = MaterialTheme.typography.labelSmall,
                    color = SignalCoral,
                    letterSpacing = 1.2.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = uiState.selectedProtocol.displayName,
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary
                )
            }

            IconButton(onClick = onCancel) {
                Icon(Icons.Default.Close, contentDescription = "Cancel", tint = colors.textMuted)
            }
        }

        // Live Sampling + Sample Counter Badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (colors.isDark) Color(0xFF064E3B).copy(alpha = 0.7f)
                        else SignalEmerald.copy(alpha = 0.12f)
                    )
                    .border(1.dp, SignalEmerald.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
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
                            .background(SignalEmerald)
                    )
                    Text(
                        text = if (samplingRateHz > 0f) {
                            String.format(Locale.US, "IMU %.0f Hz", samplingRateHz)
                        } else {
                            "IMU Capturing"
                        },
                        fontSize = 12.sp,
                        color = SignalEmerald,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Text(
                text = "${uiState.samplesCollectedCount} frames captured",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textSecondary
            )
        }

        // Progress bar
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${uiState.testRemainingSeconds}s remaining",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary
                )
                Text(
                    text = "${(progress * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.brandBlue,
                    fontWeight = FontWeight.Bold
                )
            }
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = colors.brandBlue,
                trackColor = colors.border
            )
        }

        // Real-Time Waveform Oscilloscope (scoped collection isolates 30 FPS redraws to Canvas alone)
        ActiveRecordingWaveform(
            viewModel = viewModel,
            modifier = Modifier.weight(1f)
        )

        OutlinedButton(
            onClick = onCancel,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = SignalCoral),
            shape = RoundedCornerShape(10.dp)
        ) {
            Text("Cancel Trial")
        }
    }
}

@Composable
private fun ActiveRecordingWaveform(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val liveSamples by viewModel.liveWaveformSamples.collectAsState()
    LiveWaveformCanvas(
        samples = liveSamples,
        modifier = modifier
    )
}

@Composable
private fun AnalyzingView(sampleCount: Int, protocol: TestType) {
    val colors = TremorTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(colors.surface)
                .border(1.dp, colors.border, RoundedCornerShape(16.dp))
                .padding(24.dp)
        ) {
            CircularProgressIndicator(
                color = colors.brandBlue,
                trackColor = colors.border,
                strokeWidth = 4.dp,
                modifier = Modifier.size(48.dp)
            )
            Text(
                text = "Analyzing Signal…",
                style = MaterialTheme.typography.headlineSmall,
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Running Butterworth filtering, Welch PSD, and 5s window ONNX evaluation on $sampleCount samples (${protocol.displayName}).",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted,
                lineHeight = 18.sp
            )
        }
    }
}

@Composable
private fun InconclusiveTrialView(
    uiState: GuidedTestUiState,
    onRetry: () -> Unit
) {
    val colors = TremorTheme.colors
    val quality = uiState.streamQuality
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(colors.surface)
                .border(1.dp, SignalCoral.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                .padding(20.dp)
        ) {
            Icon(
                Icons.Default.Warning,
                contentDescription = "Inconclusive",
                tint = SignalCoral,
                modifier = Modifier.size(44.dp)
            )

            Text(
                text = "Trial Inconclusive",
                style = MaterialTheme.typography.headlineSmall,
                color = colors.textPrimary
            )

            Text(
                text = uiState.inconclusiveReason,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
                lineHeight = 20.sp
            )

            if (quality != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.surfaceInset)
                        .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    SummaryValue("Samples", quality.totalSamples.toString())
                    SummaryValue("Duration", String.format(Locale.US, "%.1fs", quality.durationSeconds))
                    SummaryValue("Rate", String.format(Locale.US, "%.0f Hz", quality.effectiveFrequencyHz))
                    SummaryValue("Max Gap", String.format(Locale.US, "%.0f ms", quality.maxGapMs))
                }
            }

            Button(
                onClick = onRetry,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ClinicalTeal,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Retry Protocol Trial", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ResultSummaryView(
    uiState: GuidedTestUiState,
    onNotesChanged: (String) -> Unit,
    onSaveSession: () -> Unit,
    onDiscard: () -> Unit
) {
    val colors = TremorTheme.colors
    val quality = uiState.streamQuality
    val dsp = uiState.dspResult
    var showTechDetails by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Completion Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = SignalEmerald,
                        modifier = Modifier.size(26.dp)
                    )
                    Column {
                        Text(
                            text = "Assessment Complete",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary
                        )
                        Text(
                            text = "${uiState.selectedProtocol.displayName} • ${uiState.selectedProtocol.targetDurationSeconds}s",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.brandBlue
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(SignalEmerald.copy(alpha = 0.15f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "Completed",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = SignalEmerald
                    )
                }
            }
        }

        // Primary DSP Signal Summary
        item {
            AnalysisSummaryCard(dsp = dsp)
        }

        // Cohort Screening Model (Visibly separate from DSP motion/episode analysis)
        if (dsp != null) {
            item {
                CohortScreeningCard(
                    runtimeState = uiState.mlRuntimeState,
                    onnxRes = uiState.onnxInferenceResult
                )
            }

            // Welch PSD Frequency Spectrum
            if (dsp.validation.isValid) {
                item {
                    SpectrumBarChart(spectrum = dsp.psdSpectrum)
                }
            }

            // Tremor Spike & Episode Detection Report
            if (dsp.validation.isValid && dsp.spikeReport != null) {
                item {
                    TremorSpikeReportCard(spikeReport = dsp.spikeReport)
                }
            }

            // Compact Kinematic Features
            if (dsp.validation.isValid) {
                item {
                    Text(
                        text = "KINEMATIC FEATURES",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textMuted,
                        letterSpacing = 1.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MetricCard(
                            title = "Tremor Power",
                            value = dsp.tremorBandPower?.takeIf { it.isFinite() }?.let { String.format(Locale.US, "%.3g", it) } ?: "--",
                            unit = "(m/s²)²",
                            subtitle = "3–8 Hz Band",
                            modifier = Modifier.weight(1f)
                        )
                        MetricCard(
                            title = "Power Ratio",
                            value = dsp.tremorBandPowerRatio?.takeIf { it.isFinite() }?.let { String.format(Locale.US, "%.0f%%", it * 100f) } ?: "--",
                            subtitle = "3–8 / Total",
                            accentColor = colors.brandBlue,
                            modifier = Modifier.weight(1f)
                        )
                        MetricCard(
                            title = "Entropy",
                            value = dsp.spectralEntropy?.takeIf { it.isFinite() }?.let { String.format(Locale.US, "%.2f", it) } ?: "--",
                            subtitle = "Spectral Spread",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MetricCard(
                            title = "RMS Accel",
                            value = dsp.rmsAcceleration?.takeIf { it.isFinite() }?.let { String.format(Locale.US, "%.2f", it) } ?: "--",
                            unit = "m/s²",
                            subtitle = "3–12 Hz Mag",
                            modifier = Modifier.weight(1f)
                        )
                        MetricCard(
                            title = "Kinematic Jerk",
                            value = dsp.jerk?.takeIf { it.isFinite() }?.let { String.format(Locale.US, "%.2f", it) } ?: "--",
                            unit = "m/s³",
                            subtitle = "Rate of Change",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Collapsible Hardware & Pipeline Diagnostics (kept clean behind affordance)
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
                            .clickable { showTechDetails = !showTechDetails },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = null,
                                tint = colors.brandBlue,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Capture Quality & Pipeline Details",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textSecondary
                            )
                        }
                        Icon(
                            imageVector = if (showTechDetails) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = "Toggle details",
                            tint = colors.textMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    AnimatedVisibility(visible = showTechDetails) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                MetricCard(
                                    title = "Samples",
                                    value = uiState.samplesCollectedCount.toString(),
                                    subtitle = "Raw IMU",
                                    modifier = Modifier.weight(1f)
                                )
                                MetricCard(
                                    title = "Rate",
                                    value = String.format(Locale.US, "%.0f", quality?.effectiveFrequencyHz ?: 0f),
                                    unit = "Hz",
                                    subtitle = "Cadence",
                                    modifier = Modifier.weight(1f)
                                )
                                MetricCard(
                                    title = "Gyroscope",
                                    value = if ((quality?.gyroPairedCount ?: 0) > 0) "Paired" else "Absent",
                                    subtitle = "${quality?.gyroPairedCount ?: 0} frames",
                                    accentColor = if ((quality?.gyroPairedCount ?: 0) > 0) SignalEmerald else colors.textMuted,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            val onnxRes = uiState.onnxInferenceResult
                            val pipelineDesc = when (onnxRes) {
                                is InferenceResult.Success ->
                                    "Pipeline: ONNX_WINDOW_AGGREGATED (${onnxRes.windowCount} × 5s windows, ${onnxRes.executionTimeMs} ms) + Butterworth 3–12 Hz DSP & Welch PSD."
                                is InferenceResult.ExecutionError ->
                                    "Pipeline: DSP_BASELINE_FALLBACK (Edge ML error: ${onnxRes.message})."
                                else ->
                                    "Pipeline: DSP_SPECTRAL_BASELINE (Butterworth 3–12 Hz + Welch PSD)."
                            }
                            Text(
                                text = pipelineDesc,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textMuted,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }
            }
        }

        // Optional User Notes
        item {
            OutlinedTextField(
                value = uiState.userNotes,
                onValueChange = onNotesChanged,
                label = { Text("Session Notes (optional)") },
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.brandBlue,
                    unfocusedBorderColor = colors.borderStrong,
                    focusedLabelColor = colors.brandBlue,
                    unfocusedLabelColor = colors.textMuted,
                    focusedTextColor = colors.textPrimary,
                    unfocusedTextColor = colors.textSecondary
                ),
                shape = RoundedCornerShape(12.dp)
            )
        }

        // Action Buttons
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDiscard,
                    enabled = !uiState.isSavingSession,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Discard")
                }

                Button(
                    onClick = onSaveSession,
                    enabled = !uiState.isSavingSession,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ClinicalTeal,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = if (uiState.isSavingSession) "Saving…" else "Save Record",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun CohortScreeningCard(
    runtimeState: MlRuntimeState,
    onnxRes: InferenceResult?
) {
    val colors = TremorTheme.colors
    var showMlInfo by remember { mutableStateOf(false) }
    val cardBorderColor = when {
        runtimeState == MlRuntimeState.COMPLETED && onnxRes is InferenceResult.Success -> {
            if (onnxRes.predictedClassIndex == 1) SignalCoral.copy(alpha = 0.55f) else SignalEmerald.copy(alpha = 0.55f)
        }
        runtimeState == MlRuntimeState.ERROR || onnxRes is InferenceResult.ExecutionError -> SignalCoral.copy(alpha = 0.55f)
        runtimeState == MlRuntimeState.PROCESSING -> colors.brandBlue.copy(alpha = 0.55f)
        else -> colors.border
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surface)
            .border(1.dp, cardBorderColor, RoundedCornerShape(16.dp))
            .padding(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "ML SCREENING MODEL (ONNX)",
                        style = MaterialTheme.typography.labelSmall,
                        color = when (runtimeState) {
                            MlRuntimeState.COMPLETED -> if (onnxRes is InferenceResult.Success && onnxRes.predictedClassIndex == 1) SignalCoral else SignalEmerald
                            MlRuntimeState.ERROR -> SignalCoral
                            MlRuntimeState.PROCESSING -> colors.brandBlue
                            else -> colors.textSecondary
                        },
                        letterSpacing = 1.sp,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(
                        onClick = { showMlInfo = !showMlInfo },
                        modifier = Modifier.size(26.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = "About cohort model",
                            tint = colors.brandBlue,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                val (badgeBg, badgeFg, badgeText) = when (runtimeState) {
                    MlRuntimeState.COMPLETED -> Triple(SignalEmerald.copy(alpha = 0.16f), SignalEmerald, "Completed")
                    MlRuntimeState.PROCESSING -> Triple(colors.brandBlue.copy(alpha = 0.16f), colors.brandBlue, "Processing")
                    MlRuntimeState.LOADED -> Triple(colors.border, colors.textSecondary, "Ready")
                    MlRuntimeState.NOT_LOADED -> Triple(SignalAmber.copy(alpha = 0.16f), SignalAmber, "Not Loaded")
                    MlRuntimeState.ERROR -> Triple(SignalCoral.copy(alpha = 0.16f), SignalCoral, "Error")
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(badgeBg)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = badgeText,
                        fontSize = 10.sp,
                        color = badgeFg,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (runtimeState == MlRuntimeState.COMPLETED && onnxRes is InferenceResult.Success) {
                val isElevated = onnxRes.predictedClassIndex == 1
                val accentColor = if (isElevated) SignalCoral else SignalEmerald
                val probPercent = onnxRes.probabilities?.getOrNull(onnxRes.predictedClassIndex)?.let {
                    String.format(Locale.US, "%.1f%%", it * 100f)
                } ?: "--%"

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = onnxRes.predictedLabel,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = accentColor
                        )
                        Text(
                            text = if (isElevated) {
                                "Matches rhythmic 3–8 Hz tremor pattern"
                            } else {
                                "Matches steady or voluntary motion"
                            },
                            fontSize = 11.sp,
                            color = colors.textMuted
                        )
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(accentColor.copy(alpha = 0.16f))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = probPercent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = accentColor
                        )
                    }
                }

                // Dual probability comparison bar
                onnxRes.probabilities?.let { probs ->
                    if (probs.size == 2) {
                        val p0 = probs[0].coerceIn(0f, 1f)
                        val p1 = probs[1].coerceIn(0f, 1f)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.surfaceInset)
                                .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(colors.border)
                            ) {
                                if (p0 > 0f) {
                                    Box(
                                        modifier = Modifier
                                            .weight(p0.coerceAtLeast(0.01f))
                                            .height(7.dp)
                                            .background(SignalEmerald)
                                    )
                                }
                                if (p1 > 0f) {
                                    Box(
                                        modifier = Modifier
                                            .weight(p1.coerceAtLeast(0.01f))
                                            .height(7.dp)
                                            .background(SignalCoral)
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Control / Low Risk: ${String.format(Locale.US, "%.1f%%", p0 * 100f)}",
                                    fontSize = 11.sp,
                                    color = if (!isElevated) SignalEmerald else colors.textMuted,
                                    fontWeight = if (!isElevated) FontWeight.Bold else FontWeight.Normal
                                )
                                Text(
                                    text = "Elevated Risk: ${String.format(Locale.US, "%.1f%%", p1 * 100f)}",
                                    fontSize = 11.sp,
                                    color = if (isElevated) SignalCoral else colors.textMuted,
                                    fontWeight = if (isElevated) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    }
                }
            } else if (runtimeState == MlRuntimeState.PROCESSING) {
                Text(
                    text = "Evaluating 5-second sliding windows…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.brandBlue
                )
            } else if (runtimeState == MlRuntimeState.ERROR || onnxRes is InferenceResult.ExecutionError) {
                val msg = (onnxRes as? InferenceResult.ExecutionError)?.message ?: "ML model evaluation encountered an error."
                Text(
                    text = "Model Error: $msg",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SignalCoral
                )
            } else {
                Text(
                    text = "Cohort ONNX model not loaded. Showing deterministic DSP metrics only.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textMuted
                )
            }

            AnimatedVisibility(visible = showMlInfo) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.surfaceElevated)
                        .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                        .padding(10.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (onnxRes is InferenceResult.Success) {
                            val windowPct = if (onnxRes.windowCount > 0) {
                                round((onnxRes.elevatedWindowsCount.toFloat() / onnxRes.windowCount) * 100f).toInt()
                            } else 0
                            Text(
                                text = "Aggregated ${onnxRes.elevatedWindowsCount}/${onnxRes.windowCount} elevated 5s windows ($windowPct%) • ${onnxRes.executionTimeMs} ms",
                                fontSize = 11.sp,
                                color = colors.brandBlue,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        Text(
                            text = "Compares your movement against an offline research model trained on real clinical recordings. Vigorous or random shaking usually looks like voluntary movement (Low Risk), whereas subtle steady 4–6 Hz shaking matches Elevated Tremor Risk. Not a medical diagnosis.",
                            fontSize = 11.sp,
                            color = colors.textSecondary,
                            lineHeight = 16.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AnalysisSummaryCard(dsp: SessionDspResult?) {
    val colors = TremorTheme.colors
    var showDetails by remember { mutableStateOf(false) }
    val valid = dsp?.validation?.isValid == true
    val hasUsableMetric = dsp?.let {
        listOf(
            it.dominantFrequencyHz,
            it.tremorBandPower,
            it.tremorBandPowerRatio,
            it.rmsAcceleration,
            it.jerk,
            it.spectralEntropy,
            it.tremorIndex
        ).any { value -> value?.isFinite() == true }
    } == true

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(16.dp))
            .padding(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "DSP Signal Summary",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
                IconButton(
                    onClick = { showDetails = !showDetails },
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = "About analysis results",
                        tint = colors.brandBlue,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            when {
                dsp == null -> Text(
                    text = "Analysis unavailable: no DSP result was produced for this trial.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SignalAmber
                )
                !valid -> Text(
                    text = "Analysis unavailable: ${dsp.validation.errorMessage ?: "the recorded data did not pass validation."}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SignalAmber
                )
                !hasUsableMetric -> Text(
                    text = "Analysis unavailable: no valid metrics were produced.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SignalAmber
                )
                else -> Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.surfaceInset)
                        .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SummaryValue("Rule result", dsp.baselineRuleClassification.title, Modifier.weight(1.3f))
                    SummaryValue(
                        "Peak freq",
                        dsp.dominantFrequencyHz
                            ?.takeIf { it.isFinite() && it > 0f }
                            ?.let { String.format(Locale.US, "%.1f Hz", it) }
                            ?: "Unavailable",
                        Modifier.weight(1f)
                    )
                    SummaryValue(
                        "Relative index",
                        dsp.tremorIndex
                            ?.takeIf { it.isFinite() }
                            ?.let { String.format(Locale.US, "%.1f", it) }
                            ?: "Not calibrated",
                        Modifier.weight(1f)
                    )
                }
            }

            AnimatedVisibility(visible = showDetails) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.surfaceElevated)
                        .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                        .padding(10.dp)
                ) {
                    Text(
                        text = "Shows whether your movement during this test looked steady, rhythmic, or irregular. Relative index says 'Not calibrated' until a personal baseline calibration is added.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        lineHeight = 16.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun SummaryValue(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    val colors = TremorTheme.colors
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = colors.textMuted)
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = colors.textPrimary
        )
    }
}
