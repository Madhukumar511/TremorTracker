package com.vvce.tremortracker.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.vvce.tremortracker.data.model.TestType
import com.vvce.tremortracker.data.model.TremorClassification
import com.vvce.tremortracker.data.model.TremorSeverityBand

@Entity(tableName = "test_sessions")
data class TestSessionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val timestamp: Long = System.currentTimeMillis(),
    val testType: TestType,
    val durationSeconds: Int,
    val sampleCount: Int,
    val effectiveSamplingRateHz: Float,
    val hasGyroscopeData: Boolean,
    val dominantFrequencyHz: Float? = null,
    val tremorBandPower: Float? = null,
    val tremorIndex: Float? = null,
    val classification: TremorClassification? = null,
    val severityBand: TremorSeverityBand = TremorSeverityBand.UNKNOWN,
    val processingStatus: String = "CAPTURED_RAW",
    val notes: String = "",
    val tremorBandPowerRatio: Float? = null,
    val rmsAcceleration: Float? = null,
    val jerk: Float? = null,
    val spectralEntropy: Float? = null,
    val mlPredictedLabel: String? = null,
    val mlElevatedProbability: Float? = null,
    val mlWindowCount: Int? = null,
    val mlElevatedWindowCount: Int? = null,
    val mlLatencyMs: Long? = null,
    val spikeCount: Int? = null,
    val tremorBurdenPercent: Float? = null,
    val remoteId: String? = null,
    val ownerUserId: String = ""
)
