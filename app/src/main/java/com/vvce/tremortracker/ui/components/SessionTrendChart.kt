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
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vvce.tremortracker.data.local.entity.TestSessionEntity
import com.vvce.tremortracker.data.model.TestType
import com.vvce.tremortracker.ui.theme.ClinicalTeal
import com.vvce.tremortracker.ui.theme.ClinicalTealLight
import com.vvce.tremortracker.ui.theme.ElectricCyan
import com.vvce.tremortracker.ui.theme.SignalCoral
import com.vvce.tremortracker.ui.theme.TremorTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

internal fun recentBandPowerSessions(
    sessions: List<TestSessionEntity>,
    limit: Int = 8
): List<TestSessionEntity> = sessions.asSequence()
    .filter { it.tremorBandPower?.let { value -> value.isFinite() && value >= 0f } == true }
    .sortedBy { it.timestamp }
    .toList()
    .takeLast(limit.coerceAtLeast(0))

internal fun formatBandPowerReadable(value: Float): String = when {
    !value.isFinite() || value < 0f -> "--"
    value >= 1.0f -> String.format(Locale.US, "%.2f", value)
    value >= 0.01f -> String.format(Locale.US, "%.3f", value)
    value >= 0.0001f -> String.format(Locale.US, "%.4f", value)
    value == 0f -> "0.000"
    else -> String.format(Locale.US, "%.2e", value)
}

@Composable
fun SessionTrendChart(
    sessions: List<TestSessionEntity>,
    modifier: Modifier = Modifier,
    onStartAssessment: (() -> Unit)? = null
) {
    val colors = TremorTheme.colors
    var selectedFilter by remember { mutableStateOf<TestType?>(null) }
    val filteredInput = remember(sessions, selectedFilter) {
        if (selectedFilter == null) sessions else sessions.filter { it.testType == selectedFilter }
    }
    val points = remember(filteredInput) { recentBandPowerSessions(filteredInput) }
    var showDetails by remember { mutableStateOf(false) }
    var selectedIndex by remember(points) { mutableIntStateOf((points.size - 1).coerceAtLeast(0)) }
    val haptic = LocalHapticFeedback.current

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(18.dp))
            .padding(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Movement Trend",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                    Text(
                        text = if (points.isNotEmpty()) {
                            "Last ${points.size} saved tests • Tap or slide to inspect"
                        } else {
                            "Tracks shaking strength over your saved tests"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textMuted
                    )
                }
                IconButton(
                    onClick = { showDetails = !showDetails },
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = "About movement trend",
                        tint = colors.brandBlue,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (sessions.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TrendFilterChip("All", selectedFilter == null) { selectedFilter = null }
                    TrendFilterChip("Resting", selectedFilter == TestType.RESTING) { selectedFilter = TestType.RESTING }
                    TrendFilterChip("Postural", selectedFilter == TestType.POSTURAL) { selectedFilter = TestType.POSTURAL }
                    TrendFilterChip("Daily", selectedFilter == TestType.CONTINUOUS_MONITOR) { selectedFilter = TestType.CONTINUOUS_MONITOR }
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
                        text = "Shows how strong your hand shaking (3–8 times per second) was in recent tests. Higher points mean stronger rhythmic motion, not a medical diagnosis.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        lineHeight = 17.sp
                    )
                }
            }

            if (points.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(132.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceInset)
                        .border(1.dp, colors.border, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    val emptyDash = remember { PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f) }
                    Canvas(modifier = Modifier.matchParentSize()) {
                        for (i in 1..3) {
                            val y = size.height * (i / 4f)
                            drawLine(
                                color = colors.border,
                                start = Offset(12.dp.toPx(), y),
                                end = Offset(size.width - 12.dp.toPx(), y),
                                strokeWidth = 1f,
                                pathEffect = emptyDash
                            )
                        }
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 20.dp)
                    ) {
                        Text(
                            text = if (selectedFilter != null) {
                                "No saved ${selectedFilter!!.displayName.lowercase()} tests yet"
                            } else {
                                "No saved tests to chart yet"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "Complete and save a guided test to see your trend here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textMuted,
                            textAlign = TextAlign.Center
                        )
                        if (onStartAssessment != null) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 6.dp)
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(colors.brandBlue.copy(alpha = 0.14f))
                                    .border(1.dp, colors.brandBlue.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
                                    .clickable { onStartAssessment() }
                                    .padding(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "Start Assessment →",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.brandBlue
                                )
                            }
                        }
                    }
                }
            } else {
                val values = points.mapNotNull { it.tremorBandPower }
                val rawMin = values.minOrNull() ?: 0f
                val rawMax = values.maxOrNull() ?: rawMin

                // When only 1 point or flat values exist, anchor from 0 baseline so point height has context
                val isSingleOrFlat = points.size == 1 || abs(rawMax - rawMin) < 1e-6f
                val low = if (isSingleOrFlat) {
                    0f
                } else {
                    val pad = (rawMax - rawMin) * 0.15f
                    (rawMin - pad).coerceAtLeast(0f)
                }
                val high = if (isSingleOrFlat) {
                    (rawMax * 1.4f).coerceAtLeast(1e-4f)
                } else {
                    val pad = (rawMax - rawMin) * 0.15f
                    (rawMax + pad).coerceAtLeast(low + 1e-4f)
                }
                val span = (high - low).takeIf { it > 0f } ?: 1f

                val clampedIdx = selectedIndex.coerceIn(0, points.lastIndex)
                val selectedSession = points[clampedIdx]
                val selectedColor = protocolColor(selectedSession.testType)
                val timeFormatted = remember(selectedSession.timestamp) {
                    SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
                        .format(Date(selectedSession.timestamp))
                }

                // Selected point readout pill
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.surfaceInset)
                        .border(1.dp, selectedColor.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "${selectedSession.testType.displayName} • $timeFormatted",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = selectedSession.dominantFrequencyHz
                                ?.takeIf { it.isFinite() && it > 0f }
                                ?.let { String.format(Locale.US, "Speed: %.1f Hz", it) }
                                ?: "Speed unavailable",
                            fontSize = 11.sp,
                            color = colors.textMuted,
                            maxLines = 1
                        )
                    }
                    Text(
                        text = "${formatBandPowerReadable(selectedSession.tremorBandPower ?: 0f)} (m/s²)²",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = selectedColor,
                        maxLines = 1
                    )
                }

                // Scale bounds header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (isSingleOrFlat) {
                            "Top: ${formatBandPowerReadable(high)} (m/s²)²"
                        } else {
                            "High: ${formatBandPowerReadable(rawMax)}"
                        },
                        fontSize = 10.sp,
                        color = colors.textMuted
                    )
                    Text(
                        text = if (isSingleOrFlat) {
                            "Base: 0"
                        } else {
                            "Low: ${formatBandPowerReadable(rawMin)} (m/s²)²"
                        },
                        fontSize = 10.sp,
                        color = colors.textMuted
                    )
                }

                fun findNearestIndex(touchX: Float, totalWidthPx: Float, hPadPx: Float): Int {
                    if (points.size <= 1) return 0
                    val usableW = (totalWidthPx - hPadPx * 2f).coerceAtLeast(1f)
                    val stepX = usableW / (points.size - 1)
                    var nearestIdx = 0
                    var bestDist = Float.MAX_VALUE
                    for (i in points.indices) {
                        val px = hPadPx + i * stepX
                        val d = abs(touchX - px)
                        if (d < bestDist) {
                            bestDist = d
                            nearestIdx = i
                        }
                    }
                    return nearestIdx
                }

                val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f) }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceInset)
                        .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(124.dp)
                            .pointerInput(points) {
                                val hPadPx = 14.dp.toPx()
                                detectTapGestures { tapOffset ->
                                    val idx = findNearestIndex(tapOffset.x, size.width.toFloat(), hPadPx)
                                    if (idx != selectedIndex) {
                                        selectedIndex = idx
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }
                            }
                            .pointerInput(points) {
                                val hPadPx = 14.dp.toPx()
                                detectHorizontalDragGestures { change, _ ->
                                    change.consume()
                                    val idx = findNearestIndex(change.position.x, size.width.toFloat(), hPadPx)
                                    if (idx != selectedIndex) {
                                        selectedIndex = idx
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }
                            }
                    ) {
                        val hPad = 14.dp.toPx()
                        val vPad = 14.dp.toPx()
                        val usableWidth = (size.width - hPad * 2f).coerceAtLeast(1f)
                        val usableHeight = (size.height - vPad * 2f).coerceAtLeast(1f)
                        val bottom = size.height - vPad

                        // Dashed reference grid lines
                        for (g in 0..2) {
                            val gy = vPad + (usableHeight * g / 2f)
                            drawLine(
                                color = colors.border,
                                start = Offset(0f, gy),
                                end = Offset(size.width, gy),
                                strokeWidth = 1f,
                                pathEffect = dashEffect
                            )
                        }

                        val coords = points.mapIndexed { index, session ->
                            val value = session.tremorBandPower ?: low
                            val x = if (points.size > 1) {
                                hPad + index * (usableWidth / (points.size - 1))
                            } else {
                                size.width / 2f
                            }
                            val y = bottom - (((value - low) / span).coerceIn(0f, 1f)) * usableHeight
                            Offset(x, y)
                        }

                        // Single point horizontal level guide so 1 test still looks clean & clear
                        if (coords.size == 1) {
                            val pt = coords.first()
                            drawLine(
                                color = selectedColor.copy(alpha = 0.45f),
                                start = Offset(hPad, pt.y),
                                end = Offset(size.width - hPad, pt.y),
                                strokeWidth = 1.5.dp.toPx(),
                                pathEffect = dashEffect
                            )
                        }

                        // Vertical cursor hairline at selected point
                        coords.getOrNull(clampedIdx)?.let { selPt ->
                            drawLine(
                                color = selectedColor.copy(alpha = 0.4f),
                                start = Offset(selPt.x, 0f),
                                end = Offset(selPt.x, size.height),
                                strokeWidth = 1.dp.toPx(),
                                pathEffect = dashEffect
                            )
                        }

                        if (coords.size >= 2) {
                            val linePath = Path().apply {
                                moveTo(coords.first().x, coords.first().y)
                                for (i in 0 until coords.lastIndex) {
                                    val p0 = coords[i]
                                    val p1 = coords[i + 1]
                                    val cx = (p0.x + p1.x) / 2f
                                    cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
                                }
                            }

                            val fillPath = Path().apply {
                                addPath(linePath)
                                lineTo(coords.last().x, bottom)
                                lineTo(coords.first().x, bottom)
                                close()
                            }

                            drawPath(
                                path = fillPath,
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        ClinicalTealLight.copy(alpha = 0.28f),
                                        Color.Transparent
                                    ),
                                    startY = vPad,
                                    endY = bottom
                                )
                            )

                            drawPath(
                                path = linePath,
                                color = ClinicalTealLight,
                                style = Stroke(
                                    width = 2.6.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round
                                )
                            )
                        }

                        // Draw nodes and selected halo (guaranteed inside 14dp padding)
                        coords.forEachIndexed { index, point ->
                            val nodeColor = protocolColor(points[index].testType)
                            if (index == clampedIdx) {
                                drawCircle(
                                    color = nodeColor.copy(alpha = 0.25f),
                                    radius = 10.dp.toPx(),
                                    center = point
                                )
                                drawCircle(
                                    color = nodeColor,
                                    radius = 5.5.dp.toPx(),
                                    center = point
                                )
                                drawCircle(
                                    color = colors.surfaceInset,
                                    radius = 2.2.dp.toPx(),
                                    center = point
                                )
                            } else {
                                drawCircle(
                                    color = nodeColor,
                                    radius = 4.dp.toPx(),
                                    center = point
                                )
                                drawCircle(
                                    color = colors.surfaceInset,
                                    radius = 1.6.dp.toPx(),
                                    center = point
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TrendLegend("Resting", ClinicalTeal)
                        TrendLegend("Postural", SignalCoral)
                        TrendLegend("Daily", ElectricCyan)
                    }
                    Text("Older → Latest", fontSize = 10.sp, color = colors.textMuted, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun TrendFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = TremorTheme.colors
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) colors.brandBlue.copy(alpha = 0.16f) else colors.surfaceInset)
            .border(1.dp, if (selected) colors.brandBlue.copy(alpha = 0.6f) else colors.border, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) colors.brandBlue else colors.textMuted
        )
    }
}

private fun protocolColor(type: TestType): Color = when (type) {
    TestType.RESTING -> ClinicalTeal
    TestType.POSTURAL -> SignalCoral
    TestType.CONTINUOUS_MONITOR -> ElectricCyan
}

@Composable
private fun TrendLegend(label: String, color: Color) {
    val colors = TremorTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Text(label, fontSize = 10.sp, color = colors.textMuted, maxLines = 1)
    }
}
