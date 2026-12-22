package com.example

import com.example.data.LedgerTotals
import com.example.ml.BankSmsParser
import com.example.ml.NaiveBayesClassifier
import com.example.sms.SmsAutoAddPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * The automatic path end to end: a real bank message in, a ledger row out, with no approval step
 * in between. [SmsAutoAddTest] covers the rule itself; this covers the formats the banks actually
 * send, because a rule that passes on one HDFC message told us nothing about an SBI debit or a
 * UPI alert that never says "debited".
 *
 * Every case here is a message that has to reach the ledger by itself. A missing debit is worse
 * than a mis-filed one: the wrong category can be changed in a second, while a spend that never
 * arrives quietly makes the month look cheaper than it was.
 */
class SmsAutoAddPathTest {

    private val parser = BankSmsParser(NaiveBayesClassifier())

    private data class Case(
        val name: String,
        val sender: String,
        val body: String,
        val amount: Double,
        val type: String
    )

    private val debitCases = listOf(
        Case(
            name = "HDFC card debit",
            sender = "AD-HDFCBK",
            body = "₹450.00 debited from HDFC Bank A/c **4102 on 24-OCT to SWIGGY. Avl bal: ₹42,100.",
            amount = 450.00,
            type = "EXPENSE"
        ),
        Case(
            name = "SBI account debit",
            sender = "AD-SBIINB",
            body = "Dear SBI User, your A/c ending 8902 is debited by ₹1,850.00 at BIGBASKET on 24-Oct. Bal: ₹28,400.",
            amount = 1850.00,
            type = "EXPENSE"
        ),
        Case(
            name = "ICICI account debit",
            sender = "AD-ICICIB",
            body = "ICICI Bank: Acct XX1209 debited for INR 699.00 on 22-Oct-26 towards Jio Fiber broadband bill.",
            amount = 699.00,
            type = "EXPENSE"
        ),
        Case(
            name = "Axis card spend",
            sender = "AD-AXISBK",
            body = "Axis Bank: ₹1,500.00 spent on your card ending 3190 at INDIAN OIL fuel station on 24-Oct.",
            amount = 1500.00,
            type = "EXPENSE"
        ),
        Case(
            name = "UPI debit worded as sent",
            sender = "AD-PAYTM",
            body = "Sent ₹280.00 to swiggy@ybl from your A/c XX1234 on 24-Oct. UPI Ref 445566778899.",
            amount = 280.00,
            type = "EXPENSE"
        ),
        Case(
            name = "HDFC UPI debit to a VPA",
            sender = "AD-HDFCBK",
            body = "Rs.250.00 debited from A/c XX1234 to VPA blinkit@ybl on 24-Oct.",
            amount = 250.00,
            type = "EXPENSE"
        ),
        // The pair from a Kotak account on 22-12-26. The debit never said "debited", so the
        // receiver's own verb list dropped it before parsing while the credit, which says
        // "Received", went through. Both stay here so that cannot come back.
        // Andhra Pradesh Grameena Bank, 22-12-26. The debit names both directions ("debited for
        // Rs.40.00 ... and credited to VPA"), and the bank was not on the sender allowlist at all.
        Case(
            name = "APGB debit that also says credited",
            sender = "AD-APGB",
            body = "Your a/c no. XXXXXXXXXXXX9181 is debited for Rs.40.00 on 22/12/2026 16:42:12 and credited to VPA Q183098196@ybl (UPI Ref no 008795144010) -APGBank",
            amount = 40.00,
            type = "EXPENSE"
        ),
        Case(
            name = "Kotak UPI debit worded as sent",
            sender = "AD-KOTAKB",
            body = "Sent Rs.1.00 from Kotak Bank A/c X2380 to VINAY HANUMA SAI Vinay Hanuma VOLETI on 22-12-26. UPI Ref 168339404374. Not done by you? Tap https://kotak.bank.in/KBANKT/Fraud",
            amount = 1.00,
            type = "EXPENSE"
        )
    )

    private val creditCases = listOf(
        Case(
            name = "HDFC salary credit",
            sender = "AD-HDFCBK",
            body = "Salary of ₹65,000.00 from INFOSYS TECHNOLOGIES has been credited to your A/c **9910.",
            amount = 65000.00,
            type = "INCOME"
        ),
        Case(
            name = "SBI credit without the -ed form",
            sender = "AD-SBIINB",
            body = "Rs.5,000.00 credit to your A/c XX1234 on 21-12-25. Avl Bal Rs.9,000.00.",
            amount = 5000.00,
            type = "INCOME"
        ),
        Case(
            name = "ICICI UPI credit",
            sender = "AD-ICICIB",
            body = "Your A/c XX1234 has been credited with Rs.500.00 on 22-12-26 by VPA friend@okhdfc.",
            amount = 500.00,
            type = "INCOME"
        ),
        // "Rs.5/-" is a format nothing else in the corpus uses, and the balance comes after it.
        Case(
            name = "APGB credit written Rs.5/-",
            sender = "AD-APGB",
            body = "Dear Customer, An amount of Rs.5/- is credited in your A/c XXXX9181 on 22-12-2026, UPI Ref No:082167026956. At present A/c Balance is Rs.1048.29 -APGBank",
            amount = 5.00,
            type = "INCOME"
        ),
        Case(
            name = "Kotak UPI credit",
            sender = "AD-KOTAKB",
            body = "Received Rs.1.00 in your Kotak Bank AC 2380 from VINAY HANUMA SAI Vinay Hanuma VOLETI on 22-12-26.UPI Ref:008808350638",
            amount = 1.00,
            type = "INCOME"
        )
    )

    @Test
    fun everyDebitFormat_reachesSpentWithNoApprovalStep() {
        for (case in debitCases) {
            val parsed = parser.parse(case.body)

            assertEquals("${case.name}: direction", case.type, parsed.type)
            assertTrue("${case.name}: amount", parsed.amount != null && abs(parsed.amount!! - case.amount) < 0.01)
            assertEquals(
                "${case.name}: must be added automatically, confidence was ${parsed.confidence}",
                SmsAutoAddPolicy.Decision.AUTO_ADD,
                SmsAutoAddPolicy.decide(parsed)
            )

            val expense = SmsAutoAddPolicy.toExpense(parsed, sender = case.sender, notes = "test")
            assertEquals("${case.name}: ledger type", "EXPENSE", expense.type)

            val totals = LedgerTotals.of(listOf(expense))
            assertEquals("${case.name}: spent", case.amount, totals.spent, 0.01)
            assertEquals("${case.name}: income", 0.0, totals.income, 0.01)
        }
    }

    @Test
    fun everyCreditFormat_reachesIncomeWithNoApprovalStep() {
        for (case in creditCases) {
            val parsed = parser.parse(case.body)

            assertEquals("${case.name}: direction", case.type, parsed.type)
            assertTrue("${case.name}: amount", parsed.amount != null && abs(parsed.amount!! - case.amount) < 0.01)
            assertEquals(
                "${case.name}: must be added automatically, confidence was ${parsed.confidence}",
                SmsAutoAddPolicy.Decision.AUTO_ADD,
                SmsAutoAddPolicy.decide(parsed)
            )

            val expense = SmsAutoAddPolicy.toExpense(parsed, sender = case.sender, notes = "test")
            assertEquals("${case.name}: ledger type", "INCOME", expense.type)

            val totals = LedgerTotals.of(listOf(expense))
            assertEquals("${case.name}: income", case.amount, totals.income, 0.01)
            assertEquals("${case.name}: spent", 0.0, totals.spent, 0.01)
        }
    }

    @Test
    fun aMonthOfBothDirections_keepsSpentAndIncomeApart() {
        val expenses = (debitCases + creditCases).map { case ->
            SmsAutoAddPolicy.toExpense(parser.parse(case.body), sender = case.sender, notes = "test")
        }

        val totals = LedgerTotals.of(expenses)

        assertEquals(5070.00, totals.spent, 0.01)
        assertEquals(70506.00, totals.income, 0.01)
    }

    @Test
    fun aMessageWithNoAmount_writesNoLedgerRowAtAll() {
        // A promotion, an OTP or a balance alert carries no amount, so it is dropped rather than
        // queued: nothing reaches the ledger and nothing is kept for later either.
        val parsed = parser.parse("Get 10% cashback on HDFC Bank Credit Card spends this month.")

        assertNull("A promotion has no amount", parsed.amount)
        assertEquals(SmsAutoAddPolicy.Decision.DROP, SmsAutoAddPolicy.decide(parsed))
    }

    @Test
    fun aMessageThatNamesBothDirections_isStillRecorded() {
        // It has to land somewhere: the verb next to the amount decides, and a debit wins a tie.
        val parsed = parser.parse(
            "Rs.450.00 debited on 12-12-25. Rs.20.00 will be credited back as cashback on 20-12-25."
        )

        assertEquals("EXPENSE", parsed.type)
        assertEquals(SmsAutoAddPolicy.Decision.AUTO_ADD, SmsAutoAddPolicy.decide(parsed))
    }
}
