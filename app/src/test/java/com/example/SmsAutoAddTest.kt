package com.example

import com.example.data.LedgerTotals
import com.example.data.SmsSettingsStore
import com.example.ml.BankSmsParser
import com.example.ml.NaiveBayesClassifier
import com.example.model.ExpenseCategory
import com.example.sms.SmsAutoAddPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers the two things the Bank SMS feature has to get right without a person watching: a clean
 * message reaches the ledger on its own, and it reaches the section the debit or credit wording
 * says it belongs in. Anything uncertain has to stay pending instead.
 */
class SmsAutoAddTest {

    private val classifier = NaiveBayesClassifier()
    private val parser = BankSmsParser(classifier)

    private val debitSms =
        "₹450.00 debited from HDFC Bank A/c **4102 on 24-OCT to SWIGGY. Avl bal: ₹42,100."
    private val creditSms =
        "Salary of ₹65,000.00 from INFOSYS TECHNOLOGIES has been credited to your A/c **9910."

    @Test
    fun cleanDebit_isAutoAddedAndCountsTowardsSpentOnly() {
        val parsed = parser.parse(debitSms)

        assertEquals(SmsAutoAddPolicy.Decision.AUTO_ADD, SmsAutoAddPolicy.decide(parsed, autoAddEnabled = true))

        val expense = SmsAutoAddPolicy.toExpense(parsed, sender = "HDFCBK", notes = "test")
        assertEquals("EXPENSE", expense.type)
        assertEquals(450.00, expense.amount, 0.01)

        val totals = LedgerTotals.of(listOf(expense))
        assertEquals(450.00, totals.spent, 0.01)
        assertEquals(0.00, totals.income, 0.01)
    }

    @Test
    fun cleanCredit_isAutoAddedAndCountsTowardsIncomeOnly() {
        val parsed = parser.parse(creditSms)

        assertEquals("INCOME", parsed.type)
        assertEquals(SmsAutoAddPolicy.Decision.AUTO_ADD, SmsAutoAddPolicy.decide(parsed, autoAddEnabled = true))

        val expense = SmsAutoAddPolicy.toExpense(parsed, sender = "HDFCBK", notes = "test")
        assertEquals("INCOME", expense.type)

        val totals = LedgerTotals.of(listOf(expense))
        assertEquals(0.00, totals.spent, 0.01)
        assertEquals(65000.00, totals.income, 0.01)
    }

    @Test
    fun lowConfidenceMessage_staysPending() {
        val parsed = parser.parse(debitSms).copy(confidence = 0.40)

        assertEquals(SmsAutoAddPolicy.Decision.REVIEW, SmsAutoAddPolicy.decide(parsed, autoAddEnabled = true))
    }

    @Test
    fun messageWithBothDirections_staysPending() {
        // The wording names a debit and a credit, so only a person can say which one it is.
        val parsed = parser.parse(
            "Rs.450.00 debited on 12-12-25. Rs.20.00 will be credited back as cashback on 20-12-25."
        )

        assertTrue("Direction should not be marked confident", !parsed.directionConfident)
        assertEquals(SmsAutoAddPolicy.Decision.REVIEW, SmsAutoAddPolicy.decide(parsed, autoAddEnabled = true))
    }

    @Test
    fun automaticModeOff_keepsEveryMessageForApproval() {
        val parsed = parser.parse(debitSms)

        assertEquals(SmsAutoAddPolicy.Decision.REVIEW, SmsAutoAddPolicy.decide(parsed, autoAddEnabled = false))
        assertTrue(SmsSettingsStore.AUTO_ADD_CONFIDENCE_THRESHOLD > 0.0)
    }

    @Test
    fun creditWordingWithoutEd_isStillIncome() {
        // "credit" rather than "credited" used to read as an expense and land in Spent.
        val parsed = parser.parse("Rs.5,000.00 credit to your A/c XX1234 on 21-12-25. Avl Bal Rs.9,000.00.")

        assertEquals("INCOME", parsed.type)
        assertEquals(ExpenseCategory.INCOME, parsed.predictedCategory)
        assertEquals(SmsAutoAddPolicy.Decision.AUTO_ADD, SmsAutoAddPolicy.decide(parsed, autoAddEnabled = true))
    }
}
