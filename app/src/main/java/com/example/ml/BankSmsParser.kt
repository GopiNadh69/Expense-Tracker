package com.example.ml

import com.example.data.MerchantCategoryMemory
import com.example.model.ExpenseCategory
import java.util.regex.Pattern
import kotlin.math.abs

data class ParsedBankMessage(
    val amount: Double?,
    val merchant: String?,
    val type: String, // "EXPENSE" or "INCOME"
    val accountMask: String?,
    val predictedCategory: ExpenseCategory,
    // Where the category came from: the model, a word that named the shop, or a correction the
    // user made for this merchant before. The screens say it, so a confident number is never
    // shown for a category the model did not choose.
    val categorySource: CategorySource = CategorySource.MODEL,
    val confidence: Double,
    val explanation: ClassificationExplanation,
    val rawSms: String
)

data class BankSmsTemplate(
    val bankName: String,
    val exampleSms: String,
    val expectedCategory: String
)

class BankSmsParser(
    private val classifier: NaiveBayesClassifier,
    // The merchants the user has already put in a category. Null in the tests that only exercise
    // the wording, which is every test that does not pass one.
    private val merchantMemory: MerchantCategoryMemory? = null
) {

    // Regex for amounts: ₹450.00, Rs. 450, INR 1,299.00, $45.00, EUR 50. The digit group accepts
    // any comma placement so Indian lakh grouping (Rs.1,23,456.78) is read as one number.
    private val amountPatterns = listOf(
        Pattern.compile("""(?:USD|INR|Rs\.?|EUR|GBP|₹|\$|€|£)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""", Pattern.CASE_INSENSITIVE),
        Pattern.compile("""(?:debited|debit|charged|spent|paid|credited|credit|received|withdrawn)\s+(?:by|with|for|of)?\s*(?:USD|INR|Rs\.?|₹|\$|€|£)?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""", Pattern.CASE_INSENSITIVE),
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

    // The account a message names: "A/c XX8921", "Account No: 8921", "AC8921", "card ending 4012".
    // Indian banks write this every way there is - with a slash and without, "Ac", "Acct" and
    // "Account", "No." or "No:" or neither, a space before the digits or none, and sometimes the
    // full number with no masking at all. Reading only "ending", "a/c", "acct" and "card" lost
    // every other form, so a message that named its account was treated as naming none.
    private val accountPattern = Pattern.compile(
        """\b(?:ending|a/c|account|acct|acc|ac|card)(?![a-z])[.\s:/\-]*(?:no\.?|number\.?|num\.?)?[.\s:/\-]*([xX\*]*[0-9]{4,})""",
        Pattern.CASE_INSENSITIVE
    )

    fun parse(smsText: String): ParsedBankMessage {
        val cleanText = smsText.trim()

        // 1. Extract Amount, skipping any figure that is a balance or a remaining limit. Where
        // the amount sits in the message is kept, because the debit or credit word next to it is
        // the one that decides the direction.
        var extractedAmount: Double? = null
        var amountAt: Int? = null
        for (pattern in amountPatterns) {
            val matcher = pattern.matcher(cleanText)
            while (matcher.find()) {
                val prefix = cleanText.substring(0, matcher.start())
                if (balanceMarker.matcher(prefix).find()) continue
                val rawAmt = matcher.group(1)?.replace(",", "")
                val parsed = rawAmt?.toDoubleOrNull()
                if (parsed != null && parsed > 0) {
                    extractedAmount = parsed
                    amountAt = matcher.start(1)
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

        // 3. Extract Account Mask. Only the last four digits identify the account, and a message
        // may print the whole number with nothing masked: reading the first four there invented an
        // account that does not exist and left the real one untouched.
        var accountMask: String? = null
        val acctMatcher = accountPattern.matcher(cleanText)
        if (acctMatcher.find()) {
            accountMask = acctMatcher.group(1)
                ?.replace(Regex("[^0-9]"), "")
                ?.takeLast(4)
                ?.takeIf { it.length == 4 }
        }

        // 4. Determine Type (Expense vs Income)
        val txType = resolveDirection(cleanText, amountAt)
        val isIncome = txType == "INCOME"

        // 5. Run Naive Bayes classification, then let a word that names the shop - or a merchant
        // the user has already corrected - overrule it. The model reads whole words, so it cannot
        // see "bakery" inside a UPI handle like "examplebakery@upi"; see CategoryVocabulary.
        val explanation = classifier.classify(cleanText)
        val answer = MerchantCategorizer.decide(cleanText, extractedMerchant, explanation, merchantMemory)

        // Money that arrived is income whatever the wording was about: a refund from a restaurant
        // is not a meal. The direction step above is the only thing that decides this.
        val overruledByDirection = isIncome && answer.category != ExpenseCategory.INCOME
        val finalCategory = if (overruledByDirection) ExpenseCategory.INCOME else answer.category

        return ParsedBankMessage(
            amount = extractedAmount,
            merchant = extractedMerchant ?: if (isIncome) "Direct Deposit" else "Unknown Merchant",
            type = txType,
            accountMask = accountMask,
            predictedCategory = finalCategory,
            categorySource = if (overruledByDirection) CategorySource.MODEL else answer.source,
            confidence = explanation.confidence,
            explanation = explanation,
            rawSms = cleanText
        )
    }

    /**
     * Which way the money went. There is no "cannot tell" answer: a message with an amount is
     * either money out or money in, and the app has to pick one.
     *
     * Banks word a credit in more ways than "credited": "credit", "deposit", "received",
     * "reversed", "added", and the bare "CR" that an alert puts next to the amount. Reading only
     * the -ed forms sent real credits to Spent, and missing "CR" lost the message altogether. The debit side has the
     * same problem in reverse - a UPI alert often says only "Sent Rs.280 to swiggy@ybl", with no
     * "debited" in it at all - so "sent" counts as money leaving.
     *
     * When a message mentions both directions, the word nearest the amount wins, because that is
     * the verb the amount belongs to: "Rs.450 debited at SWIGGY. A refund of Rs.50 will be
     * credited in 3 days" is a spend, not a credit. With no word near enough to settle it the
     * message is recorded as an expense, because a debit that never reaches the ledger
     * understates the month while an income row that should have been a spend is visible and
     * one tap from being corrected.
     */
    private fun resolveDirection(text: String, amountAt: Int?): String {
        // Each replacement keeps the original length, so a position in `lower` is the same
        // position in `text` and the distance to the amount still means something.
        // "Credit card" is a payment instrument, not a credit: it must not vote on direction.
        val lower = text.lowercase()
            .replace("credit card", " ".repeat("credit card".length))
            .replace("debit card", " ".repeat("debit card".length))
            // "received for order X" is a shop telling you it got your money, not money arriving.
            .replace("received for", " ".repeat("received for".length))

        val debitAt = nearestIndexOf(lower, DEBIT_WORDS, amountAt)
        val creditAt = nearestIndexOf(lower, CREDIT_WORDS, amountAt)

        return when {
            creditAt == null -> "EXPENSE"
            debitAt == null -> "INCOME"
            amountAt == null -> if (debitAt < creditAt) "EXPENSE" else "INCOME"
            abs(debitAt - amountAt) <= abs(creditAt - amountAt) -> "EXPENSE"
            else -> "INCOME"
        }
    }

    // Where a direction word sits, as a position in the message. Whole words only: "sent" must
    // not be found inside "absent", and a plain substring search for "paid" hits the middle of
    // longer words that say nothing about direction.
    private fun nearestIndexOf(text: String, words: List<Pattern>, amountAt: Int?): Int? {
        val positions = mutableListOf<Int>()
        for (word in words) {
            val matcher = word.matcher(text)
            while (matcher.find()) positions.add(matcher.start())
        }
        if (positions.isEmpty()) return null
        if (amountAt == null) return positions.minOrNull()
        return positions.minByOrNull { abs(it - amountAt) }
    }

    private fun cleanMerchantName(raw: String): String {
        return raw.replace(Regex("""(?i)\b(on|dated|ref|no|via|using|at|to|is|was)\b.*$"""), "")
            .replace(Regex("""(?i)\b(has|have)\s+been\b.*$"""), "")
            .trim(' ', '.', ',', '-', '(', ')')
    }

    companion object {
        // Words that mean money left the account. "Sent" and "paid to" are how a UPI debit is
        // worded; without them a "Sent Rs.280 to swiggy@ybl" alert had no debit word at all and
        // was held back as if the direction were unclear.
        private val DEBIT_WORDS = words(
            "debited", "debit", "withdrawn", "withdrawal", "spent", "charged", "paid",
            "purchase", "sent", "paid to", "sent to", "transferred to", "deducted",
            // A bank that writes its alert as "Rs.500.00 DR" says the same thing in two letters.
            "dr"
        )

        // Words that mean money arrived.
        private val CREDIT_WORDS = words(
            "credited", "credit", "deposited", "deposit", "received", "refund", "refunded",
            "reversed", "reversal", "salary", "stipend", "transferred from", "received from",
            // The other half of "DR": an alert written as "Rs.500.00 CR" is money in, and the
            // words above did not include it, so the message was dropped before anything read it.
            "cr", "added", "inward"
        )

        private fun words(vararg forms: String): List<Pattern> =
            forms.map { Pattern.compile("""\b${Pattern.quote(it)}\b""") }

        /**
         * Whether the body carries wording that means money moved, which is the receiver's gate
         * before it parses anything.
         *
         * It reads the same two lists the direction step reads, on purpose. The receiver used to
         * keep its own copy, that copy fell behind, and a UPI debit worded "Sent Rs.1.00 from
         * Kotak Bank A/c X1234 to ..." was dropped there before the parser ever saw it - while
         * the matching credit, which says "Received", went straight through.
         */
        fun mentionsMoneyMovement(text: String): Boolean {
            val lower = text.lowercase()
                .replace("credit card", " ".repeat("credit card".length))
                .replace("debit card", " ".repeat("debit card".length))
                .replace("received for", " ".repeat("received for".length))
            return (DEBIT_WORDS + CREDIT_WORDS).any { it.matcher(lower).find() }
        }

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
