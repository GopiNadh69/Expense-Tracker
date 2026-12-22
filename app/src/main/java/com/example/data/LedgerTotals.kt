package com.example.data

import com.example.model.Expense
import com.example.model.ExpenseCategory

/**
 * The Spent/Income split the Dashboard, the jar and the Insights screen all show. It lives here as
 * plain Kotlin so the rule that decides which section an entry counts in has one home, and can be
 * tested without Android.
 */
object LedgerTotals {

    data class Totals(
        val spent: Double,
        val income: Double,
        val spentByCategory: Map<ExpenseCategory, Double>
    )

    fun of(expenses: List<Expense>): Totals {
        var spent = 0.0
        var income = 0.0
        val byCategory = mutableMapOf<ExpenseCategory, Double>()

        for (expense in expenses) {
            if (expense.type == "EXPENSE") {
                spent += expense.amount
                val category = ExpenseCategory.fromString(expense.category)
                byCategory[category] = (byCategory[category] ?: 0.0) + expense.amount
            } else {
                income += expense.amount
            }
        }

        return Totals(spent, income, byCategory)
    }
}
