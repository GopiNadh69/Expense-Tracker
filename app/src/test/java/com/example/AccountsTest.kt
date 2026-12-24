package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.AccountStore
import com.example.data.AccountsResolver
import com.example.data.BankAccount
import com.example.data.MessageRouting
import com.example.ml.BankSmsParser
import com.example.ml.NaiveBayesClassifier
import com.example.model.Expense
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The accounts behind the balance card: how a message finds its account, what happens to one that
 * names none, and what the total does with accounts that have no figure.
 *
 * Every message and account below is invented for the test. No real bank message, account fragment
 * or balance appears here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AccountsTest {

    private fun expense(amount: Double, type: String, source: String = "MANUAL") =
        Expense(amount = amount, type = type, source = source)

    private fun account(
        id: String,
        label: String,
        lastFour: String? = null,
        manual: Double? = null,
        manualAt: Long? = null,
        stated: Double? = null,
        statedAt: Long? = null,
        starting: Double? = null
    ) = BankAccount(
        id = id,
        label = label,
        lastFour = lastFour,
        manualAmount = manual,
        manualAtMillis = manualAt,
        statedAmount = stated,
        statedAtMillis = statedAt,
        startingAmount = starting
    )

    private fun store(): AccountStore =
        AccountStore(ApplicationProvider.getApplicationContext<Context>())

    // ---- The total the card shows -------------------------------------------------------------

    @Test
    fun twoAccountsAddUp() {
        val view = AccountsResolver.resolve(
            accounts = listOf(
                account("a", "HDFC ••0001", stated = 5000.00, statedAt = 1_000L),
                account("b", "Kotak ••0002", stated = 2500.00, statedAt = 2_000L)
            ),
            expenses = emptyList()
        )

        assertEquals(7500.00, view.total!!, 0.01)
        assertEquals(2, view.rows.size)
    }

    @Test
    fun anAccountWithNoBalanceDoesNotCountTowardsTheTotal() {
        val view = AccountsResolver.resolve(
            accounts = listOf(
                account("a", "HDFC ••0001", stated = 5000.00, statedAt = 1_000L),
                account("b", "New account")
            ),
            expenses = emptyList()
        )

        assertEquals("an unknown account is not a zero", 5000.00, view.total!!, 0.01)
        assertEquals(AccountsResolver.Source.NONE, view.rows[1].source)
        assertNull(view.rows[1].amount)
    }

    @Test
    fun withNoFigureAnywhereTheTotalIsNothingRatherThanZero() {
        val view = AccountsResolver.resolve(
            accounts = listOf(account("a", "HDFC ••0001"), account("b", "Kotak ••0002")),
            expenses = listOf(expense(450.00, "EXPENSE"))
        )

        assertNull(view.total)
        assertEquals(AccountsResolver.Source.NONE, view.totalSource)
    }

    @Test
    fun theTotalIsDatedByItsStalestAccount() {
        val view = AccountsResolver.resolve(
            accounts = listOf(
                account("a", "HDFC ••0001", stated = 5000.00, statedAt = 1_000L),
                account("b", "Kotak ••0002", stated = 2500.00, statedAt = 5_000L)
            ),
            expenses = emptyList()
        )

        assertEquals(1_000L, view.totalAsOfMillis!!)
    }

    @Test
    fun aTypedBalanceBeatsAMessageBalanceAndIsDatedWhenTyped() {
        val view = AccountsResolver.resolve(
            accounts = listOf(
                account("a", "HDFC ••0001", manual = 9000.00, manualAt = 7_000L, stated = 5000.00, statedAt = 1_000L)
            ),
            expenses = emptyList()
        )

        assertEquals(AccountsResolver.Source.MANUAL, view.rows[0].source)
        assertEquals(9000.00, view.total!!, 0.01)
        assertEquals(7_000L, view.totalAsOfMillis!!)
    }

    @Test
    fun clearingATypedBalanceFallsBackToTheMessageFigure() {
        val view = AccountsResolver.resolve(
            accounts = listOf(account("a", "HDFC ••0001", stated = 5000.00, statedAt = 1_000L)),
            expenses = emptyList()
        )

        assertEquals(AccountsResolver.Source.MESSAGE, view.rows[0].source)
        assertEquals(5000.00, view.total!!, 0.01)
    }

    @Test
    fun oneAccountOnAStartingBalanceIsEstimatedFromTheLedger() {
        val view = AccountsResolver.resolve(
            accounts = listOf(account("a", "My account", starting = 10000.00)),
            expenses = listOf(
                expense(1200.00, "EXPENSE"),
                expense(5000.00, "INCOME"),
                expense(65000.00, "INCOME", source = AccountsResolver.SAMPLE_SOURCE)
            )
        )

        assertEquals(AccountsResolver.Source.ESTIMATED, view.totalSource)
        assertEquals("demo rows never move the estimate", 13800.00, view.total!!, 0.01)
    }

    // ---- Matching a message to an account -----------------------------------------------------

    @Test
    fun aMessageWithALastFourFindsItsAccount() {
        val store = store()
        store.addAccount("HDFC savings", "0001", null)

        val routed = store.recordMessage(
            sender = "AD-SAMPLEB",
            lastFour = "0001",
            body = "Rs.450.00 debited from A/c XX0001 on 05-01-26. Avl Bal Rs.5,000.00",
            atMillis = 1_000L
        )
        assertTrue("the message reached the account", routed is MessageRouting.Applied)

        val account = store.accounts().first { it.lastFour == "0001" }
        assertEquals(5000.00, account.statedAmount!!, 0.01)
        assertEquals(1_000L, account.statedAtMillis!!)
        assertTrue("nothing was left unsure", store.pending().isEmpty())
    }

    @Test
    fun aMessageWithANewLastFourGetsItsOwnAccount() {
        val store = store()

        store.recordMessage(
            sender = "AD-SAMPLEB",
            lastFour = "0042",
            body = "Rs.40.00 debited from A/c XX0042 on 05-01-26. Avl Bal Rs.1,250.00",
            atMillis = 1_000L
        )

        val created = store.accounts().single()
        assertEquals("0042", created.lastFour)
        assertEquals(1250.00, created.statedAmount!!, 0.01)
    }

    @Test
    fun aMessageThatNamesNoAccountIsHeldRatherThanGuessed() {
        val store = store()

        store.recordMessage(
            sender = "AD-NOACCT",
            lastFour = null,
            body = "Rs.40.00 debited on 05-01-26. Avl Bal Rs.1,250.00",
            atMillis = 1_000L
        )

        assertTrue("no account was invented", store.accounts().isEmpty())
        val waiting = store.pending().single()
        assertEquals("AD-NOACCT", waiting.sender)
        assertEquals(1250.00, waiting.amount, 0.01)
        assertTrue("a stated balance is not a movement", waiting.isStatedBalance)
    }

    @Test
    fun anAmountThatCannotBePlacedWaitsInsteadOfVanishing() {
        val store = store()
        store.addAccount("Kotak ••0002", "0002", null)
        store.recordMessage(
            sender = "AD-SAMPLEB",
            lastFour = "0002",
            body = "Rs.20.00 debited from A/c XX0002 on 05-01-26. Avl Bal Rs.1,000.00",
            atMillis = 1_000L
        )

        // A credit that names no account and comes from a sender nobody has assigned. It used to
        // reach the ledger and nowhere else; now it waits here.
        store.recordMessage(
            sender = "AD-NOACCT",
            lastFour = null,
            body = "Rs.40.00 credited on 06-01-26. UPI Ref 000000000031.",
            atMillis = 2_000L,
            amount = 40.00,
            isIncome = true
        )

        val waiting = store.pending().single()
        assertEquals(40.00, waiting.amount, 0.01)
        assertFalse("a movement is not a balance", waiting.isStatedBalance)
        assertEquals("and it has not touched the account yet", 1_000.00, figureOf(store).total!!, 0.01)

        store.assignSender("AD-NOACCT", store.accounts().first { it.lastFour == "0002" }.id)

        assertEquals("assigning the sender applies what was waiting", 1_040.00, figureOf(store).total!!, 0.01)
        assertTrue(store.pending().isEmpty())
    }

    @Test
    fun aMessageThatStatesANewerBalanceTakesOverTheTypedOne() {
        val store = store()
        val created = store.addAccount("Kotak ••0002", "0002", 9000.00)!!

        // A message that arrives after the figure was typed knows the account better than it does.
        store.recordMessage(
            sender = "AD-SAMPLEB",
            lastFour = "0002",
            body = "Rs.20.00 debited from A/c XX0002 on 05-01-26. Avl Bal Rs.1,000.00",
            atMillis = System.currentTimeMillis() + 60_000L
        )

        val saved = store.accounts().first { it.id == created.id }
        assertNull("the typed figure no longer holds the account back", saved.manualAmount)
        assertEquals(1_000.00, figureOf(store).total!!, 0.01)
        assertEquals(AccountsResolver.Source.MESSAGE, figureOf(store).totalSource)
    }

    @Test
    fun assigningASenderMovesItsBalanceAndIsRemembered() {
        val store = store()
        val target = store.addAccount("Kotak ••0002", "0002", null)!!
        store.recordMessage(
            sender = "AD-NOACCT",
            lastFour = null,
            body = "Rs.40.00 debited on 05-01-26. Avl Bal Rs.1,250.00",
            atMillis = 1_000L
        )

        store.assignSender("AD-NOACCT", target.id)

        val assigned = store.accounts().first { it.id == target.id }
        assertEquals(1250.00, assigned.statedAmount!!, 0.01)
        assertTrue("the waiting balance was used up", store.pending().isEmpty())

        // A later message from the same sender now maps on its own.
        store.recordMessage(
            sender = "AD-NOACCT",
            lastFour = null,
            body = "Rs.20.00 debited on 06-01-26. Avl Bal Rs.1,230.00",
            atMillis = 2_000L
        )
        val updated = store.accounts().first { it.id == target.id }
        assertEquals(1230.00, updated.statedAmount!!, 0.01)
        assertTrue("and nothing new was left unsure", store.pending().isEmpty())
    }

    @Test
    fun theAccountAMessageNamesIsRememberedAgainstItsSender() {
        val store = store()
        store.addAccount("Kotak ••0002", "0002", null)

        store.recordMessage(
            sender = "AD-SAMPLEB",
            lastFour = "0002",
            body = "Rs.20.00 debited from A/c XX0002 on 05-01-26. Avl Bal Rs.1,000.00",
            atMillis = 1_000L
        )

        // The same sender writes again, this time with no digits anywhere in the message.
        store.recordMessage(
            sender = "AD-SAMPLEB",
            lastFour = null,
            body = "Rs.40.00 credited on 06-01-26. UPI Ref 000000000021.",
            atMillis = 2_000L,
            amount = 40.00,
            isIncome = true
        )

        val view = figureOf(store)
        assertEquals("the credit reached the account its sender writes about", 1040.00, view.total!!, 0.01)
        assertEquals("and the figure is dated by it", 2_000L, view.totalAsOfMillis!!)
        assertTrue("nothing was left unsure", store.pending().isEmpty())
    }

    @Test
    fun aSenderThatHasWrittenAboutTwoAccountsIsNotGuessedBetween() {
        val store = store()
        store.addAccount("Kotak ••0002", "0002", null)
        store.addAccount("Kotak ••0003", "0003", null)

        store.recordMessage(
            sender = "AD-SAMPLEB",
            lastFour = "0002",
            body = "Rs.20.00 debited from A/c XX0002 on 05-01-26. Avl Bal Rs.1,000.00",
            atMillis = 1_000L
        )
        store.recordMessage(
            sender = "AD-SAMPLEB",
            lastFour = "0003",
            body = "Rs.30.00 debited from A/c XX0003 on 05-01-26. Avl Bal Rs.2,000.00",
            atMillis = 2_000L
        )

        store.recordMessage(
            sender = "AD-SAMPLEB",
            lastFour = null,
            body = "Rs.40.00 credited on 06-01-26. Avl Bal Rs.3,000.00",
            atMillis = 3_000L,
            amount = 40.00,
            isIncome = true
        )

        assertEquals(
            "both accounts are candidates, so it waits",
            3000.00,
            store.pending().single().amount,
            0.01
        )
        assertEquals(1000.00, store.accounts().first { it.lastFour == "0002" }.statedAmount!!, 0.01)
        assertEquals(2000.00, store.accounts().first { it.lastFour == "0003" }.statedAmount!!, 0.01)
    }

    @Test
    fun aRememberedSenderIsStillRememberedAfterARestart() {
        val before = store()
        before.addAccount("Kotak ••0002", "0002", null)
        before.recordMessage(
            sender = "AD-SAMPLEB",
            lastFour = "0002",
            body = "Rs.20.00 debited from A/c XX0002 on 05-01-26. Avl Bal Rs.1,000.00",
            atMillis = 1_000L
        )

        // A new store reads the saved state the way a restarted app does.
        val after = store()
        after.recordMessage(
            sender = "AD-SAMPLEB",
            lastFour = null,
            body = "Rs.40.00 credited on 06-01-26. UPI Ref 000000000022.",
            atMillis = 2_000L,
            amount = 40.00,
            isIncome = true
        )

        assertEquals(1040.00, figureOf(after).total!!, 0.01)
    }

    @Test
    fun anOlderMessageNeverRollsTheBalanceBack() {
        val store = store()
        store.addAccount("HDFC savings", "0001", null)

        store.recordMessage(
            sender = "AD-SAMPLEB",
            lastFour = "0001",
            body = "Rs.20.00 debited on 06-01-26. Avl Bal Rs.5,000.00",
            atMillis = 2_000L
        )
        store.recordMessage(
            sender = "AD-SAMPLEB",
            lastFour = "0001",
            body = "Rs.20.00 debited on 05-01-26. Avl Bal Rs.4,000.00",
            atMillis = 1_000L
        )

        val account = store.accounts().first { it.lastFour == "0001" }
        assertEquals(5000.00, account.statedAmount!!, 0.01)
        assertEquals(2_000L, account.statedAtMillis!!)
    }

    @Test
    fun aMessageWithNoBalanceChangesNothing() {
        val store = store()
        store.addAccount("HDFC savings", "0001", null)

        assertEquals(
            MessageRouting.NotStored,
            store.recordMessage(
                sender = "AD-SAMPLEB",
                lastFour = "0001",
                body = "Rs.280.00 paid to sample@ybl via UPI. Ref no 000000000009.",
                atMillis = 1_000L
            )
        )
        assertNull(store.accounts().single().statedAmount)
    }

    // ---- Accounts added and edited by hand ----------------------------------------------------

    @Test
    fun anAccountAddedByHandKeepsItsBalanceAndLastFour() {
        val store = store()

        val created = store.addAccount("SBI salary", "0003", 7250.00)!!

        val saved = store.accounts().first { it.id == created.id }
        assertEquals("0003", saved.lastFour)
        assertEquals(7250.00, saved.manualAmount!!, 0.01)
        assertTrue("a typed figure is dated", saved.manualAtMillis != null)
    }

    @Test
    fun clearingATypedBalanceLeavesTheMessageFigureInPlace() {
        val store = store()
        val created = store.addAccount("HDFC savings", "0001", 9000.00)!!
        store.recordMessage(
            sender = "AD-SAMPLEB",
            lastFour = "0001",
            body = "Rs.450.00 debited from A/c XX0001 on 05-01-26. Avl Bal Rs.5,000.00",
            atMillis = 1_000L
        )

        store.clearManualBalance(created.id)

        val saved = store.accounts().first { it.id == created.id }
        assertNull(saved.manualAmount)
        assertEquals(5000.00, saved.statedAmount!!, 0.01)
    }

    @Test
    fun theListStopsAtTheAgreedSixAccounts() {
        val store = store()

        repeat(6) { index ->
            assertTrue(store.addAccount("Account $index", null, null) != null)
        }

        assertEquals(6, AccountStore.MAX_ACCOUNTS)
        assertEquals(6, store.accounts().size)
        assertNull("the seventh is refused rather than growing the list", store.addAccount("Account 7", null, null))
        assertEquals(6, store.accounts().size)
    }

    @Test
    fun theStartingBalanceLandsOnTheFirstAccount() {
        val store = store()

        store.startWithStartingBalance(12000.00)

        val created = store.accounts().single()
        assertEquals("My account", created.label)
        assertEquals(12000.00, created.startingAmount!!, 0.01)
        assertTrue(store.hasAskedForStartingBalance())
    }

    // ---- The starting figure, and removing an account -----------------------------------------

    @Test
    fun aStatedBalanceTakesOverTheStartingFigureInsteadOfSittingBesideIt() {
        val store = store()
        store.startWithStartingBalance(32.70)

        store.recordMessage(
            sender = "AD-SAMPLEB",
            lastFour = "0002",
            body = "Rs.20.00 debited from A/c XX0002 on 24-12-26. Avl Bal Rs.32.70",
            atMillis = 1_000L
        )

        val account = store.accounts().single()
        assertEquals("0002", account.lastFour)
        assertEquals(32.70, account.statedAmount!!, 0.01)
        assertEquals("the typed figure moves onto the real account", 32.70, account.startingAmount!!, 0.01)

        val view = AccountsResolver.resolve(accounts = store.accounts(), expenses = emptyList())
        assertEquals("the same money is counted once", 32.70, view.total!!, 0.01)
    }

    @Test
    fun anAccountAddedByHandTakesOverTheStartingFigureToo() {
        val store = store()
        store.startWithStartingBalance(12000.00)

        store.addAccount("Kotak ••0002", "0002", null)

        val account = store.accounts().single()
        assertEquals("Kotak ••0002", account.label)
        assertEquals(12000.00, account.startingAmount!!, 0.01)
    }

    @Test
    fun aStartingFigureNeverAddsOnTopOfAStatedAccount() {
        val view = AccountsResolver.resolve(
            accounts = listOf(
                account("placeholder", "My account", starting = 32.70),
                account("real", "Kotak ••0002", lastFour = "0002", stated = 32.70, statedAt = 1_000L)
            ),
            expenses = emptyList()
        )

        assertEquals("one account's money, counted once", 32.70, view.total!!, 0.01)
        assertEquals(AccountsResolver.Source.NONE, view.rows[0].source)
        assertNull(view.rows[0].amount)
    }

    @Test
    fun removingAnAccountDropsItsBalanceAndItsSenderAssignment() {
        val store = store()
        val account = store.addAccount("Kotak ••0002", "0002", 2500.00)!!
        store.recordMessage(
            sender = "AD-NOACCT",
            lastFour = null,
            body = "Rs.40.00 debited on 05-01-26. Avl Bal Rs.1,250.00",
            atMillis = 1_000L
        )
        store.assignSender("AD-NOACCT", account.id)

        store.deleteAccount(account.id)

        assertTrue(store.accounts().isEmpty())
        // The sender no longer points at a missing account, so a later message is held again
        // rather than vanishing into one.
        store.recordMessage(
            sender = "AD-NOACCT",
            lastFour = null,
            body = "Rs.20.00 debited on 06-01-26. Avl Bal Rs.1,230.00",
            atMillis = 2_000L
        )
        assertTrue(store.accounts().isEmpty())
        assertEquals(1230.00, store.pending().single().amount, 0.01)
    }

    @Test
    fun removingTheLastAccountLeavesNoTotalRatherThanZero() {
        val store = store()
        val account = store.addAccount("Only account", "0001", 5000.00)!!
        assertEquals(5000.00, AccountsResolver.resolve(store.accounts(), emptyList()).total!!, 0.01)

        store.deleteAccount(account.id)

        val view = AccountsResolver.resolve(accounts = store.accounts(), expenses = emptyList())
        assertNull(view.total)
        assertEquals(AccountsResolver.Source.NONE, view.totalSource)
    }

    // ---- Renaming -----------------------------------------------------------------------------

    @Test
    fun renamingKeepsTheBalanceAndTheDigitsMessagesMatchOn() {
        val store = store()
        val created = store.addAccount("My account", "0002", null)!!
        store.recordMessage(
            sender = "AD-SAMPLEB",
            lastFour = "0002",
            body = "Rs.20.00 debited from A/c XX0002 on 24-12-26. Avl Bal Rs.32.70",
            atMillis = 1_000L
        )

        store.renameAccount(created.id, "Kotak salary")

        val renamed = store.accounts().single()
        assertEquals("Kotak salary", renamed.label)
        assertEquals("0002", renamed.lastFour)
        assertEquals(32.70, renamed.statedAmount!!, 0.01)
        assertEquals(1_000L, renamed.statedAtMillis!!)

        // A message that arrives afterwards still lands in the same account, name and all.
        store.recordMessage(
            sender = "AD-SAMPLEB",
            lastFour = "0002",
            body = "Rs.20.00 debited from A/c XX0002 on 25-12-26. Avl Bal Rs.12.70",
            atMillis = 2_000L
        )
        val later = store.accounts().single()
        assertEquals("Kotak salary", later.label)
        assertEquals(12.70, later.statedAmount!!, 0.01)
    }

    @Test
    fun renamingToNothingLeavesTheNameAlone() {
        val store = store()
        val created = store.addAccount("Kotak salary", "0002", 2500.00)!!

        store.renameAccount(created.id, "   ")

        assertEquals("Kotak salary", store.accounts().single().label)
    }

    @Test
    fun renamingWorksAsOftenAsHeLikesAndNeverDuplicatesTheAccount() {
        val store = store()
        val created = store.addAccount("My account", "0002", 2500.00)!!

        store.renameAccount(created.id, "Kotak salary")
        store.renameAccount(created.id, "Kotak savings")
        store.renameAccount(created.id, "Salary account")

        val account = store.accounts().single()
        assertEquals("Salary account", account.label)
        assertEquals("a rename never adds an account", 1, store.accounts().size)
        assertEquals(2500.00, account.manualAmount!!, 0.01)
    }

    // ---- The running ledger -------------------------------------------------------------------

    private fun storeWithStatedAccount(balance: Double = 5000.00, atMillis: Long = 1_000L): AccountStore {
        val store = store()
        store.addAccount("Kotak ••0002", "0002", null)
        store.recordMessage(
            sender = "AD-SAMPLEB",
            lastFour = "0002",
            body = "Rs.20.00 debited from A/c XX0002 on 05-01-26. Avl Bal Rs.${String.format(java.util.Locale.US, "%.2f", balance)}",
            atMillis = atMillis
        )
        return store
    }

    private fun figureOf(store: AccountStore): AccountsResolver.View =
        AccountsResolver.resolve(accounts = store.accounts(), expenses = emptyList())

    @Test
    fun aCreditWithNoBalanceRaisesTheAccountAndTheTotal() {
        val store = storeWithStatedAccount()

        store.recordMessage(
            sender = "AD-SAMPLEB",
            lastFour = "0002",
            body = "Rs.200.00 credited to your A/c XX0002 on 06-01-26. UPI Ref 000000000010.",
            atMillis = 2_000L,
            amount = 200.00,
            isIncome = true
        )

        val view = figureOf(store)
        assertEquals(5200.00, view.rows.single().amount!!, 0.01)
        assertEquals(5200.00, view.total!!, 0.01)
        assertEquals("the date follows the newest movement", 2_000L, view.totalAsOfMillis!!)
    }

    @Test
    fun aDebitWithNoBalanceLowersTheAccount() {
        val store = storeWithStatedAccount()

        store.recordMessage(
            sender = "AD-SAMPLEB",
            lastFour = "0002",
            body = "Rs.450.00 debited from A/c XX0002 on 06-01-26. UPI Ref 000000000011.",
            atMillis = 2_000L,
            amount = 450.00,
            isIncome = false
        )

        assertEquals(4550.00, figureOf(store).total!!, 0.01)
    }

    @Test
    fun severalUnstatedMessagesAccumulateInOrder() {
        val store = storeWithStatedAccount()

        store.recordMessage(
            sender = "AD-SAMPLEB", lastFour = "0002",
            body = "Rs.200.00 credited to your A/c XX0002 on 06-01-26. Ref 000000000012.",
            atMillis = 2_000L, amount = 200.00, isIncome = true
        )
        store.recordMessage(
            sender = "AD-SAMPLEB", lastFour = "0002",
            body = "Rs.50.00 debited from A/c XX0002 on 07-01-26. Ref 000000000013.",
            atMillis = 3_000L, amount = 50.00, isIncome = false
        )
        store.recordMessage(
            sender = "AD-SAMPLEB", lastFour = "0002",
            body = "Rs.25.00 credited to your A/c XX0002 on 08-01-26. Ref 000000000014.",
            atMillis = 4_000L, amount = 25.00, isIncome = true
        )

        val view = figureOf(store)
        assertEquals(5175.00, view.total!!, 0.01)
        assertEquals(4_000L, view.totalAsOfMillis!!)
    }

    @Test
    fun aLaterStatedBalanceReplacesTheCarriedFigureInsteadOfAddingToIt() {
        val store = storeWithStatedAccount()

        store.recordMessage(
            sender = "AD-SAMPLEB", lastFour = "0002",
            body = "Rs.200.00 credited to your A/c XX0002 on 06-01-26. Ref 000000000015.",
            atMillis = 2_000L, amount = 200.00, isIncome = true
        )
        store.recordMessage(
            sender = "AD-SAMPLEB", lastFour = "0002",
            body = "Rs.20.00 debited from A/c XX0002 on 09-01-26. Avl Bal Rs.6,000.00",
            atMillis = 3_000L, amount = 20.00, isIncome = false
        )

        val view = figureOf(store)
        assertEquals("the stated figure is the truth, not an addition", 6000.00, view.total!!, 0.01)
        assertEquals(3_000L, view.totalAsOfMillis!!)
    }

    @Test
    fun anOlderMessageArrivingLateDoesNotRollTheFigureBack() {
        val store = storeWithStatedAccount(balance = 5000.00, atMillis = 2_000L)

        // A credit from before the stated balance arrives afterwards. The stated balance already
        // includes it, so it must not be counted again.
        store.recordMessage(
            sender = "AD-SAMPLEB", lastFour = "0002",
            body = "Rs.200.00 credited to your A/c XX0002 on 04-01-26. Ref 000000000016.",
            atMillis = 1_000L, amount = 200.00, isIncome = true
        )

        val view = figureOf(store)
        assertEquals(5000.00, view.total!!, 0.01)
        assertEquals(2_000L, view.totalAsOfMillis!!)
    }
    // ---- A whole sequence, read the way the receiver reads it ---------------------------------

    private val parser = BankSmsParser(NaiveBayesClassifier())

    /** Feeds a message through the parser first, so the test starts where the phone starts. */
    private fun feed(
        store: AccountStore,
        sender: String,
        body: String,
        atMillis: Long
    ): MessageRouting {
        val parsed = parser.parse(body)
        return store.recordMessage(
            sender = sender,
            lastFour = parsed.accountMask,
            body = body,
            atMillis = atMillis,
            amount = parsed.amount,
            isIncome = parsed.type == "INCOME"
        )
    }

    @Test
    fun aCreditAndTheDebitAfterItBothMoveTheAccountTheyName() {
        val store = store()
        store.addAccount("Kotak ••0001", "0001", null)
        store.addAccount("Gramin ••0002", "0002", null)
        // A stated balance to start each account from. Each bank writes from its own sender.
        feed(store, "AD-SAMPLEB", "Rs.10.00 debited from A/c XX0001 on 24-12-26. Avl Bal Rs.100.00", 1_000L)
        feed(store, "AD-OTHERB", "Rs.10.00 debited from A/c XX0002 on 24-12-26. Avl Bal Rs.900.00", 2_000L)

        val first = store.accounts().first { it.lastFour == "0001" }.id
        val second = store.accounts().first { it.lastFour == "0002" }.id

        // Received, no balance, the account written as AC and the digits with no separator.
        assertEquals(
            MessageRouting.Applied(first),
            feed(store, "AD-SAMPLEB", "Rs.210.00 received on 24-12-26. UPI Ref 000000000041.", 3_000L)
        )
        // Sent, no balance, A/c and masked digits.
        assertEquals(
            MessageRouting.Applied(first),
            feed(store, "AD-SAMPLEB", "Rs.210.00 sent from A/c XX0001 on 24-12-26. UPI Ref 000000000042.", 4_000L)
        )
        // Debited, no balance, "a/c no." and masked digits.
        assertEquals(
            MessageRouting.Applied(second),
            feed(store, "AD-OTHERB", "Rs.40.00 debited from a/c no. XX0002 on 24-12-26. Ref 000000000043.", 5_000L)
        )
        // Credited, with a balance stated.
        assertEquals(
            MessageRouting.Applied(second),
            feed(store, "AD-OTHERB", "Rs.5.00 credited to A/c XX0002 on 24-12-26. Avl Bal Rs.1,048.29", 6_000L)
        )

        val view = figureOf(store)
        assertEquals(
            "the credit and the debit cancel out",
            100.00,
            view.rows.first { it.account.lastFour == "0001" }.amount!!,
            0.01
        )
        assertEquals(
            "the stated balance is the truth at that moment",
            1048.29,
            view.rows.first { it.account.lastFour == "0002" }.amount!!,
            0.01
        )
        assertEquals(1148.29, view.total!!, 0.01)
        assertEquals("the total is as fresh as its stalest account", 4_000L, view.totalAsOfMillis!!)
    }
    @Test
    fun aCreditWordedWithCrStillMovesTheAccount() {
        val store = store()
        store.addAccount("Kotak ••0001", "0001", null)
        feed(store, "AD-SAMPLEB", "Rs.10.00 debited from A/c XX0001 on 24-12-26. Avl Bal Rs.100.00", 1_000L)

        // The two letter form banks put next to the amount. It was not one of the credit words, so
        // a message like this never reached the ledger at all.
        assertEquals(
            MessageRouting.Applied(store.accounts().first { it.lastFour == "0001" }.id),
            feed(store, "AD-SAMPLEB", "Kotak Bank: Rs.210.00 CR to your AC0001 on 24-12-26. Ref 000000000054.", 2_000L)
        )
        assertEquals(310.00, figureOf(store).total!!, 0.01)
    }

    @Test
    fun anAccountNeverShowsLessThanNothing() {
        val store = store()
        store.addAccount("Kotak ••0001", "0001", null)
        feed(store, "AD-SAMPLEB", "Rs.10.00 debited from A/c XX0001 on 24-12-26. Avl Bal Rs.100.00", 1_000L)

        // Two debits that together are more than the figure: something was missed, and a negative
        // balance is not something the app should invent for itself.
        feed(store, "AD-SAMPLEB", "Rs.210.00 debited from A/c XX0001 on 24-12-26. Ref 000000000055.", 2_000L)
        feed(store, "AD-SAMPLEB", "Rs.20.00 debited from A/c XX0001 on 24-12-26. Ref 000000000056.", 3_000L)

        val view = figureOf(store)
        assertEquals(0.00, view.rows.single().amount!!, 0.01)
        assertEquals(0.00, view.total!!, 0.01)
    }
}
