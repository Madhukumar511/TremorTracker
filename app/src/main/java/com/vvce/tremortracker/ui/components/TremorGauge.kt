package com.vvce.tremortracker.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vvce.tremortracker.data.model.TremorSeverityBand
import com.vvce.tremortracker.ui.theme.Slate400
import com.vvce.tremortracker.ui.theme.Slate700
import com.vvce.tremortracker.ui.theme.Slate800
import kotlin.math.cos
import kotlin.math.sin

/**
 * Circular medical-tech gauge visualizing the normalized Movement Index [0 - 100].
 */
@Composable
fun TremorGauge(
    score: Float?,
    dominantHz: Float? = null,
    modifier: Modifier = Modifier,
    size: Dp = 160.dp,
    strokeWidth: Dp = 12.dp
) {
    val targetScore = score?.coerceIn(0f, 100f) ?: 0f
    val animatedScore = remember { Animatable(0f) }
    val severity = TremorSeverityBand.fromScore(score)
    val gaugeColor = Color(severity.colorHex)

    LaunchedEffect(targetScore) {
        animatedScore.animateTo(
            targetValue = targetScore,
            animationSpec = tween(durationMillis = 900, easing = FastOutSlowInEasing)
        )
    }

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val strokePx = strokeWidth.toPx()
            val arcSize = Size(this.size.width - strokePx, this.size.height - strokePx)
            val topLeft = Offset(strokePx / 2f, strokePx / 2f)
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val radius = (this.size.width - strokePx) / 2f

            // Background track (240 degree sweep from 150 deg)
            drawArc(
                color = Slate800,
                startAngle = 150f,
                sweepAngle = 240f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )

            // Tick marks at 0, 25, 50, 75, 100%
            val totalAngle = 240f
            val startAngle = 150f
            for (tick in 0..4) {
                val fraction = tick / 4f
                val angleDeg = startAngle + (fraction * totalAngle)
                val angleRad = Math.toRadians(angleDeg.toDouble())

                val innerR = radius - strokePx * 0.9f
                val outerR = radius - strokePx * 0.4f

                val start = Offset(
                    (center.x + innerR * cos(angleRad)).toFloat(),
                    (center.y + innerR * sin(angleRad)).toFloat()
                )
                val end = Offset(
                    (center.x + outerR * cos(angleRad)).toFloat(),
                    (center.y + outerR * sin(angleRad)).toFloat()
                )

                drawLine(
                    color = Slate700,
                    start = start,
                    end = end,
                    strokeWidth = 2f,
                    cap = StrokeCap.Round
                )
            }

            // Progress active arc
            if (score != null) {
                val sweep = (animatedScore.value / 100f) * 240f
                if (sweep > 0f) {
                    drawArc(
                        brush = Brush.sweepGradient(
                            listOf(
                                gaugeColor.copy(alpha = 0.6f),
                                gaugeColor
                            )
                        ),
                        startAngle = 150f,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                }
            }
        }

        // Inner readout
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(bottom = 6.dp)
        ) {
            if (score != null) {
                Text(
                    text = String.format("%.0f", animatedScore.value),
                    fontSize = 32.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White
                )
                Text(
                    text = "RELATIVE INDEX",
                    fontSize = 8.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Slate400,
                    letterSpacing = 1.sp
                )
                if (dominantHz != null && dominantHz > 0f) {
                    Text(
                        text = String.format("%.1f Hz Peak", dominantHz),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = gaugeColor,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            } else {
                Text(
                    text = "--",
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Light,
                    color = Slate400
                )
                Text(
                    text = "NOT CALIBRATED",
                    fontSize = 9.sp,
                    color = Slate400,
                    letterSpacing = 1.sp
                )
            }
        }
    }
}
