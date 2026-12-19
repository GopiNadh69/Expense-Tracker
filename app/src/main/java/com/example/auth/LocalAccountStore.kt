package com.example.auth

import android.content.Context

/**
 * The optional local login, kept in its own SharedPreferences file so a reset can forget the login
 * without touching an expense, budget or SMS record. There is no account server: the phone only
 * ever checks a passphrase against a salted hash it made itself, so this works with no network.
 */
class LocalAccountStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun hasAccount(): Boolean =
        !prefs.getString(KEY_SALT, null).isNullOrEmpty() &&
            !prefs.getString(KEY_HASH, null).isNullOrEmpty()

    /** Creates or replaces the local login. Returns false when the passphrase is too short. */
    fun setUp(passphrase: String): Boolean {
        if (!LocalCredential.isUsable(passphrase)) return false
        val salt = LocalCredential.newSalt()
        prefs.edit()
            .putString(KEY_SALT, salt)
            .putString(KEY_HASH, LocalCredential.hash(passphrase, salt))
            .apply()
        return true
    }

    fun verify(passphrase: String): Boolean {
        val salt = prefs.getString(KEY_SALT, null) ?: return false
        val hash = prefs.getString(KEY_HASH, null) ?: return false
        return LocalCredential.verify(passphrase, salt, hash)
    }

    /** Forgets the login only. Expenses, budgets, SMS logs and every other setting are left alone. */
    fun reset() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val PREFS_NAME = "expense_tracker_local_login"
        private const val KEY_SALT = "login_salt"
        private const val KEY_HASH = "login_hash"
    }
}
