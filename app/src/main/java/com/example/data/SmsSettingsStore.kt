package com.example.data

import android.content.Context

/**
 * The one Bank SMS behaviour the user can change: whether a message that reads cleanly goes
 * straight into the ledger, or waits for approval. Automatic is the default, because approving
 * every alert by hand is the thing that makes the feature useless in normal use.
 */
class SmsSettingsStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isAutoAddEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_ADD, true)

    fun setAutoAddEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_ADD, enabled).apply()
    }

    companion object {
        private const val PREFS_NAME = "expense_tracker_sms_prefs"
        private const val KEY_AUTO_ADD = "auto_add_clean_sms"

        /**
         * A message below this classifier confidence is held for review even in automatic mode.
         * The classifier's display floor is 45%, so 60% means "clearly better than a guess".
         */
        const val AUTO_ADD_CONFIDENCE_THRESHOLD = 0.60
    }
}
