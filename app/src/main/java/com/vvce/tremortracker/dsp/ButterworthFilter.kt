package com.vvce.tremortracker.dsp

/**
 * Butterworth digital filtering pipeline:
 *
 * Implements:
 * 1. DC mean removal to eliminate step-response ringing at initial sample boundary.
 * 2. 0.5-1.0 Hz high-pass 2nd-order Butterworth filter for slow postural drift.
 * 3. 3.0-12.0 Hz bandpass filter implemented as a cascade of a 2nd-order high-pass (at 3.0 Hz)
 *    and a 2nd-order low-pass (at 12.0 Hz) section (4th-order cascade), isolating the tremor band.
 */
class ButterworthFilter(
    val samplingRateHz: Float,
    val driftCutoffHz: Float = 0.5f,
    val bandpassLowCutoffHz: Float = 3.0f,
    val bandpassHighCutoffHz: Float = 12.0f
) {
    init {
        val nyquist = samplingRateHz / 2.0f
        require(bandpassHighCutoffHz < nyquist) {
            "Upper cutoff ($bandpassHighCutoffHz Hz) must be strictly below Nyquist ($nyquist Hz)."
        }
        require(bandpassLowCutoffHz < bandpassHighCutoffHz) {
            "Lower cutoff ($bandpassLowCutoffHz Hz) must be strictly less than upper cutoff ($bandpassHighCutoffHz Hz)."
        }
        require(driftCutoffHz > 0.0f && driftCutoffHz < bandpassLowCutoffHz) {
            "Drift cutoff ($driftCutoffHz Hz) must be strictly between 0 and $bandpassLowCutoffHz Hz."
        }
    }

    private val driftHighPass = BiquadFilter.createHighPass(
        driftCutoffHz.toDouble(),
        samplingRateHz.toDouble()
    )

    private val bandpassStage1HighPass = BiquadFilter.createHighPass(
        bandpassLowCutoffHz.toDouble(),
        samplingRateHz.toDouble()
    )

    private val bandpassStage2LowPass = BiquadFilter.createLowPass(
        bandpassHighCutoffHz.toDouble(),
        samplingRateHz.toDouble()
    )

    /**
     * Removes gravity DC offset and baseline postural drift (< 0.5 Hz).
     */
    fun removeGravityAndDrift(signal: FloatArray): FloatArray {
        driftHighPass.reset()
        return driftHighPass.filter(signal)
    }

    /**
     * Subtracts the window DC mean before applying the 0.5 Hz drift high-pass filter
     * so step-startup transients near zero are minimized (matching Python ButterworthFilter.remove_gravity_and_drift).
     */
    fun removeGravityAndDriftZeroMean(rawSignal: FloatArray): FloatArray {
        if (rawSignal.isEmpty()) return FloatArray(0)
        var sum = 0.0
        for (x in rawSignal) sum += x.toDouble()
        val mean = (sum / rawSignal.size).toFloat()
        val centered = FloatArray(rawSignal.size) { i -> rawSignal[i] - mean }
        return removeGravityAndDrift(centered)
    }

    /**
     * Applies the 3.0 - 12.0 Hz Butterworth bandpass cascade (2nd-order HP + 2nd-order LP).
     */
    fun filterTremorBand(signal: FloatArray): FloatArray {
        bandpassStage1HighPass.reset()
        bandpassStage2LowPass.reset()
        val highPassed = bandpassStage1HighPass.filter(signal)
        return bandpassStage2LowPass.filter(highPassed)
    }

    /**
     * Complete sequential pipeline:
     * 1. Detrends DC mean to suppress initial step transient at t=0
     * 2. Gravity drift high-pass filtering (0.5 Hz)
     * 3. 3-12 Hz bandpass cascade
     */
    fun process(rawSignal: FloatArray): FloatArray {
        if (rawSignal.isEmpty()) return FloatArray(0)

        // Pre-subtract mean to prevent step response ringing from 9.81 m/s^2 DC offset
        var sum = 0.0
        for (x in rawSignal) sum += x.toDouble()
        val mean = (sum / rawSignal.size).toFloat()

        val centered = FloatArray(rawSignal.size) { i -> rawSignal[i] - mean }
        val driftRemoved = removeGravityAndDrift(centered)
        return filterTremorBand(driftRemoved)
    }
}
