package com.vvce.tremortracker.data.repository

import com.vvce.tremortracker.data.local.TestSessionDao
import com.vvce.tremortracker.data.local.entity.RawSensorRecordEntity
import com.vvce.tremortracker.data.local.entity.TestSessionEntity
import com.vvce.tremortracker.data.model.SynchronizedImuSample
import com.vvce.tremortracker.data.model.TestType
import kotlinx.coroutines.flow.Flow

class TremorRepository(
    private val dao: TestSessionDao
) {
    fun getAllSessions(): Flow<List<TestSessionEntity>> = dao.getAllSessions()

    fun getLatestSession(): Flow<TestSessionEntity?> = dao.getLatestSession()

    fun getSessionCount(): Flow<Int> = dao.getSessionCount()

    fun getAverageTremorIndex(testType: TestType): Flow<Float?> = dao.getAverageTremorIndex(testType)

    suspend fun saveSessionWithRawData(
        session: TestSessionEntity,
        samples: List<SynchronizedImuSample>
    ): Long {
        return dao.insertSessionWithRawRecords(session) { sessionId ->
            samples.map { sample ->
                RawSensorRecordEntity(
                    sessionId = sessionId,
                    timestampNs = sample.timestampNs,
                    accelX = sample.accelX,
                    accelY = sample.accelY,
                    accelZ = sample.accelZ,
                    accelAccuracy = sample.accelAccuracy,
                    gyroX = sample.gyroX,
                    gyroY = sample.gyroY,
                    gyroZ = sample.gyroZ,
                    gyroAccuracy = sample.gyroAccuracy,
                    gyroTimestampNs = sample.gyroTimestampNs
                )
            }
        }
    }

    suspend fun getRawRecordsForSession(sessionId: Long): List<RawSensorRecordEntity> =
        dao.getRawRecordsForSession(sessionId)

    suspend fun deleteSession(id: Long) = dao.deleteSession(id)

    suspend fun clearAll() = dao.clearAllSessions()
}
