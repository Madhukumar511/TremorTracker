package com.vvce.tremortracker.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class WelchPsdEstimatorTest {

    @Test
    fun testSyntheticSinusoidPeakIdentification() {
        val fs = 50.0f
        val duration = 10.0f
        val n = (duration * fs).toInt()
        val targetFreq = 5.0f // 5 Hz tremor component

        // Pure 5 Hz sine wave
        val signal = FloatArray(n) { i ->
            val t = i / fs
            sin(2.0 * PI * targetFreq * t).toFloat()
        }

        val psd = WelchPsdEstimator.computePsd(signal, fs)
        val dominantFreq = WelchPsdEstimator.findDominantFrequency(psd, 3.0f, 12.0f)

        // Dominant frequency should be identified close to 5.0 Hz
        assertEquals(5.0f, dominantFreq, 0.5f)

        // Band power in 3-8 Hz should dominate total 0.5-12 Hz power
        val tremorPower = WelchPsdEstimator.integrateBandPower(psd, 3.0f, 8.0f)
        val totalPower = WelchPsdEstimator.integrateBandPower(psd, 0.5f, 12.0f)
        val ratio = tremorPower / totalPower

        assertTrue("Tremor band power ratio should be > 0.8 for pure 5Hz wave (Actual: $ratio)", ratio > 0.8f)

        // Spectral entropy should be concentrated/low for pure sinusoidal signal
        val entropy = WelchPsdEstimator.computeSpectralEntropy(psd, 0.5f, 12.0f)
        assertTrue("Spectral entropy should be concentrated/low for pure sinusoid (Actual: $entropy)", entropy < 0.65f)
    }

    @Test
    fun testZeroPowerSignalEntropyIsZero() {
        val fs = 50.0f
        val flatZero = FloatArray(250) { 0.0f }
        val psd = WelchPsdEstimator.computePsd(flatZero, fs)
        val entropy = WelchPsdEstimator.computeSpectralEntropy(psd, 0.5f, 12.0f)

        assertEquals(0.0f, entropy, 0.0001f)
    }

    @Test
    fun testEmptyOrShortSignalHandling() {
        // 1. Length 0 (Empty)
        val emptyPsd = WelchPsdEstimator.computePsd(FloatArray(0), 50.0f)
        assertEquals(0, emptyPsd.frequenciesHz.size)
        assertEquals(3.0f, WelchPsdEstimator.findDominantFrequency(emptyPsd, 3.0f, 12.0f), 0.001f)
        assertEquals(0.0f, WelchPsdEstimator.integrateBandPower(emptyPsd, 3.0f, 8.0f), 0.001f)
        assertEquals(0.0f, WelchPsdEstimator.computeSpectralEntropy(emptyPsd, 0.5f, 12.0f), 0.001f)

        // 2. Length 1 (Under minimum 2 samples threshold)
        val singleSamplePsd = WelchPsdEstimator.computePsd(floatArrayOf(1.0f), 50.0f)
        assertEquals(0, singleSamplePsd.frequenciesHz.size)

        // 3. Short slices (2 to 15 samples): must execute safely without throwing coerceIn exceptions
        val shortLengths = 2..15
        for (len in shortLengths) {
            val shortSignal = FloatArray(len) { i -> (i + 1).toFloat() }
            val psd = WelchPsdEstimator.computePsd(shortSignal, 50.0f)

            assertTrue("PSD frequencies should not be empty for len=$len", psd.frequenciesHz.isNotEmpty())
            assertTrue("PSD power bins should not be empty for len=$len", psd.powerSpectralDensity.isNotEmpty())

            val domFreq = WelchPsdEstimator.findDominantFrequency(psd, 3.0f, 12.0f)
            assertTrue("Dominant frequency should be in [3, 12] for len=$len", domFreq in 3.0f..12.0f)

            val bandPower = WelchPsdEstimator.integrateBandPower(psd, 3.0f, 8.0f)
            assertTrue("Band power should be non-negative for len=$len", bandPower >= 0.0f)

            val entropy = WelchPsdEstimator.computeSpectralEntropy(psd, 0.5f, 12.0f)
            assertTrue("Entropy should be in [0, 1] for len=$len", entropy in 0.0f..1.0f)
        }
    }
}
