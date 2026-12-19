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

    @Query("SELECT * FROM test_sessions WHERE ownerUserId = :userId ORDER BY timestamp DESC")
    fun getSessionsForUser(userId: String): Flow<List<TestSessionEntity>>

    @Query("SELECT * FROM test_sessions WHERE ownerUserId = :userId ORDER BY timestamp DESC LIMIT 1")
    fun getLatestSessionForUser(userId: String): Flow<TestSessionEntity?>

    @Query("SELECT COUNT(*) FROM test_sessions WHERE ownerUserId = :userId")
    fun getSessionCountForUser(userId: String): Flow<Int>

    @Query("SELECT AVG(tremorIndex) FROM test_sessions WHERE ownerUserId = :userId AND testType = :testType AND tremorIndex IS NOT NULL")
    fun getAverageTremorIndexForUser(userId: String, testType: TestType): Flow<Float?>

    @Query("UPDATE test_sessions SET ownerUserId = :userId WHERE ownerUserId = ''")
    suspend fun claimUnownedSessions(userId: String)

    @Query("DELETE FROM test_sessions WHERE ownerUserId != :userId")
    suspend fun deleteForeignSessions(userId: String)

    @Query("SELECT * FROM test_sessions WHERE ownerUserId = :userId ORDER BY timestamp DESC")
    suspend fun getSessionsSnapshotForUser(userId: String): List<TestSessionEntity>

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

    @Query("SELECT * FROM test_sessions WHERE id = :id LIMIT 1")
    suspend fun getSessionById(id: Long): TestSessionEntity?

    @Query("UPDATE test_sessions SET remoteId = :remoteId WHERE id = :id")
    suspend fun updateRemoteId(id: Long, remoteId: String)

    @Query("DELETE FROM test_sessions WHERE id = :id")
    suspend fun deleteSession(id: Long)

    @Query("DELETE FROM test_sessions")
    suspend fun clearAllSessions()
}
