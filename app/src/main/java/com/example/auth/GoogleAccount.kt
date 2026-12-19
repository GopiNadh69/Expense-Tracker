package com.example.auth

import android.content.Context

/** The Google account a person picked, as far as the app needs to know it. */
data class GoogleAccount(val displayName: String, val email: String)

/**
 * Remembers which Google account was used, so the Account screen can say so after a restart.
 * Only the name and address are kept: no token, no credential, nothing that could sign in on its
 * own, and it lives in its own preferences file so signing out cannot touch expenses or anything
 * else.
 */
class GoogleAccountStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun current(): GoogleAccount? {
        val email = prefs.getString(KEY_EMAIL, null) ?: return null
        val name = prefs.getString(KEY_NAME, null).orEmpty()
        return GoogleAccount(displayName = name, email = email)
    }

    fun save(account: GoogleAccount) {
        prefs.edit()
            .putString(KEY_NAME, account.displayName)
            .putString(KEY_EMAIL, account.email)
            .apply()
    }

    /** Forgets the account only. Expenses, budgets, SMS logs and the local passphrase stay. */
    fun clear() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val PREFS_NAME = "expense_tracker_google_account"
        private const val KEY_NAME = "google_display_name"
        private const val KEY_EMAIL = "google_email"
    }
}
