package com.example.ml

import java.util.regex.Pattern

/**
 * The balance a bank message states, when it states one.
 *
 * A message usually carries two figures: what moved, and what is left. The parser above already
 * knows to skip the second when it looks for the first. This reads that second figure, so the
 * dashboard can show a balance that came from the bank rather than one the app worked out.
 *
 * The markers are the ones Indian banks actually use: "Avl Bal", "Available Balance",
 * "Bal:", and a plain "Balance is". A credit card's "Avl lmt" is a spending limit, not money in
 * the account, so it is deliberately not one of them. A message with no balance returns null
 * rather than zero: zero is a figure a bank can state, and it means something different.
 */
object SmsBalanceParser {

    private val balancePattern = Pattern.compile(
        """\b(?:available\s+balance|avl\.?\s+bal(?:ance)?|avail(?:able)?\s+bal(?:ance)?|closing\s+balance|balance|bal)\b\.?\s*(?:is|of|was|:|=)?\s*(?:USD|INR|Rs\.?|₹|\$|€|£)?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""",
        Pattern.CASE_INSENSITIVE
    )

    /**
     * The last balance the message states, or null when it states none. The last one wins because
     * a message that names a balance twice is telling you what is left after everything in it.
     */
    fun read(text: String): Double? {
        val matcher = balancePattern.matcher(text)
        var found: Double? = null
        while (matcher.find()) {
            val amount = matcher.group(1)?.replace(",", "")?.toDoubleOrNull()
            if (amount != null) found = amount
        }
        return found
    }
}
