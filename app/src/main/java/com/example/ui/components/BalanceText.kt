package com.example.ui.components

import com.example.data.AccountsResolver
import com.example.data.PendingBalance
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * How a balance and its date are written, in one place so the card and the breakdown agree.
 *
 * No balance is a dash rather than a zero: a zero would read as an empty account.
 */
fun balanceAmountText(amount: Double?): String =
    amount?.let { "₹${String.format(Locale.US, "%.2f", it)}" } ?: "—"

/**
 * How a waiting message's figure is written: a balance the message stated, or the amount it moved,
 * signed the way it will move the account once the sender is assigned.
 */
fun pendingAmountText(pending: PendingBalance): String =
    if (pending.isStatedBalance) {
        balanceAmountText(pending.amount)
    } else {
        (if (pending.isIncome) "+" else "-") + balanceAmountText(pending.amount)
    }

fun balanceFootnoteText(
    source: AccountsResolver.Source,
    asOfMillis: Long?,
    lastSeenMillis: Long? = null
): String {
    val base = when (source) {
        AccountsResolver.Source.MANUAL,
        AccountsResolver.Source.MESSAGE -> asOfMillis
            ?.let { "as of " + SimpleDateFormat("d MMM, h:mm a", Locale.getDefault()).format(Date(it)) }
            ?: "from a bank message"
        AccountsResolver.Source.ESTIMATED -> "estimated"
        AccountsResolver.Source.NONE -> "no balance yet"
    }

    // An estimated or empty account still says when it was last heard about, so a stale one is
    // visible without opening it.
    val seen = lastSeenMillis
        ?.let { SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(it)) }
    val dated = source == AccountsResolver.Source.MANUAL || source == AccountsResolver.Source.MESSAGE
    return if (!dated && seen != null) "$base · last seen $seen" else base
}
