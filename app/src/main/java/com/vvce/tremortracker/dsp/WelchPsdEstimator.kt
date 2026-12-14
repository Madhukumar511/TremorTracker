package com.vvce.tremortracker.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Computes Welch's Power Spectral Density (PSD) estimate by averaging Hann-windowed
 * periodograms across overlapping sub-segments, and derives frequency-domain tremor metrics.
 */
object WelchPsdEstimator {

    private const val DEFAULT_SEGMENT_DURATION_SECONDS = 2.0f
    private const val SEGMENT_OVERLAP_RATIO = 0.50f

    /**
     * Estimates the one-sided PSD spectrum of the input signal using Welch's method.
     * Safely handles short inputs (>= 2 samples) without throwing.
     */
    fun computePsd(
        signal: FloatArray,
        samplingRateHz: Float,
        segmentDurationSeconds: Float = DEFAULT_SEGMENT_DURATION_SECONDS
    ): PsdSpectrum {
        if (signal.size < 2 || samplingRateHz <= 0f) {
            return PsdSpectrum(FloatArray(0), FloatArray(0))
        }

        val segmentLen = if (signal.size < 16) {
            signal.size
        } else {
            (segmentDurationSeconds * samplingRateHz).roundToInt().coerceIn(16, signal.size)
        }

        val step = (segmentLen * (1.0f - SEGMENT_OVERLAP_RATIO)).roundToInt().coerceAtLeast(1)
        val nFft = FastFourierTransform.nextPowerOfTwo(max(segmentLen, 128))

        // Precompute Hann window and energy normalization factor S2
        val hannWindow = DoubleArray(segmentLen)
        var s2 = 0.0
        val denom = max(1, segmentLen - 1)
        for (i in 0 until segmentLen) {
            val w = 0.5 * (1.0 - cos(2.0 * PI * i / denom))
            hannWindow[i] = w
            s2 += w * w
        }
        if (s2 <= 0.0) s2 = 1.0

        val numFreqBins = (nFft / 2) + 1
        val psdSum = DoubleArray(numFreqBins)
        var segmentCount = 0

        var start = 0
        while (start + segmentLen <= signal.size) {
            val real = DoubleArray(nFft)
            val imag = DoubleArray(nFft)

            for (i in 0 until segmentLen) {
                real[i] = signal[start + i].toDouble() * hannWindow[i]
            }

            FastFourierTransform.transform(real, imag)

            // Periodogram calculation: scale to one-sided density ((m/s^2)^2 / Hz)
            val scale = 2.0 / (samplingRateHz.toDouble() * s2)
            for (k in 0 until numFreqBins) {
                val magSq = real[k] * real[k] + imag[k] * imag[k]
                val binScale = if (k == 0 || k == numFreqBins - 1) scale * 0.5 else scale
                psdSum[k] += magSq * binScale
            }

            segmentCount++
            start += step
        }

        // If no full segment fit (fallback to available signal)
        if (segmentCount == 0) {
            val real = DoubleArray(nFft)
            val imag = DoubleArray(nFft)
            val actualLen = signal.size
            var localS2 = 0.0
            val localDenom = max(1, actualLen - 1)
            for (i in 0 until actualLen) {
                val w = 0.5 * (1.0 - cos(2.0 * PI * i / localDenom))
                real[i] = signal[i].toDouble() * w
                localS2 += w * w
            }
            if (localS2 <= 0.0) localS2 = 1.0
            FastFourierTransform.transform(real, imag)
            val scale = 2.0 / (samplingRateHz.toDouble() * localS2)
            for (k in 0 until numFreqBins) {
                val magSq = real[k] * real[k] + imag[k] * imag[k]
                val binScale = if (k == 0 || k == numFreqBins - 1) scale * 0.5 else scale
                psdSum[k] = magSq * binScale
            }
            segmentCount = 1
        }

        val freqsHz = FloatArray(numFreqBins)
        val psd = FloatArray(numFreqBins)
        val df = samplingRateHz / nFft.toFloat()

        for (k in 0 until numFreqBins) {
            freqsHz[k] = k * df
            psd[k] = (psdSum[k] / segmentCount.toDouble()).toFloat()
        }

        return PsdSpectrum(freqsHz, psd)
    }

    /**
     * Finds the dominant peak frequency strictly within [minFreqHz, maxFreqHz].
     */
    fun findDominantFrequency(
        psd: PsdSpectrum,
        minFreqHz: Float = 3.0f,
        maxFreqHz: Float = 12.0f
    ): Float {
        if (psd.frequenciesHz.isEmpty()) return minFreqHz
        var peakFreq = minFreqHz
        var maxPower = -1.0f

        for (i in psd.frequenciesHz.indices) {
            val f = psd.frequenciesHz[i]
            if (f in minFreqHz..maxFreqHz) {
                val p = psd.powerSpectralDensity[i]
                if (p > maxPower) {
                    maxPower = p
                    peakFreq = f
                }
            }
        }
        return peakFreq
    }

    /**
     * Computes integrated band power using trapezoidal numerical integration over [fMin, fMax].
     */
    fun integrateBandPower(
        psd: PsdSpectrum,
        fMin: Float,
        fMax: Float
    ): Float {
        val f = psd.frequenciesHz
        val p = psd.powerSpectralDensity
        if (f.size < 2 || p.size < 2) return 0.0f

        var totalPower = 0.0

        for (i in 0 until f.size - 1) {
            val f0 = f[i]
            val f1 = f[i + 1]

            val overlapStart = max(f0, fMin)
            val overlapEnd = kotlin.math.min(f1, fMax)

            if (overlapStart < overlapEnd) {
                val df = (overlapEnd - overlapStart).toDouble()
                val alpha0 = if (f1 > f0) ((overlapStart - f0) / (f1 - f0)).toDouble() else 0.0
                val alpha1 = if (f1 > f0) ((overlapEnd - f0) / (f1 - f0)).toDouble() else 1.0

                val p0 = (p[i].toDouble() + alpha0 * (p[i + 1] - p[i]))
                val p1 = (p[i].toDouble() + alpha1 * (p[i + 1] - p[i]))

                totalPower += 0.5 * (p0 + p1) * df
            }
        }

        return totalPower.toFloat().coerceAtLeast(0.0f)
    }

    /**
     * Calculates normalized Shannon spectral entropy across [fMin, fMax].
     * Zero-power signals (sum of band power <= 1e-12) return 0.0f (no distributed spectral activity).
     */
    fun computeSpectralEntropy(
        psd: PsdSpectrum,
        fMin: Float = 0.5f,
        fMax: Float = 12.0f
    ): Float {
        val f = psd.frequenciesHz
        val p = psd.powerSpectralDensity
        if (f.isEmpty() || p.isEmpty()) return 0.0f

        var sumP = 0.0
        val bandPowers = mutableListOf<Double>()

        for (i in f.indices) {
            if (f[i] in fMin..fMax) {
                val power = p[i].toDouble()
                bandPowers.add(power)
                sumP += power
            }
        }

        // Defined result for zero/near-zero band power: no distributed spectral energy -> 0.0
        if (bandPowers.size <= 1 || sumP <= 1e-12) {
            return 0.0f
        }

        var entropy = 0.0
        for (power in bandPowers) {
            if (power > 0.0) {
                val prob = power / sumP
                if (prob > 0.0) {
                    entropy -= prob * ln(prob)
                }
            }
        }

        val maxEntropy = ln(bandPowers.size.toDouble())
        if (maxEntropy <= 0.0) return 0.0f

        return (entropy / maxEntropy).toFloat().coerceIn(0.0f, 1.0f)
    }
}
