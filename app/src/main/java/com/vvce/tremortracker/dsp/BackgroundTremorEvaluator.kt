package com.vvce.tremortracker.dsp

import com.vvce.tremortracker.ml.InferenceResult
import java.util.Locale

data class BackgroundScanAssessment(
    val isHighTremor: Boolean,
    val peakFrequencyHz: Float?,
    val tremorBandPower: Float?,
    val tremorBurdenPercent: Float,
    val spikeCount: Int,
    val mlElevatedProbability: Float?,
    val summaryMessage: String
)

/**
 * Evaluates a 2-minute duty-cycled background scan to determine whether high rhythmic 3-8 Hz
 * tremor occurred while rejecting walking/impact artifacts.
 */
object BackgroundTremorEvaluator {

    const val MIN_SCAN_DURATION_SECONDS = 10f
    const val MAX_ARTIFACT_RATIO = 0.70f

    fun evaluate(
        dsp: SessionDspResult?,
        mlResult: InferenceResult? = null
    ): BackgroundScanAssessment {
        if (dsp == null || !dsp.validation.isValid || dsp.validation.durationSeconds < MIN_SCAN_DURATION_SECONDS) {
            return BackgroundScanAssessment(
                isHighTremor = false,
                peakFrequencyHz = null,
                tremorBandPower = null,
                tremorBurdenPercent = 0f,
                spikeCount = 0,
                mlElevatedProbability = null,
                summaryMessage = "Insufficient motion capture in scan window."
            )
        }

        val spikeReport = dsp.spikeReport
        val spikes = spikeReport?.detectedSpikes.orEmpty()
        val burden = spikeReport?.tremorBurdenPercent ?: 0f
        val totalDuration = dsp.validation.durationSeconds.coerceAtLeast(1f)
        val artifactRatio = (spikeReport?.rejectedArtifactDurationSeconds ?: 0f) / totalDuration

        val peakHz = dsp.dominantFrequencyHz?.takeIf { it.isFinite() && it > 0f }
            ?: spikes.maxByOrNull { it.tremorPower }?.peakFrequencyHz
        val bandPower = dsp.tremorBandPower?.takeIf { it.isFinite() && it >= 0f }
        val maxSpikePower = spikes.maxOfOrNull { it.tremorPower } ?: 0f
        val hasTremorBandPeak = (peakHz != null && peakHz in 3.0f..8.0f) ||
            spikes.any { it.peakFrequencyHz in 3.0f..8.0f }

        val mlSuccess = mlResult as? InferenceResult.Success
        val mlProb = mlSuccess?.probabilities?.getOrNull(1)?.takeIf { it.isFinite() }

        val artifactOverload = artifactRatio >= MAX_ARTIFACT_RATIO
        val mlConfirmedHigh = !artifactOverload &&
            mlSuccess != null &&
            (mlProb ?: 0f) >= 0.60f &&
            mlSuccess.elevatedWindowsCount >= 2 &&
            spikes.size >= 2 &&
            ((bandPower ?: 0f) >= 0.12f || maxSpikePower >= 0.15f) &&
            burden >= 10f

        val dspConfirmedHigh = !artifactOverload &&
            hasTremorBandPeak &&
            spikes.size >= 3 &&
            (maxSpikePower >= 0.35f || (bandPower ?: 0f) >= 0.25f || burden >= 25f)

        val isHigh = mlConfirmedHigh || dspConfirmedHigh

        val msg = if (isHigh) {
            val hzText = peakHz?.let { String.format(Locale.US, "%.1f Hz", it) } ?: "3–8 Hz"
            String.format(
                Locale.US,
                "Peak %s • %d episode(s) across %.0f%% of scan",
                hzText,
                spikes.size,
                burden
            )
        } else {
            "No sustained high tremor detected."
        }

        return BackgroundScanAssessment(
            isHighTremor = isHigh,
            peakFrequencyHz = peakHz,
            tremorBandPower = bandPower,
            tremorBurdenPercent = burden,
            spikeCount = spikes.size,
            mlElevatedProbability = mlProb,
            summaryMessage = msg
        )
    }
}
