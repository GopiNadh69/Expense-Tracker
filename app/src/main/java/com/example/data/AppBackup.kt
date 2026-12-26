package com.example.data

import com.example.model.Expense
import com.example.model.ExpenseCategory
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Everything that makes the app look the way it did: the ledger, the accounts and their balances,
 * the sender memory, the messages waiting to be assigned, and the budgets.
 *
 * One JSON document, written by this app and read by this app. It is the same shape for the file
 * the user saves and for the copy kept in Drive, so a backup is a backup whichever way it travels.
 *
 * The local passphrase is deliberately not in here, and neither is anything to do with the Google
 * account: a backup restored on another phone must not carry a login with it.
 */
object AppBackup {

    const val KIND = "expense-tracker-backup"
    const val VERSION = 1

    /** What a backup holds, in the app's own types. */
    data class Contents(
        val expenses: List<Expense> = emptyList(),
        val accounts: AccountsBackup = AccountsBackup(),
        val budgets: Map<String, Double> = emptyMap(),
        val createdAtMillis: Long = 0L
    )

    /** What a restore actually did, so the screen can say it rather than guess. */
    data class Restored(
        val transactions: Int = 0,
        val accounts: Int = 0,
        val budgets: Int = 0
    )

    fun encode(contents: Contents, now: Long = System.currentTimeMillis()): String {
        val records = JSONArray()
        contents.expenses.forEach { expense ->
            records.put(
                JSONObject().apply {
                    put("id", expense.id)
                    put("amount", expense.amount)
                    put("category", expense.category)
                    put("merchant", expense.merchant)
                    put("type", expense.type)
                    put("paymentMethod", expense.paymentMethod)
                    put("source", expense.source)
                    put("rawText", expense.rawText ?: "")
                    put("confidence", expense.confidence)
                    put("notes", expense.notes)
                    put("dateMillis", expense.dateMillis)
                    put("createdAtMillis", expense.createdAtMillis)
                }
            )
        }

        val root = JSONObject().apply {
            put("kind", KIND)
            put("version", VERSION)
            put("createdAtMillis", now)
            put("transactions", records)
            put("accounts", accountsToJson(contents.accounts))
            put("budgets", JSONObject().apply {
                contents.budgets.forEach { (category, amount) -> put(category, amount) }
            })
        }
        return root.toString(2)
    }

    /** The contents of a backup file, or null when the text is not one of ours. */
    fun decode(text: String): Contents? {
        return try {
            val root = JSONObject(text)
            if (root.optString("kind") != KIND) return null
            if (root.optInt("version", 0) > VERSION) return null

            val records = root.optJSONArray("transactions") ?: JSONArray()
            val expenses = mutableListOf<Expense>()
            for (index in 0 until records.length()) {
                val item = records.optJSONObject(index) ?: continue
                expenses.add(expenseFromJson(item))
            }

            Contents(
                expenses = expenses,
                accounts = accountsFromJson(root.optJSONObject("accounts")),
                budgets = budgetsFromJson(root.optJSONObject("budgets")),
                createdAtMillis = root.optLong("createdAtMillis", 0L)
            )
        } catch (_: Exception) {
            null
        }
    }

    /**
     * The transactions in [incoming] that are not already in [existing]. A row is the same row when
     * it carries the same id, and, for a backup made on another install where ids were regenerated,
     * when it says the same thing about the same money at the same moment.
     */
    fun newTransactions(incoming: List<Expense>, existing: List<Expense>): List<Expense> {
        val ids = existing.map { it.id }.toHashSet()
        val seen = existing.map { contentKey(it) }.toHashSet()
        val out = mutableListOf<Expense>()
        for (expense in incoming) {
            if (expense.id in ids) continue
            val key = contentKey(expense)
            if (key in seen) continue
            seen.add(key)
            out.add(expense)
        }
        return out
    }

    private fun contentKey(expense: Expense): String = listOf(
        expense.dateMillis.toString(),
        String.format(java.util.Locale.US, "%.2f", expense.amount),
        expense.type,
        expense.merchant,
        expense.rawText ?: ""
    ).joinToString("|")

    private fun expenseFromJson(item: JSONObject): Expense {
        val now = System.currentTimeMillis()
        val dateMillis = item.optLong("dateMillis", now)
        val declaredType = item.optString("type", "EXPENSE")
        return Expense(
            id = item.optString("id", "").ifBlank { UUID.randomUUID().toString() },
            amount = item.optDouble("amount", 0.0).coerceIn(0.0, 1_000_000_000.0),
            category = ExpenseCategory.fromString(
                item.optString("category", ExpenseCategory.FOOD_AND_DINING.displayName)
            ).displayName,
            merchant = item.optString("merchant", "").take(200),
            type = if (declaredType.equals("INCOME", ignoreCase = true)) "INCOME" else "EXPENSE",
            paymentMethod = item.optString("paymentMethod", "Cash").take(200),
            source = item.optString("source", "MANUAL").take(200),
            rawText = item.optString("rawText", "").take(2000).takeIf { it.isNotEmpty() },
            confidence = item.optDouble("confidence", 1.0).coerceIn(0.0, 1.0),
            notes = item.optString("notes", "").take(2000),
            dateMillis = dateMillis.coerceIn(0L, 4102444800000L),
            createdAtMillis = item.optLong("createdAtMillis", dateMillis),
            updatedAtMillis = now
        )
    }

    private fun accountsToJson(backup: AccountsBackup): JSONObject = JSONObject().apply {
        put("accounts", JSONArray().apply {
            backup.accounts.forEach { account ->
                put(JSONObject().apply {
                    put("id", account.id)
                    put("label", account.label)
                    put("lastFour", account.lastFour ?: "")
                    account.manualAmount?.let { put("manualAmount", it) }
                    account.manualAtMillis?.let { put("manualAtMillis", it) }
                    account.statedAmount?.let { put("statedAmount", it) }
                    account.statedAtMillis?.let { put("statedAtMillis", it) }
                    account.startingAmount?.let { put("startingAmount", it) }
                    if (account.adjustments.isNotEmpty()) {
                        put("adjustments", JSONArray().apply {
                            account.adjustments.forEach { move ->
                                put(JSONObject().apply {
                                    put("atMillis", move.atMillis)
                                    put("delta", move.delta)
                                })
                            }
                        })
                    }
                })
            }
        })
        put("senders", JSONObject().apply {
            backup.senders.forEach { (sender, accountId) -> put(sender, accountId) }
        })
        put("seenSenders", JSONObject().apply {
            backup.seenSenders.forEach { (sender, ids) ->
                put(sender, JSONArray().apply { ids.forEach { put(it) } })
            }
        })
        put("pending", JSONArray().apply {
            backup.pending.forEach { waiting ->
                put(JSONObject().apply {
                    put("sender", waiting.sender)
                    put("amount", waiting.amount)
                    put("atMillis", waiting.atMillis)
                    put("isStatedBalance", waiting.isStatedBalance)
                    put("isIncome", waiting.isIncome)
                })
            }
        })
        put("askedForStarting", backup.askedForStarting)
    }

    private fun accountsFromJson(root: JSONObject?): AccountsBackup {
        if (root == null) return AccountsBackup()

        val accounts = mutableListOf<BankAccount>()
        val stored = root.optJSONArray("accounts")
        for (index in 0 until (stored?.length() ?: 0)) {
            val item = stored?.optJSONObject(index) ?: continue
            val id = item.optString("id", "")
            if (id.isBlank()) continue
            val moves = mutableListOf<BalanceAdjustment>()
            val adjustments = item.optJSONArray("adjustments")
            for (move in 0 until (adjustments?.length() ?: 0)) {
                val entry = adjustments?.optJSONObject(move) ?: continue
                moves.add(
                    BalanceAdjustment(
                        atMillis = entry.optLong("atMillis", 0L),
                        delta = entry.optDouble("delta", 0.0)
                    )
                )
            }
            accounts.add(
                BankAccount(
                    id = id,
                    label = item.optString("label", "Account").take(80),
                    lastFour = item.optString("lastFour", "").takeIf { it.length == 4 },
                    manualAmount = item.optDoubleOrNull("manualAmount"),
                    manualAtMillis = item.optLongOrNull("manualAtMillis"),
                    statedAmount = item.optDoubleOrNull("statedAmount"),
                    statedAtMillis = item.optLongOrNull("statedAtMillis"),
                    startingAmount = item.optDoubleOrNull("startingAmount"),
                    adjustments = moves.takeLast(AccountStore.MAX_ADJUSTMENTS)
                )
            )
        }

        val senders = mutableMapOf<String, String>()
        root.optJSONObject("senders")?.let { stored ->
            stored.keys().forEach { sender -> senders[sender] = stored.optString(sender) }
        }

        val seenSenders = mutableMapOf<String, Set<String>>()
        root.optJSONObject("seenSenders")?.let { stored ->
            stored.keys().forEach { sender ->
                val ids = stored.optJSONArray(sender) ?: return@forEach
                val set = (0 until ids.length())
                    .mapNotNull { index -> ids.optString(index).takeIf { it.isNotBlank() } }
                    .toSet()
                if (set.isNotEmpty()) seenSenders[sender] = set
            }
        }

        val pending = mutableListOf<PendingBalance>()
        val waiting = root.optJSONArray("pending")
        for (index in 0 until (waiting?.length() ?: 0)) {
            val item = waiting?.optJSONObject(index) ?: continue
            val sender = item.optString("sender", "")
            if (sender.isBlank()) continue
            pending.add(
                PendingBalance(
                    sender = sender,
                    amount = item.optDouble("amount", 0.0),
                    atMillis = item.optLong("atMillis", 0L),
                    isStatedBalance = item.optBoolean("isStatedBalance", true),
                    isIncome = item.optBoolean("isIncome", false)
                )
            )
        }

        return AccountsBackup(
            accounts = accounts.take(AccountStore.MAX_ACCOUNTS),
            senders = senders,
            seenSenders = seenSenders,
            pending = pending.takeLast(AccountStore.MAX_PENDING),
            askedForStarting = root.optBoolean("askedForStarting", false)
        )
    }

    private fun budgetsFromJson(root: JSONObject?): Map<String, Double> {
        if (root == null) return emptyMap()
        val out = mutableMapOf<String, Double>()
        root.keys().forEach { category ->
            val amount = root.optDouble(category, 0.0)
            if (amount > 0.0) out[category] = amount
        }
        return out
    }
}

/**
 * The accounts side of a backup: the accounts with their figures and movements, what the user
 * answered about each sender, what each sender has been seen writing about, and the messages
 * waiting to be assigned.
 */
data class AccountsBackup(
    val accounts: List<BankAccount> = emptyList(),
    val senders: Map<String, String> = emptyMap(),
    val seenSenders: Map<String, Set<String>> = emptyMap(),
    val pending: List<PendingBalance> = emptyList(),
    val askedForStarting: Boolean = false
)

private fun JSONObject.optDoubleOrNull(key: String): Double? =
    if (has(key) && !isNull(key)) optDouble(key) else null

private fun JSONObject.optLongOrNull(key: String): Long? =
    if (has(key) && !isNull(key)) optLong(key) else null
