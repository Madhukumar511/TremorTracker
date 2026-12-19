package com.vvce.tremortracker.dsp

import com.vvce.tremortracker.data.model.SynchronizedImuSample
import com.vvce.tremortracker.data.model.TremorClassification
import com.vvce.tremortracker.data.model.TremorSeverityBand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class TremorDspPipelineTest {

    @Test
    fun testEndToEndPipelineOnRhythmicTremorSignal() {
        val fs = 50.0f
        val duration = 15.0f // standard 15s session
        val totalSamples = (duration * fs).toInt() // 750 samples

        // Simulate 5 Hz tremor with 9.81 m/s^2 gravity offset and small random jitter
        val samples = mutableListOf<SynchronizedImuSample>()
        for (i in 0 until totalSamples) {
            val t = i / fs
            val ax = (0.8f * sin(2.0 * PI * 5.0 * t)).toFloat()
            val ay = (0.2f * sin(2.0 * PI * 5.0 * t)).toFloat()
            val az = 9.81f + (0.5f * sin(2.0 * PI * 5.0 * t)).toFloat()

            samples.add(
                SynchronizedImuSample(
                    timestampNs = i * 20_000_000L,
                    accelX = ax,
                    accelY = ay,
                    accelZ = az,
                    accelAccuracy = 3
                )
            )
        }

        val result = TremorDspPipeline.processSession(samples, targetFs = 50.0f)

        // Validation passed
        assertTrue(result.validation.isValid)
        assertEquals(750, result.validation.sampleCount)

        // Exactly 5 windows for 15s trial (5s window, 2.5s step)
        assertEquals(5, result.windows.size)

        // Dominant frequency identified close to 5 Hz
        assertNotNull(result.dominantFrequencyHz)
        assertEquals(5.0f, result.dominantFrequencyHz!!, 0.5f)

        // Rhythmic motion classification
        assertEquals(TremorClassification.RHYTHMIC_MOTION, result.baselineRuleClassification)

        // Uncalibrated severity band must be UNKNOWN
        assertEquals(TremorSeverityBand.UNKNOWN, result.severityBand)
        assertNull(result.tremorIndex)

        // PSD spectrum generated for UI
        assertTrue(result.psdSpectrum.isNotEmpty())

        // Filtered waveform non-empty
        assertEquals(totalSamples, result.filteredWaveformMagnitude.size)
    }

    @Test
    fun testEndToEndPipelineOnRestingSteadySignal() {
        val fs = 50.0f
        val duration = 10.0f
        val totalSamples = (duration * fs).toInt()

        // Pure steady rest (only 9.81 gravity + negligible sensor noise)
        val samples = (0 until totalSamples).map { i ->
            SynchronizedImuSample(
                timestampNs = i * 20_000_000L,
                accelX = 0.01f,
                accelY = -0.01f,
                accelZ = 9.81f,
                accelAccuracy = 3
            )
        }

        val result = TremorDspPipeline.processSession(samples, targetFs = 50.0f)

        assertTrue(result.validation.isValid)
        assertEquals(TremorClassification.LOW_MOTION, result.baselineRuleClassification)
        assertEquals(TremorSeverityBand.UNKNOWN, result.severityBand)
    }

    @Test
    fun testHorizontalTremorOrthogonalToGravityIsPreserved() {
        val fs = 50.0f
        val totalSamples = (15.0f * fs).toInt()
        val samples = (0 until totalSamples).map { i ->
            val t = i / fs
            SynchronizedImuSample(
                timestampNs = i * 20_000_000L,
                accelX = (0.55f * sin(2.0 * PI * 5.0 * t)).toFloat(),
                accelY = 0.0f,
                accelZ = 9.81f,
                accelAccuracy = 3
            )
        }

        val result = TremorDspPipeline.processSession(samples, targetFs = 50.0f)

        assertTrue(result.validation.isValid)
        assertEquals(5, result.windows.size)
        assertNotNull(result.dominantFrequencyHz)
        assertEquals(5.0f, result.dominantFrequencyHz!!, 0.5f)
        assertEquals(TremorClassification.RHYTHMIC_MOTION, result.baselineRuleClassification)
        val agg = result.aggregateFeatures!!
        assertEquals(18, agg.toOnnxFeatureArray().size)
        assertTrue("Expected polarized uniaxial horizontal tremor, got ${agg.axisPolarization}", agg.axisPolarization > 0.90f)
    }
}
