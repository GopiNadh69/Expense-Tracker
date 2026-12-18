package com.example.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.util.Log
import com.example.data.ExpenseRepository
import com.example.ml.BankSmsParser
import com.example.ml.NaiveBayesClassifier
import com.example.model.Expense
import com.example.model.SmsMessageLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Telephony.Sms.Intents.SMS_RECEIVED_ACTION) {
            val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
            val fullBody = StringBuilder()
            var sender = "Unknown"

            for (sms in messages) {
                fullBody.append(sms.messageBody)
                sender = sms.displayOriginatingAddress ?: sms.originatingAddress ?: "Bank Alert"
            }

            val body = fullBody.toString()
            Log.d("SmsReceiver", "Received SMS from $sender: $body")

            val classifier = NaiveBayesClassifier()
            val parser = BankSmsParser(classifier)
            val parsed = parser.parse(body)
            val repository = ExpenseRepository(context.applicationContext)
            val pendingResult = goAsync()

            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val now = System.currentTimeMillis()
                    repository.addSmsLog(
                        SmsMessageLog(
                            sender = sender,
                            body = body,
                            parsedAmount = parsed.amount,
                            parsedMerchant = parsed.merchant,
                            predictedCategory = parsed.predictedCategory.displayName,
                            confidence = parsed.confidence,
                            isProcessed = false,
                            receivedAtMillis = now
                        )
                    )

                    if (parsed.amount != null && parsed.amount > 0 && parsed.confidence >= 0.70) {
                        repository.addExpense(
                            Expense(
                                amount = parsed.amount,
                                category = parsed.predictedCategory.displayName,
                                merchant = parsed.merchant ?: "Bank Transaction",
                                type = parsed.type,
                                paymentMethod = if (parsed.accountMask != null) "Card ending ${parsed.accountMask}" else "Debit Card",
                                source = "SMS_AUTO",
                                rawText = body,
                                confidence = parsed.confidence,
                                notes = "Auto-detected from bank SMS ($sender)",
                                dateMillis = now
                            )
                        )
                    }
                } catch (e: Exception) {
                    Log.e("SmsReceiver", "Failed to process SMS", e)
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }
}
