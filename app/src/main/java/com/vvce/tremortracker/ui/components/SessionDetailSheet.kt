package com.vvce.tremortracker.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vvce.tremortracker.data.model.SynchronizedImuSample
import com.vvce.tremortracker.ui.theme.ClinicalTeal
import com.vvce.tremortracker.ui.theme.ClinicalTealLight
import com.vvce.tremortracker.ui.theme.ElectricCyan
import com.vvce.tremortracker.ui.theme.SignalAmber
import com.vvce.tremortracker.ui.theme.SignalCoral
import com.vvce.tremortracker.ui.theme.SignalEmerald
import com.vvce.tremortracker.ui.theme.Slate200
import com.vvce.tremortracker.ui.theme.Slate400
import com.vvce.tremortracker.ui.theme.Slate800
import com.vvce.tremortracker.ui.theme.Slate900
import com.vvce.tremortracker.ui.theme.Slate950
import com.vvce.tremortracker.ui.viewmodel.SessionDetailState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Full-detail modal bottom sheet replaying saved Room raw IMU frames,
 * Welch PSD, rhythmic episode report, and offering real CSV export.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionDetailSheet(
    detail: SessionDetailState,
    onDismiss: () -> Unit,
    onExportCsv: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val session = detail.session
    val dateText = SimpleDateFormat("MMM d, yyyy • HH:mm:ss", Locale.getDefault())
        .format(Date(session.timestamp))

    // Downsample evenly up to 180 points for crisp waveform preview without fabricating values
    val waveformPreview = remember(detail.replaySamples) {
        decimateSamplesForPreview(detail.replaySamples, maxPoints = 180)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Slate950,
        contentColor = Slate200
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header + CSV Export Action
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "SAVED RECORD #${session.id}",
                            style = MaterialTheme.typography.labelSmall,
                            color = ElectricCyan,
                            letterSpacing = 1.2.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = session.testType.displayName,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = dateText,
                            style = MaterialTheme.typography.labelSmall,
                            color = Slate400
                        )
                    }

                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = Slate400)
                    }
                }
            }

            // Export Raw IMU CSV Button
            item {
                Button(
                    onClick = onExportCsv,
                    enabled = !detail.isLoading && detail.rawRecords.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ClinicalTeal,
                        contentColor = Color.White,
                        disabledContainerColor = Slate800,
                        disabledContentColor = Slate400
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (detail.rawRecords.isNotEmpty()) {
                            "Export Raw IMU CSV (${detail.rawRecords.size} frames)"
                        } else {
                            "No Raw Frames Stored for Export"
                        },
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
            }

            // Stored Summary Metrics Card
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Slate900)
                        .border(1.dp, Slate800, RoundedCornerShape(16.dp))
                        .padding(14.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "STORED METRICS",
                            style = MaterialTheme.typography.labelSmall,
                            color = ClinicalTealLight,
                            letterSpacing = 1.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            DetailStat("DSP Rule", session.classification?.title ?: "Unavailable")
                            DetailStat(
                                "Peak Freq",
                                session.dominantFrequencyHz?.takeIf { it.isFinite() && it > 0f }
                                    ?.let { String.format(Locale.US, "%.1f Hz", it) } ?: "Unavailable"
                            )
                            DetailStat(
                                "3–8 Hz Power",
                                session.tremorBandPower?.takeIf { it.isFinite() && it >= 0f }
                                    ?.let { String.format(Locale.US, "%.3g", it) } ?: "Unavailable"
                            )
                        }

                        session.mlPredictedLabel?.let { mlLabel ->
                            val isElevated = (session.mlElevatedProbability ?: 0f) >= 0.5f
                            val probPct = session.mlElevatedProbability?.let {
                                String.format(Locale.US, "%.1f%%", it * 100f)
                            } ?: "--"
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Slate950)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Cohort Model (ONNX): $mlLabel",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isElevated) SignalCoral else SignalEmerald
                                )
                                Text(
                                    text = "$probPct elevated",
                                    fontSize = 11.sp,
                                    color = Slate400
                                )
                            }
                        }

                        if (session.notes.isNotBlank()) {
                            Text(
                                text = "Notes: ${session.notes}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Slate200
                            )
                        }
                    }
                }
            }

            // Replayed Raw IMU Signal Section
            when {
                detail.isLoading -> {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(120.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Slate900)
                                .border(1.dp, Slate800, RoundedCornerShape(16.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(
                                    color = ClinicalTealLight,
                                    strokeWidth = 3.dp,
                                    modifier = Modifier.size(28.dp)
                                )
                                Text(
                                    text = "Replaying raw IMU frames from SQLite…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Slate400
                                )
                            }
                        }
                    }
                }

                detail.errorMessage != null -> {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Slate900)
                                .border(1.dp, SignalCoral.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                                .padding(14.dp)
                        ) {
                            Text(
                                text = "Replay error: ${detail.errorMessage}",
                                style = MaterialTheme.typography.bodySmall,
                                color = SignalCoral
                            )
                        }
                    }
                }

                detail.rawRecords.isEmpty() -> {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Slate900)
                                .border(1.dp, Slate800, RoundedCornerShape(12.dp))
                                .padding(14.dp)
                        ) {
                            Text(
                                text = "Raw IMU frames were not stored for this session; waveform and PSD replay are unavailable.",
                                style = MaterialTheme.typography.bodySmall,
                                color = SignalAmber
                            )
                        }
                    }
                }

                else -> {
                    item {
                        LiveWaveformCanvas(samples = waveformPreview)
                    }

                    val replayed = detail.replayedDsp
                    if (replayed != null && replayed.validation.isValid) {
                        item {
                            SpectrumBarChart(spectrum = replayed.psdSpectrum)
                        }
                        replayed.spikeReport?.let { rep ->
                            item {
                                TremorSpikeReportCard(spikeReport = rep)
                            }
                        }
                    } else {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Slate900)
                                    .border(1.dp, Slate800, RoundedCornerShape(12.dp))
                                    .padding(14.dp)
                            ) {
                                Text(
                                    text = "DSP replay unavailable: ${replayed?.validation?.errorMessage ?: "insufficient samples"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SignalAmber
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun decimateSamplesForPreview(
    samples: List<SynchronizedImuSample>,
    maxPoints: Int = 180
): List<SynchronizedImuSample> {
    if (samples.size <= maxPoints || maxPoints <= 0) return samples
    val result = ArrayList<SynchronizedImuSample>(maxPoints)
    val step = (samples.size - 1).toDouble() / (maxPoints - 1).coerceAtLeast(1)
    for (i in 0 until maxPoints) {
        val idx = (i * step).toInt().coerceIn(0, samples.lastIndex)
        result.add(samples[idx])
    }
    return result
}

@Composable
private fun DetailStat(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label.uppercase(), fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Slate400)
        Text(value, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
    }
}
