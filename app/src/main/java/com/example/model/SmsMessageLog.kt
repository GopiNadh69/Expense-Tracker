package com.example.model

import androidx.room.ColumnInfo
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
    // The ledger row this message produced, or null when it has none. Keeping the link is what
    // lets a row be corrected or removed without touching the message itself.
    val expenseId: String? = null,
    // Whether the message said money left or arrived, so the editor opens on the same answer the
    // ledger row was written with.
    val parsedType: String = "EXPENSE",
    val receivedAtMillis: Long = System.currentTimeMillis(),
    val createdAtMillis: Long = System.currentTimeMillis(),
    // Where the message ended up: an account id, waiting to be assigned, or the reason it was not
    // used. Empty on rows written before this was kept. See SmsRouting.
    @ColumnInfo(defaultValue = "''")
    val routing: String = ""
) {
    fun formattedReceivedAt(): String {
        return SimpleDateFormat("MMM dd, yyyy hh:mm a", Locale.getDefault()).format(Date(receivedAtMillis))
    }
}
