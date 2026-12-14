package com.vvce.tremortracker.dsp

import com.vvce.tremortracker.data.model.SynchronizedImuSample
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SensorDataValidatorTest {

    private fun createSample(
        timestampNs: Long,
        ax: Float = 0f,
        ay: Float = 0f,
        az: Float = 9.8f,
        gx: Float? = null,
        gy: Float? = null,
        gz: Float? = null
    ): SynchronizedImuSample {
        return SynchronizedImuSample(
            timestampNs = timestampNs,
            accelX = ax,
            accelY = ay,
            accelZ = az,
            accelAccuracy = 3,
            gyroX = gx,
            gyroY = gy,
            gyroZ = gz
        )
    }

    @Test
    fun testEmptySamplesInvalid() {
        val res = SensorDataValidator.validate(emptyList())
        assertFalse(res.isValid)
    }

    @Test
    fun testShortDurationInvalid() {
        // Only 2 seconds at 50 Hz (100 samples)
        val samples = (0 until 100).map { i ->
            createSample(timestampNs = i * 20_000_000L)
        }
        val res = SensorDataValidator.validate(samples)
        assertFalse(res.isValid)
        assertTrue(res.errorMessage?.contains("5.0s") == true)
    }

    @Test
    fun testNonMonotonicTimestampsInvalid() {
        val samples = (0 until 300).map { i ->
            val ts = if (i == 150) 140 * 20_000_000L else i * 20_000_000L
            createSample(timestampNs = ts)
        }
        val res = SensorDataValidator.validate(samples)
        assertFalse(res.isValid)
        assertTrue(res.errorMessage?.contains("Non-monotonic") == true)
    }

    @Test
    fun testLargeGapRejected() {
        // 300 samples with a 500ms dropout at index 100
        val samples = mutableListOf<SynchronizedImuSample>()
        var ts = 1_000_000_000L
        for (i in 0 until 300) {
            ts += if (i == 100) 500_000_000L else 20_000_000L
            samples.add(createSample(timestampNs = ts))
        }
        val res = SensorDataValidator.validate(samples)
        assertFalse(res.isValid)
        assertTrue(res.errorMessage?.contains("dropout") == true || res.errorMessage?.contains("gap") == true)
    }

    @Test
    fun testPartialGyroIsRejected() {
        // Samples with only gyroX populated, gyroY and gyroZ null must be rejected
        val samples = (0 until 300).map { i ->
            createSample(
                timestampNs = i * 20_000_000L,
                gx = 0.05f,
                gy = null,
                gz = null
            )
        }
        val res = SensorDataValidator.validate(samples)
        assertFalse(res.isValid)
        assertTrue(res.errorMessage?.contains("Partial gyroscope tuple") == true)
    }

    @Test
    fun testAllPresentGyroIsValid() {
        val samples = (0 until 300).map { i ->
            createSample(
                timestampNs = i * 20_000_000L,
                gx = 0.01f,
                gy = 0.02f,
                gz = 0.03f
            )
        }
        val res = SensorDataValidator.validate(samples)
        assertTrue(res.isValid)
    }

    @Test
    fun testNonFiniteValuesInvalid() {
        val samples = (0 until 300).map { i ->
            val ax = if (i == 50) Float.NaN else 0.1f
            createSample(timestampNs = i * 20_000_000L, ax = ax)
        }
        val res = SensorDataValidator.validate(samples)
        assertFalse(res.isValid)
        assertTrue(res.errorMessage?.contains("Non-finite") == true)
    }

    @Test
    fun testValidStream() {
        // 6 seconds at 50 Hz = 300 samples
        val samples = (0 until 300).map { i ->
            createSample(timestampNs = i * 20_000_000L)
        }
        val res = SensorDataValidator.validate(samples)
        assertTrue(res.isValid)
        assertTrue(res.sampleCount == 300)
        assertTrue(res.meanSamplingRateHz in 48f..52f)
    }
}
