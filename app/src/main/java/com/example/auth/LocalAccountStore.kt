package com.example.auth

import android.content.Context

/**
 * The optional local login, kept in its own SharedPreferences file so a reset can forget the login
 * without touching an expense, budget or SMS record. There is no account server: the phone only
 * ever checks a passphrase against a record it made itself, so this works with no network.
 *
 * The record holds a scheme tag, an iteration count, a random salt and a PBKDF2 digest. It is not a
 * key to the expense database: the ledger is not encrypted by this login.
 */
class LocalAccountStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun hasAccount(): Boolean = !prefs.getString(KEY_RECORD, null).isNullOrEmpty()

    /** Creates or replaces the local login. Returns false when the passphrase is too short. */
    fun setUp(passphrase: String): Boolean {
        if (!LocalCredential.isUsable(passphrase)) return false
        prefs.edit()
            .putString(KEY_RECORD, LocalCredential.newRecord(passphrase))
            .apply()
        return true
    }

    fun verify(passphrase: String): Boolean {
        val record = prefs.getString(KEY_RECORD, null) ?: return false
        return LocalCredential.verify(passphrase, record)
    }

    /** Forgets the login only. Expenses, budgets, SMS logs and every other setting are left alone. */
    fun reset() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val PREFS_NAME = "expense_tracker_local_login"
        private const val KEY_RECORD = "login_record"
    }
}
