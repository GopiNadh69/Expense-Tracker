package com.example.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AccountStore
import com.example.data.AccountsResolver
import com.example.data.BackupFileSummary
import com.example.data.BankAccount
import com.example.data.BudgetStore
import com.example.data.ExpenseRepository
import com.example.data.LedgerTotals
import com.example.data.LocalBackupManager
import com.example.data.AppBackup
import com.example.data.DriveBackupClient
import com.example.data.MerchantCategoryMemory
import com.example.data.MessageRouting
import com.example.data.PendingBalance
import com.example.data.SmsRouting
import com.example.ml.BankSmsParser
import com.example.ml.NaiveBayesClassifier
import com.example.ml.ParsedBankMessage
import com.example.ml.ParsedReceipt
import com.example.ml.ReceiptOcrParser
import com.example.model.Expense
import com.example.model.ExpenseCategory
import com.example.model.SmsMessageLog
import com.example.model.Timeframe
import com.example.model.PieSliceData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class ExpenseUiState(
    val allExpenses: List<Expense> = emptyList(),
    val filteredExpenses: List<Expense> = emptyList(),
    val smsLogs: List<SmsMessageLog> = emptyList(),
    val selectedTimeframe: Timeframe = Timeframe.MONTHLY,
    val currentPeriodLabel: String = "",
    val canGoNextPeriod: Boolean = false,
    val totalExpense: Double = 0.0,
    val totalIncome: Double = 0.0,
    val netBalance: Double = 0.0,
    // The balance shown on the dashboard: the total across the accounts that have a figure. Null
    // means nothing is known yet, and the dashboard prints a dash rather than a zero.
    val balanceAmount: Double? = null,
    val balanceAsOfMillis: Long? = null,
    val balanceSource: AccountsResolver.Source = AccountsResolver.Source.NONE,
    val accounts: List<AccountsResolver.Row> = emptyList(),
    val pendingBalances: List<PendingBalance> = emptyList(),
    val shouldAskStartingBalance: Boolean = false,
    val pieSlices: List<PieSliceData> = emptyList(),
    val categoryBreakdown: Map<ExpenseCategory, Double> = emptyMap(),
    val budgets: Map<ExpenseCategory, Double> = emptyMap(),
    val searchQuery: String = "",
    val selectedCategoryFilter: ExpenseCategory? = null,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val lastParsedSms: ParsedBankMessage? = null,
    val latestBackup: BackupFileSummary? = null,
    val allBackups: List<BackupFileSummary> = emptyList(),
    val statusNotification: String? = null,
    val isBackingUpOrRestoring: Boolean = false,
    // What the Drive backup last did, in words the screen can show next to its buttons.
    val driveMessage: String? = null,
    // The merchants the user has put in a category himself, keyed the way MerchantCategoryMemory
    // keys them. A row whose merchant is here carries its category because of his own correction.
    val merchantRules: Map<String, ExpenseCategory> = emptyMap()
) {
    /**
     * Whether this row's category is one the user chose for its merchant, rather than the model's
     * answer. The card says so instead of printing a confidence that belongs to a different answer.
     */
    fun categoryCameFromYourRule(expense: Expense): Boolean {
        val key = MerchantCategoryMemory.keyOf(expense.merchant) ?: return false
        return merchantRules[key] == ExpenseCategory.fromString(expense.category)
    }
}

/** Which Drive action a permission round trip should come back to. */
enum class DriveAction { BACKUP, RESTORE }

class ExpenseViewModel(application: Application) : AndroidViewModel(application) {

    val classifier = NaiveBayesClassifier.getInstance(application)
    val merchantMemory = MerchantCategoryMemory.getInstance(application)
    val smsParser = BankSmsParser(classifier, merchantMemory)
    val receiptOcrParser = ReceiptOcrParser(classifier)
    private val repository = ExpenseRepository(application.applicationContext)
    val backupManager = LocalBackupManager(application.applicationContext)
    private val budgetStore = BudgetStore(application.applicationContext)
    private val accountStore = AccountStore(application.applicationContext)
    private val driveBackup = DriveBackupClient(application.applicationContext)

    // The action to finish once Google has been shown the permission screen, if any.
    private var pendingDriveAction: DriveAction? = null

    private val _uiState = MutableStateFlow(ExpenseUiState())
    val uiState: StateFlow<ExpenseUiState> = _uiState.asStateFlow()

    private val currentCalendar = Calendar.getInstance()

    // Id of the SMS log row created by the most recent manual parse, so approving it can
    // mark that row processed instead of leaving a second pending copy behind.
    private var lastSmsLogId: String? = null

    init {
        updatePeriodLabel()
        refreshBackupSummaries()
        _uiState.update {
            it.copy(
                budgets = budgetStore.getAll(),
                merchantRules = merchantMemory.all(),
                shouldAskStartingBalance = !accountStore.hasAskedForStartingBalance() &&
                    accountStore.accounts().isEmpty()
            )
        }
        observeData()
        viewModelScope.launch {
            repository.seedSampleExpensesIfFirstLaunch()
        }
    }

    private fun observeData() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            repository.observeExpenses()
                .catch { error ->
                    _uiState.update { it.copy(isLoading = false, errorMessage = error.localizedMessage) }
                }
                .collect { expenses ->
                    _uiState.update { current ->
                        val recalculated = recalculateMetrics(
                            expenses,
                            current.selectedTimeframe,
                            currentCalendar,
                            current.searchQuery,
                            current.selectedCategoryFilter
                        )
                        val accountsView = resolveAccounts(expenses)
                        current.copy(
                            allExpenses = expenses,
                            filteredExpenses = recalculated.filtered,
                            totalExpense = recalculated.totalExpense,
                            totalIncome = recalculated.totalIncome,
                            netBalance = recalculated.netBalance,
                            pieSlices = recalculated.slices,
                            categoryBreakdown = recalculated.categoryTotals,
                            balanceAmount = accountsView.total,
                            balanceAsOfMillis = accountsView.totalAsOfMillis,
                            balanceSource = accountsView.totalSource,
                            accounts = accountsView.rows,
                            pendingBalances = accountStore.pending(),
                            isLoading = false
                        )
                    }
                }
        }

        viewModelScope.launch {
            repository.observeSmsLogs()
                .catch { error ->
                    _uiState.update {
                        it.copy(errorMessage = "Could not read the SMS history: ${error.localizedMessage}")
                    }
                }
                .collect { logs ->
                    _uiState.update { it.copy(smsLogs = logs) }
                }
        }
    }

    fun setTimeframe(timeframe: Timeframe) {
        currentCalendar.time = Date() // reset to today when changing timeframe
        updatePeriodLabel()
        _uiState.update { current ->
            val recalculated = recalculateMetrics(current.allExpenses, timeframe, currentCalendar, current.searchQuery, current.selectedCategoryFilter)
            current.copy(
                selectedTimeframe = timeframe,
                filteredExpenses = recalculated.filtered,
                totalExpense = recalculated.totalExpense,
                totalIncome = recalculated.totalIncome,
                netBalance = recalculated.netBalance,
                pieSlices = recalculated.slices,
                categoryBreakdown = recalculated.categoryTotals
            )
        }
    }

    fun navigatePeriod(delta: Int) {
        when (_uiState.value.selectedTimeframe) {
            Timeframe.DAILY -> currentCalendar.add(Calendar.DAY_OF_YEAR, delta)
            Timeframe.WEEKLY -> currentCalendar.add(Calendar.WEEK_OF_YEAR, delta)
            Timeframe.MONTHLY -> currentCalendar.add(Calendar.MONTH, delta)
            Timeframe.YEARLY -> currentCalendar.add(Calendar.YEAR, delta)
            Timeframe.ALL_TIME -> {}
        }
        updatePeriodLabel()
        _uiState.update { current ->
            val recalculated = recalculateMetrics(current.allExpenses, current.selectedTimeframe, currentCalendar, current.searchQuery, current.selectedCategoryFilter)
            current.copy(
                filteredExpenses = recalculated.filtered,
                totalExpense = recalculated.totalExpense,
                totalIncome = recalculated.totalIncome,
                netBalance = recalculated.netBalance,
                pieSlices = recalculated.slices,
                categoryBreakdown = recalculated.categoryTotals
            )
        }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { current ->
            val recalculated = recalculateMetrics(current.allExpenses, current.selectedTimeframe, currentCalendar, query, current.selectedCategoryFilter)
            current.copy(
                searchQuery = query,
                filteredExpenses = recalculated.filtered
            )
        }
    }

    fun setCategoryFilter(category: ExpenseCategory?) {
        _uiState.update { current ->
            val recalculated = recalculateMetrics(current.allExpenses, current.selectedTimeframe, currentCalendar, current.searchQuery, category)
            current.copy(
                selectedCategoryFilter = category,
                filteredExpenses = recalculated.filtered
            )
        }
    }

    fun addExpense(expense: Expense) {
        viewModelScope.launch {
            repository.addExpense(expense)
        }
    }

    /**
     * Writes a row the user edited. When he changes the category, the merchant is remembered with
     * the new one, so the next message from that shop arrives in the right place without him
     * having to correct it again. Passing the row as it was before the edit is what makes the
     * change visible; a caller that does not pass it saves the edit without learning from it.
     */
    fun updateExpense(expense: Expense, previous: Expense? = null) {
        viewModelScope.launch {
            repository.updateExpense(expense)
            val categoryChanged = previous != null && previous.category != expense.category
            if (categoryChanged &&
                merchantMemory.remember(expense.merchant, ExpenseCategory.fromString(expense.category))
            ) {
                publishMerchantRules()
            }
        }
    }

    /** Drops the user's category for a merchant, so the model answers for it again. */
    fun forgetMerchantRule(merchant: String) {
        if (!merchantMemory.forget(merchant)) return
        publishMerchantRules()
        _uiState.update {
            it.copy(
                statusNotification =
                    "Forgotten. Messages from this merchant go back to the automatic category."
            )
        }
    }

    private fun publishMerchantRules() {
        _uiState.update { it.copy(merchantRules = merchantMemory.all()) }
    }

    fun deleteExpense(expenseId: String) {
        viewModelScope.launch {
            repository.deleteExpense(expenseId)
        }
    }

    /**
     * Stores the monthly budget for each category. A null amount clears that category's budget.
     */
    fun setCategoryBudgets(updated: Map<ExpenseCategory, Double?>) {
        updated.forEach { (category, amount) -> budgetStore.setBudget(category, amount) }
        _uiState.update { it.copy(budgets = budgetStore.getAll()) }
    }

    /**
     * Stores the balance the user typed at first run. It becomes the starting figure of the first
     * account, which is what the card counts from until a message or a typed balance replaces it.
     */
    fun setStartingBalance(amount: Double) {
        accountStore.startWithStartingBalance(amount)
        accountStore.markStartingBalanceAsked()
        _uiState.update { it.copy(shouldAskStartingBalance = false) }
        publishBalance()
    }

    /** Dismisses the first-run question without a balance. It is not asked again. */
    fun skipStartingBalance() {
        accountStore.markStartingBalanceAsked()
        _uiState.update { it.copy(shouldAskStartingBalance = false) }
    }

    /**
     * Stores a balance the user typed for one account. It wins over a message balance and carries
     * the time it was typed.
     */
    fun setManualBalance(accountId: String, amount: Double) {
        accountStore.setManualBalance(accountId, amount)
        publishBalance()
    }

    /** Renames an account, leaving its balance and its dates alone. */
    fun renameAccount(accountId: String, label: String) {
        accountStore.renameAccount(accountId, label)
        publishBalance()
    }

    /**
     * Removes an account and the sender assignments pointing at it. The transactions stay; only the
     * balance sheet changes.
     */
    fun deleteAccount(accountId: String) {
        accountStore.deleteAccount(accountId)
        publishBalance()
    }

    /** Removes a typed balance, falling back to the last message balance and then to the estimate. */
    fun clearManualBalance(accountId: String) {
        accountStore.clearManualBalance(accountId)
        publishBalance()
    }

    /**
     * Adds an account by hand, with an optional balance. Returns the new account's id, or null
     * when the guard on the number of accounts refused it.
     */
    fun addAccount(label: String, lastFour: String?, balance: Double?): String? {
        val account = accountStore.addAccount(label, lastFour, balance)
        if (account == null) {
            _uiState.update {
                it.copy(
                    statusNotification = "You can track up to ${AccountStore.MAX_ACCOUNTS} accounts."
                )
            }
            return null
        }
        publishBalance()
        return account.id
    }

    /**
     * Ties a sender to an account. Its waiting balance moves into that account and later messages
     * from the same sender map there automatically.
     */
    fun assignSender(sender: String, accountId: String) {
        accountStore.assignSender(sender, accountId)
        publishBalance()
    }

    private fun publishBalance() {
        val accountsView = resolveAccounts(_uiState.value.allExpenses)
        _uiState.update {
            it.copy(
                balanceAmount = accountsView.total,
                balanceAsOfMillis = accountsView.totalAsOfMillis,
                balanceSource = accountsView.totalSource,
                accounts = accountsView.rows,
                pendingBalances = accountStore.pending()
            )
        }
    }

    private fun resolveAccounts(expenses: List<Expense>): AccountsResolver.View =
        AccountsResolver.resolve(accounts = accountStore.accounts(), expenses = expenses)

    // ---- the copy in Drive --------------------------------------------------------------------

    /**
     * Writes everything that matters to the app's own folder in Drive: the ledger, the accounts
     * with their balances, the sender memory, the waiting messages and the budgets. Backing up
     * again replaces that one file rather than adding another.
     */
    fun backUpToDrive(onNeedsPermission: (Intent) -> Unit) {
        runDrive(DriveAction.BACKUP, onNeedsPermission)
    }

    /**
     * Brings that copy back. On a phone with nothing on it this puts the app back the way it was;
     * on a phone that already has data it adds only what is missing and says what it did.
     */
    fun restoreFromDrive(onNeedsPermission: (Intent) -> Unit) {
        runDrive(DriveAction.RESTORE, onNeedsPermission)
    }

    /**
     * Called when the Google permission screen closes. The action that was waiting runs again; if
     * permission was refused, the screen says so rather than leaving the button looking dead.
     */
    fun onDrivePermissionReturned() {
        val action = pendingDriveAction ?: return
        runDrive(action) {
            _uiState.update {
                it.copy(driveMessage = "Drive permission was not given, so nothing was backed up or restored.")
            }
        }
    }

    private fun runDrive(action: DriveAction, onNeedsPermission: (Intent) -> Unit) {
        if (_uiState.value.isBackingUpOrRestoring) return
        pendingDriveAction = action
        _uiState.update { it.copy(isBackingUpOrRestoring = true, driveMessage = null) }

        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                when (action) {
                    DriveAction.BACKUP -> {
                        val contents = AppBackup.Contents(
                            expenses = _uiState.value.allExpenses,
                            accounts = accountStore.backup(),
                            budgets = budgetStore.getAll().mapKeys { entry -> entry.key.name }
                        )
                        driveBackup.backUp(AppBackup.encode(contents))
                    }
                    DriveAction.RESTORE -> when (val downloaded = driveBackup.download()) {
                        is DriveBackupClient.Result.Success -> applyBackup(downloaded.value)
                        is DriveBackupClient.Result.NeedsPermission ->
                            DriveBackupClient.Result.NeedsPermission(downloaded.intent)
                        is DriveBackupClient.Result.Refused ->
                            DriveBackupClient.Result.Refused(downloaded.message)
                        DriveBackupClient.Result.NotSignedIn -> DriveBackupClient.Result.NotSignedIn
                        DriveBackupClient.Result.NoNetwork -> DriveBackupClient.Result.NoNetwork
                        DriveBackupClient.Result.Empty -> DriveBackupClient.Result.Empty
                    }
                }
            }

            pendingDriveAction = null
            when (outcome) {
                is DriveBackupClient.Result.Success -> _uiState.update {
                    val place = if (outcome.appFolder) {
                        "the app's own Drive folder"
                    } else {
                        "your Drive, as ${DriveBackupClient.FILE_NAME}, because Google would not " +
                            "allow the app a folder of its own"
                    }
                    it.copy(
                        isBackingUpOrRestoring = false,
                        driveMessage = if (action == DriveAction.BACKUP) {
                            "Backed up to Drive, in $place."
                        } else {
                            (outcome.value as? String ?: "Restored from Drive.") + " It came from $place."
                        }
                    )
                }
                is DriveBackupClient.Result.NeedsPermission -> {
                    _uiState.update {
                        it.copy(
                            isBackingUpOrRestoring = false,
                            driveMessage = "Google needs your permission for Drive."
                        )
                    }
                    onNeedsPermission(outcome.intent)
                }
                is DriveBackupClient.Result.Refused -> _uiState.update {
                    it.copy(isBackingUpOrRestoring = false, driveMessage = "Drive: ${outcome.message}")
                }
                DriveBackupClient.Result.NotSignedIn -> _uiState.update {
                    it.copy(
                        isBackingUpOrRestoring = false,
                        driveMessage = "Sign in with Google first, on the Account screen."
                    )
                }
                DriveBackupClient.Result.NoNetwork -> _uiState.update {
                    it.copy(
                        isBackingUpOrRestoring = false,
                        driveMessage = "No connection. Nothing changed on this phone or in Drive."
                    )
                }
                DriveBackupClient.Result.Empty -> _uiState.update {
                    it.copy(
                        isBackingUpOrRestoring = false,
                        driveMessage = "There is no backup in Drive yet. Back up from a phone first."
                    )
                }
            }
        }
    }

    /** Puts a downloaded backup in place and says, in one line, what it did. */
    private suspend fun applyBackup(text: String): DriveBackupClient.Result<String> {
        val contents = AppBackup.decode(text)
            ?: return DriveBackupClient.Result.Refused("that file is not an Expense Tracker backup.")

        val existing = _uiState.value.allExpenses
        val incoming = AppBackup.newTransactions(contents.expenses, existing)
        val written = repository.restoreExpenses(incoming).getOrElse { error ->
            return DriveBackupClient.Result.Refused(
                error.localizedMessage ?: "the ledger could not be written."
            )
        }
        val accounts = accountStore.restore(contents.accounts)

        var budgets = 0
        val alreadySet = budgetStore.getAll()
        contents.budgets.forEach { (name, amount) ->
            val category = ExpenseCategory.fromString(name)
            if (!alreadySet.containsKey(category)) {
                budgetStore.setBudget(category, amount)
                budgets += 1
            }
        }

        publishBalance()
        _uiState.update { it.copy(budgets = budgetStore.getAll()) }
        refreshBackupSummaries()

        val said = buildString {
            append("Restored $written new transaction")
            if (written != 1) append("s")
            append(" and $accounts new account")
            if (accounts != 1) append("s")
            if (budgets > 0) {
                append(", and $budgets budget")
                if (budgets != 1) append("s")
            }
            if (written == 0 && accounts == 0 && budgets == 0) {
                append(". Everything in Drive was already here, so nothing was added")
            }
            append(".")
        }
        return DriveBackupClient.Result.Success(said)
    }

    fun refreshBackupSummaries() {
        val latest = backupManager.getLatestBackupSummary()
        val all = backupManager.getAllBackups()
        _uiState.update { it.copy(latestBackup = latest, allBackups = all) }
    }

    /**
     * Explicitly backs up all current transactions to the phone's internal storage.
     */
    fun backupToPhone(): BackupFileSummary? {
        val summary = backupManager.saveBackup(_uiState.value.allExpenses, isAutoBackup = false)
        if (summary == null) {
            _uiState.update {
                it.copy(statusNotification = "Backup failed: the phone storage could not be written.")
            }
            return null
        }
        refreshBackupSummaries()
        _uiState.update {
            it.copy(
                statusNotification = "Successfully backed up ${summary.totalRecords} records to phone storage."
            )
        }
        return summary
    }

    /**
     * Clears every expense and income to freshly start creating expenses.
     * Prior to deletion, automatically saves every expense and income to phone storage
     * so that it can be imported back at any time.
     */
    fun clearAllTransactionsWithAutoBackup(
        onSuccess: (BackupFileSummary, Int) -> Unit = { _, _ -> },
        onError: (String) -> Unit = {}
    ) {
        val currentList = _uiState.value.allExpenses
        _uiState.update { it.copy(isBackingUpOrRestoring = true) }

        // Step 1: Automatically save all transactions to phone storage first. If that write
        // fails, stop: clearing without a backup would lose everything.
        val autoBackupSummary = backupManager.saveBackup(currentList, isAutoBackup = true)
        if (autoBackupSummary == null) {
            val msg = "Could not write a backup to phone storage, so nothing was cleared."
            _uiState.update { it.copy(isBackingUpOrRestoring = false, errorMessage = msg) }
            onError(msg)
            return
        }
        refreshBackupSummaries()

        viewModelScope.launch {
            val result = repository.clearAllExpenses()
            result.fold(
                onSuccess = { countDeleted ->
                    _uiState.update { current ->
                        current.copy(
                            allExpenses = emptyList(),
                            filteredExpenses = emptyList(),
                            totalExpense = 0.0,
                            totalIncome = 0.0,
                            netBalance = 0.0,
                            pieSlices = emptyList(),
                            categoryBreakdown = emptyMap(),
                            isBackingUpOrRestoring = false,
                            statusNotification = "Saved ${autoBackupSummary.totalRecords} records to phone. Cleared $countDeleted records for fresh start."
                        )
                    }
                    onSuccess(autoBackupSummary, countDeleted)
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isBackingUpOrRestoring = false, errorMessage = err.localizedMessage) }
                    onError(err.localizedMessage ?: "Failed to clear records from local database.")
                }
            )
        }
    }

    /**
     * Imports / restores saved expenses from the phone backup back into the local Room database.
     */
    fun restoreFromBackup(
        fileName: String? = null,
        onSuccess: (Int) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val targetName = fileName ?: LocalBackupManager.LATEST_BACKUP_NAME
        val savedExpenses = backupManager.loadBackup(targetName)
        if (savedExpenses == null || savedExpenses.isEmpty()) {
            val msg = "No saved records found in backup '$targetName'."
            _uiState.update { it.copy(errorMessage = msg) }
            onError(msg)
            return
        }

        _uiState.update { it.copy(isBackingUpOrRestoring = true) }
        viewModelScope.launch {
            val result = repository.restoreExpenses(savedExpenses)
            result.fold(
                onSuccess = { restoredCount ->
                    _uiState.update {
                        it.copy(
                            isBackingUpOrRestoring = false,
                            statusNotification = "Successfully restored $restoredCount transactions from phone backup!"
                        )
                    }
                    onSuccess(restoredCount)
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isBackingUpOrRestoring = false, errorMessage = err.localizedMessage) }
                    onError(err.localizedMessage ?: "Failed to restore records from phone backup.")
                }
            )
        }
    }

    /**
     * Exports all live transactions as a portable JSON file to a user-chosen destination
     * (Google Drive, Downloads, etc.) via Storage Access Framework.
     */
    fun exportBackupToUri(uri: Uri) {
        val currentList = _uiState.value.allExpenses
        _uiState.update { it.copy(isBackingUpOrRestoring = true) }
        val result = backupManager.exportToUri(uri, currentList)
        refreshBackupSummaries()
        result.fold(
            onSuccess = { count ->
                _uiState.update {
                    it.copy(
                        isBackingUpOrRestoring = false,
                        statusNotification = "Exported $count transactions to backup file!"
                    )
                }
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(
                        isBackingUpOrRestoring = false,
                        statusNotification = "Export failed: ${err.localizedMessage ?: "Unable to write file"}"
                    )
                }
            }
        )
    }

    /**
     * Exports the live ledger as CSV to a user-chosen destination so it opens in Excel or Sheets.
     */
    fun exportCsvToUri(uri: Uri) {
        val currentList = _uiState.value.allExpenses
        _uiState.update { it.copy(isBackingUpOrRestoring = true) }
        val result = backupManager.exportCsvToUri(uri, currentList)
        result.fold(
            onSuccess = { count ->
                _uiState.update {
                    it.copy(
                        isBackingUpOrRestoring = false,
                        statusNotification = "Exported $count transactions to CSV!"
                    )
                }
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(
                        isBackingUpOrRestoring = false,
                        statusNotification = "CSV export failed: ${err.localizedMessage ?: "Unable to write file"}"
                    )
                }
            }
        )
    }

    /**
     * Imports transactions from an external JSON backup file (from another phone, Drive, Email, etc.)
     * into the local Room SQLite database.
     */
    fun importBackupFromUri(
        uri: Uri,
        onSuccess: (Int) -> Unit = {}
    ) {
        _uiState.update { it.copy(isBackingUpOrRestoring = true) }
        val importResult = backupManager.importFromUri(uri)
        importResult.fold(
            onSuccess = { expenses ->
                if (expenses.isEmpty()) {
                    refreshBackupSummaries()
                    _uiState.update {
                        it.copy(
                            isBackingUpOrRestoring = false,
                            statusNotification = "Backup file contains 0 records."
                        )
                    }
                    return
                }
                viewModelScope.launch {
                    val restoreResult = repository.restoreExpenses(expenses)
                    refreshBackupSummaries()
                    restoreResult.fold(
                        onSuccess = { count ->
                            _uiState.update {
                                it.copy(
                                    isBackingUpOrRestoring = false,
                                    statusNotification = "Imported $count transactions from backup file!"
                                )
                            }
                            onSuccess(count)
                        },
                        onFailure = { err ->
                            _uiState.update {
                                it.copy(
                                    isBackingUpOrRestoring = false,
                                    statusNotification = "Import failed: ${err.localizedMessage ?: "Database error"}"
                                )
                            }
                        }
                    )
                }
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(
                        isBackingUpOrRestoring = false,
                        statusNotification = err.localizedMessage ?: "Could not read backup file."
                    )
                }
            }
        )
    }

    fun prepareShareableBackupFile(): java.io.File? {
        val file = backupManager.prepareShareableBackupFile(_uiState.value.allExpenses)
        if (file == null) {
            _uiState.update {
                it.copy(statusNotification = "Could not prepare the backup file for sharing.")
            }
            return null
        }
        refreshBackupSummaries()
        return file
    }

    fun dismissStatusNotification() {
        _uiState.update { it.copy(statusNotification = null) }
    }

    /**
     * Parses a bank SMS, logs it locally, and provides immediate preview for auto-creation.
     */
    fun processBankSms(smsBody: String, sender: String = "Bank SMS"): ParsedBankMessage {
        val parsed = smsParser.parse(smsBody)
        _uiState.update { it.copy(lastParsedSms = parsed) }

        // A pasted message moves the account just as a received one does.
        val routed = accountStore.recordMessage(
            sender = sender,
            lastFour = parsed.accountMask,
            body = smsBody,
            atMillis = System.currentTimeMillis(),
            amount = parsed.amount,
            isIncome = parsed.type == "INCOME"
        )
        if (routed != MessageRouting.NotStored) {
            publishBalance()
        }

        viewModelScope.launch {
            repository.addSmsLog(
                SmsMessageLog(
                    sender = sender,
                    body = smsBody,
                    parsedAmount = parsed.amount,
                    parsedMerchant = parsed.merchant,
                    predictedCategory = parsed.predictedCategory.displayName,
                    confidence = parsed.confidence,
                    isProcessed = false,
                    receivedAtMillis = System.currentTimeMillis(),
                    routing = SmsRouting.of(routed)
                )
            ).onSuccess { logId -> lastSmsLogId = logId }
        }
        return parsed
    }

    /**
     * Approves and records a parsed SMS directly into the local expense ledger.
     */
    fun recordParsedSmsAsExpense(parsed: ParsedBankMessage) {
        val parsedAmount = parsed.amount
        if (parsedAmount == null || parsedAmount <= 0.0) {
            _uiState.update {
                it.copy(errorMessage = "That SMS has no amount, so it cannot be added to the ledger.")
            }
            return
        }
        val expense = Expense(
            amount = parsedAmount,
            category = parsed.predictedCategory.displayName,
            merchant = parsed.merchant ?: "Unknown Merchant",
            type = parsed.type,
            paymentMethod = if (parsed.accountMask != null) "Card ending ${parsed.accountMask}" else "Debit Card",
            source = "SMS_AUTO",
            rawText = parsed.rawSms,
            confidence = parsed.confidence,
            notes = "Auto-detected via Naive Bayes bank SMS parser"
        )
        addExpense(expense)
        markLastSmsLogProcessed()
        _uiState.update { it.copy(lastParsedSms = null) }
    }

    /**
     * Corrects the ledger row a bank message produced. Amount, category and direction are written
     * together, so the row moves between Spent and Income in one step instead of leaving the old
     * total behind.
     */
    fun updateSmsEntry(log: SmsMessageLog, amount: Double, category: ExpenseCategory, type: String) {
        viewModelScope.launch {
            repository.updateSmsEntry(log, amount, category, type)
                .onSuccess {
                    // A category changed here is a correction too: the merchant is remembered with
                    // it, so the next message from the same shop lands in the same place.
                    val changed = ExpenseCategory.fromString(log.predictedCategory) != category
                    if (changed && merchantMemory.remember(log.parsedMerchant, category)) {
                        publishMerchantRules()
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(errorMessage = error.message ?: "Could not change that entry.")
                    }
                }
        }
    }

    /** Removes the ledger row a bank message produced, leaving the message in the history. */
    fun deleteSmsEntry(log: SmsMessageLog) {
        viewModelScope.launch {
            repository.deleteSmsEntry(log).onFailure { error ->
                _uiState.update {
                    it.copy(errorMessage = error.message ?: "Could not delete that entry.")
                }
            }
        }
    }

    private fun markLastSmsLogProcessed() {
        val logId = lastSmsLogId ?: return
        lastSmsLogId = null
        viewModelScope.launch { repository.markSmsProcessed(logId) }
    }

    /**
     * Records a parsed receipt from OCR into the local expense ledger.
     */
    fun recordParsedReceiptAsExpense(receipt: ParsedReceipt) {
        val expense = Expense(
            amount = receipt.totalAmount,
            category = receipt.predictedCategory.displayName,
            merchant = receipt.merchant,
            type = "EXPENSE",
            paymentMethod = receipt.paymentMethod,
            source = "OCR_RECEIPT",
            rawText = receipt.rawOcrText.take(1500),
            confidence = receipt.confidence,
            notes = if (receipt.lineItems.isNotEmpty()) {
                "OCR Items: " + receipt.lineItems.joinToString(", ") { "${it.name} (₹${it.price})" }
            } else "Parsed via Optical Character Recognition",
            dateMillis = receipt.date.time
        )
        addExpense(expense)
    }

    private fun updatePeriodLabel() {
        val now = Calendar.getInstance()
        val canNext = currentCalendar.before(now)

        val label = when (_uiState.value.selectedTimeframe) {
            Timeframe.DAILY -> SimpleDateFormat("EEE, MMM dd, yyyy", Locale.getDefault()).format(currentCalendar.time)
            Timeframe.WEEKLY -> {
                val week = currentCalendar.get(Calendar.WEEK_OF_YEAR)
                val year = currentCalendar.get(Calendar.YEAR)
                "Week $week, $year"
            }
            Timeframe.MONTHLY -> SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(currentCalendar.time)
            Timeframe.YEARLY -> SimpleDateFormat("yyyy", Locale.getDefault()).format(currentCalendar.time)
            Timeframe.ALL_TIME -> "All Transactions"
        }

        _uiState.update {
            it.copy(
                currentPeriodLabel = label,
                canGoNextPeriod = canNext
            )
        }
    }

    private data class MetricsResult(
        val filtered: List<Expense>,
        val totalExpense: Double,
        val totalIncome: Double,
        val netBalance: Double,
        val slices: List<PieSliceData>,
        val categoryTotals: Map<ExpenseCategory, Double>
    )

    private fun recalculateMetrics(
        all: List<Expense>,
        timeframe: Timeframe,
        cal: Calendar,
        query: String,
        categoryFilter: ExpenseCategory?
    ): MetricsResult {
        // 1. Filter by timeframe
        val timeframeFiltered = all.filter { exp ->
            if (timeframe == Timeframe.ALL_TIME) return@filter true
            val itemCal = Calendar.getInstance().apply { time = exp.dateAsDate() }

            return@filter when (timeframe) {
                Timeframe.DAILY -> {
                    itemCal.get(Calendar.YEAR) == cal.get(Calendar.YEAR) &&
                    itemCal.get(Calendar.DAY_OF_YEAR) == cal.get(Calendar.DAY_OF_YEAR)
                }
                Timeframe.WEEKLY -> {
                    itemCal.get(Calendar.YEAR) == cal.get(Calendar.YEAR) &&
                    itemCal.get(Calendar.WEEK_OF_YEAR) == cal.get(Calendar.WEEK_OF_YEAR)
                }
                Timeframe.MONTHLY -> {
                    itemCal.get(Calendar.YEAR) == cal.get(Calendar.YEAR) &&
                    itemCal.get(Calendar.MONTH) == cal.get(Calendar.MONTH)
                }
                Timeframe.YEARLY -> {
                    itemCal.get(Calendar.YEAR) == cal.get(Calendar.YEAR)
                }
                Timeframe.ALL_TIME -> true
            }
        }

        // 2. Compute financial totals. The rule that decides Spent versus Income lives in
        // LedgerTotals so the same code is what the tests exercise.
        val totals = LedgerTotals.of(timeframeFiltered)
        val totalExp = totals.spent
        val totalInc = totals.income
        val categoryTotals = totals.spentByCategory

        // 3. Build Pie Chart Slices
        val slices = categoryTotals.mapNotNull { (category, amount) ->
            if (amount <= 0.0 || totalExp <= 0.0) null
            else {
                PieSliceData(
                    category = category,
                    amount = amount,
                    percentage = (amount / totalExp).toFloat(),
                    color = category.color
                )
            }
        }.sortedByDescending { it.amount }

        // 4. Apply search & category filter for list
        val searchFiltered = timeframeFiltered.filter { exp ->
            val matchesQuery = query.isBlank() ||
                exp.merchant.contains(query, ignoreCase = true) ||
                exp.category.contains(query, ignoreCase = true) ||
                exp.notes.contains(query, ignoreCase = true)

            val matchesCategory = categoryFilter == null ||
                ExpenseCategory.fromString(exp.category) == categoryFilter

            matchesQuery && matchesCategory
        }

        return MetricsResult(
            filtered = searchFiltered,
            totalExpense = totalExp,
            totalIncome = totalInc,
            netBalance = totalInc - totalExp,
            slices = slices,
            categoryTotals = categoryTotals
        )
    }
}
