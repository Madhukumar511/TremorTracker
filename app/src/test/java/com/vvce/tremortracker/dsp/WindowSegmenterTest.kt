package com.vvce.tremortracker.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class WindowSegmenterTest {

    @Test
    fun testFifteenSecondTrialProducesFiveWindowsWithFiftyPercentOverlap() {
        val fs = 50.0f
        val durationSeconds = 15.0f
        val totalSamples = (durationSeconds * fs).toInt() // 750 samples

        val timestamps = LongArray(totalSamples) { i -> (i * 20_000_000L) }
        val values = FloatArray(totalSamples) { 1.0f }

        val resampled = ResampledSignal(timestamps, values, fs)
        val filtered = FloatArray(totalSamples) { 0.5f }

        val windows = WindowSegmenter.segment(resampled, filtered)

        // For 15.0s trial with 5.0s window and 2.5s step:
        // Window 0: [0.0s - 5.0s]  (samples 0..250)
        // Window 1: [2.5s - 7.5s]  (samples 125..375)
        // Window 2: [5.0s - 10.0s] (samples 250..500)
        // Window 3: [7.5s - 12.5s] (samples 375..625)
        // Window 4: [10.0s - 15.0s](samples 500..750)
        assertEquals(5, windows.size)

        for (w in windows) {
            assertEquals(250, w.rawSamples.size)
            assertEquals(250, w.filteredSamples.size)
            assertEquals(50.0f, w.samplingRateHz, 0.001f)
        }

        // Verify window step
        assertEquals(windows[0].startTimestampNs + (125 * 20_000_000L), windows[1].startTimestampNs)
    }

    @Test
    fun testMismatchedLengthsThrowsIllegalArgumentException() {
        val resampled = ResampledSignal(LongArray(100), FloatArray(100), 50.0f)
        val filtered = FloatArray(50) // Mismatched length

        assertThrows(IllegalArgumentException::class.java) {
            WindowSegmenter.segment(resampled, filtered)
        }
    }
}
