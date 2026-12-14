package com.vvce.tremortracker.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class FeatureExtractorTest {

    @Test
    fun testFeatureExtractionAndOnnxContract() {
        val fs = 50.0f
        val n = 250 // 5 seconds
        val targetFreq = 5.0f

        val signal = FloatArray(n) { i ->
            val t = i / fs
            sin(2.0 * PI * targetFreq * t).toFloat()
        }

        val (features, psd) = FeatureExtractor.extractFeatures(signal, fs, personalBaselinePower = null)

        // RMS of sine wave with amplitude 1.0 is ~ 1/sqrt(2) = 0.707
        assertEquals(0.707f, features.rmsAcceleration, 0.05f)

        // Dominant frequency
        assertEquals(5.0f, features.dominantFrequencyHz, 0.5f)

        // Jerk RMS of sin(2*pi*f*t) is 2*pi*f * rms = 2 * pi * 5 * 0.707 ~ 22.2 m/s^3
        assertTrue("Jerk RMS should reflect derivative (Actual: ${features.jerk})", features.jerk > 15.0f)

        // Tremor index without calibration must be null
        assertNull("Uncalibrated tremorIndex must be null", features.tremorIndex)

        // Verify ONNX feature array length and ordering
        val onnxFeatures = features.toOnnxFeatureArray()
        assertEquals(6, onnxFeatures.size)
        assertEquals(features.dominantFrequencyHz, onnxFeatures[0], 0.001f)
        assertEquals(features.tremorBandPower, onnxFeatures[1], 0.001f)
        assertEquals(features.tremorBandPowerRatio, onnxFeatures[2], 0.001f)
        assertEquals(features.rmsAcceleration, onnxFeatures[3], 0.001f)
        assertEquals(features.jerk, onnxFeatures[4], 0.001f)
        assertEquals(features.spectralEntropy, onnxFeatures[5], 0.001f)
    }
}
