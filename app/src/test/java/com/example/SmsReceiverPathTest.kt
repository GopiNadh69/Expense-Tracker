package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.ExpenseRepository
import com.example.data.LedgerTotals
import com.example.ml.BankSmsParser
import com.example.ml.NaiveBayesClassifier
import com.example.sms.SmsAutoAddPolicy
import com.example.sms.SmsReceiver
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The receiver's own sequence, in the order the phone runs it, for messages a real bank sends:
 * sender check, verb check, parse, decide, write, then the totals the Dashboard reads.
 *
 * This exists because the parser tests and the auto-add tests each passed while a debit still did
 * not appear on the phone. They started from a parsed message; this starts from the sender and the
 * body, which is where the receiver can silently drop a message before anything else runs.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SmsReceiverPathTest {

    private lateinit var db: AppDatabase
    private lateinit var repository: ExpenseRepository

    private data class Case(
        val name: String,
        val sender: String,
        val body: String,
        val amount: Double,
        val type: String
    )

    private val cases = listOf(
        Case(
            "HDFC debit",
            "AD-HDFCBK",
            "Rs.450.00 debited from HDFC Bank A/c XX4102 on 22-12-26 to VPA swiggy@ybl (UPI Ref 412345678901). Avl Bal Rs.42,100.00",
            450.00,
            "EXPENSE"
        ),
        Case(
            "SBI debit",
            "AD-SBIINB",
            "Dear Customer, your A/c No. XXXXXXXX8902 has been debited by Rs.1,850.00 on 22-12-26 to BIGBASKET. Ref No 987654321. Avl Bal Rs.28,400.00",
            1850.00,
            "EXPENSE"
        ),
        Case(
            "ICICI debit",
            "AD-ICICIB",
            "ICICI Bank: Your account XX1209 has been debited with INR 699.00 on 22-Dec-26 towards JIO FIBER. Info: BBPS.",
            699.00,
            "EXPENSE"
        ),
        Case(
            "Axis card spend",
            "AD-AXISBK",
            "Axis Bank: Rs.1,500.00 spent on your Credit Card ending 3190 at INDIAN OIL on 22-12-26. Avl limit Rs.85,000.00",
            1500.00,
            "EXPENSE"
        ),
        Case(
            "UPI debit worded as sent",
            "AD-PAYTM",
            "Sent Rs.280.00 to swiggy@ybl from your A/c XX1234 on 22-12-26. UPI Ref 445566778899.",
            280.00,
            "EXPENSE"
        ),
        // The exact pair from a Kotak account on 22-12-26: one credit that was recorded and one
        // debit that was not. The debit says "Sent", the credit says "Received", and only the
        // second was on the receiver's own list of words.
        // Andhra Pradesh Grameena Bank: a debit that names both directions and a credit written
        // "Rs.5/-". The header was not on the allowlist.
        Case(
            "APGB debit",
            "AD-APGB",
            "Your a/c no. XXXXXXXXXXXX9181 is debited for Rs.40.00 on 22/12/2026 16:42:12 and credited to VPA Q183098196@ybl (UPI Ref no 008795144010) -APGBank",
            40.00,
            "EXPENSE"
        ),
        Case(
            "APGB credit",
            "AD-APGB",
            "Dear Customer, An amount of Rs.5/- is credited in your A/c XXXX9181 on 22-12-2026, UPI Ref No:082167026956. At present A/c Balance is Rs.1048.29 -APGBank",
            5.00,
            "INCOME"
        ),
        Case(
            "Kotak UPI debit",
            "AD-KOTAKB",
            "Sent Rs.1.00 from Kotak Bank A/c X2380 to VINAY HANUMA SAI Vinay Hanuma VOLETI on 22-12-26. UPI Ref 168339404374. Not done by you? Tap https://kotak.bank.in/KBANKT/Fraud",
            1.00,
            "EXPENSE"
        ),
        Case(
            "Kotak UPI credit",
            "AD-KOTAKB",
            "Received Rs.1.00 in your Kotak Bank AC 2380 from VINAY HANUMA SAI Vinay Hanuma VOLETI on 22-12-26.UPI Ref:008808350638",
            1.00,
            "INCOME"
        ),
        Case(
            "HDFC credit",
            "AD-HDFCBK",
            "Money Transfer: Rs.2,000.00 credited to your HDFC Bank A/c XX4102 on 22-12-26 from VPA rahul@okhdfcbank. Avl Bal Rs.44,100.00",
            2000.00,
            "INCOME"
        )
    )

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val prefs = context.getSharedPreferences("receiver_path_test_prefs", Context.MODE_PRIVATE).apply {
            edit().clear().commit()
        }
        repository = ExpenseRepository(db.expenseDao(), db.smsLogDao(), prefs)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun aDebitFromARealBank_reachesTheLedgerThroughEveryCheckTheReceiverMakes() = runTest {
        val parser = BankSmsParser(NaiveBayesClassifier())

        for (case in cases) {
            assertTrue("${case.name}: sender should be accepted", SmsReceiver.isKnownBankSender(case.sender))
            assertTrue("${case.name}: body should carry a transaction verb", SmsReceiver.hasDebitOrCreditVerb(case.body))

            val parsed = parser.parse(case.body)
            assertEquals("${case.name}: amount", case.amount, parsed.amount ?: 0.0, 0.01)
            assertEquals("${case.name}: direction", case.type, parsed.type)
            assertEquals("${case.name}: decision", SmsAutoAddPolicy.Decision.AUTO_ADD, SmsAutoAddPolicy.decide(parsed))

            repository.addExpense(
                SmsAutoAddPolicy.toExpense(parsed, sender = case.sender, notes = "receiver path test")
            ).getOrThrow()
        }

        val expenses = repository.observeExpenses().first()
        assertEquals("every message wrote one row", cases.size, expenses.size)

        val totals = LedgerTotals.of(expenses)
        assertEquals(
            "debits land in Spent",
            450.00 + 1850.00 + 699.00 + 1500.00 + 280.00 + 1.00 + 40.00,
            totals.spent,
            0.01
        )
        assertEquals("credits land in Income", 2000.00 + 1.00 + 5.00, totals.income, 0.01)
    }

    @Test
    fun aBankMissingFromTheAllowlistStillGetsInWhenTheMessageIsATransaction() {
        // APGB was not on the list, and its messages were dropped without a trace. The allowlist
        // is the fast path now, not the only way in.
        assertTrue("APGB is on the list now", SmsReceiver.isKnownBankSender("AD-APGB"))
        assertTrue(
            "a header nobody listed still gets in when the body carries an amount",
            SmsReceiver.isBankAlertSender("AD-NEWBNK", 40.00)
        )
        assertFalse(
            "but not when there is no amount to record",
            SmsReceiver.isBankAlertSender("AD-NEWBNK", null)
        )
        assertFalse(
            "a personal number is never a bank alert",
            SmsReceiver.isBankAlertSender("+919392602187", 40.00)
        )
        assertFalse(
            "and neither is an ordinary name",
            SmsReceiver.isBankAlertSender("Rahul", 40.00)
        )
    }

    @Test
    fun theTwoChecksThatCanDropAMessageSilentlyAreBothSenderAndVerb() {
        // These are the only places a message disappears without a history row, so a phone that
        // shows nothing at all for a message is telling us one of these two fired.
        assertFalse("an unknown sender is dropped", SmsReceiver.isKnownBankSender("+919876543210"))
        assertFalse("a personal number is dropped", SmsReceiver.isKnownBankSender("Rahul"))
        assertTrue("a DLT header is accepted", SmsReceiver.isKnownBankSender("AD-HDFCBK-S"))
        assertTrue("a bare bank header is accepted", SmsReceiver.isKnownBankSender("HDFCBK"))

        assertFalse(
            "a message with no transaction verb is dropped",
            SmsReceiver.hasDebitOrCreditVerb("Your account statement for December is ready. Download it from the app.")
        )
        assertTrue(
            "a debit word alone is enough to reach the parser",
            SmsReceiver.hasDebitOrCreditVerb("Rs.450.00 debited from A/c XX4102")
        )
        assertTrue(
            "a UPI debit that says only Sent reaches the parser",
            SmsReceiver.hasDebitOrCreditVerb(
                "Sent Rs.1.00 from Kotak Bank A/c X2380 to VINAY HANUMA SAI on 22-12-26. UPI Ref 168339404374."
            )
        )
        assertTrue(
            "and so does the matching credit",
            SmsReceiver.hasDebitOrCreditVerb(
                "Received Rs.1.00 in your Kotak Bank AC 2380 from VINAY HANUMA SAI on 22-12-26."
            )
        )
    }
}
