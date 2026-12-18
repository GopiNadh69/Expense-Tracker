package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.Expense
import com.example.model.ExpenseCategory
import com.example.viewmodel.ExpenseUiState
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private data class MerchantSpend(
    val merchant: String,
    val total: Double,
    val count: Int
)

private data class MonthChange(
    val monthLabel: String,
    val currentTotal: Double,
    val previousTotal: Double,
    val previousLabel: String
) {
    val delta: Double get() = currentTotal - previousTotal
    val deltaPercent: Double? get() = if (previousTotal > 0.0) delta / previousTotal else null
}

/**
 * Spend insights for the period picked on the dashboard: the biggest merchants, how this month
 * compares with last month, and the share of spend each category takes.
 */
@Composable
fun InsightsScreen(
    state: ExpenseUiState,
    modifier: Modifier = Modifier
) {
    val spendExpenses = remember(state.filteredExpenses) {
        state.filteredExpenses.filter { it.type != "INCOME" }
    }
    val topMerchants = remember(spendExpenses) { topMerchantsBySpend(spendExpenses) }
    val monthChange = remember(state.allExpenses) { monthOnMonthChange(state.allExpenses) }
    val shares = remember(state.categoryBreakdown, state.totalExpense) {
        categorySharesOf(state.categoryBreakdown, state.totalExpense)
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 80.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text(
                    text = "Insights",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Where the money went in ${state.currentPeriodLabel}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        }

        // Period summary
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                )
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Spent in ${state.selectedTimeframe.label} view",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.outline
                    )
                    Text(
                        text = formatAmount(state.totalExpense),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        Text(
                            text = "Income ${formatAmount(state.totalIncome)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = "Net ${formatAmount(state.netBalance)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = "${spendExpenses.size} transactions",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }

        // Month on month
        item {
            SectionCard(title = "Month on month") {
                Text(
                    text = monthChange.monthLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.outline
                )
                Text(
                    text = formatAmount(monthChange.currentTotal),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(6.dp))
                val percent = monthChange.deltaPercent
                val changeColor = when {
                    percent == null -> MaterialTheme.colorScheme.outline
                    monthChange.delta > 0.0 -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.primary
                }
                Text(
                    text = if (percent == null) {
                        "Nothing recorded in ${monthChange.previousLabel} to compare with"
                    } else {
                        String.format(
                            Locale.getDefault(),
                            "%+.1f%% against %s (%s)",
                            percent * 100.0,
                            monthChange.previousLabel,
                            formatAmount(monthChange.previousTotal)
                        )
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = changeColor
                )
            }
        }

        // Top merchants
        item {
            SectionCard(title = "Top merchants") {
                if (topMerchants.isEmpty()) {
                    Text(
                        text = "No spending in this period yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                } else {
                    val biggest = topMerchants.first().total
                    topMerchants.forEachIndexed { index, merchant ->
                        if (index > 0) {
                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 8.dp),
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = merchant.merchant,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "${merchant.count} transaction${if (merchant.count == 1) "" else "s"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline
                                )
                            }
                            Text(
                                text = formatAmount(merchant.total),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { if (biggest > 0.0) (merchant.total / biggest).toFloat() else 0f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )
                    }
                }
            }
        }

        // Category shares
        item {
            SectionCard(title = "Where the money goes") {
                if (shares.isEmpty()) {
                    Text(
                        text = "No spending in this period yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                } else {
                    shares.forEach { share ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(share.category.color)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = share.category.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = String.format(Locale.getDefault(), "%.1f%%", share.percent * 100.0),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = formatAmount(share.total),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { share.percent.toFloat() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = share.category.color
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                }
            }
        }
    }
}

private data class CategoryShare(
    val category: ExpenseCategory,
    val total: Double,
    val percent: Double
)

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

private fun formatAmount(value: Double): String {
    return String.format(Locale.getDefault(), "₹%,.2f", value)
}

private fun topMerchantsBySpend(expenses: List<Expense>, limit: Int = 5): List<MerchantSpend> {
    return expenses
        .groupBy { it.merchant.ifBlank { "Unknown Merchant" } }
        .map { (merchant, items) -> MerchantSpend(merchant, items.sumOf { it.amount }, items.size) }
        .sortedByDescending { it.total }
        .take(limit)
}

private fun categorySharesOf(
    breakdown: Map<ExpenseCategory, Double>,
    totalExpense: Double
): List<CategoryShare> {
    val total = if (totalExpense > 0.0) totalExpense else breakdown.values.sum()
    if (total <= 0.0) return emptyList()
    return breakdown
        .filter { it.value > 0.0 }
        .map { CategoryShare(it.key, it.value, it.value / total) }
        .sortedByDescending { it.total }
}

private fun monthOnMonthChange(expenses: List<Expense>): MonthChange {
    val now = Calendar.getInstance()
    val thisMonthStart = startOfMonth(now, 0)
    val previousMonthStart = startOfMonth(now, 1)

    var currentTotal = 0.0
    var previousTotal = 0.0
    for (expense in expenses) {
        if (expense.type == "INCOME") continue
        when {
            expense.dateMillis >= thisMonthStart -> currentTotal += expense.amount
            expense.dateMillis >= previousMonthStart -> previousTotal += expense.amount
        }
    }

    val monthFormat = SimpleDateFormat("MMMM yyyy", Locale.getDefault())
    return MonthChange(
        monthLabel = monthFormat.format(Date(thisMonthStart)),
        currentTotal = currentTotal,
        previousTotal = previousTotal,
        previousLabel = monthFormat.format(Date(previousMonthStart))
    )
}

private fun startOfMonth(base: Calendar, monthsAgo: Int): Long {
    val calendar = Calendar.getInstance()
    calendar.time = base.time
    calendar.set(Calendar.DAY_OF_MONTH, 1)
    calendar.add(Calendar.MONTH, -monthsAgo)
    calendar.set(Calendar.HOUR_OF_DAY, 0)
    calendar.set(Calendar.MINUTE, 0)
    calendar.set(Calendar.SECOND, 0)
    calendar.set(Calendar.MILLISECOND, 0)
    return calendar.timeInMillis
}
