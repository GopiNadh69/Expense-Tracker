package com.example.model

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@Entity(tableName = "sms_logs")
data class SmsMessageLog(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val sender: String = "",
    val body: String = "",
    val parsedAmount: Double? = null,
    val parsedMerchant: String? = null,
    val predictedCategory: String = "Miscellaneous",
    val confidence: Double = 0.0,
    val isProcessed: Boolean = false,
    val receivedAtMillis: Long = System.currentTimeMillis(),
    val createdAtMillis: Long = System.currentTimeMillis()
) {
    fun formattedReceivedAt(): String {
        return SimpleDateFormat("MMM dd, yyyy hh:mm a", Locale.getDefault()).format(Date(receivedAtMillis))
    }
}
