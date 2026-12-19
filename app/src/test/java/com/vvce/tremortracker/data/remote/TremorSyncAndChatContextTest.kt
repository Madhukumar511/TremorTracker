package com.vvce.tremortracker.data.remote

import com.vvce.tremortracker.data.local.entity.TestSessionEntity
import com.vvce.tremortracker.data.model.TestType
import com.vvce.tremortracker.ui.viewmodel.ChatMessage
import com.vvce.tremortracker.ui.viewmodel.buildBoundedChatHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TremorSyncAndChatContextTest {

    @Test
    fun buildBoundedChatHistory_excludesMessagesBeforeCutoffAndCapsTurns() {
        val messages = listOf(
            ChatMessage(id = 1L, isUser = true, text = "Old test question"),
            ChatMessage(id = 2L, isUser = false, text = "Old test had 3.91 Hz"),
            ChatMessage(id = 3L, isUser = false, text = "Deleted notice", isSystemNotice = true),
            ChatMessage(id = 4L, isUser = true, text = "Q1"),
            ChatMessage(id = 5L, isUser = false, text = "A1"),
            ChatMessage(id = 6L, isUser = true, text = "Q2"),
            ChatMessage(id = 7L, isUser = false, text = "A2"),
            ChatMessage(id = 8L, isUser = true, text = "Q3")
        )

        val bounded = buildBoundedChatHistory(messages, cutoffMessageId = 3L, maxTurns = 4)

        assertEquals(listOf("A1", "Q2", "A2", "Q3"), bounded.map { it.text })
    }

    @Test
    fun findMatchingCloudRecord_prefersExactRemoteIdMatch() {
        val repo = TremorCloudRepository()
        val local = TestSessionEntity(
            id = 10L,
            timestamp = 1_797_274_176_000L,
            testType = TestType.RESTING,
            durationSeconds = 15,
            sampleCount = 750,
            effectiveSamplingRateHz = 50f,
            hasGyroscopeData = true,
            dominantFrequencyHz = 4.30f,
            tremorBandPower = 0.00086f,
            remoteId = "uuid-target"
        )
        val candidates = listOf(
            TremorRecordSummary(
                id = "uuid-other",
                recordedAt = "2026-12-14T18:49:36Z",
                tremorFrequencyHz = 4.30,
                tremorAmplitude = 0.00086,
                tremorType = "resting"
            ),
            TremorRecordSummary(
                id = "uuid-target",
                recordedAt = "2026-12-14T18:46:38Z",
                tremorFrequencyHz = 10.15,
                tremorAmplitude = 0.0011,
                tremorType = "resting"
            )
        )

        val matched = repo.findMatchingCloudRecord(local, candidates)
        assertEquals("uuid-target", matched?.id)
    }

    @Test
    fun findMatchingCloudRecord_matchesLegacyRowByTypeAndMetrics() {
        val repo = TremorCloudRepository()
        val legacyLocal = TestSessionEntity(
            id = 5L,
            timestamp = 1_797_273_535_000L,
            testType = TestType.POSTURAL,
            durationSeconds = 15,
            sampleCount = 750,
            effectiveSamplingRateHz = 50f,
            hasGyroscopeData = true,
            dominantFrequencyHz = 4.6875f,
            tremorBandPower = 0.00210f,
            remoteId = null
        )
        val candidates = listOf(
            TremorRecordSummary(
                id = "uuid-resting",
                recordedAt = "2026-12-14T18:49:36Z",
                tremorFrequencyHz = 4.296875,
                tremorAmplitude = 0.000859,
                tremorType = "resting"
            ),
            TremorRecordSummary(
                id = "uuid-postural",
                recordedAt = "2026-12-14T18:38:55Z",
                tremorFrequencyHz = 4.6875,
                tremorAmplitude = 0.002099,
                tremorType = "postural"
            )
        )

        val matched = repo.findMatchingCloudRecord(legacyLocal, candidates)
        assertEquals("uuid-postural", matched?.id)
    }

    @Test
    fun findMatchingCloudRecord_returnsNullWhenTypeDoesNotMatch() {
        val repo = TremorCloudRepository()
        val legacyLocal = TestSessionEntity(
            id = 7L,
            timestamp = 1_797_273_535_000L,
            testType = TestType.POSTURAL,
            durationSeconds = 15,
            sampleCount = 750,
            effectiveSamplingRateHz = 50f,
            hasGyroscopeData = true,
            dominantFrequencyHz = 4.30f,
            tremorBandPower = 0.00086f,
            remoteId = null
        )
        val candidates = listOf(
            TremorRecordSummary(
                id = "uuid-resting",
                recordedAt = "2026-12-14T18:49:36Z",
                tremorFrequencyHz = 4.296875,
                tremorAmplitude = 0.000859,
                tremorType = "resting"
            )
        )

        assertNull(repo.findMatchingCloudRecord(legacyLocal, candidates))
    }

    @Test
    fun toLocalSessionEntity_setsOwnerUserIdAndRemoteId() {
        val repo = TremorCloudRepository()
        val summary = TremorRecordSummary(
            id = "cloud-uuid-99",
            recordedAt = "2026-12-15T07:05:15Z",
            tremorFrequencyHz = 4.5,
            tremorAmplitude = 0.0012,
            tremorType = "resting",
            notes = "before meds"
        )

        val entity = repo.toLocalSessionEntity(summary, ownerUserId = "user-account-2")

        assertEquals("user-account-2", entity.ownerUserId)
        assertEquals("cloud-uuid-99", entity.remoteId)
        assertEquals(TestType.RESTING, entity.testType)
        assertEquals("before meds", entity.notes)
    }
}
