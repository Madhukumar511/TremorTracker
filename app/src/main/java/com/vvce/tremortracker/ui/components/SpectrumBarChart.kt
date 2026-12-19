package com.vvce.tremortracker.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vvce.tremortracker.ui.theme.ClinicalTeal
import com.vvce.tremortracker.ui.theme.ClinicalTealLight
import com.vvce.tremortracker.ui.theme.CyanGlow
import com.vvce.tremortracker.ui.theme.ElectricCyan
import com.vvce.tremortracker.ui.theme.TremorTheme
import java.util.Locale
import kotlin.math.abs

/**
 * Visualizes Welch Power Spectral Density (PSD) across the 1-15 Hz range,
 * highlighting the 3-8 Hz rhythmic tremor band and supporting interactive bin scrubbing.
 * Sanitizes input points via SpectrumProcessor and displays an explicit empty state
 * when no usable spectral points are returned.
 */
@Composable
fun SpectrumBarChart(
    spectrum: List<Pair<Float, Float>>,
    modifier: Modifier = Modifier
) {
    val colors = TremorTheme.colors
    val cleanSpectrum = remember(spectrum) {
        SpectrumProcessor.sanitizeAndDecimate(spectrum)
    }
    var showDetails by remember { mutableStateOf(false) }

    val peakIndex = remember(cleanSpectrum) {
        if (cleanSpectrum.isEmpty()) -1
        else cleanSpectrum.indices.maxByOrNull { cleanSpectrum[it].second } ?: 0
    }
    var inspectedIndex by remember(cleanSpectrum) { mutableIntStateOf(peakIndex) }
    val haptic = LocalHapticFeedback.current

    val maxPoint = if (peakIndex in cleanSpectrum.indices) cleanSpectrum[peakIndex] else null
    val maxPower = maxPoint?.second ?: 0f
    val safeMax = if (maxPower > 0f) maxPower else 1f
    val activePoint = if (inspectedIndex in cleanSpectrum.indices) cleanSpectrum[inspectedIndex] else maxPoint

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Power Spectral Density",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (maxPoint != null) {
                        String.format(
                            Locale.US,
                            "Peak %.1f Hz • %.3g (m/s²)²/Hz",
                            maxPoint.first,
                            maxPoint.second
                        )
                    } else {
                        "Welch PSD (1–15 Hz) • (m/s²)²/Hz"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (maxPoint != null && maxPoint.first in 3.0f..8.0f) colors.brandBlue else ClinicalTeal,
                    fontWeight = FontWeight.SemiBold
                )
            }
            IconButton(
                onClick = { showDetails = !showDetails },
                modifier = Modifier.size(30.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = "About power spectrum",
                    tint = colors.brandBlue,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        AnimatedVisibility(visible = showDetails) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.surfaceElevated)
                    .padding(10.dp)
            ) {
                Text(
                    text = "Shows which movement speeds appeared most during your test. Taller bars mean stronger motion at that speed (cycles per second, Hz). The shaded 3–8 Hz area is where rhythmic hand tremor usually appears — drag across the bars to inspect. Not a medical diagnosis.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    lineHeight = 16.sp
                )
            }
        }

        if (cleanSpectrum.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surfaceInset)
                    .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = null,
                        tint = colors.textMuted,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "No usable PSD data from 1–15 Hz",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Spectral power was missing, non-finite, or below the display threshold.",
                        fontSize = 11.sp,
                        color = colors.textMuted
                    )
                }
            }
        } else {
            // Interactive Bin Readout Strip
            activePoint?.let { (freq, power) ->
                val isPeak = inspectedIndex == peakIndex
                val inTremorBand = freq in 3.0f..8.0f
                val accent = if (inTremorBand) colors.brandBlue else ClinicalTeal
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.surfaceInset)
                        .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = if (isPeak) "Dominant Bin • ${String.format(Locale.US, "%.2f Hz", freq)}"
                            else "Inspected Bin • ${String.format(Locale.US, "%.2f Hz", freq)}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary
                        )
                        Text(
                            text = if (inTremorBand) "Within 3–8 Hz band" else "Outside 3–8 Hz band",
                            fontSize = 10.sp,
                            color = colors.textMuted
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!isPeak && peakIndex >= 0) {
                            Text(
                                text = "Peak",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.brandBlue,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(colors.surfaceElevated)
                                    .clickable { inspectedIndex = peakIndex }
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                        Text(
                            text = String.format(Locale.US, "%.3g (m/s²)²/Hz", power),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = accent
                        )
                    }
                }
            }

            // Scale bar header showing Y-axis unit bounds
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = String.format(Locale.US, "Max: %.3g (m/s²)²/Hz", maxPower),
                    fontSize = 10.sp,
                    color = colors.textMuted
                )
                Text(
                    text = "Drag or tap spectrum • 3–8 Hz band shaded",
                    fontSize = 10.sp,
                    color = colors.brandBlue,
                    fontWeight = FontWeight.Medium
                )
            }

            fun findNearestBin(touchX: Float, totalWidthPx: Float, hPadPx: Float): Int {
                val minHz = SpectrumProcessor.MIN_VISUALIZED_HZ
                val maxHz = SpectrumProcessor.MAX_VISUALIZED_HZ
                val rangeHz = maxHz - minHz
                val usableW = (totalWidthPx - hPadPx * 2f).coerceAtLeast(1f)
                val targetFreq = minHz + ((touchX - hPadPx) / usableW).coerceIn(0f, 1f) * rangeHz
                var bestIdx = 0
                var bestDist = Float.MAX_VALUE
                for (i in cleanSpectrum.indices) {
                    val d = abs(cleanSpectrum[i].first - targetFreq)
                    if (d < bestDist) {
                        bestDist = d
                        bestIdx = i
                    }
                }
                return bestIdx
            }

            val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f) }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(152.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surfaceInset)
                    .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 10.dp)
            ) {
                Canvas(
                    modifier = Modifier
                        .matchParentSize()
                        .pointerInput(cleanSpectrum) {
                            val hPadPx = 6.dp.toPx()
                            detectTapGestures { offset ->
                                val idx = findNearestBin(offset.x, size.width.toFloat(), hPadPx)
                                if (idx != inspectedIndex) {
                                    inspectedIndex = idx
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            }
                        }
                        .pointerInput(cleanSpectrum) {
                            val hPadPx = 6.dp.toPx()
                            detectHorizontalDragGestures { change, _ ->
                                change.consume()
                                val idx = findNearestBin(change.position.x, size.width.toFloat(), hPadPx)
                                if (idx != inspectedIndex) {
                                    inspectedIndex = idx
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            }
                        }
                ) {
                    val width = size.width
                    val height = size.height
                    val minHz = SpectrumProcessor.MIN_VISUALIZED_HZ
                    val maxHz = SpectrumProcessor.MAX_VISUALIZED_HZ
                    val rangeHz = maxHz - minHz

                    val hPad = 6.dp.toPx()
                    val vTop = 6.dp.toPx()
                    val vBottom = height - 4.dp.toPx()
                    val usableW = (width - hPad * 2f).coerceAtLeast(1f)
                    val usableH = (vBottom - vTop).coerceAtLeast(1f)

                    fun freqToX(freq: Float): Float {
                        return hPad + ((freq - minHz) / rangeHz).coerceIn(0f, 1f) * usableW
                    }

                    // 3-8 Hz highlighted region (neutral cyan tint instead of alarm red)
                    val bandLeft = freqToX(3f)
                    val bandRight = freqToX(8f)
                    drawRect(
                        color = ElectricCyan.copy(alpha = 0.09f),
                        topLeft = Offset(bandLeft, 0f),
                        size = Size(bandRight - bandLeft, height)
                    )

                    // Horizontal dashed gridlines
                    for (g in 0..2) {
                        val gy = vTop + usableH * (g / 2f)
                        drawLine(
                            color = colors.border,
                            start = Offset(0f, gy),
                            end = Offset(width, gy),
                            strokeWidth = 1f,
                            pathEffect = dashEffect
                        )
                    }

                    val slotWidth = usableW / cleanSpectrum.size.coerceAtLeast(1)
                    val barWidth = (slotWidth * 0.62f).coerceIn(3.dp.toPx(), 12.dp.toPx())
                    val curvePoints = mutableListOf<Offset>()

                    cleanSpectrum.forEachIndexed { index, (freq, power) ->
                        val cx = freqToX(freq)
                        val norm = (power / safeMax).coerceIn(0f, 1f)
                        val barH = (norm * usableH).coerceAtLeast(2.dp.toPx())
                        val topY = vBottom - barH

                        curvePoints.add(Offset(cx, topY))

                        val inBand = freq in 3.0f..8.0f
                        val isInspected = index == inspectedIndex
                        val barColor = when {
                            isInspected && inBand -> CyanGlow
                            isInspected -> ClinicalTealLight
                            inBand -> ElectricCyan.copy(alpha = 0.72f)
                            else -> ClinicalTeal.copy(alpha = 0.42f)
                        }

                        val barLeft = (cx - barWidth / 2f).coerceIn(0f, width - barWidth)
                        drawRoundRect(
                            color = barColor,
                            topLeft = Offset(barLeft, topY),
                            size = Size(barWidth, barH),
                            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                        )
                    }

                    // Smooth spectral envelope curve overlay
                    if (curvePoints.size >= 2) {
                        val envelope = Path().apply {
                            moveTo(curvePoints.first().x, curvePoints.first().y)
                            for (i in 0 until curvePoints.lastIndex) {
                                val p0 = curvePoints[i]
                                val p1 = curvePoints[i + 1]
                                val mx = (p0.x + p1.x) / 2f
                                cubicTo(mx, p0.y, mx, p1.y, p1.x, p1.y)
                            }
                        }
                        drawPath(
                            path = envelope,
                            color = ElectricCyan.copy(alpha = 0.65f),
                            style = Stroke(
                                width = 1.5.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )
                    }

                    // Inspected bin vertical cursor + glowing marker
                    activePoint?.let { (selFreq, selPower) ->
                        val selX = freqToX(selFreq)
                        val selNorm = (selPower / safeMax).coerceIn(0f, 1f)
                        val selY = vBottom - (selNorm * usableH).coerceAtLeast(2.dp.toPx())
                        val markerColor = if (selFreq in 3.0f..8.0f) CyanGlow else ClinicalTealLight

                        drawLine(
                            color = markerColor.copy(alpha = 0.65f),
                            start = Offset(selX, 0f),
                            end = Offset(selX, vBottom),
                            strokeWidth = 1.2.dp.toPx(),
                            pathEffect = dashEffect
                        )
                        drawCircle(
                            color = markerColor.copy(alpha = 0.28f),
                            radius = 7.dp.toPx(),
                            center = Offset(selX, selY)
                        )
                        drawCircle(
                            color = Color.White,
                            radius = 3.dp.toPx(),
                            center = Offset(selX, selY)
                        )
                    }
                }
            }

            // X-Axis ticks aligned across 1..15 Hz
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("1 Hz", style = MaterialTheme.typography.labelSmall, color = colors.textMuted)
                Text("3 Hz", style = MaterialTheme.typography.labelSmall, color = colors.brandBlue, fontWeight = FontWeight.SemiBold)
                Text("8 Hz", style = MaterialTheme.typography.labelSmall, color = colors.brandBlue, fontWeight = FontWeight.SemiBold)
                Text("12 Hz", style = MaterialTheme.typography.labelSmall, color = colors.textMuted)
                Text("15 Hz", style = MaterialTheme.typography.labelSmall, color = colors.textMuted)
            }
        }
    }
}
