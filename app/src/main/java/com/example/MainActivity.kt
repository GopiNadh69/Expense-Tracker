package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.BalanceResolver
import com.example.model.Expense
import com.example.ui.components.AddEditExpenseSheet
import com.example.ui.components.BackupRestoreDialog
import com.example.ui.components.ClearAllConfirmationDialog
import com.example.ui.components.SetBalanceDialog
import com.example.ui.components.StartingBalanceDialog
import com.example.ui.screens.*
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.ExpenseViewModel

enum class AppScreen(
    val title: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    DASHBOARD("Dashboard", Icons.Filled.Dashboard, Icons.Outlined.Dashboard),
    TRANSACTIONS("Expenses", Icons.AutoMirrored.Filled.ReceiptLong, Icons.AutoMirrored.Outlined.ReceiptLong),
    SMS_DETECTOR("Bank SMS", Icons.Filled.Sms, Icons.Outlined.Sms),
    RECEIPT_OCR("Receipt OCR", Icons.Filled.DocumentScanner, Icons.Outlined.DocumentScanner),
    INSIGHTS("Insights", Icons.Filled.PieChart, Icons.Outlined.PieChart),
    ACCOUNT("Account", Icons.Filled.Person, Icons.Outlined.Person)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            MyApplicationTheme {
                MainAppScaffold()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAppScaffold() {
    val context = LocalContext.current
    val viewModel: ExpenseViewModel = viewModel()
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var currentScreen by remember { mutableStateOf(AppScreen.DASHBOARD) }
    var activeExpenseForEdit by remember { mutableStateOf<Expense?>(null) }
    var isAddEditSheetOpen by remember { mutableStateOf(false) }
    var isClearAllDialogOpen by remember { mutableStateOf(false) }
    var isBackupRestoreDialogOpen by remember { mutableStateOf(false) }
    var isBalanceDialogOpen by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.statusNotification) {
        state.statusNotification?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.dismissStatusNotification()
        }
    }

    // Back handler: pop back to Dashboard if in sub-screen
    BackHandler(enabled = currentScreen != AppScreen.DASHBOARD) {
        currentScreen = AppScreen.DASHBOARD
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.AccountBalanceWallet,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = currentScreen.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "On-Device • Offline Ready",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = { currentScreen = AppScreen.ACCOUNT },
                        modifier = Modifier.testTag("top_bar_account_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Person,
                            contentDescription = "Optional Local Login",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(
                        onClick = { isBackupRestoreDialogOpen = true },
                        modifier = Modifier.testTag("top_bar_backup_restore_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.FolderZip,
                            contentDescription = "Phone Backup & Restore",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(
                        onClick = { isClearAllDialogOpen = true },
                        modifier = Modifier.testTag("top_bar_clear_all_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteSweep,
                            contentDescription = "Fresh Start: Clear All Transactions",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        bottomBar = {
            NavigationBar(
                windowInsets = WindowInsets.navigationBars,
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                AppScreen.entries.filter { it != AppScreen.ACCOUNT }.forEach { screen ->
                    val isSelected = currentScreen == screen
                    NavigationBarItem(
                        selected = isSelected,
                        onClick = { currentScreen = screen },
                        icon = {
                            Icon(
                                imageVector = if (isSelected) screen.selectedIcon else screen.unselectedIcon,
                                contentDescription = screen.title
                            )
                        },
                        label = { Text(screen.title) }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (currentScreen) {
                AppScreen.DASHBOARD -> {
                    DashboardScreen(
                        state = state,
                        onTimeframeSelected = { viewModel.setTimeframe(it) },
                        onPreviousPeriod = { viewModel.navigatePeriod(-1) },
                        onNextPeriod = { viewModel.navigatePeriod(1) },
                        onAddExpenseClicked = {
                            activeExpenseForEdit = null
                            isAddEditSheetOpen = true
                        },
                        onExpenseClicked = { expense ->
                            activeExpenseForEdit = expense
                            isAddEditSheetOpen = true
                        },
                        onDeleteExpense = { id -> viewModel.deleteExpense(id) },
                        onNavigateToSms = { currentScreen = AppScreen.SMS_DETECTOR },
                        onNavigateToOcr = { currentScreen = AppScreen.RECEIPT_OCR },
                        onRequestClearAll = { isClearAllDialogOpen = true },
                        onRequestBackupRestore = { isBackupRestoreDialogOpen = true },
                        onBalanceClicked = { isBalanceDialogOpen = true }
                    )
                }
                AppScreen.TRANSACTIONS -> {
                    ExpensesScreen(
                        state = state,
                        onSearchQueryChanged = { viewModel.setSearchQuery(it) },
                        onCategoryFilterChanged = { viewModel.setCategoryFilter(it) },
                        onAddExpenseClicked = {
                            activeExpenseForEdit = null
                            isAddEditSheetOpen = true
                        },
                        onExpenseClicked = { expense ->
                            activeExpenseForEdit = expense
                            isAddEditSheetOpen = true
                        },
                        onDeleteExpense = { id -> viewModel.deleteExpense(id) },
                        onRequestClearAll = { isClearAllDialogOpen = true },
                        onRequestBackupRestore = { isBackupRestoreDialogOpen = true }
                    )
                }
                AppScreen.SMS_DETECTOR -> {
                    SmsDetectorScreen(
                        viewModel = viewModel
                    )
                }
                AppScreen.RECEIPT_OCR -> {
                    ReceiptScannerScreen(
                        viewModel = viewModel
                    )
                }
                AppScreen.ACCOUNT -> {
                    LocalAccountScreen(
                        onContinueWithoutAccount = { currentScreen = AppScreen.DASHBOARD }
                    )
                }
                AppScreen.INSIGHTS -> {
                    InsightsScreen(
                        state = state,
                        onSetBudgets = { budgets -> viewModel.setCategoryBudgets(budgets) }
                    )
                }
            }

            // Modal Sheet for Add/Edit Expense
            if (isAddEditSheetOpen) {
                AddEditExpenseSheet(
                    initialExpense = activeExpenseForEdit,
                    classifier = viewModel.classifier,
                    onDismiss = { isAddEditSheetOpen = false },
                    onSave = { expense ->
                        if (activeExpenseForEdit == null) {
                            viewModel.addExpense(expense)
                        } else {
                            viewModel.updateExpense(expense)
                        }
                        isAddEditSheetOpen = false
                    }
                )
            }

            // Fresh Start Confirmation Dialog with Automatic Phone Backup
            if (isClearAllDialogOpen) {
                ClearAllConfirmationDialog(
                    totalRecords = state.allExpenses.size,
                    totalExpense = state.totalExpense,
                    totalIncome = state.totalIncome,
                    isProcessing = state.isBackingUpOrRestoring,
                    onConfirmClearWithBackup = {
                        viewModel.clearAllTransactionsWithAutoBackup(
                            onSuccess = { _, _ ->
                                isClearAllDialogOpen = false
                            },
                            onError = {
                                isClearAllDialogOpen = false
                            }
                        )
                    },
                    onDismiss = { isClearAllDialogOpen = false }
                )
            }

            // Phone Backup and Restore Dialog
            if (isBackupRestoreDialogOpen) {
                BackupRestoreDialog(
                    latestBackup = state.latestBackup,
                    allBackups = state.allBackups,
                    currentRecordCount = state.allExpenses.size,
                    suggestedFileName = viewModel.backupManager.suggestedExportFileName(),
                    suggestedCsvFileName = viewModel.backupManager.suggestedCsvFileName(),
                    isProcessing = state.isBackingUpOrRestoring,
                    onBackupNow = {
                        viewModel.backupToPhone()
                    },
                    onRestoreBackup = { fileName ->
                        viewModel.restoreFromBackup(
                            fileName = fileName,
                            onSuccess = {
                                isBackupRestoreDialogOpen = false
                            }
                        )
                    },
                    onExportToUri = { uri ->
                        viewModel.exportBackupToUri(uri)
                    },
                    onExportCsvToUri = { uri ->
                        viewModel.exportCsvToUri(uri)
                    },
                    onImportFromUri = { uri ->
                        viewModel.importBackupFromUri(
                            uri = uri,
                            onSuccess = {
                                isBackupRestoreDialogOpen = false
                            }
                        )
                    },
                    onShareBackupFile = {
                        val file = viewModel.prepareShareableBackupFile()
                        if (file != null) {
                            val contentUri = FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.fileprovider",
                                file
                            )
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "application/json"
                                putExtra(Intent.EXTRA_STREAM, contentUri)
                                putExtra(Intent.EXTRA_SUBJECT, "Expense Tracker Backup")
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(
                                Intent.createChooser(shareIntent, "Share Expense Backup File")
                            )
                        }
                    },
                    onDismiss = { isBackupRestoreDialogOpen = false }
                )
            }

            // Tapping the balance card sets or corrects the figure by hand.
            if (isBalanceDialogOpen) {
                SetBalanceDialog(
                    currentAmount = state.balanceAmount,
                    canClear = state.balanceSource == BalanceResolver.Source.MANUAL,
                    onSave = { amount ->
                        viewModel.setManualBalance(amount)
                        isBalanceDialogOpen = false
                    },
                    onClear = {
                        viewModel.clearManualBalance()
                        isBalanceDialogOpen = false
                    },
                    onDismiss = { isBalanceDialogOpen = false }
                )
            }

            // The one question asked on first open: the balance in the account, skippable.
            if (state.shouldAskStartingBalance) {
                StartingBalanceDialog(
                    onSave = { amount -> viewModel.setStartingBalance(amount) },
                    onSkip = { viewModel.skipStartingBalance() }
                )
            }
        }
    }
}
