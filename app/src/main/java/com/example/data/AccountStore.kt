package com.example.data

import android.content.Context
import android.content.SharedPreferences
import com.example.ml.SmsBalanceParser
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * The accounts, the balance each one carries, and which sender belongs to which account.
 *
 * Kept as one small JSON object in SharedPreferences rather than a set of Room tables: there are a
 * handful of accounts, they need no query, and the SMS receiver reads this before the database is
 * open. The same object carries the sender assignments and the balances waiting to be assigned.
 */
class AccountStore(context: Context) {

    private val appContext = context.applicationContext

    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun accounts(): List<BankAccount> = read().accounts

    /** Balances from messages that named no account and came from an unassigned sender. */
    fun pending(): List<PendingBalance> = read().pending

    fun hasAskedForStartingBalance(): Boolean =
        prefs.getBoolean(KEY_ASKED_STARTING, false) || read().askedForStarting

    fun markStartingBalanceAsked() {
        prefs.edit().putBoolean(KEY_ASKED_STARTING, true).apply()
    }

    /**
     * Puts the first-run starting balance on the account it belongs to, creating that account the
     * first time. A second answer updates the same account rather than adding another.
     */
    fun startWithStartingBalance(amount: Double) {
        val state = read()
        val existing = state.accounts.firstOrNull()
        val accounts = if (existing == null) {
            state.accounts + BankAccount(id = newId(), label = "My account", startingAmount = amount)
        } else {
            state.accounts.map { if (it.id == existing.id) it.copy(startingAmount = amount) else it }
        }
        write(state.copy(accounts = accounts, askedForStarting = true))
    }

    /**
     * Adds an account by hand, with an optional balance the user typed. The app tracks up to
     * [MAX_ACCOUNTS] accounts, so this returns null at the cap rather than pretending the account
     * was added; the screen says so in words instead of failing quietly.
     */
    fun addAccount(label: String, lastFour: String?, balance: Double?): BankAccount? {
        val state = read()
        if (state.accounts.size >= MAX_ACCOUNTS) return null
        val account = BankAccount(
            id = newId(),
            label = label.trim().ifBlank { "Account" },
            lastFour = lastFour?.trim()?.takeIf { it.length == 4 && it.all { char -> char.isDigit() } },
            manualAmount = balance,
            manualAtMillis = if (balance != null) System.currentTimeMillis() else null
        )
        // A hand-added account takes over the first-run starting figure, the same way a messaged
        // account does, so the two never describe the same money.
        val placeholder = state.accounts.singleOrNull()?.takeIf { it.isStartingPlaceholder() }
        val accounts = state.accounts.filterNot { it.id == (placeholder?.id ?: "") } +
            account.copy(startingAmount = account.startingAmount ?: placeholder?.startingAmount)
        write(state.copy(accounts = accounts))
        return account
    }

    /**
     * Renames an account. The label is the only thing that changes: its balance, its dates and its
     * last four stay, so a message that matched it before still matches it.
     */
    fun renameAccount(accountId: String, label: String) {
        val trimmed = label.trim()
        if (trimmed.isBlank()) return
        val state = read()
        write(
            state.copy(
                accounts = state.accounts.map {
                    if (it.id == accountId) it.copy(label = trimmed) else it
                }
            )
        )
    }

    /** Keeps a balance the user typed for one account, stamped with the moment they typed it. */
    fun setManualBalance(accountId: String, amount: Double) {
        val now = System.currentTimeMillis()
        val state = read()
        val placeholder = state.accounts.singleOrNull()?.takeIf { it.isStartingPlaceholder() }
        write(
            state.copy(
                accounts = adoptPlaceholder(state.accounts, placeholder, accountId).map {
                    if (it.id == accountId) {
                        it.copy(
                            manualAmount = amount,
                            manualAtMillis = now,
                            // The typed figure is the account as it stands, so earlier movements
                            // are already inside it.
                            adjustments = it.adjustments.filter { move -> move.atMillis > now }
                        )
                    } else {
                        it
                    }
                }
            )
        )
    }

    /**
     * Removes a typed balance, so the account falls back to the last balance a message stated, and
     * to the starting figure when no message has stated one.
     */
    fun clearManualBalance(accountId: String) {
        val state = read()
        write(
            state.copy(
                accounts = state.accounts.map {
                    if (it.id == accountId) it.copy(manualAmount = null, manualAtMillis = null) else it
                }
            )
        )
    }

    /**
     * Ties a sender to an account and moves that sender's waiting balance into it. From here on a
     * message from that sender maps automatically.
     */
    fun assignSender(sender: String, accountId: String) {
        val state = read()
        val waiting = state.pending.firstOrNull { it.sender == sender }

        val accounts = state.accounts.map { account ->
            if (account.id != accountId || waiting == null) {
                account
            } else if (account.statedAtMillis == null || account.statedAtMillis <= waiting.atMillis) {
                account.copy(statedAmount = waiting.amount, statedAtMillis = waiting.atMillis)
            } else {
                account
            }
        }

        write(
            state.copy(
                accounts = accounts,
                senders = state.senders + (sender to accountId),
                pending = state.pending.filterNot { it.sender == sender }
            )
        )
    }

    /**
     * Removes an account, and any sender assignment that pointed at it. The transactions stay: this
     * is the balance sheet, not the ledger.
     */
    fun deleteAccount(accountId: String) {
        val state = read()
        write(
            state.copy(
                accounts = state.accounts.filterNot { it.id == accountId },
                senders = state.senders.filterValues { it != accountId }
            )
        )
    }

    /**
     * Moves the first-run starting figure onto the first account that has actually been heard
     * from, and drops the placeholder it was sitting in.
     *
     * Without this the same money is counted twice: the typed figure as an estimate of its own,
     * and the real balance from the message beside it. The figure is kept as the account's starting
     * point, so it still backs the estimate if the account ever has no stated balance.
     */
    private fun adoptPlaceholder(
        accounts: List<BankAccount>,
        placeholder: BankAccount?,
        targetId: String
    ): List<BankAccount> {
        if (placeholder == null || placeholder.id == targetId) return accounts

        return accounts
            .filterNot { it.id == placeholder.id }
            .map {
                if (it.id == targetId && it.startingAmount == null) {
                    it.copy(startingAmount = placeholder.startingAmount)
                } else {
                    it
                }
            }
    }

    /**
     * Keeps the balance a message stated, against the account the message names or the one its
     * sender has been assigned to. A message that names no account and comes from a sender nobody
     * has assigned is held as a pending balance rather than guessed at.
     *
     * Returns whether the message carried a balance at all.
     */
    fun recordMessage(
        sender: String,
        lastFour: String?,
        body: String,
        atMillis: Long,
        amount: Double? = null,
        isIncome: Boolean = false
    ): Boolean {
        val stated = SmsBalanceParser.read(body)
        if (stated == null && (amount == null || amount <= 0.0)) return false
        if (stated != null && stated < 0.0) return false

        val state = read()
        var accounts = state.accounts
        // The first-run placeholder, if this is the account it was waiting for.
        val placeholder = accounts.singleOrNull()?.takeIf { it.isStartingPlaceholder() }

        val target = when {
            lastFour != null -> accounts.firstOrNull { it.lastFour == lastFour }
                ?: if (accounts.size < MAX_ACCOUNTS) {
                    BankAccount(id = newId(), label = "Account ••$lastFour", lastFour = lastFour)
                        .also { accounts = accounts + it }
                } else {
                    // Past the guard the balance is held rather than dropped.
                    null
                }
            else -> state.senders[sender]?.let { id -> accounts.firstOrNull { it.id == id } }
        }

        if (target == null) {
            // A balance can wait to be assigned; a bare amount cannot, because there is nothing to
            // apply it to yet.
            if (stated == null) return false
            val pending = state.pending.filterNot { it.sender == sender } +
                PendingBalance(sender = sender, amount = stated, atMillis = atMillis)
            write(state.copy(accounts = accounts, pending = pending))
            return true
        }

        accounts = adoptPlaceholder(accounts, placeholder, target.id)

        accounts = accounts.map { account ->
            if (account.id != target.id) return@map account

            if (stated != null) {
                // An older message never rolls a newer balance back.
                if (account.statedAtMillis != null && account.statedAtMillis > atMillis) return@map account
                // A stated balance is the truth at that moment, so the movements before it are
                // already inside it and are dropped.
                return@map account.copy(
                    statedAmount = stated,
                    statedAtMillis = atMillis,
                    adjustments = account.adjustments.filter { it.atMillis > atMillis }.takeLast(MAX_ADJUSTMENTS)
                )
            }

            // No balance in the message: the account still moves by the amount. A message older
            // than the figure already on the account is inside that figure, so it changes nothing.
            val figureAt = maxOf(
                account.statedAtMillis ?: 0L,
                account.manualAtMillis ?: 0L
            )
            if (atMillis <= figureAt) return@map account

            val delta = if (isIncome) amount ?: 0.0 else -(amount ?: 0.0)
            if (delta == 0.0) return@map account
            account.copy(
                adjustments = (account.adjustments + BalanceAdjustment(atMillis, delta))
                    .takeLast(MAX_ADJUSTMENTS)
            )
        }
        write(state.copy(accounts = accounts, pending = state.pending.filterNot { it.sender == sender }))
        return true
    }

    // ---- storage ---------------------------------------------------------------------------

    private data class State(
        val accounts: List<BankAccount> = emptyList(),
        val senders: Map<String, String> = emptyMap(),
        val pending: List<PendingBalance> = emptyList(),
        val askedForStarting: Boolean = false
    )

    private fun read(): State {
        val stored = prefs.getString(KEY_STATE, null) ?: return migrateFromSingleCard()

        return try {
            val root = JSONObject(stored)
            val accounts = root.optJSONArray("accounts").mapObjects { item ->
                BankAccount(
                    id = item.optString("id"),
                    label = item.optString("label"),
                    lastFour = item.optString("lastFour").takeIf { it.length == 4 },
                    manualAmount = item.optDoubleOrNull("manualAmount"),
                    manualAtMillis = item.optLongOrNull("manualAtMillis"),
                    statedAmount = item.optDoubleOrNull("statedAmount"),
                    statedAtMillis = item.optLongOrNull("statedAtMillis"),
                    startingAmount = item.optDoubleOrNull("startingAmount"),
                    adjustments = item.optJSONArray("adjustments").mapObjects { move ->
                        BalanceAdjustment(
                            atMillis = move.optLong("atMillis", 0L),
                            delta = move.optDouble("delta", 0.0)
                        )
                    }
                )
            }.filter { it.id.isNotBlank() }

            val senders = mutableMapOf<String, String>()
            root.optJSONObject("senders")?.let { assignments ->
                assignments.keys().forEach { sender -> senders[sender] = assignments.optString(sender) }
            }

            val pending = root.optJSONArray("pending").mapObjects { item ->
                PendingBalance(
                    sender = item.optString("sender"),
                    amount = item.optDouble("amount", 0.0),
                    atMillis = item.optLong("atMillis", 0L)
                )
            }.filter { it.sender.isNotBlank() }

            State(
                accounts = accounts,
                senders = senders,
                pending = pending,
                askedForStarting = root.optBoolean("askedForStarting", false)
            )
        } catch (_: Exception) {
            State()
        }
    }

    private fun write(state: State) {
        val root = JSONObject()

        val accounts = JSONArray()
        state.accounts.forEach { account ->
            accounts.put(
                JSONObject().apply {
                    put("id", account.id)
                    put("label", account.label)
                    put("lastFour", account.lastFour ?: "")
                    account.manualAmount?.let { put("manualAmount", it) }
                    account.manualAtMillis?.let { put("manualAtMillis", it) }
                    account.statedAmount?.let { put("statedAmount", it) }
                    account.statedAtMillis?.let { put("statedAtMillis", it) }
                    account.startingAmount?.let { put("startingAmount", it) }
                    if (account.adjustments.isNotEmpty()) {
                        val moves = JSONArray()
                        account.adjustments.forEach { move ->
                            moves.put(
                                JSONObject().apply {
                                    put("atMillis", move.atMillis)
                                    put("delta", move.delta)
                                }
                            )
                        }
                        put("adjustments", moves)
                    }
                }
            )
        }
        root.put("accounts", accounts)

        val senders = JSONObject()
        state.senders.forEach { (sender, accountId) -> senders.put(sender, accountId) }
        root.put("senders", senders)

        val pending = JSONArray()
        state.pending.forEach { waiting ->
            pending.put(
                JSONObject().apply {
                    put("sender", waiting.sender)
                    put("amount", waiting.amount)
                    put("atMillis", waiting.atMillis)
                }
            )
        }
        root.put("pending", pending)
        root.put("askedForStarting", state.askedForStarting)

        prefs.edit().putString(KEY_STATE, root.toString()).apply()
    }

    /**
     * Carries a balance saved by the version that had one card and no accounts into the first
     * account, so upgrading does not lose the figure the user already had.
     */
    private fun migrateFromSingleCard(): State {
        val legacy = appContext.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
        val manual = legacy.centsOf(LEGACY_KEY_MANUAL_AMOUNT)
        val stated = legacy.centsOf(LEGACY_KEY_STATED_AMOUNT)
        val starting = legacy.centsOf(LEGACY_KEY_STARTING_AMOUNT)
        val asked = legacy.getBoolean(LEGACY_KEY_ASKED, false)
        if (manual == null && stated == null && starting == null) return State()

        val account = BankAccount(
            id = newId(),
            label = "My account",
            manualAmount = manual,
            manualAtMillis = if (manual != null) legacy.getLong(LEGACY_KEY_MANUAL_AT, 0L) else null,
            statedAmount = stated,
            statedAtMillis = if (stated != null) legacy.getLong(LEGACY_KEY_STATED_AT, 0L) else null,
            startingAmount = starting
        )
        val state = State(accounts = listOf(account), askedForStarting = asked)
        write(state)
        return state
    }

    private fun SharedPreferences.centsOf(key: String): Double? =
        if (contains(key)) getLong(key, 0L) / 100.0 else null

    private fun newId(): String = UUID.randomUUID().toString()

    companion object {
        /** How many accounts the app tracks. The screen says so once the last one is used. */
        const val MAX_ACCOUNTS = 6

        /** How many unstated movements an account keeps. Older ones are inside the last figure. */
        const val MAX_ADJUSTMENTS = 200

        private const val PREFS_NAME = "expense_tracker_accounts"
        private const val KEY_STATE = "accounts_state"
        private const val KEY_ASKED_STARTING = "asked_starting_balance"

        private const val LEGACY_PREFS_NAME = "expense_tracker_balance"
        private const val LEGACY_KEY_STATED_AMOUNT = "stated_amount_cents"
        private const val LEGACY_KEY_STATED_AT = "stated_at_millis"
        private const val LEGACY_KEY_MANUAL_AMOUNT = "manual_amount_cents"
        private const val LEGACY_KEY_MANUAL_AT = "manual_at_millis"
        private const val LEGACY_KEY_STARTING_AMOUNT = "starting_amount_cents"
        private const val LEGACY_KEY_ASKED = "asked_starting_balance"
    }
}

private fun <T> JSONArray?.mapObjects(block: (JSONObject) -> T): List<T> {
    if (this == null) return emptyList()
    val out = mutableListOf<T>()
    for (index in 0 until length()) {
        optJSONObject(index)?.let { out.add(block(it)) }
    }
    return out
}

private fun JSONObject.optDoubleOrNull(key: String): Double? =
    if (has(key) && !isNull(key)) optDouble(key) else null

private fun JSONObject.optLongOrNull(key: String): Long? =
    if (has(key) && !isNull(key)) optLong(key) else null
