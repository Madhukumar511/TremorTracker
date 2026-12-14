package com.vvce.tremortracker.dsp

import com.vvce.tremortracker.data.model.TremorClassification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TremorSpikeDetectorTest {

    private fun createDummyFeatures(
        domFreq: Float = 5.0f,
        power: Float = 0.25f,
        ratio: Float = 0.70f,
        rms: Float = 0.40f,
        jerk: Float = 3.5f,
        entropy: Float = 0.30f
    ): TremorFeatures {
        return TremorFeatures(
            dominantFrequencyHz = domFreq,
            tremorBandPower = power,
            totalBandPower = power / ratio,
            tremorBandPowerRatio = ratio,
            rmsAcceleration = rms,
            variance = rms * rms,
            standardDeviation = rms,
            energy = rms * rms,
            jerk = jerk,
            spectralEntropy = entropy,
            tremorIndex = null
        )
    }

    @Test
    fun testGenuineParkinsonianTremorSpikesDetected() {
        val window = WindowAnalysisResult(
            windowIndex = 0,
            startTimestampNs = 0L,
            endTimestampNs = 5_000_000_000L,
            features = createDummyFeatures(domFreq = 5.2f, power = 0.30f, ratio = 0.75f, rms = 0.45f, jerk = 4.0f),
            baselineRuleClassification = TremorClassification.RHYTHMIC_MOTION
        )

        val report = TremorSpikeDetector.analyzeWindows(listOf(window), totalDurationSeconds = 15f)

        assertEquals(1, report.detectedSpikes.size)
        assertEquals(0, report.rejectedArtifacts.size)

        val spike = report.detectedSpikes[0]
        assertEquals(1, spike.spikeId)
        assertEquals(5.2f, spike.peakFrequencyHz, 0.01f)
        assertTrue(spike.classificationLabel.contains("Parkinsonian Resting Tremor"))
        assertEquals("00:00 - 00:05", spike.timeRangeText)
        assertTrue(spike.confidencePercent >= 50)
    }

    @Test
    fun testPhoneDropArtifactFilteredOut() {
        // High jerk impact simulation (e.g. phone drop)
        val impactWindow = WindowAnalysisResult(
            windowIndex = 1,
            startTimestampNs = 2_500_000_000L,
            endTimestampNs = 7_500_000_000L,
            features = createDummyFeatures(jerk = 45.0f, rms = 3.8f, ratio = 0.30f),
            baselineRuleClassification = TremorClassification.IRREGULAR_MOTION
        )

        val report = TremorSpikeDetector.analyzeWindows(listOf(impactWindow), totalDurationSeconds = 15f)

        assertEquals(0, report.detectedSpikes.size)
        assertEquals(1, report.rejectedArtifacts.size)

        val artifact = report.rejectedArtifacts[0]
        assertEquals("Phone Drop / Shock Impact", artifact.artifactType)
        assertTrue(artifact.rejectionReason.contains("Extreme jerk"))
        assertEquals(0.0f, report.tremorBurdenPercent, 0.01f)
    }

    @Test
    fun testWalkingRunningAmbulatoryArtifactFilteredOut() {
        // Walking/running voluntary activity (broadband, low tremor ratio, irregular motion)
        val walkingWindow = WindowAnalysisResult(
            windowIndex = 2,
            startTimestampNs = 5_000_000_000L,
            endTimestampNs = 10_000_000_000L,
            features = createDummyFeatures(domFreq = 9.5f, power = 0.03f, ratio = 0.18f, rms = 0.85f, jerk = 6.2f),
            baselineRuleClassification = TremorClassification.IRREGULAR_MOTION
        )

        val report = TremorSpikeDetector.analyzeWindows(listOf(walkingWindow), totalDurationSeconds = 15f)

        assertEquals(0, report.detectedSpikes.size)
        assertEquals(1, report.rejectedArtifacts.size)

        val artifact = report.rejectedArtifacts[0]
        assertEquals("Ambulatory Gross Motion", artifact.artifactType)
        assertTrue(artifact.rejectionReason.contains("Walking/running broadband pattern"))
    }

    @Test
    fun testMixedSessionReportCalculatesCleanTremorBurden() {
        val w1 = WindowAnalysisResult(
            windowIndex = 0,
            startTimestampNs = 0L,
            endTimestampNs = 5_000_000_000L,
            features = createDummyFeatures(domFreq = 4.8f, power = 0.22f, ratio = 0.68f),
            baselineRuleClassification = TremorClassification.RHYTHMIC_MOTION
        )
        val w2 = WindowAnalysisResult(
            windowIndex = 1,
            startTimestampNs = 2_500_000_000L,
            endTimestampNs = 7_500_000_000L,
            features = createDummyFeatures(jerk = 38.0f),
            baselineRuleClassification = TremorClassification.IRREGULAR_MOTION
        )
        val w3 = WindowAnalysisResult(
            windowIndex = 2,
            startTimestampNs = 5_000_000_000L,
            endTimestampNs = 10_000_000_000L,
            features = createDummyFeatures(rms = 0.04f, power = 0.005f, ratio = 0.20f),
            baselineRuleClassification = TremorClassification.LOW_MOTION
        )

        val report = TremorSpikeDetector.analyzeWindows(listOf(w1, w2, w3), totalDurationSeconds = 15f)

        assertEquals(1, report.detectedSpikes.size)
        assertEquals(1, report.rejectedArtifacts.size)
        assertTrue(report.totalTremorDurationSeconds > 0f)
        assertTrue(report.cleanRestDurationSeconds > 0f)
        assertTrue(report.rejectedArtifactDurationSeconds > 0f)
    }
}
