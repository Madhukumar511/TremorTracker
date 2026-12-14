package com.vvce.tremortracker.dsp

import com.vvce.tremortracker.data.model.TremorClassification
import com.vvce.tremortracker.data.model.TremorSeverityBand

/**
 * Result of sensor data validation for an IMU trial.
 */
data class ValidationResult(
    val isValid: Boolean,
    val sampleCount: Int,
    val meanSamplingRateHz: Float,
    val jitterStdDevMs: Float,
    val durationSeconds: Float,
    val errorMessage: String? = null
)

/**
 * Uniformly resampled signal ready for digital filtering and spectral analysis.
 */
data class ResampledSignal(
    val timestampsNs: LongArray,
    val values: FloatArray,
    val samplingRateHz: Float
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as ResampledSignal
        if (!timestampsNs.contentEquals(other.timestampsNs)) return false
        if (!values.contentEquals(other.values)) return false
        if (samplingRateHz != other.samplingRateHz) return false
        return true
    }

    override fun hashCode(): Int {
        var result = timestampsNs.contentHashCode()
        result = 31 * result + values.contentHashCode()
        result = 31 * result + samplingRateHz.hashCode()
        return result
    }
}

/**
 * A discrete time window of resampled and filtered data.
 */
data class DspWindow(
    val windowIndex: Int,
    val startTimestampNs: Long,
    val endTimestampNs: Long,
    val rawSamples: FloatArray,
    val filteredSamples: FloatArray,
    val samplingRateHz: Float
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as DspWindow
        return windowIndex == other.windowIndex &&
                startTimestampNs == other.startTimestampNs &&
                endTimestampNs == other.endTimestampNs &&
                rawSamples.contentEquals(other.rawSamples) &&
                filteredSamples.contentEquals(other.filteredSamples) &&
                samplingRateHz == other.samplingRateHz
    }

    override fun hashCode(): Int {
        var result = windowIndex
        result = 31 * result + startTimestampNs.hashCode()
        result = 31 * result + endTimestampNs.hashCode()
        result = 31 * result + rawSamples.contentHashCode()
        result = 31 * result + filteredSamples.contentHashCode()
        result = 31 * result + samplingRateHz.hashCode()
        return result
    }
}

/**
 * Power Spectral Density (PSD) estimate.
 */
data class PsdSpectrum(
    val frequenciesHz: FloatArray,
    val powerSpectralDensity: FloatArray
) {
    /**
     * Converts to a list of (frequency, PSD) pairs for UI visualization.
     */
    fun toPointList(): List<Pair<Float, Float>> {
        val points = ArrayList<Pair<Float, Float>>(frequenciesHz.size)
        for (i in frequenciesHz.indices) {
            points.add(Pair(frequenciesHz[i], powerSpectralDensity[i]))
        }
        return points
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as PsdSpectrum
        return frequenciesHz.contentEquals(other.frequenciesHz) &&
                powerSpectralDensity.contentEquals(other.powerSpectralDensity)
    }

    override fun hashCode(): Int {
        var result = frequenciesHz.contentHashCode()
        result = 31 * result + powerSpectralDensity.contentHashCode()
        return result
    }
}

/**
 * Multi-domain kinematic and spectral feature set extracted from a 5.0s window or session.
 *
 * Feature definitions:
 * 1. dominantFrequencyHz: Peak spectral frequency in [3.0, 12.0] Hz from Welch PSD (Hz).
 * 2. tremorBandPower: Numerical integral of Welch PSD over [3.0, 8.0] Hz ((m/s^2)^2).
 * 3. totalBandPower: Numerical integral of Welch PSD over [0.5, 12.0] Hz ((m/s^2)^2).
 * 4. tremorBandPowerRatio: tremorBandPower / totalBandPower (dimensionless, [0.0, 1.0]).
 * 5. rmsAcceleration: sqrt(1/N * sum(a_filt[i]^2)) on 3-12 Hz filtered acceleration magnitude (m/s^2).
 * 6. variance: 1/N * sum((a_filt[i] - mean)^2) of filtered acceleration magnitude ((m/s^2)^2).
 * 7. standardDeviation: sqrt(variance) (m/s^2).
 * 8. energy: 1/N * sum(a_filt[i]^2) ((m/s^2)^2).
 * 9. jerk: RMS finite-difference derivative of filtered acceleration on the uniform grid:
 *          j[n] = (a_filt[n] - a_filt[n-1]) / dt, jerk_rms = sqrt(1/(N-1) * sum(j[n]^2)) (m/s^3).
 * 10. spectralEntropy: Normalized Shannon entropy of discrete PSD bins in [0.5, 12.0] Hz ([0.0, 1.0]).
 * 11. tremorIndex: Nullable relative index; set to null unless a validated calibration exists.
 */
data class TremorFeatures(
    val dominantFrequencyHz: Float,
    val tremorBandPower: Float,
    val totalBandPower: Float,
    val tremorBandPowerRatio: Float,
    val rmsAcceleration: Float,
    val variance: Float,
    val standardDeviation: Float,
    val energy: Float,
    val jerk: Float,
    val spectralEntropy: Float,
    val tremorIndex: Float? = null
) {
    /**
     * Serializes to the exact agreed 6-feature float32 array contract for ONNX inference.
     * Order:
     * 0: dominant_frequency_hz
     * 1: tremor_band_power
     * 2: tremor_band_power_ratio
     * 3: rms_acceleration
     * 4: jerk
     * 5: spectral_entropy
     */
    fun toOnnxFeatureArray(): FloatArray = floatArrayOf(
        dominantFrequencyHz,
        tremorBandPower,
        tremorBandPowerRatio,
        rmsAcceleration,
        jerk,
        spectralEntropy
    )
}

/**
 * Analysis outcome for an individual 5-second window.
 */
data class WindowAnalysisResult(
    val windowIndex: Int,
    val startTimestampNs: Long,
    val endTimestampNs: Long,
    val features: TremorFeatures,
    val baselineRuleClassification: TremorClassification,
    val severityBand: TremorSeverityBand = TremorSeverityBand.UNKNOWN
)

/**
 * Complete session analysis outcome produced by TremorDspPipeline.
 * Note: All classifications here represent transparent non-diagnostic baseline rules,
 * distinctly separated from ONNX inference results and provenance.
 */
data class SessionDspResult(
    val validation: ValidationResult,
    val windows: List<WindowAnalysisResult>,
    val aggregateFeatures: TremorFeatures?,
    val dominantFrequencyHz: Float?,
    val tremorBandPower: Float?,
    val tremorBandPowerRatio: Float?,
    val rmsAcceleration: Float?,
    val jerk: Float?,
    val spectralEntropy: Float?,
    val tremorIndex: Float? = null,
    val baselineRuleClassification: TremorClassification,
    val severityBand: TremorSeverityBand = TremorSeverityBand.UNKNOWN,
    val psdSpectrum: List<Pair<Float, Float>>,
    val filteredWaveformMagnitude: FloatArray,
    val spikeReport: TremorSpikeReport? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as SessionDspResult
        return validation == other.validation &&
                windows == other.windows &&
                aggregateFeatures == other.aggregateFeatures &&
                dominantFrequencyHz == other.dominantFrequencyHz &&
                tremorBandPower == other.tremorBandPower &&
                tremorBandPowerRatio == other.tremorBandPowerRatio &&
                rmsAcceleration == other.rmsAcceleration &&
                jerk == other.jerk &&
                spectralEntropy == other.spectralEntropy &&
                tremorIndex == other.tremorIndex &&
                baselineRuleClassification == other.baselineRuleClassification &&
                severityBand == other.severityBand &&
                psdSpectrum == other.psdSpectrum &&
                filteredWaveformMagnitude.contentEquals(other.filteredWaveformMagnitude) &&
                spikeReport == other.spikeReport
    }

    override fun hashCode(): Int {
        var result = validation.hashCode()
        result = 31 * result + windows.hashCode()
        result = 31 * result + (aggregateFeatures?.hashCode() ?: 0)
        result = 31 * result + (dominantFrequencyHz?.hashCode() ?: 0)
        result = 31 * result + (tremorBandPower?.hashCode() ?: 0)
        result = 31 * result + (tremorBandPowerRatio?.hashCode() ?: 0)
        result = 31 * result + (rmsAcceleration?.hashCode() ?: 0)
        result = 31 * result + (jerk?.hashCode() ?: 0)
        result = 31 * result + (spectralEntropy?.hashCode() ?: 0)
        result = 31 * result + (tremorIndex?.hashCode() ?: 0)
        result = 31 * result + baselineRuleClassification.hashCode()
        result = 31 * result + severityBand.hashCode()
        result = 31 * result + psdSpectrum.hashCode()
        result = 31 * result + filteredWaveformMagnitude.contentHashCode()
        result = 31 * result + (spikeReport?.hashCode() ?: 0)
        return result
    }
}
