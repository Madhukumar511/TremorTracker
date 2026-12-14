package com.vvce.tremortracker.dsp

import com.vvce.tremortracker.data.model.TremorClassification
import java.util.Locale
import kotlin.math.max

/**
 * Isolated tremor spike episode detected in a physical motion trial.
 */
data class TremorSpikeEvent(
    val spikeId: Int,
    val offsetStartSeconds: Float,
    val durationSeconds: Float,
    val peakFrequencyHz: Float,
    val tremorPower: Float,
    val rmsAmplitude: Float,
    val confidencePercent: Int,
    val classificationLabel: String
) {
    val timeRangeText: String
        get() {
            val startMin = (offsetStartSeconds / 60).toInt()
            val startSec = (offsetStartSeconds % 60).toInt()
            val endSecTotal = offsetStartSeconds + durationSeconds
            val endMin = (endSecTotal / 60).toInt()
            val endSec = (endSecTotal % 60).toInt()
            return String.format(Locale.US, "%02d:%02d - %02d:%02d", startMin, startSec, endMin, endSec)
        }
}

/**
 * Gross motion or impact artifact identified and removed from the clinical analysis.
 */
data class RejectedArtifactEvent(
    val artifactId: Int,
    val offsetStartSeconds: Float,
    val durationSeconds: Float,
    val artifactType: String,
    val rejectionReason: String,
    val rmsAcceleration: Float,
    val jerk: Float
) {
    val timeRangeText: String
        get() {
            val startMin = (offsetStartSeconds / 60).toInt()
            val startSec = (offsetStartSeconds % 60).toInt()
            val endSecTotal = offsetStartSeconds + durationSeconds
            val endMin = (endSecTotal / 60).toInt()
            val endSec = (endSecTotal % 60).toInt()
            return String.format(Locale.US, "%02d:%02d - %02d:%02d", startMin, startSec, endMin, endSec)
        }
}

/**
 * Comprehensive spike detection report that contrasts genuine Parkinsonian tremor episodes
 * against rejected daily physical artifacts (walking, running, phone falls).
 */
data class TremorSpikeReport(
    val totalTrialDurationSeconds: Float,
    val detectedSpikes: List<TremorSpikeEvent>,
    val rejectedArtifacts: List<RejectedArtifactEvent>,
    val totalTremorDurationSeconds: Float,
    val tremorBurdenPercent: Float,
    val cleanRestDurationSeconds: Float,
    val rejectedArtifactDurationSeconds: Float
)

/**
 * Detector that inspects windowed kinematic and spectral metrics to isolate genuine Parkinsonian
 * tremor spikes while removing voluntary gross motor activity and violent impact artifacts.
 */
object TremorSpikeDetector {

    const val IMPACT_JERK_THRESHOLD = 25.0f // m/s^3 (sudden drop / collision)
    const val IMPACT_RMS_THRESHOLD = 3.0f   // m/s^2 (violent jar)

    fun analyzeWindows(
        windows: List<WindowAnalysisResult>,
        totalDurationSeconds: Float,
        windowStepSeconds: Float = 2.5f,
        windowDurationSeconds: Float = 5.0f
    ): TremorSpikeReport {
        if (windows.isEmpty()) {
            return TremorSpikeReport(
                totalTrialDurationSeconds = totalDurationSeconds,
                detectedSpikes = emptyList(),
                rejectedArtifacts = emptyList(),
                totalTremorDurationSeconds = 0f,
                tremorBurdenPercent = 0f,
                cleanRestDurationSeconds = totalDurationSeconds,
                rejectedArtifactDurationSeconds = 0f
            )
        }

        val spikes = mutableListOf<TremorSpikeEvent>()
        val artifacts = mutableListOf<RejectedArtifactEvent>()

        var totalTremorSec = 0f
        var cleanRestSec = 0f
        var artifactSec = 0f

        var spikeCounter = 1
        var artifactCounter = 1

        for (w in windows) {
            val offsetSec = (w.windowIndex * windowStepSeconds).coerceAtMost(max(0f, totalDurationSeconds - windowDurationSeconds))
            val feats = w.features

            // Check 1: Severe impact / phone drop
            if (feats.jerk >= IMPACT_JERK_THRESHOLD || feats.rmsAcceleration >= IMPACT_RMS_THRESHOLD) {
                artifacts.add(
                    RejectedArtifactEvent(
                        artifactId = artifactCounter++,
                        offsetStartSeconds = offsetSec,
                        durationSeconds = windowDurationSeconds,
                        artifactType = "Phone Drop / Shock Impact",
                        rejectionReason = "Extreme jerk (${String.format(Locale.US, "%.1f", feats.jerk)} m/s³) and acceleration spike discarded.",
                        rmsAcceleration = feats.rmsAcceleration,
                        jerk = feats.jerk
                    )
                )
                artifactSec += windowStepSeconds
                continue
            }

            // Check 2: Ambulatory Gross Motion (Walking / Running / Voluntary Gestures)
            if (w.baselineRuleClassification == TremorClassification.IRREGULAR_MOTION ||
                (feats.tremorBandPowerRatio < 0.40f && feats.rmsAcceleration >= 0.15f)
            ) {
                artifacts.add(
                    RejectedArtifactEvent(
                        artifactId = artifactCounter++,
                        offsetStartSeconds = offsetSec,
                        durationSeconds = windowDurationSeconds,
                        artifactType = "Ambulatory Gross Motion",
                        rejectionReason = "Walking/running broadband pattern with low tremor ratio (${String.format(Locale.US, "%.0f%%", feats.tremorBandPowerRatio * 100)}) filtered out.",
                        rmsAcceleration = feats.rmsAcceleration,
                        jerk = feats.jerk
                    )
                )
                artifactSec += windowStepSeconds
                continue
            }

            // Check 3: Genuine Parkinsonian Tremor Spike
            if (w.baselineRuleClassification == TremorClassification.RHYTHMIC_MOTION ||
                (feats.dominantFrequencyHz in 3.0f..8.0f && feats.tremorBandPowerRatio >= 0.40f && feats.tremorBandPower >= 0.05f)
            ) {
                val confidence = ((feats.tremorBandPowerRatio * 0.7f + (feats.tremorBandPower / 1.0f).coerceIn(0f, 0.3f)) * 100)
                    .toInt().coerceIn(50, 99)

                val label = if (feats.dominantFrequencyHz <= 6.0f) {
                    "Parkinsonian Resting Tremor"
                } else {
                    "Parkinsonian Postural Tremor"
                }

                spikes.add(
                    TremorSpikeEvent(
                        spikeId = spikeCounter++,
                        offsetStartSeconds = offsetSec,
                        durationSeconds = windowDurationSeconds,
                        peakFrequencyHz = feats.dominantFrequencyHz,
                        tremorPower = feats.tremorBandPower,
                        rmsAmplitude = feats.rmsAcceleration,
                        confidencePercent = confidence,
                        classificationLabel = label
                    )
                )
                totalTremorSec += windowStepSeconds
                continue
            }

            // Check 4: Quiescent baseline rest (clean non-tremor state)
            cleanRestSec += windowStepSeconds
        }

        // Tremor burden percentage relative to clean observation time
        val validObservationTime = (totalDurationSeconds - artifactSec).coerceAtLeast(1.0f)
        val burdenPercent = ((totalTremorSec / validObservationTime) * 100f).coerceIn(0f, 100f)

        return TremorSpikeReport(
            totalTrialDurationSeconds = totalDurationSeconds,
            detectedSpikes = spikes,
            rejectedArtifacts = artifacts,
            totalTremorDurationSeconds = totalTremorSec,
            tremorBurdenPercent = burdenPercent,
            cleanRestDurationSeconds = cleanRestSec,
            rejectedArtifactDurationSeconds = artifactSec
        )
    }
}
