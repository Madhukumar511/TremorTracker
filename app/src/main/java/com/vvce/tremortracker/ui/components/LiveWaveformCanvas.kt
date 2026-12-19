package com.vvce.tremortracker.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vvce.tremortracker.data.model.SynchronizedImuSample
import com.vvce.tremortracker.ui.theme.AxisXColor
import com.vvce.tremortracker.ui.theme.AxisYColor
import com.vvce.tremortracker.ui.theme.AxisZColor
import com.vvce.tremortracker.ui.theme.ClinicalTeal
import com.vvce.tremortracker.ui.theme.TremorTheme
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/**
 * High-performance real-time Canvas rendering continuous kinematic tri-axial IMU waveforms.
 * Supports:
 * - Motion (AC) mode: subtracts window mean per axis and auto-scales so subtle tremor oscillations
 *   remain crisp without gravity offset pinning Z at +9.81 m/s^2.
 * - Raw mode: plots absolute accelerometer readings on a fixed +/- 15 m/s^2 scale.
 * Telemetry badges always show the real raw SensorEvent acceleration values in m/s^2.
 */
@Composable
fun LiveWaveformCanvas(
    samples: List<SynchronizedImuSample>,
    modifier: Modifier = Modifier,
    rawMaxRangeMps2: Float = 15f
) {
    val colors = TremorTheme.colors
    val latest = samples.lastOrNull()
    var acCenteredMode by remember { mutableStateOf(true) }

    val (meanX, meanY, meanZ, effectiveRange) = remember(samples, acCenteredMode, rawMaxRangeMps2) {
        if (!acCenteredMode || samples.size < 2) {
            WaveformScale(0f, 0f, 0f, rawMaxRangeMps2)
        } else {
            var sx = 0.0
            var sy = 0.0
            var sz = 0.0
            for (s in samples) {
                sx += s.accelX
                sy += s.accelY
                sz += s.accelZ
            }
            val n = samples.size.toDouble()
            val mx = (sx / n).toFloat()
            val my = (sy / n).toFloat()
            val mz = (sz / n).toFloat()

            var maxDev = 0.15f
            for (s in samples) {
                maxDev = max(maxDev, abs(s.accelX - mx))
                maxDev = max(maxDev, abs(s.accelY - my))
                maxDev = max(maxDev, abs(s.accelZ - mz))
            }
            val niceRange = when {
                maxDev <= 0.35f -> 0.5f
                maxDev <= 0.85f -> 1.0f
                maxDev <= 1.8f -> 2.0f
                maxDev <= 4.0f -> 5.0f
                maxDev <= 9.0f -> 10.0f
                else -> 18.0f
            }
            WaveformScale(mx, my, mz, niceRange)
        }
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(18.dp))
            .padding(14.dp)
    ) {
        // Header with live status and AC/Raw toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (samples.isNotEmpty()) colors.brandBlue else colors.borderStrong)
                )
                Text(
                    text = "LIVE IMU WAVEFORM",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.brandBlue,
                    letterSpacing = 1.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            // AC / Raw Toggle Pill
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.surfaceInset)
                    .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                    .padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                WaveformModeChip(
                    label = "Motion",
                    selected = acCenteredMode,
                    onClick = { acCenteredMode = true }
                )
                WaveformModeChip(
                    label = "Raw",
                    selected = !acCenteredMode,
                    onClick = { acCenteredMode = false }
                )
            }
        }

        // Real-time X / Y / Z raw sensor badges
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LegendBadge(label = "X", color = AxisXColor, value = latest?.accelX)
            LegendBadge(label = "Y", color = AxisYColor, value = latest?.accelY)
            LegendBadge(label = "Z", color = AxisZColor, value = latest?.accelZ)
            Text(
                text = "m/s²",
                fontSize = 10.sp,
                color = colors.textMuted
            )
        }

        // Oscilloscope Canvas (reuses Path objects across frames for zero-GC drawing)
        val pathX = remember { Path() }
        val pathY = remember { Path() }
        val pathZ = remember { Path() }
        val gridLineColor = colors.border.copy(alpha = 0.85f)
        val vGridLineColor = colors.border.copy(alpha = 0.55f)
        val midLineColor = colors.brandBlue.copy(alpha = 0.35f)
        val plotStart = if (colors.isDark) Color(0xFF060A12) else Color(0xFFF6F9FF)
        val plotEnd = if (colors.isDark) Color(0xFF0A101D) else Color(0xFFEDF3FC)
        val plotBrush = remember(plotStart, plotEnd) {
            Brush.verticalGradient(colors = listOf(plotStart, plotEnd))
        }
        val strokeWidthPx = with(LocalDensity.current) { 2.0.dp.toPx() }
        val strokeStyle = remember(strokeWidthPx) {
            Stroke(
                width = strokeWidthPx,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(148.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(plotBrush)
                .border(1.dp, colors.border, RoundedCornerShape(12.dp))
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val width = size.width
                val height = size.height
                val midY = height / 2f

                // Horizontal grid lines
                val gridLines = 4
                for (i in 1 until gridLines) {
                    val y = height * (i / gridLines.toFloat())
                    drawLine(
                        color = gridLineColor,
                        start = Offset(0f, y),
                        end = Offset(width, y),
                        strokeWidth = 1f
                    )
                }

                // Vertical grid lines
                val vLines = 6
                for (i in 1 until vLines) {
                    val x = width * (i / vLines.toFloat())
                    drawLine(
                        color = vGridLineColor,
                        start = Offset(x, 0f),
                        end = Offset(x, height),
                        strokeWidth = 0.8f
                    )
                }

                // Midline baseline
                drawLine(
                    color = midLineColor,
                    start = Offset(0f, midY),
                    end = Offset(width, midY),
                    strokeWidth = 1.2f
                )

                if (samples.size < 2) return@Canvas

                // Fixed 150-slot ECG/oscilloscope scroll from right to left so initial points never stretch across screen
                val maxWindowSamples = 150
                val stepX = width / (maxWindowSamples - 1).coerceAtLeast(1)
                val offsetIndex = (maxWindowSamples - samples.size).coerceAtLeast(0)
                pathX.reset()
                pathY.reset()
                pathZ.reset()

                val halfScaleHeight = height / 2.15f
                for (i in samples.indices) {
                    val sample = samples[i]
                    val x = (offsetIndex + i) * stepX
                    val yX = midY - (((sample.accelX - meanX) / effectiveRange).coerceIn(-1f, 1f) * halfScaleHeight)
                    val yY = midY - (((sample.accelY - meanY) / effectiveRange).coerceIn(-1f, 1f) * halfScaleHeight)
                    val yZ = midY - (((sample.accelZ - meanZ) / effectiveRange).coerceIn(-1f, 1f) * halfScaleHeight)

                    if (i == 0) {
                        pathX.moveTo(x, yX)
                        pathY.moveTo(x, yY)
                        pathZ.moveTo(x, yZ)
                    } else {
                        pathX.lineTo(x, yX)
                        pathY.lineTo(x, yY)
                        pathZ.lineTo(x, yZ)
                    }
                }

                drawPath(pathX, AxisXColor, style = strokeStyle)
                drawPath(pathY, AxisYColor, style = strokeStyle)
                drawPath(pathZ, AxisZColor, style = strokeStyle)
            }

            if (samples.size < 2) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Awaiting real accelerometer stream…",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textMuted
                    )
                }
            }
        }

        // Footer with concise scale units & hardware telemetry
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val scaleText = if (acCenteredMode) {
                String.format(Locale.US, "±%.1f m/s² (Motion)", effectiveRange)
            } else {
                String.format(Locale.US, "±%.0f m/s² (Raw)", effectiveRange)
            }
            Text(
                text = scaleText,
                style = MaterialTheme.typography.labelSmall,
                color = colors.textMuted,
                fontSize = 10.sp
            )
            Text(
                text = if (samples.isNotEmpty()) {
                    val gyroTag = if (latest?.hasGyroscope == true) "Gyro + Accel" else "Accel only"
                    "$gyroTag • ${samples.size} pts"
                } else {
                    "0 samples"
                },
                style = MaterialTheme.typography.labelSmall,
                color = colors.textMuted,
                fontSize = 10.sp
            )
        }
    }
}

private data class WaveformScale(
    val meanX: Float,
    val meanY: Float,
    val meanZ: Float,
    val range: Float
)

@Composable
private fun WaveformModeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = TremorTheme.colors
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) colors.brandBlue.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) colors.brandBlue else colors.textMuted
        )
    }
}

@Composable
private fun LegendBadge(label: String, color: Color, value: Float?) {
    val colors = TremorTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(color.copy(alpha = 0.14f))
                .border(0.8.dp, color.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
                .padding(horizontal = 5.dp, vertical = 1.dp)
        ) {
            Text(
                text = label,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = color
            )
        }
        Text(
            text = value?.let { String.format(Locale.US, "%+5.2f", it) } ?: " -- ",
            style = TextStyle(
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textSecondary,
                fontFeatureSettings = "tnum"
            )
        )
    }
}
