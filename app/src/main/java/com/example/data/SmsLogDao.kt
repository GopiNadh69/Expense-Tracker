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

    // The row kept for a message body, so the same alert is never recorded twice.
    @Query("SELECT * FROM sms_logs WHERE body = :body LIMIT 1")
    suspend fun findByBody(body: String): SmsMessageLog?

    @Query("UPDATE sms_logs SET expenseId = :expenseId WHERE id = :logId")
    suspend fun setExpenseLink(logId: String, expenseId: String?)

    @Query("UPDATE sms_logs SET parsedAmount = :amount, predictedCategory = :category, parsedType = :type WHERE id = :logId")
    suspend fun updateParsed(logId: String, amount: Double, category: String, type: String)

    @Query("DELETE FROM sms_logs")
    suspend fun deleteAllSmsLogs()
}
