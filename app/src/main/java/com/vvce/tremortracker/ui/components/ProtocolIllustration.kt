package com.vvce.tremortracker.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vvce.tremortracker.data.model.TestType
import com.vvce.tremortracker.ui.theme.ClinicalTealLight
import com.vvce.tremortracker.ui.theme.ElectricCyan
import com.vvce.tremortracker.ui.theme.SignalCoral
import com.vvce.tremortracker.ui.theme.Slate400
import com.vvce.tremortracker.ui.theme.Slate700
import com.vvce.tremortracker.ui.theme.Slate800
import com.vvce.tremortracker.ui.theme.Slate950
import kotlin.math.sin

/**
 * Clean vector-drawn protocol posture & signal schematic rendered natively in Compose Canvas.
 */
@Composable
fun ProtocolIllustration(
    protocol: TestType,
    modifier: Modifier = Modifier
) {
    val accent = when (protocol) {
        TestType.RESTING -> ClinicalTealLight
        TestType.POSTURAL -> SignalCoral
        TestType.CONTINUOUS_MONITOR -> ElectricCyan
    }
    val caption = when (protocol) {
        TestType.RESTING -> "Supported forearm • Target band 3–6 Hz"
        TestType.POSTURAL -> "Extended horizontal arm • Target band 4–8 Hz"
        TestType.CONTINUOUS_MONITOR -> "Continuous 60s capture • Artifact separation"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Slate950)
            .border(1.dp, accent.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(84.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)

                when (protocol) {
                    TestType.RESTING -> {
                        // Support surface line (lap / table)
                        val tableY = h * 0.78f
                        drawLine(
                            color = Slate700,
                            start = Offset(w * 0.12f, tableY),
                            end = Offset(w * 0.58f, tableY),
                            strokeWidth = 3.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        // Forearm + palm silhouette
                        drawLine(
                            color = ClinicalTealLight,
                            start = Offset(w * 0.16f, tableY - 8.dp.toPx()),
                            end = Offset(w * 0.50f, tableY - 8.dp.toPx()),
                            strokeWidth = 5.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        // Phone resting flat on palm
                        drawRoundRect(
                            color = ElectricCyan,
                            topLeft = Offset(w * 0.34f, tableY - 20.dp.toPx()),
                            size = Size(w * 0.16f, 8.dp.toPx()),
                            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                        )
                        // Reference oscillation wave on right
                        val wavePath = Path()
                        val startX = w * 0.64f
                        val endX = w * 0.90f
                        val midY = h * 0.48f
                        for (i in 0..40) {
                            val t = i / 40f
                            val x = startX + t * (endX - startX)
                            val y = midY + sin(t * 2f * Math.PI * 3.0).toFloat() * (h * 0.18f)
                            if (i == 0) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
                        }
                        drawPath(
                            path = wavePath,
                            color = ClinicalTealLight,
                            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }

                    TestType.POSTURAL -> {
                        // Torso vertical reference
                        drawLine(
                            color = Slate700,
                            start = Offset(w * 0.18f, h * 0.22f),
                            end = Offset(w * 0.18f, h * 0.85f),
                            strokeWidth = 3.dp.toPx(),
                            cap = StrokeCap.Round,
                            pathEffect = dash
                        )
                        // Horizontal outstretched arm
                        val armY = h * 0.48f
                        drawLine(
                            color = SignalCoral,
                            start = Offset(w * 0.18f, armY),
                            end = Offset(w * 0.52f, armY),
                            strokeWidth = 5.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        // Phone held steadily at end of arm
                        drawRoundRect(
                            color = ElectricCyan,
                            topLeft = Offset(w * 0.48f, armY - 14.dp.toPx()),
                            size = Size(w * 0.07f, 20.dp.toPx()),
                            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                        )
                        // Higher frequency postural wave on right
                        val wavePath = Path()
                        val startX = w * 0.64f
                        val endX = w * 0.90f
                        for (i in 0..48) {
                            val t = i / 48f
                            val x = startX + t * (endX - startX)
                            val y = armY + sin(t * 2f * Math.PI * 4.5).toFloat() * (h * 0.16f)
                            if (i == 0) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
                        }
                        drawPath(
                            path = wavePath,
                            color = SignalCoral,
                            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }

                    TestType.CONTINUOUS_MONITOR -> {
                        // Timeline axis
                        val midY = h * 0.55f
                        drawLine(
                            color = Slate800,
                            start = Offset(w * 0.08f, midY),
                            end = Offset(w * 0.92f, midY),
                            strokeWidth = 1.5.dp.toPx()
                        )
                        // Sliding 5s window bracket
                        drawRoundRect(
                            color = ElectricCyan.copy(alpha = 0.18f),
                            topLeft = Offset(w * 0.32f, h * 0.16f),
                            size = Size(w * 0.28f, h * 0.72f),
                            cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                        )
                        drawRoundRect(
                            color = ElectricCyan.copy(alpha = 0.6f),
                            topLeft = Offset(w * 0.32f, h * 0.16f),
                            size = Size(w * 0.28f, h * 0.72f),
                            cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                            style = Stroke(width = 1.2.dp.toPx(), pathEffect = dash)
                        )
                        // Continuous burst trace
                        val wavePath = Path()
                        for (i in 0..64) {
                            val t = i / 64f
                            val x = w * 0.08f + t * (w * 0.84f)
                            val env = if (t in 0.30f..0.62f) 1.0f else 0.22f
                            val y = midY + sin(t * 2f * Math.PI * 8.0).toFloat() * (h * 0.24f * env)
                            if (i == 0) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
                        }
                        drawPath(
                            path = wavePath,
                            color = ElectricCyan,
                            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = caption,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = Slate400
            )
        }
    }
}
