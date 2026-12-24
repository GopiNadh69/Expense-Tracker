package com.example.data

import com.example.model.Expense

/**
 * Which balance the dashboard shows, and where it came from.
 *
 * Three sources, in order of trust. A figure the user typed on the card wins, because they are
 * looking at their account and the app is not. Next comes a figure a bank message stated, which is
 * the account as the bank saw it. With neither, the balance is worked out from the starting
 * balance entered when the app first opened, plus income, minus spending. With nothing at all,
 * there is no balance to show, and the dashboard says so with a dash rather than printing a zero
 * that would read as a real empty account.
 *
 * Plain Kotlin so the rule can be tested without Android.
 */
object BalanceResolver {

    enum class Source { MANUAL, MESSAGE, CALCULATED, NONE }

    data class Balance(
        val amount: Double?,
        val asOfMillis: Long?,
        val source: Source
    )

    /**
     * The source on the demo rows a fresh install seeds. They are there to show the screens
     * working, not to describe anyone's money, so they never move the balance.
     */
    const val SAMPLE_SOURCE = "SAMPLE"

    fun resolve(
        manualAmount: Double?,
        manualAtMillis: Long?,
        statedAmount: Double?,
        statedAtMillis: Long?,
        startingBalance: Double?,
        expenses: List<Expense>
    ): Balance {
        if (manualAmount != null && manualAmount >= 0.0) {
            return Balance(amount = manualAmount, asOfMillis = manualAtMillis, source = Source.MANUAL)
        }

        if (statedAmount != null && statedAmount >= 0.0) {
            return Balance(amount = statedAmount, asOfMillis = statedAtMillis, source = Source.MESSAGE)
        }

        if (startingBalance == null) {
            return Balance(amount = null, asOfMillis = null, source = Source.NONE)
        }

        var spent = 0.0
        var income = 0.0
        for (expense in expenses) {
            if (expense.source == SAMPLE_SOURCE) continue
            if (expense.type == "EXPENSE") {
                spent += expense.amount
            } else {
                income += expense.amount
            }
        }

        return Balance(
            amount = startingBalance + income - spent,
            asOfMillis = null,
            source = Source.CALCULATED
        )
    }
}
