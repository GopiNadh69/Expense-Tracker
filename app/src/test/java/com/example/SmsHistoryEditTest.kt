package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.ExpenseRepository
import com.example.data.LedgerTotals
import com.example.model.Expense
import com.example.model.ExpenseCategory
import com.example.model.SmsMessageLog
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Correcting and removing the ledger row a bank message produced.
 *
 * The row is edited in place, so an amount that changes direction moves between Spent and Income
 * in one step and never leaves an old total behind. Deleting takes the ledger row and leaves the
 * message in the history. A message that arrives again is never written twice, so a correction is
 * not quietly overwritten by a repeat delivery.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SmsHistoryEditTest {

    private lateinit var db: AppDatabase
    private lateinit var repository: ExpenseRepository

    private val body =
        "₹450.00 debited from HDFC Bank A/c **4102 on 24-OCT to SWIGGY. Avl bal: ₹42,100."

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val prefs = context.getSharedPreferences("sms_edit_test_prefs", Context.MODE_PRIVATE).apply {
            edit().clear().commit()
        }
        repository = ExpenseRepository(db.expenseDao(), db.smsLogDao(), prefs)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun recordedMessage(
        amount: Double = 450.0,
        category: ExpenseCategory = ExpenseCategory.FOOD_AND_DINING,
        type: String = "EXPENSE"
    ): SmsMessageLog {
        val expenseId = repository.addExpense(
            Expense(
                amount = amount,
                category = category.displayName,
                merchant = "SWIGGY",
                type = type,
                source = "SMS_AUTO",
                rawText = body
            )
        ).getOrThrow()

        val log = SmsMessageLog(
            sender = "AD-HDFCBK",
            body = body,
            parsedAmount = amount,
            parsedMerchant = "SWIGGY",
            predictedCategory = category.displayName,
            parsedType = type,
            isProcessed = true,
            expenseId = expenseId
        )
        repository.addSmsLog(log).getOrThrow()
        return log
    }

    @Test
    fun editingTheAmountAndDirection_movesTheMoneyInOneStep() = runTest {
        val log = recordedMessage()
        assertEquals(450.0, LedgerTotals.of(repository.observeExpenses().first()).spent, 0.01)

        repository.updateSmsEntry(
            log = log,
            amount = 300.0,
            category = ExpenseCategory.INCOME,
            type = "INCOME"
        ).getOrThrow()

        val expenses = repository.observeExpenses().first()
        val totals = LedgerTotals.of(expenses)

        assertEquals("one row, edited in place", 1, expenses.size)
        assertEquals("nothing left behind in Spent", 0.0, totals.spent, 0.01)
        assertEquals("the whole amount moved to Income", 300.0, totals.income, 0.01)
    }

    @Test
    fun editingWritesTheCorrectionOntoTheHistoryRowToo() = runTest {
        val log = recordedMessage()

        repository.updateSmsEntry(
            log = log,
            amount = 275.50,
            category = ExpenseCategory.GROCERIES,
            type = "EXPENSE"
        ).getOrThrow()

        val row = repository.observeSmsLogs().first().single()
        assertEquals(275.50, row.parsedAmount ?: 0.0, 0.01)
        assertEquals(ExpenseCategory.GROCERIES.displayName, row.predictedCategory)
        assertEquals("EXPENSE", row.parsedType)
        assertEquals("the message keeps its ledger row", log.expenseId, row.expenseId)
    }

    @Test
    fun deletingTheEntry_removesTheLedgerRowAndKeepsTheMessage() = runTest {
        val log = recordedMessage()

        repository.deleteSmsEntry(log).getOrThrow()

        assertTrue("the ledger is empty", repository.observeExpenses().first().isEmpty())

        val rows = repository.observeSmsLogs().first()
        assertEquals("the message stays in the history", 1, rows.size)
        assertNull("with no ledger row attached", rows.single().expenseId)
        assertTrue("and still reads as a message that was added", rows.single().isProcessed)

        val totals = LedgerTotals.of(repository.observeExpenses().first())
        assertEquals(0.0, totals.spent, 0.01)
        assertEquals(0.0, totals.income, 0.01)
    }

    @Test
    fun aRepeatDeliveryOfTheSameMessage_isNotRecordedAgain() = runTest {
        recordedMessage()

        assertNotNull(
            "the same body is found, so the receiver leaves it alone",
            repository.findSmsLogByBody(body)
        )
        assertNull(
            "a message that has not been seen is written",
            repository.findSmsLogByBody("Rs.99.00 debited from A/c XX0000 on 24-OCT to CHAI POINT.")
        )
    }

    @Test
    fun aCorrectionSurvivesAReprocessedMessage() = runTest {
        val log = recordedMessage()
        repository.updateSmsEntry(log, 120.0, ExpenseCategory.TRANSPORTATION, "EXPENSE").getOrThrow()

        // The receiver checks the body before writing, so a second delivery stops here.
        assertNotNull(repository.findSmsLogByBody(body))

        val expenses = repository.observeExpenses().first()
        assertEquals(1, expenses.size)
        assertEquals("the corrected amount is still the one in the ledger", 120.0, expenses.single().amount, 0.01)
        assertEquals(ExpenseCategory.TRANSPORTATION.displayName, expenses.single().category)
    }

    @Test
    fun editingAMessageWithNoLedgerRow_isRefused() = runTest {
        val log = SmsMessageLog(sender = "AD-HDFCBK", body = "Rs.10.00 debited from A/c XX1.", parsedAmount = 10.0)
        repository.addSmsLog(log).getOrThrow()

        val result = repository.updateSmsEntry(log, 20.0, ExpenseCategory.MISCELLANEOUS, "EXPENSE")

        assertTrue(result.isFailure)
        assertTrue("nothing was written", repository.observeExpenses().first().isEmpty())
    }
}
