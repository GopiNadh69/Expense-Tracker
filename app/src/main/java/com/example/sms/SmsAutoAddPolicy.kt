package com.example.sms

import com.example.data.SmsSettingsStore
import com.example.ml.ParsedBankMessage
import com.example.model.Expense

/**
 * What happens to a bank SMS after it has been parsed: written to the ledger on its own, or held
 * on the Bank SMS screen for the user to approve.
 *
 * Automatic covers the ordinary case - a readable amount, a category the classifier is sure of,
 * and wording that says plainly whether the money left or arrived. Everything else keeps the
 * approve control it had before. Plain Kotlin so the rule is testable without Android.
 */
object SmsAutoAddPolicy {

    enum class Decision { AUTO_ADD, REVIEW }

    fun decide(
        parsed: ParsedBankMessage,
        autoAddEnabled: Boolean,
        confidenceThreshold: Double = SmsSettingsStore.AUTO_ADD_CONFIDENCE_THRESHOLD
    ): Decision {
        if (!autoAddEnabled) return Decision.REVIEW
        val amount = parsed.amount ?: return Decision.REVIEW
        if (amount <= 0.0) return Decision.REVIEW
        if (!parsed.directionConfident) return Decision.REVIEW
        if (parsed.confidence < confidenceThreshold) return Decision.REVIEW
        return Decision.AUTO_ADD
    }

    /**
     * The ledger row a parsed message becomes. The type comes from the parsed direction, which is
     * the only thing that decides whether the amount counts towards Spent or Income.
     */
    fun toExpense(parsed: ParsedBankMessage, sender: String, notes: String): Expense = Expense(
        amount = parsed.amount ?: 0.0,
        category = parsed.predictedCategory.displayName,
        merchant = parsed.merchant ?: "Unknown Merchant",
        type = parsed.type,
        paymentMethod = if (parsed.accountMask != null) {
            "Card ending ${parsed.accountMask}"
        } else {
            "Debit Card"
        },
        source = "SMS_AUTO",
        rawText = parsed.rawSms,
        confidence = parsed.confidence,
        notes = notes
    )
}
