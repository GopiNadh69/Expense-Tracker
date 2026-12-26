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
 *
 * Two kinds of sender knowledge live here. An assignment is what the user answered when a message
 * named no account, and it is used as given. A remembered sender is one a message has already
 * matched by its last four, which is how a later message from the same sender that carries no
 * digits still finds its account.
 */
class AccountStore(context: Context) {

    private val appContext = context.applicationContext

    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun accounts(): List<BankAccount> = read().accounts

    /** Messages that named no account, waiting for their sender to be assigned to one. */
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
     * Ties a sender to an account and applies everything from that sender that was waiting. From
     * here on a message from that sender maps automatically.
     */
    fun assignSender(sender: String, accountId: String) {
        val state = read()
        // Oldest first, so a stated balance and the movements around it land in the order they
        // happened.
        val waiting = state.pending.filter { it.sender == sender }.sortedBy { it.atMillis }

        val accounts = state.accounts.map { account ->
            if (account.id != accountId || waiting.isEmpty()) return@map account
            waiting.fold(account) { current, pending -> current.applied(pending) }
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
                senders = state.senders.filterValues { it != accountId },
                // A sender that only ever wrote about the account being removed is unknown again,
                // so its next message waits instead of landing nowhere.
                seenSenders = state.seenSenders
                    .mapValues { (_, ids) -> ids - accountId }
                    .filterValues { it.isNotEmpty() }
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
     * has assigned is held in the unsure list rather than guessed at.
     *
     * The account a message names is also remembered against its sender, so the next message from
     * that sender lands in the same account even when it carries no digits of its own. A sender
     * that has written about two accounts is left ambiguous on purpose: picking one would put
     * money in the wrong place with nothing on screen to show for it.
     *
     * Returns where the message went: on an account, waiting for one, or nowhere because there was
     * nothing to store.
     */
    fun recordMessage(
        sender: String,
        lastFour: String?,
        body: String,
        atMillis: Long,
        amount: Double? = null,
        isIncome: Boolean = false
    ): MessageRouting {
        val stated = SmsBalanceParser.read(body)
        if (stated == null && (amount == null || amount <= 0.0)) return MessageRouting.NotStored
        if (stated != null && stated < 0.0) return MessageRouting.NotStored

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
            // What the user answered first, then what this sender's own messages have shown.
            else -> state.senders[sender]?.let { id -> accounts.firstOrNull { it.id == id } }
                ?: seenAccountsOf(state, sender, accounts).singleOrNull()
        }

        // The account a message names is the account its sender writes about. Keeping that is what
        // lets a later message from the same sender find its account without carrying the digits:
        // before this, such a message was counted as income and its amount never reached an account.
        var seenSenders = state.seenSenders
        if (target != null && lastFour != null && sender.isNotBlank()) {
            val known = seenSenders[sender] ?: emptySet()
            seenSenders = seenSenders + (sender to (known + target.id))
        }

        if (target == null) {
            // Nothing is dropped for want of an account. A stated balance and a bare amount both
            // wait here until the user says which account the sender belongs to; before this, a
            // message that stated no balance was lost while its row sat in the ledger, which is how
            // a credit could raise Income and leave the account untouched.
            val carried = stated ?: amount ?: return MessageRouting.NotStored
            val waiting = (state.pending +
                PendingBalance(
                    sender = sender,
                    amount = carried,
                    atMillis = atMillis,
                    isStatedBalance = stated != null,
                    isIncome = isIncome
                )).takeLast(MAX_PENDING)
            write(state.copy(accounts = accounts, pending = waiting))
            return MessageRouting.Waiting
        }

        accounts = adoptPlaceholder(accounts, placeholder, target.id)

        accounts = accounts.map { account ->
            if (account.id != target.id) return@map account

            if (stated != null) {
                return@map account.stated(stated, atMillis)
            }

            account.movedBy(atMillis, if (isIncome) amount ?: 0.0 else -(amount ?: 0.0))
        }
        write(
            state.copy(
                accounts = accounts,
                seenSenders = seenSenders,
                pending = state.pending.filterNot { it.sender == sender }
            )
        )
        return MessageRouting.Applied(target.id)
    }

    /**
     * A balance a message stated. It is the truth at that moment, so the movements before it are
     * already inside it, and so is a figure the user typed before it - which is what the set-balance
     * dialog has always told him: the typed figure holds until a bank message states a newer one.
     */
    private fun BankAccount.stated(amount: Double, atMillis: Long): BankAccount {
        // An older message never rolls a newer balance back.
        if (statedAtMillis != null && statedAtMillis > atMillis) return this
        val typedBefore = manualAtMillis != null && manualAtMillis <= atMillis
        return copy(
            statedAmount = amount,
            statedAtMillis = atMillis,
            manualAmount = if (typedBefore) null else manualAmount,
            manualAtMillis = if (typedBefore) null else manualAtMillis,
            adjustments = adjustments.filter { it.atMillis > atMillis }.takeLast(MAX_ADJUSTMENTS)
        )
    }

    /**
     * A message that states no balance still moves the account by the amount it carried. A message
     * older than the figure already on the account is inside that figure, so it changes nothing.
     */
    private fun BankAccount.movedBy(atMillis: Long, delta: Double): BankAccount {
        val figureAt = maxOf(statedAtMillis ?: 0L, manualAtMillis ?: 0L)
        if (atMillis <= figureAt) return this
        if (delta == 0.0) return this
        return copy(
            adjustments = (adjustments + BalanceAdjustment(atMillis, delta)).takeLast(MAX_ADJUSTMENTS)
        )
    }

    /** A message that could not be tied to an account, applied now that the user has named one. */
    private fun BankAccount.applied(pending: PendingBalance): BankAccount =
        if (pending.isStatedBalance) {
            stated(pending.amount, pending.atMillis)
        } else {
            movedBy(pending.atMillis, if (pending.isIncome) pending.amount else -pending.amount)
        }

    /**
     * The accounts this sender's earlier messages have named. One of them answers a message with no
     * digits of its own; none, or more than one, does not.
     */
    private fun seenAccountsOf(
        state: State,
        sender: String,
        accounts: List<BankAccount>
    ): List<BankAccount> =
        (state.seenSenders[sender] ?: emptySet()).mapNotNull { id ->
            accounts.firstOrNull { it.id == id }
        }

    // ---- a copy of the whole thing, for a backup -------------------------------------------

    /** Everything this store holds, so a backup can carry it to another phone. */
    fun backup(): AccountsBackup {
        val state = read()
        return AccountsBackup(
            accounts = state.accounts,
            senders = state.senders,
            seenSenders = state.seenSenders,
            pending = state.pending,
            askedForStarting = state.askedForStarting
        )
    }

    /**
     * Puts a backup's accounts back without touching anything this phone already knows. An account
     * it already has - by id, by its last four, or by its name - is left exactly as it is, because
     * the figure on this phone is the more recent one. Returns how many accounts were added.
     */
    fun restore(backup: AccountsBackup): Int {
        val state = read()
        val accounts = state.accounts.toMutableList()
        var added = 0

        for (account in backup.accounts) {
            if (accounts.size >= MAX_ACCOUNTS) break
            val known = accounts.any { existing ->
                existing.id == account.id ||
                    (account.lastFour != null && existing.lastFour == account.lastFour) ||
                    (account.label.isNotBlank() && existing.label.equals(account.label, ignoreCase = true))
            }
            if (known) continue
            accounts.add(account)
            added += 1
        }

        val senders = backup.senders + state.senders
        val seenSenders = (backup.seenSenders.keys + state.seenSenders.keys).associateWith { sender ->
            backup.seenSenders[sender].orEmpty() + state.seenSenders[sender].orEmpty()
        }
        val pending = (state.pending + backup.pending)
            .distinctBy { it.sender to it.atMillis }
            .takeLast(MAX_PENDING)

        write(
            state.copy(
                accounts = accounts,
                senders = senders,
                seenSenders = seenSenders,
                pending = pending,
                askedForStarting = state.askedForStarting || backup.askedForStarting
            )
        )
        return added
    }

    // ---- storage ---------------------------------------------------------------------------

    private data class State(
        val accounts: List<BankAccount> = emptyList(),
        val senders: Map<String, String> = emptyMap(),
        val seenSenders: Map<String, Set<String>> = emptyMap(),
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

            val seenSenders = mutableMapOf<String, Set<String>>()
            root.optJSONObject("seenSenders")?.let { seen ->
                seen.keys().forEach { sender ->
                    val stored = seen.optJSONArray(sender) ?: return@forEach
                    val ids = (0 until stored.length())
                        .mapNotNull { index -> stored.optString(index).takeIf { it.isNotBlank() } }
                        .toSet()
                    if (ids.isNotEmpty()) seenSenders[sender] = ids
                }
            }

            val pending = root.optJSONArray("pending").mapObjects { item ->
                PendingBalance(
                    sender = item.optString("sender"),
                    amount = item.optDouble("amount", 0.0),
                    atMillis = item.optLong("atMillis", 0L),
                    isStatedBalance = item.optBoolean("isStatedBalance", true),
                    isIncome = item.optBoolean("isIncome", false)
                )
            }.filter { it.sender.isNotBlank() }

            State(
                accounts = accounts,
                senders = senders,
                seenSenders = seenSenders,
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

        val seenSenders = JSONObject()
        state.seenSenders.forEach { (sender, ids) ->
            val list = JSONArray()
            ids.forEach { id -> list.put(id) }
            seenSenders.put(sender, list)
        }
        root.put("seenSenders", seenSenders)

        val pending = JSONArray()
        state.pending.forEach { waiting ->
            pending.put(
                JSONObject().apply {
                    put("sender", waiting.sender)
                    put("amount", waiting.amount)
                    put("atMillis", waiting.atMillis)
                    put("isStatedBalance", waiting.isStatedBalance)
                    put("isIncome", waiting.isIncome)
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

        /** How many unplaced messages wait in the unsure list before the oldest are let go. */
        const val MAX_PENDING = 50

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
