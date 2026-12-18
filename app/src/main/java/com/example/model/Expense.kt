package com.example.model

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@Entity(tableName = "expenses")
data class Expense(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val amount: Double = 0.0,
    val category: String = ExpenseCategory.FOOD_AND_DINING.displayName,
    val merchant: String = "",
    val type: String = "EXPENSE", // "EXPENSE" or "INCOME"
    val paymentMethod: String = "Credit Card",
    val source: String = "MANUAL", // "MANUAL", "SMS_AUTO", "OCR_RECEIPT"
    val rawText: String? = null,
    val confidence: Double = 1.0,
    val notes: String = "",
    val dateMillis: Long = System.currentTimeMillis(),
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
) {
    fun dateAsDate(): Date = Date(dateMillis)

    fun formattedDate(): String {
        return SimpleDateFormat("MMM dd, yyyy", Locale.getDefault()).format(Date(dateMillis))
    }

    fun formattedTime(): String {
        return SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(dateMillis))
    }
}
