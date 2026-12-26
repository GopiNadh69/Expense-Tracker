package com.example.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.util.Log
import com.example.data.AccountStore
import com.example.data.ExpenseRepository
import com.example.data.MerchantCategoryMemory
import com.example.data.SmsRouting
import com.example.ml.BankSmsParser
import com.example.ml.NaiveBayesClassifier
import com.example.ml.ParsedBankMessage
import com.example.model.SmsMessageLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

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

        // Nothing from a personal number is kept, not even as history. A message is recorded only
        // when its sender is a bank header, and then whatever became of it is recorded with it -
        // which is what the diagnostics view reads, so it shows the real routing rather than a
        // second account of it.
        if (!isKnownBankSender(sender) && !looksLikeBankHeader(sender)) {
            Log.d("SmsReceiver", "Ignoring SMS from a sender that is not a bank header")
            return
        }

        val repository = ExpenseRepository(context.applicationContext)
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                handle(context, repository, sender, body)
            } catch (e: Exception) {
                Log.e("SmsReceiver", "Failed to log SMS", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    /**
     * Reads one message, records what it became, and keeps where it went. Every path that keeps a
     * message ends in the same log row, so there is one record of what happened to it and no second
     * list that could drift away from it.
     */
    private suspend fun handle(
        context: Context,
        repository: ExpenseRepository,
        sender: String,
        body: String
    ) {
        val receivedAt = System.currentTimeMillis()

        // Nothing that does not read as a money movement is looked at any further. This is what
        // keeps OTPs, balance updates and promotions out of the ledger - and now says so.
        if (!hasDebitOrCreditVerb(body)) {
            Log.d("SmsReceiver", "Ignoring bank SMS with no debit/credit verb from $sender")
            record(repository, sender, body, receivedAt, parsed = null, routing = SmsRouting.NOT_BANK)
            return
        }

        // The classifier reads the wording; the merchant memory carries the corrections the user
        // has already made, so a shop he has put in a category is not asked about twice.
        val parsed = BankSmsParser(
            NaiveBayesClassifier.getInstance(context),
            MerchantCategoryMemory.getInstance(context)
        ).parse(body)

        // The allowlist is the fast path, not the only way in. A bank missing from it used to lose
        // its messages silently - APGB and a UPI debit worded "Sent" both went that way - so a
        // header that looks like a bank and a body that carries a real amount is enough. Personal
        // numbers and ordinary words are still refused.
        if (!isBankAlertSender(sender, parsed.amount)) {
            Log.d("SmsReceiver", "Ignoring SMS from unrecognised sender $sender")
            record(repository, sender, body, receivedAt, parsed, SmsRouting.UNKNOWN_SENDER)
            return
        }

        // A promotion, an OTP or a balance update can carry a debit word without any amount. There
        // is nothing to record, so it never reaches the ledger or the account.
        if (SmsAutoAddPolicy.decide(parsed) == SmsAutoAddPolicy.Decision.DROP) {
            Log.d("SmsReceiver", "Ignoring bank SMS with no readable amount from $sender")
            record(repository, sender, body, receivedAt, parsed, SmsRouting.NO_AMOUNT)
            return
        }

        // A message that has already been recorded is never written twice. A repeat delivery must
        // not overwrite a correction the user made by hand.
        if (repository.findSmsLogByBody(body) != null) {
            Log.d("SmsReceiver", "Ignoring a bank SMS that has already been recorded")
            record(repository, sender, body, receivedAt, parsed, SmsRouting.DUPLICATE)
            return
        }

        // Every message with an amount goes straight into the ledger. There is no approval step and
        // no confidence gate: the wording decides spend or income, and a row that lands in the
        // wrong category can be corrected in the app.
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

        // The account's figure moves with every message: a stated balance resets it, and a message
        // that states none still moves it by its amount. The account is the one the message names,
        // the one its sender belongs to, or the one its sender was last seen writing about.
        val routing = if (written.isFailure) {
            SmsRouting.LEDGER_FAILED
        } else {
            SmsRouting.of(
                AccountStore(context.applicationContext).recordMessage(
                    sender = sender,
                    lastFour = parsed.accountMask,
                    body = body,
                    atMillis = receivedAt,
                    amount = parsed.amount,
                    isIncome = parsed.type == "INCOME"
                )
            )
        }

        record(
            repository = repository,
            sender = sender,
            body = body,
            receivedAt = receivedAt,
            parsed = parsed,
            routing = routing,
            expenseId = written.getOrNull(),
            written = written.isSuccess
        )
    }

    /** Keeps the message, and with it where the message went. */
    private suspend fun record(
        repository: ExpenseRepository,
        sender: String,
        body: String,
        receivedAt: Long,
        parsed: ParsedBankMessage?,
        routing: String,
        expenseId: String? = null,
        written: Boolean = false
    ) {
        repository.addSmsLog(
            SmsMessageLog(
                sender = sender,
                body = body,
                parsedAmount = parsed?.amount,
                parsedMerchant = parsed?.merchant,
                // A message that was never read has no category. It used to be written down as
                // Miscellaneous, which put a category on a message the model never saw.
                predictedCategory = parsed?.predictedCategory?.displayName ?: "",
                confidence = parsed?.confidence ?: 0.0,
                parsedType = parsed?.type ?: "EXPENSE",
                isProcessed = written,
                expenseId = expenseId,
                receivedAtMillis = receivedAt,
                routing = routing
            )
        )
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
            // Regional rural banks. APGB is Andhra Pradesh Grameena Bank, which signs its
            // messages "-APGBank"; APGVB is the Grameena Vikas Bank next to it.
            "APGB", "APGBK", "APGBANK", "APGVB",
            "CITIBK", "HSBCIN", "SCBANK", "DBSBNK",
            "PAYTM", "PAYTMB", "PHONPE", "GOOGLP", "AMZNIN", "MOBIKW"
        )

        /**
         * Whether a message from this sender should be treated as a bank alert: either the sender
         * is on the allowlist, or it looks like a bank header and the body carried a real amount.
         * The second half is what stops a bank missing from the list losing its messages without
         * a trace.
         */
        fun isBankAlertSender(rawSender: String?, parsedAmount: Double?): Boolean =
            isKnownBankSender(rawSender) ||
                (looksLikeBankHeader(rawSender) && parsedAmount != null && parsedAmount > 0.0)

        /**
         * Whether the sender looks like a bank's DLT header rather than a person: letters only,
         * upper case, three to twelve of them, in any of the hyphen separated parts. It is only
         * consulted for a sender that is not on the allowlist, and only together with a body that
         * parses to an amount.
         */
        fun looksLikeBankHeader(rawSender: String?): Boolean {
            if (rawSender.isNullOrBlank()) return false
            val trimmed = rawSender.trim()
            if (trimmed.startsWith("+")) return false
            if (trimmed.all { it.isDigit() }) return false
            // The case is the tell: a header arrives shouted ("AD-APGB", "HDFCBK"), a person's
            // name does not, so "Rahul" is not a bank. Uppercasing before comparing threw that
            // away and let any name through.
            return trimmed.split('-', ' ', '.')
                .map { it.trim() }
                .filter { it.length >= 3 }
                .any { part ->
                    part.length <= 12 && part.all { it.isLetter() } && part.all { it.isUpperCase() }
                }
        }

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
         * Rs.1.00 from Kotak Bank A/c X1234 to ..." was dropped here and never reached the parser,
         * while the credit saying "Received" was recorded.
         */
        fun hasDebitOrCreditVerb(body: String): Boolean = BankSmsParser.mentionsMoneyMovement(body)
    }
}
