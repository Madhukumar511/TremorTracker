package com.vvce.tremortracker.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vvce.tremortracker.dsp.RejectedArtifactEvent
import com.vvce.tremortracker.dsp.TremorSpikeEvent
import com.vvce.tremortracker.dsp.TremorSpikeReport
import com.vvce.tremortracker.ui.theme.ClinicalTealLight
import com.vvce.tremortracker.ui.theme.ElectricCyan
import com.vvce.tremortracker.ui.theme.SignalAmber
import com.vvce.tremortracker.ui.theme.SignalCoral
import com.vvce.tremortracker.ui.theme.Slate200
import com.vvce.tremortracker.ui.theme.Slate400
import com.vvce.tremortracker.ui.theme.Slate800
import com.vvce.tremortracker.ui.theme.Slate850
import com.vvce.tremortracker.ui.theme.Slate900
import com.vvce.tremortracker.ui.theme.Slate950
import java.util.Locale

@Composable
fun TremorSpikeReportCard(
    spikeReport: TremorSpikeReport,
    modifier: Modifier = Modifier
) {
    var isArtifactsExpanded by remember { mutableStateOf(false) }
    var showDetails by remember { mutableStateOf(false) }

    val reportIsValid = spikeReport.totalTrialDurationSeconds.isFinite() &&
        spikeReport.totalTrialDurationSeconds > 0f &&
        spikeReport.totalTremorDurationSeconds.isFinite() &&
        spikeReport.totalTremorDurationSeconds >= 0f &&
        spikeReport.tremorBurdenPercent.isFinite() &&
        spikeReport.tremorBurdenPercent in 0f..100f &&
        spikeReport.rejectedArtifactDurationSeconds.isFinite() &&
        spikeReport.rejectedArtifactDurationSeconds >= 0f &&
        spikeReport.cleanRestDurationSeconds.isFinite() &&
        spikeReport.cleanRestDurationSeconds >= 0f &&
        spikeReport.detectedSpikes.all {
            it.offsetStartSeconds.isFinite() && it.durationSeconds.isFinite() &&
                it.peakFrequencyHz.isFinite() && it.tremorPower.isFinite() &&
                it.rmsAmplitude.isFinite()
        } &&
        spikeReport.rejectedArtifacts.all {
            it.offsetStartSeconds.isFinite() && it.durationSeconds.isFinite() &&
                it.rmsAcceleration.isFinite() && it.jerk.isFinite()
        }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Slate900)
            .border(1.dp, Slate800, RoundedCornerShape(16.dp))
            .padding(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Rhythmic Episode Report",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = "DSP window detector • ${String.format(Locale.US, "%.0fs", spikeReport.totalTrialDurationSeconds)} recording",
                        style = MaterialTheme.typography.labelSmall,
                        color = Slate400
                    )
                }

                IconButton(
                    onClick = { showDetails = !showDetails },
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = "About episode report",
                        tint = ElectricCyan,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            AnimatedVisibility(visible = showDetails) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Slate850)
                        .padding(10.dp)
                ) {
                    Text(
                        text = "Breaks your test into short 5-second checks to count rhythmic shaking bursts and estimate how long they lasted. Walking, bumps, or sudden gestures are separated under Flagged Activity. Not a medical diagnosis.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Slate200,
                        lineHeight = 16.sp
                    )
                }
            }

            if (!reportIsValid) {
                Text(
                    text = "Episode analysis unavailable: report contains missing or invalid values.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SignalAmber
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ReportMetricItem(
                        label = "Episodes",
                        value = spikeReport.detectedSpikes.size.toString(),
                        subText = "detected windows",
                        accentColor = if (spikeReport.detectedSpikes.isEmpty()) Slate200 else SignalCoral,
                        modifier = Modifier.weight(1f)
                    )
                    ReportMetricItem(
                        label = "Estimated Time",
                        value = String.format(Locale.US, "%.1fs", spikeReport.totalTremorDurationSeconds),
                        subText = "2.5s step sum",
                        accentColor = ClinicalTealLight,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ReportMetricItem(
                        label = "Estimated Share",
                        value = String.format(Locale.US, "%.0f%%", spikeReport.tremorBurdenPercent),
                        subText = "of clean time",
                        accentColor = ElectricCyan,
                        modifier = Modifier.weight(1f)
                    )
                    ReportMetricItem(
                        label = "Flagged Activity",
                        value = spikeReport.rejectedArtifacts.size.toString(),
                        subText = "motion / impact",
                        accentColor = if (spikeReport.rejectedArtifacts.isEmpty()) Slate200 else SignalAmber,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Detected Episodes List
                Text(
                    text = "DETECTED EPISODES",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = Slate400,
                    letterSpacing = 1.sp
                )

                if (spikeReport.detectedSpikes.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Slate950)
                            .border(1.dp, Slate800, RoundedCornerShape(10.dp))
                            .padding(14.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = null,
                                tint = Slate400,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "No rhythmic 3–8 Hz episodes met detector thresholds in this trial.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Slate400
                            )
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        spikeReport.detectedSpikes.forEach { spike ->
                            SpikeEventItem(spike = spike)
                        }
                    }
                }

                // Collapsible Flagged Gross-Motion / Impact Windows
                if (spikeReport.rejectedArtifacts.isNotEmpty()) {
                    HorizontalDivider(color = Slate800, thickness = 1.dp)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { isArtifactsExpanded = !isArtifactsExpanded }
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = SignalAmber,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Flagged activity (${spikeReport.rejectedArtifacts.size} windows filtered)",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = SignalAmber
                            )
                        }

                        Icon(
                            imageVector = if (isArtifactsExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = "Toggle flagged activity",
                            tint = Slate400,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    AnimatedVisibility(visible = isArtifactsExpanded) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            spikeReport.rejectedArtifacts.forEach { artifact ->
                                ArtifactItem(artifact = artifact)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReportMetricItem(
    label: String,
    value: String,
    subText: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Slate950)
            .border(1.dp, Slate800, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 10.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = Slate400
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                style = TextStyle(
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = accentColor,
                    fontFeatureSettings = "tnum"
                )
            )
            Text(
                text = subText,
                fontSize = 10.sp,
                color = Slate400
            )
        }
    }
}

@Composable
private fun SpikeEventItem(spike: TremorSpikeEvent) {
    val bandLabel = if (spike.peakFrequencyHz <= 6.0f) "3–6 Hz Band" else "6–8 Hz Band"
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Slate950)
            .border(1.dp, SignalCoral.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
            .padding(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(SignalCoral.copy(alpha = 0.18f))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = spike.timeRangeText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = SignalCoral
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Window #${spike.spikeId}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Slate850)
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = bandLabel,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        color = Slate200
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Peak: ${String.format(Locale.US, "%.1f Hz", spike.peakFrequencyHz)}",
                    fontSize = 11.sp,
                    color = ElectricCyan,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = "Power: ${String.format(Locale.US, "%.3g", spike.tremorPower)}",
                    fontSize = 11.sp,
                    color = Slate200
                )
                Text(
                    text = "RMS: ${String.format(Locale.US, "%.2f m/s²", spike.rmsAmplitude)}",
                    fontSize = 11.sp,
                    color = Slate200
                )
            }
        }
    }
}

@Composable
private fun ArtifactItem(artifact: RejectedArtifactEvent) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(Slate950)
            .border(1.dp, Slate800, RoundedCornerShape(8.dp))
            .padding(10.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${artifact.timeRangeText} • ${artifact.artifactType}",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = SignalAmber
                )
                Text(
                    text = "FILTERED",
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = Slate400
                )
            }
            Text(
                text = artifact.rejectionReason,
                fontSize = 11.sp,
                color = Slate400
            )
        }
    }
}
