package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.BalanceResolver
import com.example.data.BalanceStore
import com.example.ml.SmsBalanceParser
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
 * The balance on the dashboard: where the figure comes from, which source wins, and what is shown
 * when there is nothing to show.
 *
 * Every message below is invented for the test. No real bank message, account fragment or balance
 * appears here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BalanceTest {

    private fun expense(amount: Double, type: String, source: String = "MANUAL") =
        Expense(amount = amount, type = type, source = source)

    // ---- Reading the balance out of a message -------------------------------------------------

    @Test
    fun aBalanceAfterTheAmountIsRead() {
        assertEquals(
            42100.00,
            SmsBalanceParser.read(
                "Rs.450.00 debited from A/c XX0000 to VPA sample@ybl on 05-01-26. Avl Bal Rs.42,100.00"
            )!!,
            0.01
        )
    }

    @Test
    fun theSpelledOutFormsAreRead() {
        assertEquals(
            28400.00,
            SmsBalanceParser.read(
                "Dear Customer, your A/c XX0000 is debited by Rs.1,850.00 on 05-01-26. Available Balance: INR 28,400.00"
            )!!,
            0.01
        )
        assertEquals(
            12345.67,
            SmsBalanceParser.read(
                "Sample Bank: A/c XX0000 debited INR 699.00 towards SAMPLE BILL. Bal: ₹12,345.67"
            )!!,
            0.01
        )
        assertEquals(
            5000.00,
            SmsBalanceParser.read(
                "An amount of Rs.7/- is credited in your A/c XXXX0000 on 05-01-2026. At present A/c Balance is Rs.5,000.00 -SAMPLEBANK"
            )!!,
            0.01
        )
    }

    @Test
    fun aSpendingLimitIsNotABalance() {
        assertNull(
            SmsBalanceParser.read(
                "Your card ending 0000 was charged Rs.649.00 at SAMPLE STORE. Avl lmt ₹85,000.00"
            )
        )
    }

    @Test
    fun aMessageWithNoBalanceSaysSo() {
        assertNull(SmsBalanceParser.read("Rs.280.00 paid to sample@ybl via UPI. Ref no 000000000009."))
        assertNull(SmsBalanceParser.read("Salary of Rs.65,000.00 credited to your A/c **0000."))
    }

    @Test
    fun aStatedZeroIsARealFigure() {
        assertEquals(0.0, SmsBalanceParser.read("Your account balance is Rs.0.00 after the transfer.")!!, 0.01)
    }

    // ---- Which balance the dashboard shows ----------------------------------------------------

    @Test
    fun aStatedBalanceWinsOverTheCalculatedOne() {
        val balance = BalanceResolver.resolve(
            manualAmount = null,
            manualAtMillis = null,
            statedAmount = 5000.00,
            statedAtMillis = 1_767_225_600_000L,
            startingBalance = 100.00,
            expenses = listOf(expense(50.00, "EXPENSE"))
        )

        assertEquals(BalanceResolver.Source.MESSAGE, balance.source)
        assertEquals(5000.00, balance.amount!!, 0.01)
        assertEquals(1_767_225_600_000L, balance.asOfMillis!!)
    }

    @Test
    fun withNoStatedBalanceTheStartingBalanceMovesWithTheLedger() {
        val balance = BalanceResolver.resolve(
            manualAmount = null,
            manualAtMillis = null,
            statedAmount = null,
            statedAtMillis = null,
            startingBalance = 10000.00,
            expenses = listOf(
                expense(1200.00, "EXPENSE"),
                expense(5000.00, "INCOME"),
                expense(300.00, "EXPENSE")
            )
        )

        assertEquals(BalanceResolver.Source.CALCULATED, balance.source)
        assertEquals(13500.00, balance.amount!!, 0.01)
        assertNull("a calculated balance has no date of its own", balance.asOfMillis)
    }

    @Test
    fun theDemoRowsAFreshInstallSeedsDoNotMoveTheBalance() {
        val balance = BalanceResolver.resolve(
            manualAmount = null,
            manualAtMillis = null,
            statedAmount = null,
            statedAtMillis = null,
            startingBalance = 10000.00,
            expenses = listOf(
                expense(1200.00, "EXPENSE"),
                expense(65000.00, "INCOME", source = BalanceResolver.SAMPLE_SOURCE),
                expense(2499.00, "EXPENSE", source = BalanceResolver.SAMPLE_SOURCE)
            )
        )

        assertEquals(8800.00, balance.amount!!, 0.01)
    }

    @Test
    fun withNothingToGoOnThereIsNoBalanceRatherThanZero() {
        val balance = BalanceResolver.resolve(
            manualAmount = null,
            manualAtMillis = null,
            statedAmount = null,
            statedAtMillis = null,
            startingBalance = null,
            expenses = listOf(expense(450.00, "EXPENSE"))
        )

        assertEquals(BalanceResolver.Source.NONE, balance.source)
        assertNull(balance.amount)
    }

    @Test
    fun aStatedZeroIsShownAsZero() {
        val balance = BalanceResolver.resolve(
            manualAmount = null,
            manualAtMillis = null,
            statedAmount = 0.0,
            statedAtMillis = 1_767_225_600_000L,
            startingBalance = 10000.00,
            expenses = emptyList()
        )

        assertEquals(BalanceResolver.Source.MESSAGE, balance.source)
        assertEquals(0.0, balance.amount!!, 0.01)
    }

    @Test
    fun aBalanceTypedOnTheCardWinsOverBothOtherSources() {
        val typedAt = 1_767_229_200_000L
        val balance = BalanceResolver.resolve(
            manualAmount = 7250.00,
            manualAtMillis = typedAt,
            statedAmount = 5000.00,
            statedAtMillis = 1_767_225_600_000L,
            startingBalance = 100.00,
            expenses = listOf(expense(50.00, "EXPENSE"))
        )

        assertEquals(BalanceResolver.Source.MANUAL, balance.source)
        assertEquals(7250.00, balance.amount!!, 0.01)
        assertEquals("a typed balance is dated when it was typed", typedAt, balance.asOfMillis!!)
    }

    @Test
    fun clearingTheTypedBalanceFallsBackToTheLastMessage() {
        val balance = BalanceResolver.resolve(
            manualAmount = null,
            manualAtMillis = null,
            statedAmount = 5000.00,
            statedAtMillis = 1_767_225_600_000L,
            startingBalance = 100.00,
            expenses = listOf(expense(50.00, "EXPENSE"))
        )

        assertEquals(BalanceResolver.Source.MESSAGE, balance.source)
        assertEquals(5000.00, balance.amount!!, 0.01)
    }

    @Test
    fun clearingTheTypedBalanceWithNoMessageFallsBackToTheEstimate() {
        val balance = BalanceResolver.resolve(
            manualAmount = null,
            manualAtMillis = null,
            statedAmount = null,
            statedAtMillis = null,
            startingBalance = 10000.00,
            expenses = listOf(expense(1200.00, "EXPENSE"))
        )

        assertEquals(BalanceResolver.Source.CALCULATED, balance.source)
        assertEquals(8800.00, balance.amount!!, 0.01)
    }

    @Test
    fun aTypedZeroIsAFigureLikeAnyOther() {
        val balance = BalanceResolver.resolve(
            manualAmount = 0.0,
            manualAtMillis = 1_767_229_200_000L,
            statedAmount = 5000.00,
            statedAtMillis = 1_767_225_600_000L,
            startingBalance = null,
            expenses = emptyList()
        )

        assertEquals(BalanceResolver.Source.MANUAL, balance.source)
        assertEquals(0.0, balance.amount!!, 0.01)
    }

    // ---- Keeping the stated balance -----------------------------------------------------------

    @Test
    fun aBalanceStatedInAMessageIsKeptWithTheTimeItArrived() {
        val store = BalanceStore(ApplicationProvider.getApplicationContext<Context>())
        val arrivedAt = 1_767_225_600_000L

        assertTrue(
            store.recordFromMessage(
                "Rs.42.00 debited from A/c XX0000 on 05-01-26. Avl Bal Rs.5,000.00",
                arrivedAt
            )
        )
        assertEquals(5000.00, store.statedAmount()!!, 0.01)
        assertEquals(arrivedAt, store.statedAtMillis()!!)
    }

    @Test
    fun anOlderMessageNeverRollsTheBalanceBack() {
        val store = BalanceStore(ApplicationProvider.getApplicationContext<Context>())

        store.recordStated(5000.00, 2_000L)
        store.recordStated(4000.00, 1_000L)

        assertEquals(5000.00, store.statedAmount()!!, 0.01)
        assertEquals(2_000L, store.statedAtMillis()!!)
    }

    @Test
    fun aMessageWithoutABalanceLeavesTheStoredOneAlone() {
        val store = BalanceStore(ApplicationProvider.getApplicationContext<Context>())
        store.recordStated(5000.00, 2_000L)

        assertFalse(store.recordFromMessage("Rs.280.00 paid to sample@ybl via UPI.", 3_000L))
        assertEquals(5000.00, store.statedAmount()!!, 0.01)
        assertEquals(2_000L, store.statedAtMillis()!!)
    }

    @Test
    fun aTypedBalanceIsKeptUntilItIsCleared() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = BalanceStore(context)

        store.setManualBalance(7250.00)

        assertEquals(7250.00, store.manualAmount()!!, 0.01)
        assertTrue("a typed balance is stamped with the time it was typed", store.manualAtMillis() != null)

        store.clearManualBalance()

        assertNull(store.manualAmount())
        assertNull(store.manualAtMillis())
    }

    @Test
    fun clearingATypedBalanceLeavesTheMessageBalanceAlone() {
        val store = BalanceStore(ApplicationProvider.getApplicationContext<Context>())
        store.recordStated(5000.00, 2_000L)
        store.setManualBalance(7250.00)

        store.clearManualBalance()

        assertEquals(5000.00, store.statedAmount()!!, 0.01)
        assertEquals(2_000L, store.statedAtMillis()!!)
    }

    @Test
    fun theStartingBalanceSurvivesARestart() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        BalanceStore(context).setStartingBalance(7500.00)

        assertEquals(7500.00, BalanceStore(context).startingBalance()!!, 0.01)
    }
}
