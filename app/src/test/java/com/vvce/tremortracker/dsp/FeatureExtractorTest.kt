package com.vvce.tremortracker.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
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

        // Verify 18-feature ONNX feature array length and ordering
        val onnxFeatures = features.toOnnxFeatureArray()
        assertEquals(18, onnxFeatures.size)
        assertEquals(features.dominantFrequencyHz, onnxFeatures[0], 0.001f)
        assertEquals(features.tremorBandPowerRatio, onnxFeatures[3], 0.001f)
        assertEquals(features.rmsAcceleration, onnxFeatures[6], 0.001f)
        assertEquals(features.jerk, onnxFeatures[8], 0.001f)
        assertEquals(features.spectralEntropy, onnxFeatures[9], 0.001f)
        assertEquals(features.tremorBandPower, onnxFeatures[17], 0.001f)
    }

    @Test
    fun testTriAxialPythonToKotlinNumericalParity() {
        val fs = 50.0f
        val total = 500 // 10 seconds at 50 Hz
        val ax = FloatArray(total) { i -> (0.45 * sin(2.0 * PI * 5.0 * (i / fs))).toFloat() }
        val ay = FloatArray(total) { i -> (0.25 * cos(2.0 * PI * 5.0 * (i / fs))).toFloat() }
        val az = FloatArray(total) { i -> (9.81 + 0.30 * sin(2.0 * PI * 1.2 * (i / fs))).toFloat() }

        val filter = ButterworthFilter(samplingRateHz = fs)
        val dx = filter.removeGravityAndDriftZeroMean(ax)
        val fx = filter.filterTremorBand(dx)
        val dy = filter.removeGravityAndDriftZeroMean(ay)
        val fy = filter.filterTremorBand(dy)
        val dz = filter.removeGravityAndDriftZeroMean(az)
        val fz = filter.filterTremorBand(dz)

        val (features, _) = FeatureExtractor.extractTriAxialFeatures(
            dx = dx.copyOfRange(125, 375),
            dy = dy.copyOfRange(125, 375),
            dz = dz.copyOfRange(125, 375),
            fx = fx.copyOfRange(125, 375),
            fy = fy.copyOfRange(125, 375),
            fz = fz.copyOfRange(125, 375),
            samplingRateHz = fs
        )

        val expectedPython = floatArrayOf(
            5.078125f, 4.8940055f, 3.7861535f, 0.7545953f, 0.7545492f, 0.2815728f,
            0.343212f, 0.419728f, 10.5511794f, 0.4966551f, 0.358248f, 11.0843823f,
            0.9856024f, 9.71e-05f, 0.7573485f, 0.9522157f, 0.9999989f, 0.1324872f
        )
        val actualKotlin = features.toOnnxFeatureArray()
        assertEquals(18, actualKotlin.size)
        for (idx in expectedPython.indices) {
            assertEquals("Feature index $idx parity mismatch", expectedPython[idx], actualKotlin[idx], 1e-3f)
        }
    }
}
