package com.vvce.tremortracker.ui.components

import com.vvce.tremortracker.data.local.entity.TestSessionEntity
import com.vvce.tremortracker.data.model.TestType
import org.junit.Assert.assertEquals
import org.junit.Test

class SessionTrendChartTest {

    @Test
    fun recentBandPowerSessionsSortsFiltersAndLimitsStoredValues() {
        fun session(timestamp: Long, power: Float?) = TestSessionEntity(
            timestamp = timestamp,
            testType = TestType.RESTING,
            durationSeconds = 15,
            sampleCount = 100,
            effectiveSamplingRateHz = 50f,
            hasGyroscopeData = false,
            tremorBandPower = power
        )

        val result = recentBandPowerSessions(
            listOf(
                session(4, 0.4f),
                session(3, Float.NaN),
                session(1, 0.1f),
                session(2, 0.2f),
                session(5, null)
            ),
            limit = 2
        )

        assertEquals(listOf(2L, 4L), result.map { it.timestamp })
    }

    @Test
    fun formatBandPowerReadableAvoidsCrypticScientificNotationForTypicalValues() {
        assertEquals("0.000", formatBandPowerReadable(0f))
        assertEquals("0.0002", formatBandPowerReadable(0.00023f))
        assertEquals("0.045", formatBandPowerReadable(0.0452f))
        assertEquals("1.25", formatBandPowerReadable(1.25f))
        assertEquals("--", formatBandPowerReadable(Float.NaN))
    }
}
