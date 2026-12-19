package com.vvce.tremortracker.dsp

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.ln1p
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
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

    /**
     * Extracts the 18-feature SO(3) rotation-invariant time + spectral + dynamical vector from
     * tri-axial 0.5 Hz drift-removed (dx, dy, dz) and 3-12 Hz filtered (fx, fy, fz) streams.
     * Matches Python ml_tooling/ingest_pads.py extract_3axis_window_features 1:1.
     */
    fun extractTriAxialFeatures(
        dx: FloatArray,
        dy: FloatArray,
        dz: FloatArray,
        fx: FloatArray,
        fy: FloatArray,
        fz: FloatArray,
        samplingRateHz: Float,
        personalBaselinePower: Float? = null
    ): Pair<TremorFeatures, PsdSpectrum> {
        val n = fx.size
        require(n >= 2) { "Signal must have at least 2 samples for feature extraction." }
        require(dx.size == n && dy.size == n && dz.size == n && fy.size == n && fz.size == n) {
            "All tri-axial arrays must have identical length ($n)."
        }
        require(samplingRateHz > 0f) { "Sampling rate must be positive." }

        val pxD = WelchPsdEstimator.computePsd(dx, samplingRateHz)
        val pyD = WelchPsdEstimator.computePsd(dy, samplingRateHz)
        val pzD = WelchPsdEstimator.computePsd(dz, samplingRateHz)
        val psdD = sumSpectra(pxD, pyD, pzD)

        val pxF = WelchPsdEstimator.computePsd(fx, samplingRateHz)
        val pyF = WelchPsdEstimator.computePsd(fy, samplingRateHz)
        val pzF = WelchPsdEstimator.computePsd(fz, samplingRateHz)
        val psdF = sumSpectra(pxF, pyF, pzF)

        val domFreq = WelchPsdEstimator.findDominantFrequency(psdF, 3.0f, 12.0f)
        val pLow = WelchPsdEstimator.integrateBandPower(psdD, 0.5f, 3.0f)
        val pTremor = WelchPsdEstimator.integrateBandPower(psdD, 3.0f, 8.0f)
        val pCore = WelchPsdEstimator.integrateBandPower(psdD, 3.5f, 6.5f)
        val pHigh = WelchPsdEstimator.integrateBandPower(psdD, 8.0f, 12.0f)
        val pTot = pLow + pTremor + pHigh

        val ratioTrue = (if (pTot > 0.0f) pTremor / pTot else 0.0f).coerceIn(0.0f, 1.0f)
        val ratioCore = (if (pTot > 0.0f) pCore / pTot else 0.0f).coerceIn(0.0f, 1.0f)
        val logLowToTremor = ln1p(pLow.toDouble() / max(pTremor.toDouble(), 1e-9)).toFloat()

        var sumFx = 0.0
        var sumFy = 0.0
        var sumFz = 0.0
        var sumSqF = 0.0
        var sumSqD = 0.0
        var cxx = 0.0
        var cxy = 0.0
        var cxz = 0.0
        var cyy = 0.0
        var cyz = 0.0
        var czz = 0.0

        for (i in 0 until n) {
            val fxi = fx[i].toDouble()
            val fyi = fy[i].toDouble()
            val fzi = fz[i].toDouble()
            val dxi = dx[i].toDouble()
            val dyi = dy[i].toDouble()
            val dzi = dz[i].toDouble()

            sumFx += fxi
            sumFy += fyi
            sumFz += fzi
            sumSqF += fxi * fxi + fyi * fyi + fzi * fzi
            sumSqD += dxi * dxi + dyi * dyi + dzi * dzi

            cxx += fxi * fxi
            cxy += fxi * fyi
            cxz += fxi * fzi
            cyy += fyi * fyi
            cyz += fyi * fzi
            czz += fzi * fzi
        }

        val energy3d = sumSqF / n
        val meanFx = sumFx / n
        val meanFy = sumFy / n
        val meanFz = sumFz / n
        val meanNormSq = meanFx * meanFx + meanFy * meanFy + meanFz * meanFz
        val variance3d = (energy3d - meanNormSq).coerceAtLeast(0.0)
        val rms3d = sqrt(energy3d).toFloat()
        val rmsDrift3d = sqrt(sumSqD / n).toFloat()

        val fsD = samplingRateHz.toDouble()
        var sumJerkSq = 0.0
        for (i in 1 until n) {
            val jx = (fx[i] - fx[i - 1]).toDouble() * fsD
            val jy = (fy[i] - fy[i - 1]).toDouble() * fsD
            val jz = (fz[i] - fz[i - 1]).toDouble() * fsD
            sumJerkSq += jx * jx + jy * jy + jz * jz
        }
        val jerk3d = sqrt(sumJerkSq / (n - 1)).toFloat()

        val entBroad = WelchPsdEstimator.computeSpectralEntropy(psdD, 0.5f, 12.0f)
        val entTremor = WelchPsdEstimator.computeSpectralEntropy(psdF, 3.0f, 12.0f)

        val peakProminence = computePeakProminence(psdD)
        val pPeakBand = WelchPsdEstimator.integrateBandPower(
            psdF,
            max(3.0f, domFreq - 0.8f),
            min(12.0f, domFreq + 0.8f)
        )
        val pFTotal = WelchPsdEstimator.integrateBandPower(psdF, 3.0f, 12.0f)
        val peakSharpness = (if (pFTotal > 1e-12f) pPeakBand / pFTotal else 0.0f).coerceIn(0.0f, 1.0f)
        val spectralFlatness = computeSpectralFlatness(psdF)

        val invN = 1.0 / n
        val eigSum = (cxx + cyy + czz) * invN
        val axisPolarization = if (eigSum > 1e-12) {
            val eigMax = maxEigenvalueSymmetric3x3(
                cxx * invN, cxy * invN, cxz * invN,
                cyy * invN, cyz * invN, czz * invN
            )
            (eigMax / eigSum).coerceIn(0.0, 1.0).toFloat()
        } else {
            0.3333f
        }

        val autocorrPeak3d = computeAutocorrPeak3d(fx, fy, fz, sumSqF, fsD)
        val temporalStationarity = computeTemporalStationarity(fx, fy, fz)

        val tremorIndex: Float? = null

        val features = TremorFeatures(
            dominantFrequencyHz = domFreq,
            tremorBandPower = pTremor,
            totalBandPower = pTot,
            tremorBandPowerRatio = ratioTrue,
            rmsAcceleration = rms3d,
            variance = variance3d.toFloat(),
            standardDeviation = sqrt(variance3d).toFloat(),
            energy = energy3d.toFloat(),
            jerk = jerk3d,
            spectralEntropy = entBroad,
            tremorIndex = tremorIndex,
            logTremorBandPower = ln1p(pTremor.toDouble() * 1000.0).toFloat(),
            logLowBandPower = ln1p(pLow.toDouble() * 1000.0).toFloat(),
            coreBandPowerRatio = ratioCore,
            logLowToTremorRatio = logLowToTremor,
            rmsDrift3d = rmsDrift3d,
            spectralEntropyTremor = entTremor,
            peakProminence = peakProminence,
            peakSharpness = peakSharpness,
            spectralFlatness = spectralFlatness,
            axisPolarization = axisPolarization,
            autocorrPeak3d = autocorrPeak3d,
            temporalStationarity = temporalStationarity
        )

        return Pair(features, psdD)
    }

    private fun sumSpectra(px: PsdSpectrum, py: PsdSpectrum, pz: PsdSpectrum): PsdSpectrum {
        val len = minOf(px.powerSpectralDensity.size, py.powerSpectralDensity.size, pz.powerSpectralDensity.size)
        if (len == 0) return PsdSpectrum(FloatArray(0), FloatArray(0))
        val summed = FloatArray(len) { i ->
            px.powerSpectralDensity[i] + py.powerSpectralDensity[i] + pz.powerSpectralDensity[i]
        }
        return PsdSpectrum(px.frequenciesHz.copyOfRange(0, len), summed)
    }

    private fun computePeakProminence(psdD: PsdSpectrum): Float {
        val freqs = psdD.frequenciesHz
        val vals = psdD.powerSpectralDensity
        val allList = mutableListOf<Double>()
        var peak3to12 = 0.0
        var has3to12 = false

        for (i in freqs.indices) {
            val f = freqs[i]
            val v = vals[i].toDouble()
            if (f in 0.5f..12.0f) {
                allList.add(v)
            }
            if (f in 3.0f..12.0f) {
                if (!has3to12 || v > peak3to12) {
                    peak3to12 = v
                    has3to12 = true
                }
            }
        }
        val med = if (allList.isNotEmpty()) {
            allList.sort()
            val mid = allList.size / 2
            if (allList.size % 2 == 1) allList[mid] else 0.5 * (allList[mid - 1] + allList[mid])
        } else {
            0.0
        }
        return ln1p(peak3to12 / max(med, 1e-9)).toFloat()
    }

    private fun computeSpectralFlatness(psdF: PsdSpectrum): Float {
        val freqs = psdF.frequenciesHz
        val vals = psdF.powerSpectralDensity
        var sumBins = 0.0
        var sumLogBins = 0.0
        var count = 0
        for (i in freqs.indices) {
            if (freqs[i] in 3.0f..12.0f) {
                val b = max(vals[i].toDouble(), 1e-15)
                sumBins += b
                sumLogBins += ln(b)
                count++
            }
        }
        if (count == 0) return 1.0f
        val meanBins = sumBins / count
        if (meanBins <= 1e-12) return 1.0f
        val geomMean = exp(sumLogBins / count)
        return (geomMean / meanBins).coerceIn(0.0, 1.0).toFloat()
    }

    private fun maxEigenvalueSymmetric3x3(
        c00: Double, c01: Double, c02: Double,
        c11: Double, c12: Double, c22: Double
    ): Double {
        val a = arrayOf(
            doubleArrayOf(c00, c01, c02),
            doubleArrayOf(c01, c11, c12),
            doubleArrayOf(c02, c12, c22)
        )
        repeat(24) {
            var p = 0
            var q = 1
            var maxOff = abs(a[0][1])
            if (abs(a[0][2]) > maxOff) {
                maxOff = abs(a[0][2]); p = 0; q = 2
            }
            if (abs(a[1][2]) > maxOff) {
                maxOff = abs(a[1][2]); p = 1; q = 2
            }
            if (maxOff <= 1e-15) return@repeat

            val app = a[p][p]
            val aqq = a[q][q]
            val apq = a[p][q]
            val tau = (aqq - app) / (2.0 * apq)
            val t = if (tau >= 0.0) 1.0 / (tau + sqrt(1.0 + tau * tau)) else -1.0 / (-tau + sqrt(1.0 + tau * tau))
            val c = 1.0 / sqrt(1.0 + t * t)
            val s = t * c
            val s2 = s * s
            val c2 = c * c

            a[p][p] = c2 * app - 2.0 * s * c * apq + s2 * aqq
            a[q][q] = s2 * app + 2.0 * s * c * apq + c2 * aqq
            a[p][q] = 0.0
            a[q][p] = 0.0

            val r = 3 - p - q
            val arp = a[r][p]
            val arq = a[r][q]
            a[r][p] = c * arp - s * arq
            a[p][r] = a[r][p]
            a[r][q] = s * arp + c * arq
            a[q][r] = a[r][q]
        }
        return max(a[0][0], max(a[1][1], a[2][2]))
    }

    private fun computeAutocorrPeak3d(
        fx: FloatArray,
        fy: FloatArray,
        fz: FloatArray,
        eTotal: Double,
        fs: Double
    ): Float {
        if (eTotal <= 1e-12) return 0.0f
        val n = fx.size
        val lagMin = max(1, (fs / 8.5).roundToInt())
        val lagMax = min(n - 2, (fs / 3.0).roundToInt())
        if (lagMax < lagMin) return 0.0f

        var bestAc = Double.NEGATIVE_INFINITY
        for (lag in lagMin..lagMax) {
            var dot = 0.0
            for (i in 0 until n - lag) {
                dot += fx[i].toDouble() * fx[i + lag].toDouble() +
                        fy[i].toDouble() * fy[i + lag].toDouble() +
                        fz[i].toDouble() * fz[i + lag].toDouble()
            }
            val ac = dot / eTotal
            if (ac > bestAc) bestAc = ac
        }
        return bestAc.coerceIn(-1.0, 1.0).toFloat()
    }

    private fun computeTemporalStationarity(
        fx: FloatArray,
        fy: FloatArray,
        fz: FloatArray
    ): Float {
        val n = fx.size
        val mid = n / 2
        if (mid == 0 || n - mid == 0) return 1.0f

        var s1 = 0.0
        for (i in 0 until mid) {
            val x = fx[i].toDouble()
            val y = fy[i].toDouble()
            val z = fz[i].toDouble()
            s1 += x * x + y * y + z * z
        }
        var s2 = 0.0
        for (i in mid until n) {
            val x = fx[i].toDouble()
            val y = fy[i].toDouble()
            val z = fz[i].toDouble()
            s2 += x * x + y * y + z * z
        }
        val e1 = s1 / mid
        val e2 = s2 / (n - mid)
        val hi = max(e1, e2)
        return if (hi > 1e-12) (min(e1, e2) / hi).coerceIn(0.0, 1.0).toFloat() else 1.0f
    }
}
