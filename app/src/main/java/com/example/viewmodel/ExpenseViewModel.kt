package com.example.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.BackupFileSummary
import com.example.data.BudgetStore
import com.example.data.ExpenseRepository
import com.example.data.LedgerTotals
import com.example.data.LocalBackupManager
import com.example.data.SmsSettingsStore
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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
    // Whether a bank SMS that reads cleanly is written to the ledger on its own. Default on.
    val smsAutoAddEnabled: Boolean = true
)

class ExpenseViewModel(application: Application) : AndroidViewModel(application) {

    val classifier = NaiveBayesClassifier.getInstance(application)
    val smsParser = BankSmsParser(classifier)
    val receiptOcrParser = ReceiptOcrParser(classifier)
    private val repository = ExpenseRepository(application.applicationContext)
    val backupManager = LocalBackupManager(application.applicationContext)
    private val budgetStore = BudgetStore(application.applicationContext)
    private val smsSettings = SmsSettingsStore(application.applicationContext)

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
                smsAutoAddEnabled = smsSettings.isAutoAddEnabled()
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
                        current.copy(
                            allExpenses = expenses,
                            filteredExpenses = recalculated.filtered,
                            totalExpense = recalculated.totalExpense,
                            totalIncome = recalculated.totalIncome,
                            netBalance = recalculated.netBalance,
                            pieSlices = recalculated.slices,
                            categoryBreakdown = recalculated.categoryTotals,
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

    fun updateExpense(expense: Expense) {
        viewModelScope.launch {
            repository.updateExpense(expense)
        }
    }

    fun deleteExpense(expenseId: String) {
        viewModelScope.launch {
            repository.deleteExpense(expenseId)
        }
    }

    /**
     * Turns automatic ledger entry for bank SMS on or off. Off means every message waits for the
     * approve button, which is the old behaviour.
     */
    fun setSmsAutoAddEnabled(enabled: Boolean) {
        smsSettings.setAutoAddEnabled(enabled)
        _uiState.update { it.copy(smsAutoAddEnabled = enabled) }
    }

    /**
     * Stores the monthly budget for each category. A null amount clears that category's budget.
     */
    fun setCategoryBudgets(updated: Map<ExpenseCategory, Double?>) {
        updated.forEach { (category, amount) -> budgetStore.setBudget(category, amount) }
        _uiState.update { it.copy(budgets = budgetStore.getAll()) }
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
                    receivedAtMillis = System.currentTimeMillis()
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
     * Approves one pending SMS log from the history list: writes it to the ledger and marks the
     * log row processed so it is not offered again.
     */
    fun approveSmsLog(log: SmsMessageLog) {
        val parsed = smsParser.parse(log.body)
        val amount = log.parsedAmount ?: parsed.amount
        if (amount == null || amount <= 0.0) {
            _uiState.update {
                it.copy(errorMessage = "That SMS has no amount, so it cannot be added to the ledger.")
            }
            return
        }
        val expense = Expense(
            amount = amount,
            category = log.predictedCategory,
            merchant = log.parsedMerchant ?: parsed.merchant ?: "Unknown Merchant",
            type = parsed.type,
            paymentMethod = if (parsed.accountMask != null) "Card ending ${parsed.accountMask}" else "Debit Card",
            source = "SMS_AUTO",
            rawText = log.body,
            confidence = log.confidence,
            notes = "Approved from bank SMS (${log.sender})"
        )
        addExpense(expense)
        viewModelScope.launch { repository.markSmsProcessed(log.id) }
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
