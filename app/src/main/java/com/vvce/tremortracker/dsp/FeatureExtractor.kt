package com.vvce.tremortracker.dsp

import kotlin.math.sqrt

/**
 * Extracts multi-domain time and spectral features from resampled and filtered kinematic streams.
 */
object FeatureExtractor {

    /**
     * Extracts full temporal and spectral features from a filtered acceleration segment.
     *
     * @param filteredSignal 3-12 Hz Butterworth-filtered acceleration magnitude.
     * @param samplingRateHz Uniform sampling frequency in Hz.
     * @param personalBaselinePower Unused until a defined, clinically tested calibration formula exists.
     *                              Remains null to avoid fabricating normalized metrics.
     */
    fun extractFeatures(
        filteredSignal: FloatArray,
        samplingRateHz: Float,
        personalBaselinePower: Float? = null
    ): Pair<TremorFeatures, PsdSpectrum> {
        require(filteredSignal.size >= 2) { "Signal must have at least 2 samples for feature extraction." }
        require(samplingRateHz > 0f) { "Sampling rate must be positive." }

        val n = filteredSignal.size

        // Time-domain metrics
        var sum = 0.0
        var sumSq = 0.0
        for (x in filteredSignal) {
            val d = x.toDouble()
            sum += d
            sumSq += d * d
        }

        val mean = sum / n
        val meanSq = sumSq / n
        val variance = (meanSq - (mean * mean)).coerceAtLeast(0.0)
        val standardDeviation = sqrt(variance).toFloat()
        val rmsAcceleration = sqrt(meanSq).toFloat()
        val energy = meanSq.toFloat()

        // Jerk: RMS finite-difference derivative of filtered acceleration on the uniform grid
        // j[n] = (a_filt[n] - a_filt[n-1]) * fs
        var sumJerkSq = 0.0
        val fsD = samplingRateHz.toDouble()
        for (i in 1 until n) {
            val diff = (filteredSignal[i] - filteredSignal[i - 1]).toDouble() * fsD
            sumJerkSq += diff * diff
        }
        val jerkRms = sqrt(sumJerkSq / (n - 1)).toFloat()

        // Spectral-domain metrics via Welch PSD
        val psd = WelchPsdEstimator.computePsd(filteredSignal, samplingRateHz)
        val dominantFrequencyHz = WelchPsdEstimator.findDominantFrequency(psd, 3.0f, 12.0f)
        val tremorBandPower = WelchPsdEstimator.integrateBandPower(psd, 3.0f, 8.0f)
        val totalBandPower = WelchPsdEstimator.integrateBandPower(psd, 0.5f, 12.0f)

        val tremorBandPowerRatio = if (totalBandPower > 0.0f) {
            (tremorBandPower / totalBandPower).coerceIn(0.0f, 1.0f)
        } else {
            0.0f
        }

        val spectralEntropy = WelchPsdEstimator.computeSpectralEntropy(psd, 0.5f, 12.0f)

        // Strict non-fabrication: tremorIndex remains null until an empirical personal calibration exists
        val tremorIndex: Float? = null

        val features = TremorFeatures(
            dominantFrequencyHz = dominantFrequencyHz,
            tremorBandPower = tremorBandPower,
            totalBandPower = totalBandPower,
            tremorBandPowerRatio = tremorBandPowerRatio,
            rmsAcceleration = rmsAcceleration,
            variance = variance.toFloat(),
            standardDeviation = standardDeviation,
            energy = energy,
            jerk = jerkRms,
            spectralEntropy = spectralEntropy,
            tremorIndex = tremorIndex
        )

        return Pair(features, psd)
    }
}
