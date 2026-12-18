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
    val rawSms: String
)

data class BankSmsTemplate(
    val bankName: String,
    val exampleSms: String,
    val expectedCategory: String
)

class BankSmsParser(private val classifier: NaiveBayesClassifier) {

    // Regex for amounts: ₹450.00, Rs. 450, INR 1,299.00, $45.00, EUR 50
    private val amountPatterns = listOf(
        Pattern.compile("""(?:USD|INR|Rs\.?|EUR|GBP|₹|\$|€|£)\s*([0-9]{1,3}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?|[0-9]+(?:\.[0-9]{1,2})?)""", Pattern.CASE_INSENSITIVE),
        Pattern.compile("""(?:debited|charged|spent|paid|credited|received)\s+(?:by|with|for)?\s*(?:USD|INR|Rs\.?|₹|\$|€|£)?\s*([0-9]{1,3}(?:,[0-9]{3})*(?:\.[0-9]{1,2})?|[0-9]+(?:\.[0-9]{1,2})?)""", Pattern.CASE_INSENSITIVE),
        Pattern.compile("""(?:amount|sum)\s+of\s+(?:USD|INR|Rs\.?|₹|\$|€|£)?\s*([0-9]+(?:\.[0-9]{1,2})?)""", Pattern.CASE_INSENSITIVE)
    )

    // Regex for merchant / payee
    private val merchantPatterns = listOf(
        Pattern.compile("""(?:at|to|for|spent on)\s+([A-Za-z0-9&'\.\s#\-]{2,35}?)(?:\s+(?:on|via|using|ref|dated|\.|balance|avail|avl)|$)""", Pattern.CASE_INSENSITIVE),
        Pattern.compile("""(?:VPA|UPI|info:?)\s+([A-Za-z0-9&'\.\-_]{2,30})""", Pattern.CASE_INSENSITIVE),
        Pattern.compile("""(?:purchase at)\s+([A-Za-z0-9&'\.\s#\-]{2,35}?)""", Pattern.CASE_INSENSITIVE)
    )

    // Account mask: ending 4012, A/c XX8921, acct *1234
    private val accountPattern = Pattern.compile("""(?:ending|a/c|acct|card)\s*(?:no\.?)?\s*([xX\*]*[0-9]{4})""", Pattern.CASE_INSENSITIVE)

    fun parse(smsText: String): ParsedBankMessage {
        val cleanText = smsText.trim()

        // 1. Extract Amount
        var extractedAmount: Double? = null
        for (pattern in amountPatterns) {
            val matcher = pattern.matcher(cleanText)
            if (matcher.find()) {
                val rawAmt = matcher.group(1)?.replace(",", "")
                val parsed = rawAmt?.toDoubleOrNull()
                if (parsed != null && parsed > 0) {
                    extractedAmount = parsed
                    break
                }
            }
        }

        // 2. Extract Merchant
        var extractedMerchant: String? = null
        for (pattern in merchantPatterns) {
            val matcher = pattern.matcher(cleanText)
            if (matcher.find()) {
                val candidate = matcher.group(1)?.trim()
                if (!candidate.isNullOrBlank() &&
                    candidate.length >= 2 &&
                    !candidate.equals("your", ignoreCase = true) &&
                    !candidate.equals("a/c", ignoreCase = true)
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
        val isIncome = cleanText.contains("credited", ignoreCase = true) ||
                       cleanText.contains("deposited", ignoreCase = true) ||
                       cleanText.contains("refund", ignoreCase = true) ||
                       cleanText.contains("salary", ignoreCase = true) ||
                       cleanText.contains("received from", ignoreCase = true)

        val txType = if (isIncome) "INCOME" else "EXPENSE"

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
            rawSms = cleanText
        )
    }

    private fun cleanMerchantName(raw: String): String {
        return raw.replace(Regex("""(?i)\b(on|dated|ref|no|via|using|at|to)\b.*$"""), "")
            .trim(' ', '.', ',', '-')
    }

    companion object {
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
