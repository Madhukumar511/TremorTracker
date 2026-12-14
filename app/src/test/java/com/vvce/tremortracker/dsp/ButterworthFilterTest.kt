package com.vvce.tremortracker.dsp

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

class ButterworthFilterTest {

    private fun measureGainAtFrequency(
        filter: ButterworthFilter,
        freqHz: Float,
        fs: Float = 100.0f,
        numSamples: Int = 500
    ): Float {
        // Pure sine wave with amplitude 1.0 (RMS = 1/sqrt(2) = 0.7071)
        val input = FloatArray(numSamples) { i ->
            sin(2.0 * PI * freqHz * (i / fs)).toFloat()
        }
        val output = filter.filterTremorBand(input)

        // Evaluate RMS in steady state (last 250 samples)
        val steadyState = output.sliceArray(250 until numSamples)
        var sumSq = 0.0
        for (x in steadyState) sumSq += (x * x).toDouble()
        val outRms = sqrt(sumSq / steadyState.size).toFloat()
        val inRms = 0.7071f
        return outRms / inRms
    }

    @Test
    fun testMeasuredFrequencyResponseAtOneFiveTwelveTwentyFiveHz() {
        val fs = 100.0f
        val filter = ButterworthFilter(samplingRateHz = fs)

        val gain1Hz = measureGainAtFrequency(filter, 1.0f, fs)
        val gain5Hz = measureGainAtFrequency(filter, 5.0f, fs)
        val gain12Hz = measureGainAtFrequency(filter, 12.0f, fs)
        val gain25Hz = measureGainAtFrequency(filter, 25.0f, fs)

        // 1.0 Hz: Stopband attenuation (< 0.25, > 12 dB attenuation)
        assertTrue("1 Hz gain should be strongly attenuated (< 0.25, actual: $gain1Hz)", gain1Hz < 0.25f)

        // 5.0 Hz: Passband transmission (> 0.70)
        assertTrue("5 Hz gain should be in passband (> 0.70, actual: $gain5Hz)", gain5Hz > 0.70f)

        // 12.0 Hz: Upper cutoff edge (~ -3 dB, between 0.45 and 0.85)
        assertTrue("12 Hz gain should be at cutoff (~0.707, actual: $gain12Hz)", gain12Hz in 0.45f..0.85f)

        // 25.0 Hz: High frequency stopband attenuation (< 0.25)
        assertTrue("25 Hz gain should be strongly attenuated (< 0.25, actual: $gain25Hz)", gain25Hz < 0.25f)
    }

    @Test
    fun testTremorBandpassIsolates5HzOverDriftAndHighFreq() {
        val fs = 50.0f
        val filter = ButterworthFilter(samplingRateHz = fs)

        val n = 300 // 6 seconds
        val signal = FloatArray(n) { i ->
            val t = i / fs
            val dcAndDrift = 9.81f + (1.5f * sin(2.0 * PI * 0.2 * t)).toFloat()
            val tremor = (1.0f * sin(2.0 * PI * 5.0 * t)).toFloat()
            val highNoise = (1.0f * sin(2.0 * PI * 20.0 * t)).toFloat()
            dcAndDrift + tremor + highNoise
        }

        val filtered = filter.process(signal)
        val steadyState = filtered.sliceArray(100 until n)

        val mean = steadyState.average().toFloat()
        assertTrue("Mean of filtered signal should be ~0 (Actual: $mean)", kotlin.math.abs(mean) < 0.15f)

        var sumSq = 0.0
        for (x in steadyState) sumSq += (x * x).toDouble()
        val rms = sqrt(sumSq / steadyState.size).toFloat()
        assertTrue("RMS should preserve 5 Hz band (Actual: $rms)", rms in 0.5f..1.1f)
    }
}
