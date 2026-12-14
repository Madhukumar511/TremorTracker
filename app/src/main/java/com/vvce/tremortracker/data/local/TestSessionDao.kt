package com.vvce.tremortracker.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.vvce.tremortracker.data.local.entity.RawSensorRecordEntity
import com.vvce.tremortracker.data.local.entity.TestSessionEntity
import com.vvce.tremortracker.data.model.TestType
import kotlinx.coroutines.flow.Flow

@Dao
interface TestSessionDao {

    @Query("SELECT * FROM test_sessions ORDER BY timestamp DESC")
    fun getAllSessions(): Flow<List<TestSessionEntity>>

    @Query("SELECT * FROM test_sessions ORDER BY timestamp DESC LIMIT 1")
    fun getLatestSession(): Flow<TestSessionEntity?>

    @Query("SELECT COUNT(*) FROM test_sessions")
    fun getSessionCount(): Flow<Int>

    @Query("SELECT AVG(tremorIndex) FROM test_sessions WHERE testType = :testType AND tremorIndex IS NOT NULL")
    fun getAverageTremorIndex(testType: TestType): Flow<Float?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: TestSessionEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRawRecords(records: List<RawSensorRecordEntity>)

    @Transaction
    suspend fun insertSessionWithRawRecords(
        session: TestSessionEntity,
        rawRecordsBuilder: (Long) -> List<RawSensorRecordEntity>
    ): Long {
        val sessionId = insertSession(session)
        val records = rawRecordsBuilder(sessionId)
        if (records.isNotEmpty()) {
            insertRawRecords(records)
        }
        return sessionId
    }

    @Query("SELECT * FROM raw_sensor_records WHERE sessionId = :sessionId ORDER BY timestampNs ASC")
    suspend fun getRawRecordsForSession(sessionId: Long): List<RawSensorRecordEntity>

    @Query("DELETE FROM test_sessions WHERE id = :id")
    suspend fun deleteSession(id: Long)

    @Query("DELETE FROM test_sessions")
    suspend fun clearAllSessions()
}
