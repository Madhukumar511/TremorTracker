package com.vvce.tremortracker.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpectrumProcessorTest {

    @Test
    fun testEmptyInputReturnsEmpty() {
        val result = SpectrumProcessor.sanitizeAndDecimate(emptyList())
        assertTrue("Empty spectrum must return empty list", result.isEmpty())
    }

    @Test
    fun testFiltersNonFiniteAndNegativeFrequencies() {
        val raw = listOf(
            Pair(Float.NaN, 0.5f),
            Pair(Float.POSITIVE_INFINITY, 0.5f),
            Pair(-1.0f, 0.5f),
            Pair(5.0f, 0.5f)
        )
        val result = SpectrumProcessor.sanitizeAndDecimate(raw)
        assertEquals(1, result.size)
        assertEquals(5.0f, result[0].first, 1e-6f)
        assertEquals(0.5f, result[0].second, 1e-6f)
    }

    @Test
    fun testFiltersPointsOutsideDisplayedBandAndSortsByFrequency() {
        val result = SpectrumProcessor.sanitizeAndDecimate(
            listOf(
                16f to 0.9f,
                8f to 0.4f,
                0.5f to 0.8f,
                2f to 0.2f
            )
        )

        assertEquals(listOf(2f, 8f), result.map { it.first })
    }

    @Test
    fun testFiltersZeroAndNanPower() {
        val raw = listOf(
            Pair(3.0f, Float.NaN),
            Pair(4.0f, Float.NEGATIVE_INFINITY),
            Pair(5.0f, 0.0f),
            Pair(6.0f, -0.05f),
            Pair(7.0f, 0.12f)
        )
        val result = SpectrumProcessor.sanitizeAndDecimate(raw)
        assertEquals(1, result.size)
        assertEquals(7.0f, result[0].first, 1e-6f)
        assertEquals(0.12f, result[0].second, 1e-6f)
    }

    @Test
    fun testSubThresholdPowerReturnsEmpty() {
        // Flat signal where max power is <= 1e-9f
        val flat = listOf(
            Pair(3.0f, 1e-11f),
            Pair(4.0f, 1e-12f),
            Pair(5.0f, 1e-10f)
        )
        val result = SpectrumProcessor.sanitizeAndDecimate(flat)
        assertTrue("Sub-threshold noise power must return empty list", result.isEmpty())
    }

    @Test
    fun testDecimatesDenseSpectrumToTargetBars() {
        // 200 bins from 0.5 Hz to 15.0 Hz
        val dense = (0 until 200).map { i ->
            val freq = 0.5f + (i * 14.5f / 199f)
            val power = if (freq in 4.5f..5.5f) 0.8f else 0.05f
            Pair(freq, power)
        }

        val targetBars = 36
        val result = SpectrumProcessor.sanitizeAndDecimate(dense, targetBars = targetBars)

        assertEquals("Decimated bars count must match targetBars", targetBars, result.size)

        // All points must be finite and positive
        for ((freq, power) in result) {
            assertTrue("Frequency must be finite and positive: $freq", freq.isFinite() && freq >= 0f)
            assertTrue("Power must be finite and positive: $power", power.isFinite() && power > 0f)
        }

        // Peak around 5 Hz must be preserved
        val maxPoint = result.maxByOrNull { it.second }
        assertTrue("Peak power must be found", maxPoint != null)
        assertTrue("Peak frequency should be near 5 Hz (was: ${maxPoint!!.first})", maxPoint.first in 4.0f..6.0f)
    }

    @Test
    fun testSpectrumWithinTargetBarsNotDownsampled() {
        val small = listOf(
            Pair(3.0f, 0.1f),
            Pair(4.0f, 0.4f),
            Pair(5.0f, 0.9f),
            Pair(6.0f, 0.3f)
        )
        val result = SpectrumProcessor.sanitizeAndDecimate(small, targetBars = 36)
        assertEquals(4, result.size)
        assertEquals(small, result)
    }
}
