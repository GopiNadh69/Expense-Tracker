package com.example

import com.example.data.LedgerTotals
import com.example.ml.BankSmsParser
import com.example.ml.NaiveBayesClassifier
import com.example.model.ExpenseCategory
import com.example.sms.SmsAutoAddPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The rule itself: a bank message with an amount is recorded, a message without one is dropped,
 * and the wording decides which section the amount lands in. Nothing here waits for approval.
 */
class SmsAutoAddTest {

    private val classifier = NaiveBayesClassifier()
    private val parser = BankSmsParser(classifier)

    private val debitSms =
        "₹450.00 debited from HDFC Bank A/c **4102 on 24-OCT to SWIGGY. Avl bal: ₹42,100."
    private val creditSms =
        "Salary of ₹65,000.00 from INFOSYS TECHNOLOGIES has been credited to your A/c **9910."

    @Test
    fun cleanDebit_isRecordedAndCountsTowardsSpentOnly() {
        val parsed = parser.parse(debitSms)

        assertEquals(SmsAutoAddPolicy.Decision.AUTO_ADD, SmsAutoAddPolicy.decide(parsed))

        val expense = SmsAutoAddPolicy.toExpense(parsed, sender = "HDFCBK", notes = "test")
        assertEquals("EXPENSE", expense.type)
        assertEquals(450.00, expense.amount, 0.01)

        val totals = LedgerTotals.of(listOf(expense))
        assertEquals(450.00, totals.spent, 0.01)
        assertEquals(0.00, totals.income, 0.01)
    }

    @Test
    fun cleanCredit_isRecordedAndCountsTowardsIncomeOnly() {
        val parsed = parser.parse(creditSms)

        assertEquals("INCOME", parsed.type)
        assertEquals(SmsAutoAddPolicy.Decision.AUTO_ADD, SmsAutoAddPolicy.decide(parsed))

        val expense = SmsAutoAddPolicy.toExpense(parsed, sender = "HDFCBK", notes = "test")
        assertEquals("INCOME", expense.type)

        val totals = LedgerTotals.of(listOf(expense))
        assertEquals(0.00, totals.spent, 0.01)
        assertEquals(65000.00, totals.income, 0.01)
    }

    @Test
    fun messageWithoutAnAmount_isDroppedAndWritesNothing() {
        // An OTP, a promotion or a balance alert has no amount, so there is nothing to record
        // and nothing is kept for later either.
        val parsed = parser.parse("Get 10% cashback on HDFC Bank Credit Card spends this month.")

        assertNull(parsed.amount)
        assertEquals(SmsAutoAddPolicy.Decision.DROP, SmsAutoAddPolicy.decide(parsed))
    }

    @Test
    fun aLowCategoryConfidence_doesNotHoldADebitBack() {
        // The category being uncertain is not a reason to lose the spend: a wrong category can be
        // corrected, a missing debit cannot be noticed.
        val parsed = parser.parse(debitSms).copy(confidence = 0.05)

        assertEquals(SmsAutoAddPolicy.Decision.AUTO_ADD, SmsAutoAddPolicy.decide(parsed))
    }

    @Test
    fun messageNamingBothDirections_isRecordedAsTheVerbNextToTheAmount() {
        // "debited" belongs to the 450, "credited" to the 20 that comes back later.
        val parsed = parser.parse(
            "Rs.450.00 debited on 12-12-25. Rs.20.00 will be credited back as cashback on 20-12-25."
        )

        assertEquals("EXPENSE", parsed.type)
        assertEquals(SmsAutoAddPolicy.Decision.AUTO_ADD, SmsAutoAddPolicy.decide(parsed))
    }

    @Test
    fun theVerbAttachedToTheAmountBeatsAPassingMention() {
        // The amount read here is the 20 that was credited; the debited 450 is only context.
        val parsed = parser.parse(
            "Rs.20.00 credited back as cashback on 20-12-25 for the order of Rs.450.00 debited on 12-12-25."
        )

        assertEquals(20.00, parsed.amount ?: 0.0, 0.01)
        assertEquals("INCOME", parsed.type)
        assertEquals(SmsAutoAddPolicy.Decision.AUTO_ADD, SmsAutoAddPolicy.decide(parsed))
    }

    @Test
    fun creditWordingWithoutEd_isStillIncome() {
        // "credit" rather than "credited" used to read as an expense and land in Spent.
        val parsed = parser.parse("Rs.5,000.00 credit to your A/c XX1234 on 21-12-25. Avl Bal Rs.9,000.00.")

        assertEquals("INCOME", parsed.type)
        assertEquals(ExpenseCategory.INCOME, parsed.predictedCategory)
        assertEquals(SmsAutoAddPolicy.Decision.AUTO_ADD, SmsAutoAddPolicy.decide(parsed))
    }
}
