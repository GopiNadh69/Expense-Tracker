package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.AccountStore
import com.example.data.AccountsBackup
import com.example.data.AppBackup
import com.example.data.BalanceAdjustment
import com.example.data.BankAccount
import com.example.data.PendingBalance
import com.example.model.Expense
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The one file that carries the app to another phone: what goes into it, what comes back out, and
 * what happens when it is restored onto a phone that already has data.
 *
 * Every amount, account and message below is invented for the test.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppBackupTest {

    private fun expense(
        id: String,
        amount: Double,
        type: String = "EXPENSE",
        date: Long = 1_000L,
        merchant: String = "Sample Shop"
    ) = Expense(
        id = id,
        amount = amount,
        type = type,
        merchant = merchant,
        dateMillis = date,
        createdAtMillis = date
    )

    private fun store(): AccountStore =
        AccountStore(ApplicationProvider.getApplicationContext<Context>())

    private fun contents() = AppBackup.Contents(
        expenses = listOf(expense("e1", 120.00), expense("e2", 5000.00, type = "INCOME", date = 2_000L)),
        accounts = AccountsBackup(
            accounts = listOf(
                BankAccount(
                    id = "a1",
                    label = "Sample ••0001",
                    lastFour = "0001",
                    statedAmount = 900.00,
                    statedAtMillis = 3_000L,
                    adjustments = listOf(BalanceAdjustment(4_000L, -20.00))
                )
            ),
            senders = mapOf("AD-SAMPLEB" to "a1"),
            seenSenders = mapOf("AD-SAMPLEB" to setOf("a1")),
            pending = listOf(PendingBalance(sender = "AD-OTHERB", amount = 40.00, atMillis = 5_000L)),
            askedForStarting = true
        ),
        budgets = mapOf("Groceries" to 3000.00)
    )

    @Test
    fun everythingThatMattersSurvivesTheRoundTrip() {
        val encoded = AppBackup.encode(contents(), now = 9_000L)
        val decoded = AppBackup.decode(encoded)

        assertEquals(2, decoded!!.expenses.size)
        assertEquals(120.00, decoded.expenses.first().amount, 0.01)
        assertEquals("INCOME", decoded.expenses[1].type)

        val account = decoded.accounts.accounts.single()
        assertEquals("Sample ••0001", account.label)
        assertEquals("0001", account.lastFour)
        assertEquals(900.00, account.statedAmount!!, 0.01)
        assertEquals(-20.00, account.adjustments.single().delta, 0.01)
        assertEquals(mapOf("AD-SAMPLEB" to "a1"), decoded.accounts.senders)
        assertEquals(setOf("a1"), decoded.accounts.seenSenders["AD-SAMPLEB"])
        assertEquals(40.00, decoded.accounts.pending.single().amount, 0.01)
        assertTrue(decoded.accounts.askedForStarting)

        assertEquals(3000.00, decoded.budgets["Groceries"]!!, 0.01)
    }

    @Test
    fun somethingThatIsNotABackupIsRefusedRatherThanHalfRead() {
        assertNull(AppBackup.decode("{\"records\": []}"))
        assertNull(AppBackup.decode("not json at all"))
        assertNull(AppBackup.decode("{\"kind\":\"expense-tracker-backup\",\"version\":99}"))
    }

    @Test
    fun restoringTwiceAddsNothingTheSecondTime() {
        val first = contents().expenses
        val again = AppBackup.newTransactions(first, first)
        assertTrue("the same rows are not added twice", again.isEmpty())
    }

    @Test
    fun aRowFromAnotherInstallIsNotDuplicated() {
        val here = listOf(expense("local-1", 120.00, date = 1_000L))
        // The same payment, recorded on the other phone with its own id.
        val fromDrive = listOf(
            expense("other-9", 120.00, date = 1_000L),
            expense("other-8", 75.00, date = 6_000L)
        )

        val added = AppBackup.newTransactions(fromDrive, here)

        assertEquals(1, added.size)
        assertEquals("other-8", added.single().id)
    }

    @Test
    fun anAccountAlreadyOnThePhoneIsNotAddedAgain() {
        val store = store()
        store.addAccount("Sample ••0001", "0001", 250.00)

        // The backup holds the same account, by its last four, with a different figure.
        val added = store.restore(
            AccountsBackup(
                accounts = listOf(
                    BankAccount(id = "other", label = "Sample ••0001", lastFour = "0001", statedAmount = 900.00)
                )
            )
        )

        assertEquals("the account is already here", 0, added)
        assertEquals(1, store.accounts().size)
        assertEquals("and its figure is the one this phone knows", 250.00, store.accounts().single().manualAmount!!, 0.01)
    }

    @Test
    fun anAccountThePhoneHasNeverSeenComesBackWithItsBalance() {
        val store = store()
        store.addAccount("Sample ••0001", "0001", 250.00)

        val added = store.restore(
            AccountsBackup(
                accounts = listOf(
                    BankAccount(id = "b2", label = "Gramin ••0002", lastFour = "0002", statedAmount = 940.00)
                ),
                senders = mapOf("AD-OTHERB" to "b2"),
                seenSenders = mapOf("AD-OTHERB" to setOf("b2"))
            )
        )

        assertEquals(1, added)
        val restored = store.accounts().first { it.lastFour == "0002" }
        assertEquals(940.00, restored.statedAmount!!, 0.01)
        assertTrue("the sender memory comes with it", store.backup().seenSenders.containsKey("AD-OTHERB"))
    }
}
