package com.example.data

import com.example.model.Expense

/**
 * The balance each account carries, and the total the dashboard shows.
 *
 * Two rules matter here. A figure is only counted when there is one: an account nobody has a
 * balance for contributes nothing, and a total with nothing behind it is null rather than zero.
 * And the estimate from the starting balance only means something when there is a single account
 * to estimate for, because spending cannot be attributed to one account when there are several.
 *
 * Plain Kotlin so the rules can be tested without Android.
 */
object AccountsResolver {

    enum class Source { MANUAL, MESSAGE, ESTIMATED, NONE }

    data class Row(
        val account: BankAccount,
        val amount: Double?,
        val asOfMillis: Long?,
        val source: Source
    )

    data class View(
        val rows: List<Row>,
        val total: Double?,
        val totalAsOfMillis: Long?,
        val totalSource: Source
    )

    /**
     * The source on the demo rows a fresh install seeds. They are there to show the screens
     * working, not to describe anyone's money, so they never move a balance.
     */
    const val SAMPLE_SOURCE = "SAMPLE"

    fun resolve(accounts: List<BankAccount>, expenses: List<Expense>): View {
        val single = accounts.size == 1
        // A typed starting figure standing beside an account that has been heard from is the same
        // money counted twice, so it contributes nothing until it is adopted or the user gives it
        // a figure of its own.
        val someoneHeardFrom = accounts.any { it.statedAmount != null || it.manualAmount != null }

        val rows = accounts.map { account ->
            when {
                account.manualAmount != null -> carried(
                    account,
                    account.manualAmount,
                    account.manualAtMillis ?: 0L,
                    Source.MANUAL
                )
                account.statedAmount != null -> carried(
                    account,
                    account.statedAmount,
                    account.statedAtMillis ?: 0L,
                    Source.MESSAGE
                )
                account.startingAmount != null && single ->
                    Row(account, estimate(account.startingAmount, expenses), null, Source.ESTIMATED)
                account.startingAmount != null && someoneHeardFrom ->
                    Row(account, null, null, Source.NONE)
                account.startingAmount != null ->
                    Row(account, account.startingAmount, null, Source.ESTIMATED)
                else -> Row(account, null, null, Source.NONE)
            }
        }

        val known = rows.filter { it.amount != null }
        if (known.isEmpty()) {
            return View(rows, total = null, totalAsOfMillis = null, totalSource = Source.NONE)
        }

        val total = known.sumOf { it.amount ?: 0.0 }
        // The total is only as fresh as its stalest part, so the oldest dated figure sets the date.
        val asOf = known.mapNotNull { it.asOfMillis }.minOrNull()
        val source = when {
            known.any { it.source == Source.MANUAL } -> Source.MANUAL
            known.any { it.source == Source.MESSAGE } -> Source.MESSAGE
            else -> Source.ESTIMATED
        }

        return View(rows, total, asOf, source)
    }

    /**
     * A figure carried forward by the movements recorded after it was set. A message that states no
     * balance still moves the account by its amount, and the date shown is the newest of those
     * movements, so the card says how fresh the figure really is.
     */
    private fun carried(
        account: BankAccount,
        base: Double,
        baseAtMillis: Long,
        source: Source
    ): Row {
        val after = account.adjustments.filter { it.atMillis > baseAtMillis }
        if (after.isEmpty()) {
            return Row(account, atLeastNothing(base), baseAtMillis.takeIf { it > 0L }, source)
        }
        val amount = atLeastNothing(base + after.sumOf { it.delta })
        val newest = maxOf(baseAtMillis, after.maxOf { it.atMillis })
        return Row(account, amount, newest, source)
    }

    /**
     * An account cannot fall below zero on its own. If the figure would, a movement went missing
     * rather than the bank handing out an overdraft, and the figure the app knows is worth more
     * than a negative number it worked out for itself.
     */
    private fun atLeastNothing(amount: Double): Double = maxOf(0.0, amount)

    /** The starting balance carried forward with what the ledger has seen since. */
    private fun estimate(startingBalance: Double, expenses: List<Expense>): Double {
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
        return atLeastNothing(startingBalance + income - spent)
    }
}
