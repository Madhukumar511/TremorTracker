package com.vvce.tremortracker.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

class BiquadFilterTest {

    @Test
    fun testLowPassAttenuation() {
        val fs = 100.0
        val fc = 10.0
        val filter = BiquadFilter.createLowPass(fc, fs)

        // Generate 2 Hz signal (in passband) and 40 Hz signal (in stopband)
        val numSamples = 200
        val passSignal = FloatArray(numSamples) { i -> sin(2.0 * PI * 2.0 * i / fs).toFloat() }
        val stopSignal = FloatArray(numSamples) { i -> sin(2.0 * PI * 40.0 * i / fs).toFloat() }

        val filteredPass = filter.filter(passSignal)
        val filteredStop = filter.filter(stopSignal)

        // Calculate steady-state RMS (ignoring first 50 samples transient)
        val rmsPass = rms(filteredPass.sliceArray(50 until numSamples))
        val rmsStop = rms(filteredStop.sliceArray(50 until numSamples))

        // 2 Hz signal should pass with high gain (> 0.8), 40 Hz should be strongly attenuated (< 0.2)
        assertTrue("Passband 2Hz signal should pass (RMS: $rmsPass)", rmsPass > 0.6f)
        assertTrue("Stopband 40Hz signal should be attenuated (RMS: $rmsStop)", rmsStop < 0.2f)
    }

    @Test
    fun testHighPassDcRejection() {
        val fs = 50.0
        val fc = 1.0
        val filter = BiquadFilter.createHighPass(fc, fs)

        // Constant DC signal of 9.81 m/s^2 (gravity)
        val dcSignal = FloatArray(150) { 9.81f }
        val filteredDc = filter.filter(dcSignal)

        // In steady state, DC must be completely blocked (near zero)
        val steadyStateMax = filteredDc.sliceArray(80 until 150).map { kotlin.math.abs(it) }.maxOrNull() ?: 10f
        assertTrue("Highpass filter must reject constant DC offset (Max: $steadyStateMax)", steadyStateMax < 0.1f)
    }

    private fun rms(samples: FloatArray): Float {
        var sumSq = 0.0
        for (s in samples) sumSq += (s * s).toDouble()
        return sqrt(sumSq / samples.size).toFloat()
    }
}
