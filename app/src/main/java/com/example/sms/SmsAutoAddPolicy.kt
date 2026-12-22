package com.example.sms

import com.example.ml.ParsedBankMessage
import com.example.model.Expense

/**
 * What happens to a bank SMS once it has been parsed.
 *
 * There is no approval step. A message that gives a readable amount is written to the ledger as
 * a spend or as income, whichever way its wording says the money went. A message with no amount
 * - an OTP, a promotion, a balance update - is dropped, and nothing about it is kept.
 *
 * This used to hold uncertain messages on the Bank SMS screen for the user to approve, with a
 * confidence threshold deciding which ones. That was the wrong shape for the feature: approving
 * every alert by hand is exactly what made it useless in normal use, and a debit that sat waiting
 * for approval silently made the month look cheaper than it was. A row that lands in the wrong
 * category can be fixed; a row that never lands cannot be noticed at all.
 *
 * Plain Kotlin so the rule is testable without Android.
 */
object SmsAutoAddPolicy {

    enum class Decision { AUTO_ADD, DROP }

    fun decide(parsed: ParsedBankMessage): Decision {
        val amount = parsed.amount ?: return Decision.DROP
        if (amount <= 0.0) return Decision.DROP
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
