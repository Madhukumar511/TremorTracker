package com.vvce.tremortracker.dsp

import kotlin.math.PI
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Direct Form II Transposed Biquad IIR Filter section:
 *
 * H(z) = (b0 + b1*z^-1 + b2*z^-2) / (1 + a1*z^-1 + a2*z^-2)
 *
 * Direct Form II Transposed provides superior numerical stability and minimized
 * quantization error for fixed-rate floating point streaming.
 */
class BiquadFilter(
    val b0: Double,
    val b1: Double,
    val b2: Double,
    val a1: Double,
    val a2: Double
) {
    private var z1: Double = 0.0
    private var z2: Double = 0.0

    /**
     * Filters an individual sample.
     */
    fun process(x: Double): Double {
        val y = b0 * x + z1
        z1 = b1 * x - a1 * y + z2
        z2 = b2 * x - a2 * y
        return y
    }

    /**
     * Filters an entire array of floats in-place or returning a new array.
     */
    fun filter(input: FloatArray): FloatArray {
        reset()
        val output = FloatArray(input.size)
        for (i in input.indices) {
            output[i] = process(input[i].toDouble()).toFloat()
        }
        return output
    }

    /**
     * Resets filter internal delay state registers to zero.
     */
    fun reset() {
        z1 = 0.0
        z2 = 0.0
    }

    companion object {
        private const val SQRT2 = 1.4142135623730951

        /**
         * Creates a 2nd-order Butterworth low-pass biquad section using bilinear transform.
         */
        fun createLowPass(cutoffHz: Double, samplingRateHz: Double): BiquadFilter {
            require(cutoffHz > 0.0 && cutoffHz < samplingRateHz / 2.0) {
                "Cutoff ($cutoffHz Hz) must be strictly between 0 and Nyquist (${samplingRateHz / 2.0} Hz)."
            }
            val k = tan(PI * cutoffHz / samplingRateHz)
            val k2 = k * k
            val norm = 1.0 / (1.0 + SQRT2 * k + k2)

            val b0 = k2 * norm
            val b1 = 2.0 * b0
            val b2 = b0
            val a1 = 2.0 * (k2 - 1.0) * norm
            val a2 = (1.0 - SQRT2 * k + k2) * norm

            return BiquadFilter(b0, b1, b2, a1, a2)
        }

        /**
         * Creates a 2nd-order Butterworth high-pass biquad section using bilinear transform.
         */
        fun createHighPass(cutoffHz: Double, samplingRateHz: Double): BiquadFilter {
            require(cutoffHz > 0.0 && cutoffHz < samplingRateHz / 2.0) {
                "Cutoff ($cutoffHz Hz) must be strictly between 0 and Nyquist (${samplingRateHz / 2.0} Hz)."
            }
            val k = tan(PI * cutoffHz / samplingRateHz)
            val k2 = k * k
            val norm = 1.0 / (1.0 + SQRT2 * k + k2)

            val b0 = 1.0 * norm
            val b1 = -2.0 * b0
            val b2 = b0
            val a1 = 2.0 * (k2 - 1.0) * norm
            val a2 = (1.0 - SQRT2 * k + k2) * norm

            return BiquadFilter(b0, b1, b2, a1, a2)
        }
    }
}
