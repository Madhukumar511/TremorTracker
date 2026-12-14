package com.vvce.tremortracker.data.remote

import com.vvce.tremortracker.data.auth.SupabaseClientProvider
import com.vvce.tremortracker.data.local.entity.TestSessionEntity
import com.vvce.tremortracker.data.model.SynchronizedImuSample
import com.vvce.tremortracker.data.model.TestType
import com.vvce.tremortracker.data.model.TremorClassification
import com.vvce.tremortracker.data.model.TremorSeverityBand
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Order
import java.time.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.put

@Serializable
data class TremorRecordInsert(
    @SerialName("patient_id") val patientId: String,
    @SerialName("tremor_frequency_hz") val tremorFrequencyHz: Double,
    @SerialName("tremor_amplitude") val tremorAmplitude: Double,
    @SerialName("tremor_type") val tremorType: String,
    @SerialName("raw_sensor_data") val rawSensorData: JsonArray,
    @SerialName("notes") val notes: String? = null,
    @SerialName("sent_to_doctor") val sentToDoctor: Boolean = false
)

@Serializable
data class TremorRecordSummary(
    val id: String,
    @SerialName("recorded_at") val recordedAt: String,
    @SerialName("tremor_frequency_hz") val tremorFrequencyHz: Double,
    @SerialName("tremor_amplitude") val tremorAmplitude: Double,
    @SerialName("tremor_type") val tremorType: String,
    @SerialName("notes") val notes: String? = null,
    @SerialName("sent_to_doctor") val sentToDoctor: Boolean = false
)

/**
 * Syncs completed tremor assessment sessions to Supabase `public.tremor_records`
 * so the user's history is persisted in the cloud and available for doctor sharing / RAG.
 */
class TremorCloudRepository {

    suspend fun syncSession(
        entity: TestSessionEntity,
        samples: List<SynchronizedImuSample>
    ): Result<Unit> {
        val supabase = SupabaseClientProvider.client
            ?: return Result.failure(IllegalStateException("Supabase is not configured"))

        val userId = supabase.auth.currentUserOrNull()?.id
            ?: return Result.failure(IllegalStateException("User not signed in"))

        val tremorType = when (entity.testType.name.uppercase()) {
            "RESTING" -> "resting"
            "POSTURAL" -> "postural"
            else -> "kinetic"
        }

        // Downsample to at most 300 evenly spaced points to keep JSONB payload compact
        val step = (samples.size / 300).coerceAtLeast(1)
        val baseTimeNs = samples.firstOrNull()?.timestampNs ?: 0L
        val sensorJson = buildJsonArray {
            var idx = 0
            while (idx < samples.size) {
                val s = samples[idx]
                addJsonObject {
                    put("tMs", (s.timestampNs - baseTimeNs) / 1_000_000L)
                    put("ax", s.accelX)
                    put("ay", s.accelY)
                    put("az", s.accelZ)
                    if (s.gyroX != null && s.gyroY != null && s.gyroZ != null) {
                        put("gx", s.gyroX)
                        put("gy", s.gyroY)
                        put("gz", s.gyroZ)
                    }
                }
                idx += step
            }
        }

        val payload = TremorRecordInsert(
            patientId = userId,
            tremorFrequencyHz = (entity.dominantFrequencyHz ?: 0f).toDouble(),
            tremorAmplitude = (entity.tremorBandPower ?: entity.tremorIndex ?: entity.rmsAcceleration ?: 0f).toDouble(),
            tremorType = tremorType,
            rawSensorData = sensorJson,
            notes = entity.notes.trim().ifEmpty { null },
            sentToDoctor = false
        )

        return runCatching {
            supabase.from("tremor_records").insert(payload)
            Unit
        }
    }

    suspend fun fetchRecentRecords(limit: Long = 20): Result<List<TremorRecordSummary>> {
        val supabase = SupabaseClientProvider.client
            ?: return Result.failure(IllegalStateException("Supabase is not configured"))

        val userId = supabase.auth.currentUserOrNull()?.id
            ?: return Result.failure(IllegalStateException("User not signed in"))

        return runCatching {
            supabase.from("tremor_records")
                .select {
                    filter { eq("patient_id", userId) }
                    order("recorded_at", Order.DESCENDING)
                    limit(limit)
                }
                .decodeList<TremorRecordSummary>()
        }
    }

    fun toLocalSessionEntity(record: TremorRecordSummary): TestSessionEntity {
        val timestampMs = runCatching { Instant.parse(record.recordedAt).toEpochMilli() }
            .getOrDefault(System.currentTimeMillis())
        val testType = when (record.tremorType.lowercase()) {
            "resting" -> TestType.RESTING
            "postural" -> TestType.POSTURAL
            else -> TestType.CONTINUOUS_MONITOR
        }
        val freq = record.tremorFrequencyHz.toFloat().takeIf { it.isFinite() && it > 0f }
        val bandPower = record.tremorAmplitude.toFloat().takeIf { it.isFinite() && it >= 0f } ?: 0f
        val classification = if (freq != null && freq in 3.0f..8.0f && bandPower >= 0.05f) {
            TremorClassification.RHYTHMIC_MOTION
        } else if (bandPower < 0.02f) {
            TremorClassification.LOW_MOTION
        } else {
            TremorClassification.IRREGULAR_MOTION
        }
        return TestSessionEntity(
            timestamp = timestampMs,
            testType = testType,
            durationSeconds = testType.targetDurationSeconds,
            sampleCount = 0,
            effectiveSamplingRateHz = 50f,
            hasGyroscopeData = false,
            dominantFrequencyHz = freq,
            tremorBandPower = bandPower,
            classification = classification,
            severityBand = TremorSeverityBand.UNKNOWN,
            processingStatus = "CLOUD_SYNCED",
            notes = record.notes.orEmpty()
        )
    }
}
