package com.vvce.tremortracker.data.remote

import com.vvce.tremortracker.data.auth.SupabaseClientProvider
import com.vvce.tremortracker.data.export.SessionCsvExporter
import com.vvce.tremortracker.data.local.PendingCloudSyncPreferences
import com.vvce.tremortracker.data.local.entity.TestSessionEntity
import com.vvce.tremortracker.data.model.SynchronizedImuSample
import com.vvce.tremortracker.data.model.TestType
import com.vvce.tremortracker.data.model.TremorClassification
import com.vvce.tremortracker.data.model.TremorSeverityBand
import com.vvce.tremortracker.data.repository.TremorRepository
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Order
import java.time.Instant
import java.util.UUID
import kotlin.math.abs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.put

@Serializable
data class TremorRecordInsert(
    @SerialName("id") val id: String? = null,
    @SerialName("patient_id") val patientId: String,
    @SerialName("recorded_at") val recordedAt: String? = null,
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
 * Syncs completed tremor assessment sessions with Supabase `public.tremor_records`,
 * propagating deletes/clear-all strictly so Tracker AI only sees active records.
 */
class TremorCloudRepository {

    companion object {
        // Shared across callers so in-flight save/delete/reconcile finish before AI reads DB
        private val syncMutex = Mutex()
    }

    suspend fun syncSession(
        entity: TestSessionEntity,
        samples: List<SynchronizedImuSample>,
        pendingPrefs: PendingCloudSyncPreferences? = null
    ): Result<Unit> = syncMutex.withLock {
        val supabase = SupabaseClientProvider.client
            ?: return@withLock Result.failure(IllegalStateException("Supabase is not configured"))

        val userId = supabase.auth.currentUserOrNull()?.id
            ?: return@withLock Result.failure(IllegalStateException("User not signed in"))

        val recordId = entity.remoteId ?: UUID.randomUUID().toString()
        if (pendingPrefs != null && recordId in pendingPrefs.getPendingDeleteIds(userId)) {
            return@withLock Result.success(Unit)
        }

        pendingPrefs?.addPendingUploadId(userId, recordId)
        val result = upsertRecordInternal(userId, recordId, entity, samples)
        if (result.isSuccess) {
            pendingPrefs?.removePendingUploadId(userId, recordId)
            pendingPrefs?.let { flushPendingDeletesLocked(userId, it) }
        }
        result
    }

    suspend fun deleteSessionFromCloud(
        session: TestSessionEntity,
        pendingPrefs: PendingCloudSyncPreferences? = null,
        repository: TremorRepository? = null
    ): Result<Unit> = syncMutex.withLock {
        val supabase = SupabaseClientProvider.client
            ?: return@withLock Result.failure(IllegalStateException("Supabase is not configured"))

        val userId = supabase.auth.currentUserOrNull()?.id
            ?: return@withLock Result.failure(IllegalStateException("User not signed in"))

        val remoteId = session.remoteId
        if (!remoteId.isNullOrBlank()) {
            pendingPrefs?.addPendingDeleteId(userId, remoteId)
            val deleteRes = runCatching {
                supabase.from("tremor_records").delete {
                    filter {
                        eq("patient_id", userId)
                        eq("id", remoteId)
                    }
                }
                Unit
            }
            if (deleteRes.isSuccess) {
                pendingPrefs?.removePendingDeleteIds(userId, listOf(remoteId))
                pendingPrefs?.let { flushPendingDeletesLocked(userId, it) }
            }
            return@withLock deleteRes
        }

        // Legacy session recorded before remoteId tracking: match by type, metrics & timestamp
        val fetchRes = runCatching {
            supabase.from("tremor_records")
                .select {
                    filter { eq("patient_id", userId) }
                    order("recorded_at", Order.DESCENDING)
                    limit(50)
                }
                .decodeList<TremorRecordSummary>()
        }

        val cloudRecords = fetchRes.getOrElse { err ->
            pendingPrefs?.setNeedsReconcile(userId, true)
            return@withLock Result.failure(err)
        }

        val matched = findMatchingCloudRecord(session, cloudRecords)
        if (matched == null) {
            // Also check if anything else local is out of sync later, just in case
            return@withLock Result.success(Unit)
        }

        pendingPrefs?.addPendingDeleteId(userId, matched.id)
        val deleteRes = runCatching {
            supabase.from("tremor_records").delete {
                filter {
                    eq("patient_id", userId)
                    eq("id", matched.id)
                }
            }
            Unit
        }
        if (deleteRes.isSuccess) {
            pendingPrefs?.removePendingDeleteIds(userId, listOf(matched.id))
            if (repository != null && pendingPrefs != null && pendingPrefs.needsReconcile(userId)) {
                reconcileLocked(userId, repository, pendingPrefs)
            }
        } else {
            pendingPrefs?.setNeedsReconcile(userId, true)
        }
        deleteRes
    }

    suspend fun clearAllRecords(
        pendingPrefs: PendingCloudSyncPreferences? = null
    ): Result<Unit> = syncMutex.withLock {
        val supabase = SupabaseClientProvider.client
            ?: return@withLock Result.failure(IllegalStateException("Supabase is not configured"))

        val userId = supabase.auth.currentUserOrNull()?.id
            ?: return@withLock Result.failure(IllegalStateException("User not signed in"))

        val cutoffIso = Instant.now().toString()
        pendingPrefs?.setPendingClearAllBeforeIso(userId, cutoffIso)

        val deleteRes = runCatching {
            supabase.from("tremor_records").delete {
                filter {
                    eq("patient_id", userId)
                    lte("recorded_at", cutoffIso)
                }
            }
            Unit
        }
        if (deleteRes.isSuccess) {
            pendingPrefs?.clearPendingClearAll(userId)
        }
        deleteRes
    }

    suspend fun flushPendingOperations(
        repository: TremorRepository? = null,
        pendingPrefs: PendingCloudSyncPreferences? = null
    ) = syncMutex.withLock {
        val supabase = SupabaseClientProvider.client ?: return@withLock
        val userId = supabase.auth.currentUserOrNull()?.id ?: return@withLock
        if (pendingPrefs == null || !pendingPrefs.hasAnyPendingWork(userId)) return@withLock

        flushPendingDeletesLocked(userId, pendingPrefs)

        if (repository != null) {
            val pendingUploads = pendingPrefs.getPendingUploadIds(userId)
            if (pendingUploads.isNotEmpty()) {
                val localSessions = repository.getAllSessions().first()
                localSessions
                    .filter { it.remoteId != null && it.remoteId in pendingUploads }
                    .forEach { session ->
                        val rawRecords = repository.getRawRecordsForSession(session.id)
                        val samples = SessionCsvExporter.toSynchronizedSamples(rawRecords)
                        val res = upsertRecordInternal(userId, session.remoteId!!, session, samples)
                        if (res.isSuccess) {
                            pendingPrefs.removePendingUploadId(userId, session.remoteId)
                        }
                    }
            }

            if (pendingPrefs.needsReconcile(userId)) {
                reconcileLocked(userId, repository, pendingPrefs)
            }
        }
    }

    suspend fun reconcileCloudSessions(
        userId: String,
        repository: TremorRepository,
        pendingPrefs: PendingCloudSyncPreferences
    ) = syncMutex.withLock {
        reconcileLocked(userId, repository, pendingPrefs)
    }

    private suspend fun reconcileLocked(
        userId: String,
        repository: TremorRepository,
        pendingPrefs: PendingCloudSyncPreferences
    ) {
        val supabase = SupabaseClientProvider.client ?: return
        val sessionUserId = supabase.auth.currentUserOrNull()?.id ?: return
        if (sessionUserId != userId) return

        // Account switch on the same device: clear previous account's local Room cache first
        val previousOwner = pendingPrefs.getLastOwnerUserId()
        if (previousOwner != null && previousOwner != userId) {
            repository.clearAll()
        } else {
            repository.claimUnownedSessions(userId)
        }
        repository.deleteForeignSessions(userId)
        pendingPrefs.setLastOwnerUserId(userId)

        flushPendingDeletesLocked(userId, pendingPrefs)

        val localSessions = repository.getSessionsSnapshotForUser(userId)
        val cloudRecords = fetchRecentRecordsLocked(userId, limit = 50) ?: return
        val pendingClearAll = pendingPrefs.getPendingClearAllBeforeIso(userId)

        if (localSessions.isEmpty()) {
            // Only restore from cloud if the user did not intentionally clear all locally while offline
            if (pendingClearAll == null && cloudRecords.isNotEmpty()) {
                cloudRecords.reversed().forEach { record ->
                    repository.saveSessionWithRawData(
                        session = toLocalSessionEntity(record, ownerUserId = userId),
                        samples = emptyList()
                    )
                }
            }
            pendingPrefs.setNeedsReconcile(userId, false)
            return
        }

        // Non-empty local history is authoritative on this device: link remoteIds and prune deleted cloud rows
        val remainingCloud = cloudRecords.toMutableList()
        val matchedCloudIds = mutableSetOf<String>()
        val unmatchedLocals = mutableListOf<TestSessionEntity>()

        for (local in localSessions) {
            val match = findMatchingCloudRecord(local, remainingCloud)
            if (match != null) {
                remainingCloud.remove(match)
                matchedCloudIds.add(match.id)
                if (local.remoteId != match.id) {
                    repository.updateRemoteId(local.id, match.id)
                }
            } else {
                unmatchedLocals.add(local)
            }
        }

        // Any cloud row absent from local history was deleted on this device (including prior app versions)
        val orphanedCloudIds = cloudRecords.map { it.id }.filterNot { it in matchedCloudIds }
        if (orphanedCloudIds.isNotEmpty()) {
            val pruneOk = runCatching {
                supabase.from("tremor_records").delete {
                    filter {
                        eq("patient_id", userId)
                        isIn("id", orphanedCloudIds)
                    }
                }
            }.isSuccess
            if (!pruneOk) {
                pendingPrefs.setNeedsReconcile(userId, true)
                return
            }
        }

        // Upload any local tests that were saved while offline
        for (local in unmatchedLocals) {
            val recordId = local.remoteId ?: UUID.randomUUID().toString()
            if (local.remoteId == null) {
                repository.updateRemoteId(local.id, recordId)
            }
            val rawRecords = repository.getRawRecordsForSession(local.id)
            val samples = SessionCsvExporter.toSynchronizedSamples(rawRecords)
            upsertRecordInternal(userId, recordId, local.copy(remoteId = recordId), samples)
        }

        pendingPrefs.setNeedsReconcile(userId, false)
    }

    private suspend fun flushPendingDeletesLocked(
        userId: String,
        pendingPrefs: PendingCloudSyncPreferences
    ) {
        val supabase = SupabaseClientProvider.client ?: return

        val clearAllCutoff = pendingPrefs.getPendingClearAllBeforeIso(userId)
        if (clearAllCutoff != null) {
            val ok = runCatching {
                supabase.from("tremor_records").delete {
                    filter {
                        eq("patient_id", userId)
                        lte("recorded_at", clearAllCutoff)
                    }
                }
            }.isSuccess
            if (ok) {
                pendingPrefs.clearPendingClearAll(userId)
            }
        }

        val pendingIds = pendingPrefs.getPendingDeleteIds(userId).toList()
        if (pendingIds.isNotEmpty()) {
            val ok = runCatching {
                supabase.from("tremor_records").delete {
                    filter {
                        eq("patient_id", userId)
                        isIn("id", pendingIds)
                    }
                }
            }.isSuccess
            if (ok) {
                pendingPrefs.removePendingDeleteIds(userId, pendingIds)
            }
        }
    }

    private suspend fun fetchRecentRecordsLocked(
        userId: String,
        limit: Long = 50
    ): List<TremorRecordSummary>? {
        val supabase = SupabaseClientProvider.client ?: return null
        return runCatching {
            supabase.from("tremor_records")
                .select {
                    filter { eq("patient_id", userId) }
                    order("recorded_at", Order.DESCENDING)
                    limit(limit)
                }
                .decodeList<TremorRecordSummary>()
        }.getOrNull()
    }

    private suspend fun upsertRecordInternal(
        userId: String,
        recordId: String,
        entity: TestSessionEntity,
        samples: List<SynchronizedImuSample>
    ): Result<Unit> {
        val supabase = SupabaseClientProvider.client
            ?: return Result.failure(IllegalStateException("Supabase is not configured"))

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
            id = recordId,
            patientId = userId,
            recordedAt = Instant.ofEpochMilli(entity.timestamp).toString(),
            tremorFrequencyHz = (entity.dominantFrequencyHz ?: 0f).toDouble(),
            tremorAmplitude = (entity.tremorBandPower ?: entity.tremorIndex ?: entity.rmsAcceleration ?: 0f).toDouble(),
            tremorType = toCloudTremorType(entity.testType),
            rawSensorData = sensorJson,
            notes = entity.notes.trim().ifEmpty { null },
            sentToDoctor = false
        )

        return runCatching {
            supabase.from("tremor_records").upsert(payload)
            Unit
        }
    }

    internal fun findMatchingCloudRecord(
        session: TestSessionEntity,
        candidates: List<TremorRecordSummary>
    ): TremorRecordSummary? {
        if (candidates.isEmpty()) return null
        if (!session.remoteId.isNullOrBlank()) {
            candidates.firstOrNull { it.id == session.remoteId }?.let { return it }
        }

        val expectedType = toCloudTremorType(session.testType)
        val sameType = candidates.filter { it.tremorType.equals(expectedType, ignoreCase = true) }
        if (sameType.isEmpty()) return null

        val expectedFreq = (session.dominantFrequencyHz ?: 0f).toDouble()
        val expectedAmp = (session.tremorBandPower ?: session.tremorIndex ?: session.rmsAcceleration ?: 0f).toDouble()

        val metricMatched = sameType
            .filter {
                abs(it.tremorFrequencyHz - expectedFreq) <= 0.05 &&
                    abs(it.tremorAmplitude - expectedAmp) <= 0.0005
            }
            .minByOrNull { recordTimeDiffMs(it.recordedAt, session.timestamp) }

        if (metricMatched != null) return metricMatched

        // Fallback if metrics were unavailable/0: match closely recorded timestamp
        return sameType
            .filter { recordTimeDiffMs(it.recordedAt, session.timestamp) <= 180_000L }
            .minByOrNull { recordTimeDiffMs(it.recordedAt, session.timestamp) }
    }

    private fun recordTimeDiffMs(isoTimestamp: String, localTimestampMs: Long): Long {
        val remoteMs = runCatching { Instant.parse(isoTimestamp).toEpochMilli() }.getOrNull()
            ?: return Long.MAX_VALUE
        return abs(remoteMs - localTimestampMs)
    }

    private fun toCloudTremorType(testType: TestType): String = when (testType.name.uppercase()) {
        "RESTING" -> "resting"
        "POSTURAL" -> "postural"
        else -> "kinetic"
    }

    fun toLocalSessionEntity(
        record: TremorRecordSummary,
        ownerUserId: String = ""
    ): TestSessionEntity {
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
            notes = record.notes.orEmpty(),
            remoteId = record.id,
            ownerUserId = ownerUserId
        )
    }
}
