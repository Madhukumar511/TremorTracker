package com.vvce.tremortracker.sensor

import com.vvce.tremortracker.data.model.SynchronizedImuSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SensorDataQualityTest {

    private fun generateSyntheticStream(
        count: Int,
        dtMs: Long,
        hasGyro: Boolean = true,
        injectNan: Boolean = false,
        injectTimestampReversal: Boolean = false,
        injectGapAtIndex: Int? = null,
        gapDurationMs: Long = 150L
    ): List<SynchronizedImuSample> {
        val list = mutableListOf<SynchronizedImuSample>()
        var currentTimestampNs = 1_000_000_000_000L // 1000s in ns

        for (i in 0 until count) {
            val accelX = if (injectNan && i == count / 2) Float.NaN else 0.12f
            val accelY = 9.81f
            val accelZ = 0.05f

            val gyroX = if (hasGyro) 0.01f else null
            val gyroY = if (hasGyro) 0.02f else null
            val gyroZ = if (hasGyro) 0.005f else null

            val ts = if (injectTimestampReversal && i == count / 2) {
                currentTimestampNs - (dtMs * 1_000_000L) // Inverted timestamp
            } else {
                currentTimestampNs
            }

            list.add(
                SynchronizedImuSample(
                    timestampNs = ts,
                    accelX = accelX,
                    accelY = accelY,
                    accelZ = accelZ,
                    accelAccuracy = 3,
                    gyroX = gyroX,
                    gyroY = gyroY,
                    gyroZ = gyroZ,
                    gyroAccuracy = if (hasGyro) 3 else null,
                    gyroTimestampNs = if (hasGyro) ts else null
                )
            )

            val stepMs = if (injectGapAtIndex != null && i == injectGapAtIndex) gapDurationMs else dtMs
            currentTimestampNs += stepMs * 1_000_000L
        }
        return list
    }

    @Test
    fun testValid50HzStreamIsAccepted() {
        // 5.0 seconds at 50 Hz (20ms step) -> 251 samples
        val samples = generateSyntheticStream(count = 251, dtMs = 20)
        val quality = SensorDataManager.evaluateStreamQuality(samples)

        assertTrue("Quality must be acceptable for valid 50 Hz stream", quality.isAcceptableForAnalysis)
        assertEquals(251, quality.totalSamples)
        assertEquals(5.0f, quality.durationSeconds, 0.01f)
        assertEquals(50.0f, quality.effectiveFrequencyHz, 0.5f)
        assertTrue(quality.isStrictlyMonotonic)
        assertTrue(quality.hasFiniteValues)
        assertNull(quality.rejectionReason)
    }

    @Test
    fun testValid100HzStreamIsAccepted() {
        // 5.0 seconds at 100 Hz (10ms step) -> 501 samples
        val samples = generateSyntheticStream(count = 501, dtMs = 10)
        val quality = SensorDataManager.evaluateStreamQuality(samples)

        assertTrue("Quality must be acceptable for valid 100 Hz stream", quality.isAcceptableForAnalysis)
        assertEquals(501, quality.totalSamples)
        assertEquals(5.0f, quality.durationSeconds, 0.01f)
        assertEquals(100.0f, quality.effectiveFrequencyHz, 0.5f)
        assertTrue(quality.isStrictlyMonotonic)
        assertTrue(quality.hasFiniteValues)
        assertNull(quality.rejectionReason)
    }

    @Test
    fun testShortStreamIsRejected() {
        // 3.0 seconds at 50 Hz -> 151 samples (less than 5.0s requirement)
        val samples = generateSyntheticStream(count = 151, dtMs = 20)
        val quality = SensorDataManager.evaluateStreamQuality(samples)

        assertFalse("Streams shorter than 5.0s must be rejected", quality.isAcceptableForAnalysis)
        assertNotNull(quality.rejectionReason)
        assertTrue(quality.rejectionReason!!.contains("Trial duration too short"))
        assertTrue("Monotonicity must be verified from real samples", quality.isStrictlyMonotonic)
        assertTrue("Finitude must be verified from real samples", quality.hasFiniteValues)
    }

    @Test
    fun testShortStreamWithDefectsReportsDiagnosticsAccurately() {
        // 2.0 seconds at 50 Hz with NaN and timestamp reversal
        val samples = generateSyntheticStream(
            count = 101,
            dtMs = 20,
            injectNan = true,
            injectTimestampReversal = true
        )
        val quality = SensorDataManager.evaluateStreamQuality(samples)

        assertFalse("Defective short stream must be rejected", quality.isAcceptableForAnalysis)
        assertFalse("Must report non-monotonic despite short duration", quality.isStrictlyMonotonic)
        assertFalse("Must report non-finite despite short duration", quality.hasFiniteValues)
        assertNotNull(quality.rejectionReason)
    }

    @Test
    fun testTimestampReversalIsRejected() {
        // 5.0 seconds but with inverted timestamp in middle
        val samples = generateSyntheticStream(count = 251, dtMs = 20, injectTimestampReversal = true)
        val quality = SensorDataManager.evaluateStreamQuality(samples)

        assertFalse("Non-monotonic timestamps must be rejected", quality.isAcceptableForAnalysis)
        assertFalse(quality.isStrictlyMonotonic)
        assertNotNull(quality.rejectionReason)
        assertTrue(quality.rejectionReason!!.contains("non-monotonic"))
    }

    @Test
    fun testNonFiniteValuesAreRejected() {
        // 5.0 seconds but with NaN in accelerometer
        val samples = generateSyntheticStream(count = 251, dtMs = 20, injectNan = true)
        val quality = SensorDataManager.evaluateStreamQuality(samples)

        assertFalse("Streams with NaN or Inf must be rejected", quality.isAcceptableForAnalysis)
        assertFalse(quality.hasFiniteValues)
        assertNotNull(quality.rejectionReason)
        assertTrue(quality.rejectionReason!!.contains("non-finite"))
    }

    @Test
    fun testGapDefectIsRejected() {
        // 5.0 seconds at 50 Hz, but with a 150 ms gap (> 100 ms threshold)
        val samples = generateSyntheticStream(
            count = 251,
            dtMs = 20,
            injectGapAtIndex = 100,
            gapDurationMs = 150L
        )
        val quality = SensorDataManager.evaluateStreamQuality(samples)

        assertFalse("Streams with intervals exceeding 100 ms must be rejected", quality.isAcceptableForAnalysis)
        assertNotNull(quality.rejectionReason)
        assertTrue(quality.rejectionReason!!.contains("gap detected"))
    }

    @Test
    fun testAbsentGyroscopeIsHandledGracefully() {
        // 5.0 seconds at 50 Hz without gyroscope (accelerometer only)
        val samples = generateSyntheticStream(count = 251, dtMs = 20, hasGyro = false)
        val quality = SensorDataManager.evaluateStreamQuality(samples)

        assertTrue("Streams with absent gyro are valid for accelerometer analysis", quality.isAcceptableForAnalysis)
        assertEquals(0, quality.gyroPairedCount)
        assertEquals(251, quality.gyroUnpairedCount)
    }
}
