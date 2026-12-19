package com.vvce.tremortracker.dsp

import com.vvce.tremortracker.data.model.TremorClassification
import com.vvce.tremortracker.ml.InferenceResult
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundTremorEvaluatorTest {

    private fun buildDspResult(
        durationSeconds: Float = 120f,
        isValid: Boolean = true,
        dominantHz: Float = 4.8f,
        bandPower: Float = 0.40f,
        spikeCount: Int = 5,
        spikePower: Float = 0.45f,
        burdenPercent: Float = 35f,
        artifactDurationSec: Float = 5f
    ): SessionDspResult {
        val spikes = List(spikeCount) { idx ->
            TremorSpikeEvent(
                spikeId = idx + 1,
                offsetStartSeconds = idx * 10f,
                durationSeconds = 5f,
                peakFrequencyHz = dominantHz,
                tremorPower = spikePower,
                rmsAmplitude = 0.6f,
                confidencePercent = 88,
                classificationLabel = "Parkinsonian Resting Tremor"
            )
        }
        return SessionDspResult(
            validation = ValidationResult(
                isValid = isValid,
                sampleCount = (durationSeconds * 50).toInt(),
                meanSamplingRateHz = 50f,
                jitterStdDevMs = 1.2f,
                durationSeconds = durationSeconds
            ),
            windows = emptyList(),
            aggregateFeatures = null,
            dominantFrequencyHz = dominantHz,
            tremorBandPower = bandPower,
            tremorBandPowerRatio = 0.68f,
            rmsAcceleration = 0.55f,
            jerk = 4.5f,
            spectralEntropy = 0.42f,
            tremorIndex = null,
            baselineRuleClassification = TremorClassification.RHYTHMIC_MOTION,
            psdSpectrum = emptyList(),
            filteredWaveformMagnitude = FloatArray(0),
            spikeReport = TremorSpikeReport(
                totalTrialDurationSeconds = durationSeconds,
                detectedSpikes = spikes,
                rejectedArtifacts = emptyList(),
                totalTremorDurationSeconds = burdenPercent * durationSeconds / 100f,
                tremorBurdenPercent = burdenPercent,
                cleanRestDurationSeconds = durationSeconds - artifactDurationSec,
                rejectedArtifactDurationSeconds = artifactDurationSec
            )
        )
    }

    @Test
    fun evaluate_triggersAlertForSustainedHighTremorInBand() {
        val dsp = buildDspResult(
            dominantHz = 4.8f,
            bandPower = 0.42f,
            spikeCount = 4,
            spikePower = 0.45f,
            burdenPercent = 32f
        )
        val ml = InferenceResult.Success(
            predictedClassIndex = 1,
            predictedLabel = "Elevated Tremor Risk",
            probabilities = floatArrayOf(0.18f, 0.82f),
            executionTimeMs = 12L,
            windowCount = 10,
            elevatedWindowsCount = 6
        )

        val result = BackgroundTremorEvaluator.evaluate(dsp, ml)
        assertTrue(result.isHighTremor)
    }

    @Test
    fun evaluate_suppressesAlertForQuietLowMotionScan() {
        val dsp = buildDspResult(
            dominantHz = 4.1f,
            bandPower = 0.001f,
            spikeCount = 0,
            spikePower = 0f,
            burdenPercent = 0f
        )

        val result = BackgroundTremorEvaluator.evaluate(dsp, null)
        assertFalse(result.isHighTremor)
    }

    @Test
    fun evaluate_suppressesAlertWhenWalkingArtifactsDominateScan() {
        val dsp = buildDspResult(
            durationSeconds = 120f,
            dominantHz = 4.5f,
            bandPower = 0.45f,
            spikeCount = 4,
            spikePower = 0.50f,
            burdenPercent = 35f,
            artifactDurationSec = 95f // 79% artifacts -> walking/jostling
        )

        val result = BackgroundTremorEvaluator.evaluate(dsp, null)
        assertFalse(result.isHighTremor)
    }

    @Test
    fun evaluate_suppressesAlertForTooShortInvalidScan() {
        val dsp = buildDspResult(durationSeconds = 4f, isValid = false)
        assertFalse(BackgroundTremorEvaluator.evaluate(dsp, null).isHighTremor)
    }
}
