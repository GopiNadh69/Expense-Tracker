package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.model.SmsMessageLog
import kotlinx.coroutines.flow.Flow

@Dao
interface SmsLogDao {
    @Query("SELECT * FROM sms_logs ORDER BY receivedAtMillis DESC")
    fun observeAllSmsLogs(): Flow<List<SmsMessageLog>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSmsLog(log: SmsMessageLog)

    @Query("UPDATE sms_logs SET isProcessed = 1 WHERE id = :logId")
    suspend fun markProcessed(logId: String)

    @Query("DELETE FROM sms_logs")
    suspend fun deleteAllSmsLogs()
}
