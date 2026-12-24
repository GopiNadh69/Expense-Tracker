package com.example.data

import android.content.Context
import com.example.ml.SmsBalanceParser
import kotlin.math.roundToLong

/**
 * The balances the dashboard can show: the figure the newest bank message stated, the figure the
 * user typed on the balance card, and the starting balance entered when the app first opened.
 *
 * SharedPreferences rather than a new Room table. Two numbers and their timestamps need no schema
 * version and no migration, and the SMS receiver reads this before the database is open.
 */
class BalanceStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** The balance the newest bank message stated, or null when none has been seen. */
    fun statedAmount(): Double? = cents(KEY_STATED_AMOUNT_CENTS)

    /** When that message arrived, so the dashboard can show how fresh the figure is. */
    fun statedAtMillis(): Long? =
        if (prefs.contains(KEY_STATED_AT)) prefs.getLong(KEY_STATED_AT, 0L) else null

    /** The balance the user typed on the card, or null when they have not set one. */
    fun manualAmount(): Double? = cents(KEY_MANUAL_AMOUNT_CENTS)

    /** When the user typed that figure, so the card can show how old it is. */
    fun manualAtMillis(): Long? =
        if (prefs.contains(KEY_MANUAL_AT)) prefs.getLong(KEY_MANUAL_AT, 0L) else null

    /**
     * Keeps a balance the user typed on the card, stamped with the moment they typed it. It is
     * treated as a stated balance, so it wins over the calculated one until it is cleared.
     */
    fun setManualBalance(amount: Double) {
        prefs.edit()
            .putLong(KEY_MANUAL_AMOUNT_CENTS, toCents(amount))
            .putLong(KEY_MANUAL_AT, System.currentTimeMillis())
            .apply()
    }

    /**
     * Removes the typed balance, so the card falls back to the last balance a bank message stated,
     * and to the calculated figure when there is no message balance either.
     */
    fun clearManualBalance() {
        prefs.edit()
            .remove(KEY_MANUAL_AMOUNT_CENTS)
            .remove(KEY_MANUAL_AT)
            .apply()
    }

    /** The balance the user typed at first run, or null when they skipped it. */
    fun startingBalance(): Double? = cents(KEY_STARTING_AMOUNT_CENTS)

    /** Whether the first-run question has been shown, answered or skipped. */
    fun hasAskedForStartingBalance(): Boolean = prefs.getBoolean(KEY_ASKED_STARTING, false)

    /**
     * Keeps the balance a message stated, stamped with the moment the message arrived. An older
     * message never overwrites a newer one, so a late delivery cannot roll the balance back.
     */
    fun recordStated(amount: Double, atMillis: Long): Boolean {
        if (amount < 0.0) return false
        val existingAt = statedAtMillis()
        if (existingAt != null && existingAt > atMillis) return false

        prefs.edit()
            .putLong(KEY_STATED_AMOUNT_CENTS, toCents(amount))
            .putLong(KEY_STATED_AT, atMillis)
            .apply()
        return true
    }

    /**
     * Reads the balance out of a message body and keeps it. Returns whether the message carried
     * one, so the caller can tell "no balance in this message" from "balance already newer".
     */
    fun recordFromMessage(body: String, atMillis: Long): Boolean {
        val stated = SmsBalanceParser.read(body) ?: return false
        recordStated(stated, atMillis)
        return true
    }

    /** Stores the starting balance from the first-run question, or clears it when null. */
    fun setStartingBalance(amount: Double?) {
        prefs.edit().apply {
            if (amount == null) {
                remove(KEY_STARTING_AMOUNT_CENTS)
            } else {
                putLong(KEY_STARTING_AMOUNT_CENTS, toCents(amount))
            }
        }.apply()
    }

    /** Records that the first-run question has been shown, so it is not asked twice. */
    fun markStartingBalanceAsked() {
        prefs.edit().putBoolean(KEY_ASKED_STARTING, true).apply()
    }

    private fun cents(key: String): Double? =
        if (prefs.contains(key)) prefs.getLong(key, 0L) / 100.0 else null

    private fun toCents(amount: Double): Long = (amount * 100.0).roundToLong()

    companion object {
        private const val PREFS_NAME = "expense_tracker_balance"
        private const val KEY_STATED_AMOUNT_CENTS = "stated_amount_cents"
        private const val KEY_STATED_AT = "stated_at_millis"
        private const val KEY_MANUAL_AMOUNT_CENTS = "manual_amount_cents"
        private const val KEY_MANUAL_AT = "manual_at_millis"
        private const val KEY_STARTING_AMOUNT_CENTS = "starting_amount_cents"
        private const val KEY_ASKED_STARTING = "asked_starting_balance"
    }
}
