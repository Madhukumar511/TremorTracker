package com.vvce.tremortracker.data.model

import kotlin.math.sqrt

data class RawSensorEvent(
    val timestampNs: Long,
    val sensorType: Int,
    val accuracy: Int,
    val x: Float,
    val y: Float,
    val z: Float
)

data class SynchronizedImuSample(
    val timestampNs: Long,
    val accelX: Float,
    val accelY: Float,
    val accelZ: Float,
    val accelAccuracy: Int = 3,
    val gyroX: Float? = null,
    val gyroY: Float? = null,
    val gyroZ: Float? = null,
    val gyroAccuracy: Int? = null,
    val gyroTimestampNs: Long? = null
) {
    val accelMagnitude: Float
        get() = sqrt(accelX * accelX + accelY * accelY + accelZ * accelZ)

    val hasGyroscope: Boolean
        get() = gyroX != null && gyroY != null && gyroZ != null
}

enum class TestType(
    val displayName: String,
    val targetDurationSeconds: Int,
    val instruction: String
) {
    RESTING(
        displayName = "Resting Tremor",
        targetDurationSeconds = 15,
        instruction = "Rest your forearm on your lap or a flat surface and hold the phone comfortably in your relaxed palm for 15 seconds."
    ),
    POSTURAL(
        displayName = "Postural Tremor",
        targetDurationSeconds = 15,
        instruction = "Extend your arm straight out horizontally at chest height and hold the phone steadily for 15 seconds."
    ),
    CONTINUOUS_MONITOR(
        displayName = "Daily Monitor",
        targetDurationSeconds = 60,
        instruction = "Keep the phone in your hand, lap, or pocket for 60 seconds to monitor rhythmic 3–8 Hz motion while filtering gross movement."
    )
}

enum class TremorClassification(val title: String) {
    LOW_MOTION("Low Motion / Steady"),
    RHYTHMIC_MOTION("Rhythmic 3–8 Hz Motion"),
    IRREGULAR_MOTION("Irregular Broadband Motion"),
    INCONCLUSIVE("Inconclusive Trial")
}

enum class TremorSeverityBand(
    val label: String,
    val colorHex: Long
) {
    UNKNOWN("Not Calibrated", 0xFF94A3B8),
    MINIMAL("Minimal", 0xFF10B981),
    MILD("Mild", 0xFF14B8A6),
    MODERATE("Moderate", 0xFFF59E0B),
    MARKED("Marked", 0xFFEF4444);

    companion object {
        fun fromScore(score: Float?): TremorSeverityBand {
            if (score == null || !score.isFinite()) return UNKNOWN
            return when {
                score < 20f -> MINIMAL
                score < 45f -> MILD
                score < 70f -> MODERATE
                else -> MARKED
            }
        }
    }
}
