package com.example.data

/**
 * One bank account the dashboard keeps a balance for.
 *
 * Three figures can sit on an account, in order of trust: a balance the user typed, a balance a
 * bank message stated, and the starting balance entered when the app first opened. Only the first
 * two are dated; the starting figure is a beginning, not an observation.
 */
data class BankAccount(
    val id: String,
    val label: String,
    val lastFour: String? = null,
    val manualAmount: Double? = null,
    val manualAtMillis: Long? = null,
    val statedAmount: Double? = null,
    val statedAtMillis: Long? = null,
    val startingAmount: Double? = null,
    /**
     * Movements recorded after the figure above was set, each with the time it happened. They are
     * what makes an account a running ledger rather than a snapshot: a message that states no
     * balance still moves the account by its amount.
     */
    val adjustments: List<BalanceAdjustment> = emptyList()
) {
    /** Whether anything at all is known about what is in this account. */
    fun hasFigure(): Boolean =
        manualAmount != null || statedAmount != null || startingAmount != null

    /**
     * Whether this is the placeholder the first-run question leaves behind: a starting figure and
     * nothing else. It stands for an account no message has named yet, so it must never sit beside
     * the real account that figure belongs to.
     */
    fun isStartingPlaceholder(): Boolean =
        startingAmount != null &&
            statedAmount == null &&
            manualAmount == null &&
            lastFour == null

    /** When this account was last heard about, from a message or from the user. */
    fun lastSeenMillis(): Long? =
        listOfNotNull(statedAtMillis, manualAtMillis).maxOrNull()
}

/** One movement on an account: what it changed by, and when it happened. */
data class BalanceAdjustment(
    val atMillis: Long,
    val delta: Double
)

/**
 * A message that could not be tied to an account, because it named none and its sender has not been
 * assigned to one. It is held here rather than dropped and rather than guessed at: when the user
 * says which account the sender belongs to, a balance the message stated resets that account and a
 * message that stated none moves it by the amount it carried.
 */
data class PendingBalance(
    val sender: String,
    val amount: Double,
    val atMillis: Long,
    /**
     * Whether [amount] is a balance the message stated, rather than what the message moved. Every
     * entry written before this was a stated balance, so that is the default.
     */
    val isStatedBalance: Boolean = true,
    /** Which way the amount went, when it is a movement rather than a balance. */
    val isIncome: Boolean = false
)
