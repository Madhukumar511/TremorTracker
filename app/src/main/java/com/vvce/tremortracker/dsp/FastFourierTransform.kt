package com.vvce.tremortracker.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Radix-2 Cooley-Tukey Fast Fourier Transform (FFT) implementation.
 * Self-contained, zero-dependency, pure Kotlin algorithm.
 */
object FastFourierTransform {

    /**
     * Computes the next power of 2 greater than or equal to n.
     */
    fun nextPowerOfTwo(n: Int): Int {
        var p = 1
        while (p < n) {
            p = p shl 1
        }
        return p
    }

    /**
     * Executes in-place forward Radix-2 Cooley-Tukey FFT on real and imaginary arrays.
     * Arrays must have identical length equal to a power of 2.
     */
    fun transform(real: DoubleArray, imag: DoubleArray) {
        val n = real.size
        require(n == imag.size) { "Real and imaginary arrays must have identical length." }
        require((n and (n - 1)) == 0 && n > 0) { "FFT array length ($n) must be a power of 2." }

        // Bit-reversal permutation
        var j = 0
        for (i in 0 until n - 1) {
            if (i < j) {
                val tempR = real[i]
                real[i] = real[j]
                real[j] = tempR

                val tempI = imag[i]
                imag[i] = imag[j]
                imag[j] = tempI
            }
            var k = n shr 1
            while (k <= j) {
                j -= k
                k = k shr 1
            }
            j += k
        }

        // Cooley-Tukey butterfly computations
        var len = 2
        while (len <= n) {
            val angle = -2.0 * PI / len
            val wlenR = cos(angle)
            val wlenI = sin(angle)
            var i = 0
            while (i < n) {
                var wR = 1.0
                var wI = 0.0
                val halfLen = len shr 1
                for (k in 0 until halfLen) {
                    val uR = real[i + k]
                    val uI = imag[i + k]
                    val targetIdx = i + k + halfLen
                    val vR = real[targetIdx] * wR - imag[targetIdx] * wI
                    val vI = real[targetIdx] * wI + imag[targetIdx] * wR

                    real[i + k] = uR + vR
                    imag[i + k] = uI + vI
                    real[targetIdx] = uR - vR
                    imag[targetIdx] = uI - vI

                    val nextWR = wR * wlenR - wI * wlenI
                    wI = wR * wlenI + wI * wlenR
                    wR = nextWR
                }
                i += len
            }
            len = len shl 1
        }
    }
}
