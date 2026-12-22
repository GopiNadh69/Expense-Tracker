package com.example.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.util.Log
import com.example.data.ExpenseRepository
import com.example.ml.BankSmsParser
import com.example.ml.NaiveBayesClassifier
import com.example.model.SmsMessageLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Telephony.Sms.Intents.SMS_RECEIVED_ACTION) {
            val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
            val fullBody = StringBuilder()
            var sender = ""

            for (sms in messages) {
                fullBody.append(sms.messageBody)
                sender = sms.displayOriginatingAddress ?: sms.originatingAddress ?: ""
            }

            val body = fullBody.toString()
            // The body is never logged: it carries amounts, merchants and the card last four.
            Log.d("SmsReceiver", "Received SMS from $sender (${body.length} characters)")

            // Only bank alerts are considered. Anything from an unknown sender is dropped before
            // parsing, so personal texts, OTPs and spam never reach the SMS log or the ledger.
            if (!isKnownBankSender(sender)) {
                Log.d("SmsReceiver", "Ignoring SMS from unrecognised sender $sender")
                return
            }
            if (!hasDebitOrCreditVerb(body)) {
                Log.d("SmsReceiver", "Ignoring bank SMS with no debit/credit verb from $sender")
                return
            }

            val classifier = NaiveBayesClassifier.getInstance(context)
            val parser = BankSmsParser(classifier)
            val parsed = parser.parse(body)
            val repository = ExpenseRepository(context.applicationContext)
            val pendingResult = goAsync()

            CoroutineScope(Dispatchers.IO).launch {
                try {
                    // A promotion, an OTP or a balance update can carry a debit word without
                    // any amount. There is nothing to record, so it is dropped here and never
                    // reaches the ledger or the history list.
                    if (SmsAutoAddPolicy.decide(parsed) == SmsAutoAddPolicy.Decision.DROP) {
                        Log.d("SmsReceiver", "Ignoring bank SMS with no readable amount from $sender")
                        return@launch
                    }

                    // A message that has already been recorded is never written twice. A repeat
                    // delivery must not overwrite a correction the user made by hand.
                    if (repository.findSmsLogByBody(body) != null) {
                        Log.d("SmsReceiver", "Ignoring a bank SMS that has already been recorded")
                        return@launch
                    }

                    // Every message with an amount goes straight into the ledger. There is no
                    // approval step and no confidence gate: the wording decides spend or income,
                    // and a row that lands in the wrong category can be corrected in the app.
                    val written = repository.addExpense(
                        SmsAutoAddPolicy.toExpense(
                            parsed = parsed,
                            sender = sender,
                            notes = "Added automatically from a bank SMS"
                        )
                    )
                    if (written.isFailure) {
                        Log.e("SmsReceiver", "Could not write the SMS to the ledger", written.exceptionOrNull())
                    }

                    // The message is kept as history of what was added, and marked as written
                    // only when the ledger row actually went in.
                    repository.addSmsLog(
                        SmsMessageLog(
                            sender = sender,
                            body = body,
                            parsedAmount = parsed.amount,
                            parsedMerchant = parsed.merchant,
                            predictedCategory = parsed.predictedCategory.displayName,
                            confidence = parsed.confidence,
                            parsedType = parsed.type,
                            isProcessed = written.isSuccess,
                            expenseId = written.getOrNull(),
                            receivedAtMillis = System.currentTimeMillis()
                        )
                    )
                } catch (e: Exception) {
                    Log.e("SmsReceiver", "Failed to log SMS", e)
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }

    companion object {

        /**
         * Sender IDs of the banks and payment apps whose alerts this app accepts. Indian bank
         * senders arrive with a two letter operator prefix ("AD-HDFCBK", "VK-HDFCBK"), which is
         * stripped before matching. Add a sender ID here to support another bank. Numeric senders
         * are only accepted when listed explicitly, so a message from a personal number is ignored.
         */
        private val KNOWN_BANK_SENDERS = setOf(
            "HDFCBK", "HDFCBN", "HDFCCC",
            "SBIINB", "SBISMS", "SBICRD", "SBIBNK",
            "ICICIB", "ICICIC", "ICICIN",
            "AXISBK", "AXISBN",
            "KOTAKB", "KOTAKK", "KKBKSB",
            "IDBIBK", "IDBIB", "IDFBK",
            "IDFCFB", "IDFCBN", "IDFCBK", "IDFCFR",
            "YESBK", "YESBNK",
            "INDUSB", "INDBK", "PNBBNK", "PNBSMS",
            "BOIIND", "CANARA", "CBINBK", "UNIONB",
            "FEDBNK", "RBLBNK", "BANDHN", "AUBANK",
            "CITIBK", "HSBCIN", "SCBANK", "DBSBNK",
            "PAYTM", "PAYTMB", "PHONPE", "GOOGLP", "AMZNIN", "MOBIKW"
        )

        fun isKnownBankSender(rawSender: String?): Boolean {
            if (rawSender.isNullOrBlank()) return false
            // A DLT sender ID arrives as "HDFCBK", "AD-HDFCBK" or, on newer networks,
            // "AD-HDFCBK-S": an operator prefix and an optional single letter type suffix around
            // the bank's own six character ID. Check every part rather than only the last one,
            // which used to reduce "AD-HDFCBK-S" to "S" and drop the message.
            val parts = rawSender.uppercase().trim().split('-', ' ', '.')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            return parts.any { it in KNOWN_BANK_SENDERS }
        }

        /**
         * Whether the body carries wording that means money moved. A bank SMS without it is an
         * OTP, a balance update or a promotion rather than a transaction.
         *
         * The words live in [BankSmsParser] now, next to the ones that decide direction. This
         * list used to be a copy, and it was missing "sent": a Kotak UPI debit worded "Sent
         * Rs.1.00 from Kotak Bank A/c X2380 to ..." was dropped here and never reached the parser,
         * while the credit saying "Received" was recorded.
         */
        fun hasDebitOrCreditVerb(body: String): Boolean = BankSmsParser.mentionsMoneyMovement(body)
    }
}
