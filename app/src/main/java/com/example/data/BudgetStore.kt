package com.example.data

import android.content.Context
import com.example.model.ExpenseCategory
import org.json.JSONObject

/**
 * Monthly spending budget per category, stored as one small JSON object in SharedPreferences so
 * no Room schema change (and no migration) is needed. A category with no entry has no budget.
 */
class BudgetStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getAll(): Map<ExpenseCategory, Double> {
        val stored = prefs.getString(KEY_BUDGETS, null) ?: return emptyMap()
        return try {
            val root = JSONObject(stored)
            ExpenseCategory.entries.mapNotNull { category ->
                val amount = root.optDouble(category.name, 0.0)
                if (amount > 0.0) category to amount else null
            }.toMap()
        } catch (_: Exception) {
            emptyMap()
        }
    }

    /**
     * Sets the monthly budget for one category. A null or non-positive amount clears it.
     */
    fun setBudget(category: ExpenseCategory, amount: Double?) {
        val updated = getAll().toMutableMap()
        if (amount == null || amount <= 0.0) {
            updated.remove(category)
        } else {
            updated[category] = amount
        }

        val root = JSONObject()
        updated.forEach { (budgetCategory, value) -> root.put(budgetCategory.name, value) }
        prefs.edit().putString(KEY_BUDGETS, root.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "expense_tracker_budgets"
        private const val KEY_BUDGETS = "category_budgets"
    }
}
