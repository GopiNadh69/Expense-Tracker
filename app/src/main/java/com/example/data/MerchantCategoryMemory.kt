package com.example.data

import android.content.Context
import com.example.model.ExpenseCategory
import java.io.File

/**
 * The merchants the user has put in a category himself, and the category he chose for each.
 *
 * The classifier learns from a correction as a bag of words, which is slow and fuzzy: one bakery
 * teaches the model a little about bakeries in general but says nothing certain about that shop. A
 * merchant is a much sharper thing to remember, so a correction is kept here by name and applied
 * to every later message from the same merchant, whatever the model would have said.
 *
 * The key is the merchant name reduced to its words: "EXAMPLE BAKERY", "Example Bakery."
 * and "example  bakery" are one merchant. Names that are not a merchant at all - the parser's
 * own "Unknown Merchant" and "Direct Deposit" placeholders - are never stored, because a rule for
 * them would apply to every message that has no payee.
 *
 * Kept in one small text file, one rule per line, so the rule can be tested without Android. Pass
 * null (the default) for an in-memory store, which is what the tests use.
 */
class MerchantCategoryMemory(private val file: File? = null) {

    private val rules = mutableMapOf<String, String>()

    init {
        load()
    }

    /** The category the user chose for this merchant, or null when he never chose one. */
    fun categoryFor(merchant: String?): ExpenseCategory? {
        val key = keyOf(merchant) ?: return null
        val stored = synchronized(this) { rules[key] } ?: return null
        return categoryNamed(stored)
    }

    /**
     * Remembers this merchant's category. Returns true when it changed something, so a caller can
     * tell a new rule from a correction he has already made before.
     */
    fun remember(merchant: String?, category: ExpenseCategory): Boolean {
        val key = keyOf(merchant) ?: return false
        synchronized(this) {
            if (rules[key] == category.displayName) return false
            rules[key] = category.displayName
        }
        save()
        return true
    }

    /** Drops the rule for this merchant. Returns true when there was one to drop. */
    fun forget(merchant: String?): Boolean {
        val key = keyOf(merchant) ?: return false
        val removed = synchronized(this) { rules.remove(key) != null }
        if (removed) save()
        return removed
    }

    /** Every rule, keyed the same way as [keyOf]. */
    fun all(): Map<String, ExpenseCategory> = synchronized(this) {
        rules.mapNotNull { (key, name) -> categoryNamed(name)?.let { key to it } }.toMap()
    }

    private fun categoryNamed(name: String): ExpenseCategory? =
        ExpenseCategory.entries.firstOrNull { it.displayName.equals(name, ignoreCase = true) }

    private fun load() {
        val source = file ?: return
        if (!source.exists()) return
        try {
            source.forEachLine { line ->
                val separator = line.indexOf('\t')
                if (separator > 0) {
                    val key = line.substring(0, separator).trim()
                    val name = line.substring(separator + 1).trim()
                    if (key.isNotEmpty() && name.isNotEmpty()) rules[key] = name
                }
            }
        } catch (_: Exception) {
            // A corrupt file simply means no rules yet; the model still answers for every message.
        }
    }

    private fun save() {
        val target = file ?: return
        try {
            val text = synchronized(this) {
                rules.entries.joinToString("\n") { "${it.key}\t${it.value}" }
            }
            target.parentFile?.mkdirs()
            target.writeText(text)
        } catch (_: Exception) {
            // Saving is best effort: the rules in memory keep working for this run.
        }
    }

    companion object {
        private const val FILE_NAME = "merchant_categories.json"

        // A rule for one of these would apply to every message that carries no payee at all.
        private val NOT_A_MERCHANT = setOf(
            "unknown merchant",
            "direct deposit",
            "uncategorized",
            "unknown",
            "none"
        )

        /**
         * The merchant name reduced to a key: lower case words, single spaced. The @bank part of a
         * UPI handle is dropped, because it names the bank and not the shop: the same bakery paid
         * through two different banks is one merchant to the user.
         */
        fun keyOf(merchant: String?): String? {
            val text = merchant?.lowercase()?.trim() ?: return null
            if (text.isEmpty()) return null
            val handle = text.substringBefore('@')
            val words = handle.split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
            if (words.isEmpty()) return null
            val key = words.joinToString(" ")
            if (key in NOT_A_MERCHANT) return null
            return key
        }

        @Volatile
        private var INSTANCE: MerchantCategoryMemory? = null

        /**
         * The one store shared by the SMS receiver and the app, so a correction made in the app
         * applies to the next message that arrives.
         */
        fun getInstance(context: Context): MerchantCategoryMemory {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: MerchantCategoryMemory(
                    File(context.applicationContext.filesDir, FILE_NAME)
                ).also { INSTANCE = it }
            }
        }
    }
}
