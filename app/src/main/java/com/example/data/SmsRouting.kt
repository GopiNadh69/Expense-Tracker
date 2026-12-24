package com.example.data

/**
 * Where a message the app handled ended up.
 *
 * The code is what is stored against the message, so the diagnostics view can say what really
 * happened to it rather than working it out again later. A message is only ever in one place, and
 * the codes below are the whole of that set.
 */
object SmsRouting {

    /** Kept before any of this was recorded. Older rows carry this and nothing else. */
    const val NOT_KEPT = ""

    /** Held in the accounts sheet until the user says which account the sender belongs to. */
    const val WAITING = "waiting"

    /** From a bank, but it does not say money moved: an OTP, a promotion, a balance update. */
    const val NOT_BANK = "not_bank"

    /** From a bank, but no amount could be read out of it. */
    const val NO_AMOUNT = "no_amount"

    /** Looked like a bank alert, but the sender is a personal number rather than a bank. */
    const val UNKNOWN_SENDER = "unknown_sender"

    /** The same message was already recorded, so this delivery was left alone. */
    const val DUPLICATE = "duplicate"

    /** The ledger row could not be written, so nothing about it was kept. */
    const val LEDGER_FAILED = "ledger_failed"

    private const val ACCOUNT_PREFIX = "account:"

    /** The message moved the account with this id. */
    fun account(accountId: String): String = ACCOUNT_PREFIX + accountId

    /** The stored code for what recording a message did with it. */
    fun of(routing: MessageRouting): String = when (routing) {
        is MessageRouting.Applied -> account(routing.accountId)
        MessageRouting.Waiting -> WAITING
        MessageRouting.NotStored -> NO_AMOUNT
    }

    /**
     * What the diagnostics view prints for a stored routing code. An account is named as it is now,
     * so renaming it renames the row too; an account that has been removed is said plainly rather
     * than shown as a bare id.
     */
    fun label(routing: String, accounts: List<BankAccount>): String = when {
        routing.startsWith(ACCOUNT_PREFIX) -> {
            val id = routing.removePrefix(ACCOUNT_PREFIX)
            accounts.firstOrNull { it.id == id }?.label ?: "an account that has been removed"
        }
        routing == WAITING -> "Waiting to be assigned"
        routing == NOT_BANK -> "Not a bank message"
        routing == NO_AMOUNT -> "Dropped: no amount in the message"
        routing == UNKNOWN_SENDER -> "Dropped: the sender is not a bank"
        routing == DUPLICATE -> "Dropped: already recorded once"
        routing == LEDGER_FAILED -> "Dropped: the ledger row could not be written"
        else -> "Recorded before this view existed"
    }
}

/**
 * What [AccountStore.recordMessage] did with a message: put it on an account, left it waiting for
 * one, or had nothing to store.
 */
sealed class MessageRouting {
    data class Applied(val accountId: String) : MessageRouting()
    object Waiting : MessageRouting()
    object NotStored : MessageRouting()
}
