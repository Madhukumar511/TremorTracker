package com.vvce.tremortracker.dsp

import com.vvce.tremortracker.data.model.SynchronizedImuSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TimestampResamplerTest {

    @Test
    fun testUniformResamplingSpacing() {
        val targetFs = 50.0f
        val stepNs = 20_000_000L

        // Generate slightly jittered samples (e.g. 19-21 ms intervals) over 6 seconds
        val samples = mutableListOf<SynchronizedImuSample>()
        var currentTs = 1_000_000_000L
        for (i in 0 until 300) {
            val jitter = if (i % 2 == 0) -1_000_000L else 1_000_000L
            currentTs += 20_000_000L + jitter
            samples.add(
                SynchronizedImuSample(
                    timestampNs = currentTs,
                    accelX = 1.0f,
                    accelY = 2.0f,
                    accelZ = 2.0f, // magnitude = sqrt(1+4+4) = 3.0
                    accelAccuracy = 3
                )
            )
        }

        val resampled = TimestampResampler.resampleMagnitude(samples, targetFs)

        // Verify uniform timestamps
        assertEquals(50.0f, resampled.samplingRateHz, 0.001f)
        for (k in 0 until resampled.timestampsNs.size - 1) {
            val dt = resampled.timestampsNs[k + 1] - resampled.timestampsNs[k]
            assertEquals(stepNs, dt)
        }

        // Verify magnitude interpolated correctly (~3.0)
        for (v in resampled.values) {
            assertEquals(3.0f, v, 0.01f)
        }
    }

    @Test
    fun testNonMonotonicInputThrows() {
        val samples = listOf(
            SynchronizedImuSample(100L, 0f, 0f, 9.8f, 3),
            SynchronizedImuSample(90L, 0f, 0f, 9.8f, 3) // non-monotonic
        )
        assertThrows(IllegalArgumentException::class.java) {
            TimestampResampler.resampleMagnitude(samples, 50.0f)
        }
    }
}
