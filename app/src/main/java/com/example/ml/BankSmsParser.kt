package com.example.ml

import com.example.model.ExpenseCategory
import java.util.regex.Pattern

data class ParsedBankMessage(
    val amount: Double?,
    val merchant: String?,
    val type: String, // "EXPENSE" or "INCOME"
    val accountMask: String?,
    val predictedCategory: ExpenseCategory,
    val confidence: Double,
    val explanation: ClassificationExplanation,
    val rawSms: String,
    // False when the message names both a debit and a credit, so nothing but the wording says
    // which way the money went. Those are never written to the ledger without a person looking.
    val directionConfident: Boolean = true
)

data class BankSmsTemplate(
    val bankName: String,
    val exampleSms: String,
    val expectedCategory: String
)

class BankSmsParser(private val classifier: NaiveBayesClassifier) {

    // Regex for amounts: ₹450.00, Rs. 450, INR 1,299.00, $45.00, EUR 50. The digit group accepts
    // any comma placement so Indian lakh grouping (Rs.1,23,456.78) is read as one number.
    private val amountPatterns = listOf(
        Pattern.compile("""(?:USD|INR|Rs\.?|EUR|GBP|₹|\$|€|£)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""", Pattern.CASE_INSENSITIVE),
        Pattern.compile("""(?:debited|charged|spent|paid|credited|received|withdrawn)\s+(?:by|with|for)?\s*(?:USD|INR|Rs\.?|₹|\$|€|£)?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""", Pattern.CASE_INSENSITIVE),
        Pattern.compile("""(?:amount|sum)\s+of\s+(?:USD|INR|Rs\.?|₹|\$|€|£)?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""", Pattern.CASE_INSENSITIVE)
    )

    // A figure introduced by one of these words is a balance or a remaining limit, never the
    // transaction itself, so it is skipped when the real amount is picked out.
    private val balanceMarker = Pattern.compile(
        """(?:avl|avail|available|bal|balance|lmt|limit)\.?\s*[:.]?\s*(?:USD|INR|Rs\.?|₹)?\s*$""",
        Pattern.CASE_INSENSITIVE
    )

    // Regex for merchant / payee, most specific first. A payee introduced by "towards" or a VPA
    // beats a reference field such as "Info: BBPS", and "from" catches a credit's payer.
    private val merchantPatterns = listOf(
        Pattern.compile("""towards\s+([A-Za-z0-9&'\.\s#\-]{2,35}?)(?:\s+(?:on|via|using|ref|dated|info)|\.|,|$)""", Pattern.CASE_INSENSITIVE),
        Pattern.compile("""(?:VPA|UPI)\s*:?\s*([A-Za-z0-9&'\.\-_@]{2,40})""", Pattern.CASE_INSENSITIVE),
        Pattern.compile("""(?:NEFT|IMPS|RTGS)\s*:?\s*([A-Za-z0-9&'\.\s\-]{2,35}?)(?:\)|\.|,|$)""", Pattern.CASE_INSENSITIVE),
        Pattern.compile("""(?:at|to|for|spent on|from|paid to|sent to)\s+([A-Za-z0-9&'\.\s#\-_@]{2,35}?)(?:\s+(?:on|via|using|ref|dated|balance|avail|avl|is|was)|\.|,|$|\))""", Pattern.CASE_INSENSITIVE),
        Pattern.compile("""(?:info:?)\s+([A-Za-z0-9&'\.\-_]{2,30})""", Pattern.CASE_INSENSITIVE),
        Pattern.compile("""(?:purchase at)\s+([A-Za-z0-9&'\.\s#\-]{2,35}?)""", Pattern.CASE_INSENSITIVE)
    )

    // Candidates that are really account or limit text rather than a shop.
    private val merchantNoise = Pattern.compile(
        """^(?:your|a/c|acct|account|card|credit|debit|the|an?|from|to|for|via|using|ref|upi|vpa)\b""",
        Pattern.CASE_INSENSITIVE
    )

    // Account mask: ending 4012, A/c XX8921, acct *1234
    private val accountPattern = Pattern.compile("""(?:ending|a/c|acct|card)\s*(?:no\.?)?\s*([xX\*]*[0-9]{4})""", Pattern.CASE_INSENSITIVE)

    fun parse(smsText: String): ParsedBankMessage {
        val cleanText = smsText.trim()

        // 1. Extract Amount, skipping any figure that is a balance or a remaining limit
        var extractedAmount: Double? = null
        for (pattern in amountPatterns) {
            val matcher = pattern.matcher(cleanText)
            while (matcher.find()) {
                val prefix = cleanText.substring(0, matcher.start())
                if (balanceMarker.matcher(prefix).find()) continue
                val rawAmt = matcher.group(1)?.replace(",", "")
                val parsed = rawAmt?.toDoubleOrNull()
                if (parsed != null && parsed > 0) {
                    extractedAmount = parsed
                    break
                }
            }
            if (extractedAmount != null) break
        }

        // 2. Extract Merchant
        var extractedMerchant: String? = null
        for (pattern in merchantPatterns) {
            val matcher = pattern.matcher(cleanText)
            if (matcher.find()) {
                val candidate = matcher.group(1)?.trim()
                if (!candidate.isNullOrBlank() &&
                    candidate.length >= 2 &&
                    !merchantNoise.matcher(candidate).find() &&
                    candidate.any { it.isLetter() }
                ) {
                    extractedMerchant = cleanMerchantName(candidate)
                    break
                }
            }
        }

        // 3. Extract Account Mask
        var accountMask: String? = null
        val acctMatcher = accountPattern.matcher(cleanText)
        if (acctMatcher.find()) {
            accountMask = acctMatcher.group(1)?.replace(Regex("[^0-9]"), "")
        }

        // 4. Determine Type (Expense vs Income)
        val direction = resolveDirection(cleanText)
        val isIncome = direction.type == "INCOME"
        val txType = direction.type

        // 5. Run Naive Bayes classification
        val explanation = classifier.classify(cleanText)
        val finalCategory = if (isIncome && explanation.predictedCategory != ExpenseCategory.INCOME) {
            ExpenseCategory.INCOME
        } else {
            explanation.predictedCategory
        }

        return ParsedBankMessage(
            amount = extractedAmount,
            merchant = extractedMerchant ?: if (isIncome) "Direct Deposit" else "Unknown Merchant",
            type = txType,
            accountMask = accountMask,
            predictedCategory = finalCategory,
            confidence = explanation.confidence,
            explanation = explanation,
            rawSms = cleanText,
            directionConfident = direction.confident
        )
    }

    /**
     * Which way the money went, and whether the wording actually says so.
     *
     * Banks word a credit in more ways than "credited": "credit", "deposit", "received",
     * "cashback", "reversed". Reading only the -ed forms sent real credits to Spent. A debit word
     * does not make a message a debit on its own either - "cashback credited for the order you
     * paid" is money coming in - so when both sides appear the earlier mention wins and the result
     * is marked as not confident, which keeps it out of the ledger until someone approves it.
     */
    private fun resolveDirection(text: String): Direction {
        // "Credit card" is a payment instrument, not a credit: it must not vote on direction.
        val lower = text.lowercase()
            .replace("credit card", " ")
            .replace("debit card", " ")
            // "received for order X" is a shop telling you it got your money, not money arriving.
            .replace("received for", " ")
        val debitAt = firstIndexOf(lower, DEBIT_WORDS)
        val creditAt = firstIndexOf(lower, CREDIT_WORDS)
        return when {
            debitAt == null && creditAt == null -> Direction("EXPENSE", confident = false)
            creditAt == null -> Direction("EXPENSE", confident = true)
            debitAt == null -> Direction("INCOME", confident = true)
            debitAt < creditAt -> Direction("EXPENSE", confident = false)
            else -> Direction("INCOME", confident = false)
        }
    }

    private fun firstIndexOf(text: String, words: List<String>): Int? =
        words.map { text.indexOf(it) }.filter { it >= 0 }.minOrNull()

    private data class Direction(val type: String, val confident: Boolean)

    private fun cleanMerchantName(raw: String): String {
        return raw.replace(Regex("""(?i)\b(on|dated|ref|no|via|using|at|to|is|was)\b.*$"""), "")
            .replace(Regex("""(?i)\b(has|have)\s+been\b.*$"""), "")
            .trim(' ', '.', ',', '-', '(', ')')
    }

    companion object {
        // Words that mean money left the account.
        private val DEBIT_WORDS = listOf(
            "debited", "debit", "withdrawn", "withdrawal", "spent", "charged", "paid",
            "purchase", "transferred to", "sent to"
        )

        // Words that mean money arrived.
        private val CREDIT_WORDS = listOf(
            "credited", "credit", "deposited", "deposit", "received", "refund", "cashback",
            "reversed", "salary", "stipend", "transferred from", "received from"
        )

        val PRESET_TEMPLATES = listOf(
            BankSmsTemplate(
                bankName = "HDFC Bank (Dining)",
                exampleSms = "₹450.00 debited from HDFC Bank A/c **4102 on 24-OCT to SWIGGY. Avl bal: ₹42,100.",
                expectedCategory = "Food & Dining"
            ),
            BankSmsTemplate(
                bankName = "SBI (Groceries)",
                exampleSms = "Dear SBI User, your A/c ending 8902 is debited by ₹1,850.00 at BIGBASKET on 24-Oct. Bal: ₹28,400.",
                expectedCategory = "Groceries"
            ),
            BankSmsTemplate(
                bankName = "ICICI Bank (Bills)",
                exampleSms = "ICICI Bank: Acct XX1209 debited for INR 699.00 on 22-Oct-26 towards Jio Fiber broadband bill.",
                expectedCategory = "Utilities & Bills"
            ),
            BankSmsTemplate(
                bankName = "Axis Bank (Fuel)",
                exampleSms = "Axis Bank: ₹1,500.00 spent on your card ending 3190 at INDIAN OIL fuel station on 24-Oct.",
                expectedCategory = "Transportation"
            ),
            BankSmsTemplate(
                bankName = "Paytm UPI (Cafe)",
                exampleSms = "Paid ₹280 to STARBUCKS #102 via Paytm UPI on card ending 4412. Ref no 398102.",
                expectedCategory = "Food & Dining"
            ),
            BankSmsTemplate(
                bankName = "Kotak Bank (Shopping)",
                exampleSms = "Kotak Alert: Card ending 9021 spent INR 2,499.00 at AMAZON.IN on Oct 25. Avl lmt ₹85,000.",
                expectedCategory = "Shopping"
            ),
            BankSmsTemplate(
                bankName = "Netflix Autopay",
                exampleSms = "Your card ending 5519 was charged ₹649.00 for NETFLIX.COM monthly subscription.",
                expectedCategory = "Entertainment"
            ),
            BankSmsTemplate(
                bankName = "Salary Credit",
                exampleSms = "Salary of ₹65,000.00 from INFOSYS TECHNOLOGIES has been credited to your A/c **9910.",
                expectedCategory = "Salary & Income"
            )
        )
    }
}
