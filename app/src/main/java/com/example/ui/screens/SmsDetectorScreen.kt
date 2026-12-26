package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Functions
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.ml.BankSmsParser
import com.example.ml.CategorySource
import com.example.ml.displayConfidence
import com.example.ml.ParsedBankMessage
import com.example.model.ExpenseCategory
import com.example.model.SmsMessageLog
import com.example.viewmodel.ExpenseViewModel
import java.util.Locale

@Composable
fun SmsDetectorScreen(
    viewModel: ExpenseViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()

    var customSmsInput by remember {
        mutableStateOf(BankSmsParser.PRESET_TEMPLATES.first().exampleSms)
    }
    var activeParsedResult by remember { mutableStateOf<ParsedBankMessage?>(null) }
    var selectedPresetName by remember { mutableStateOf(BankSmsParser.PRESET_TEMPLATES.first().bankName) }
    var showMathInspector by remember { mutableStateOf(true) }
    // The history row whose editor is open, if any.
    var editingLog by remember { mutableStateOf<SmsMessageLog?>(null) }

    // SMS permission, in three honest states: granted, not asked yet, or refused by Android.
    // Android stops showing the dialog after a denial, so "blocked" has to be its own state
    // rather than looking like a button that does nothing.
    val activity = context as? Activity
    fun permissionGranted(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED

    var hasSmsPermission by remember { mutableStateOf(permissionGranted()) }
    var permissionRefused by remember { mutableStateOf(false) }

    // Android only lets us ask again when it still wants to show the dialog; if it will not, the
    // only way back is the app's settings screen.
    fun permissionBlocked(): Boolean =
        !hasSmsPermission && permissionRefused && activity?.shouldShowRequestPermissionRationale(
            Manifest.permission.RECEIVE_SMS
        ) != true

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        hasSmsPermission = perms[Manifest.permission.RECEIVE_SMS] == true
        if (!hasSmsPermission) permissionRefused = true
    }

    // Re-read the permission whenever the screen comes back, so granting it in Settings updates
    // the card instead of leaving a stale "Enable" button behind.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasSmsPermission = permissionGranted()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Initialize with first preset
    LaunchedEffect(Unit) {
        if (activeParsedResult == null) {
            activeParsedResult = viewModel.smsParser.parse(customSmsInput)
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 80.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Screen Header
        item {
            Column {
                Text(
                    text = "Bank SMS Detection",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Automated Expense Classification via Naive Bayes",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        }

        // SMS Permission Card
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (hasSmsPermission)
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                    else MaterialTheme.colorScheme.surfaceVariant
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(
                                if (hasSmsPermission) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                                else MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (hasSmsPermission) Icons.Default.CheckCircle else Icons.Default.Security,
                            contentDescription = null,
                            tint = if (hasSmsPermission) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        val blocked = permissionBlocked()
                        Text(
                            text = when {
                                hasSmsPermission -> "SMS Auto-Detection Active"
                                blocked -> "SMS Detection Is Blocked"
                                else -> "Enable SMS Detection"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = when {
                                hasSmsPermission ->
                                    "Incoming bank messages are intercepted and classified on this phone"
                                blocked ->
                                    "Android will not show the permission dialog again. Open Settings, choose Permissions, and allow SMS."
                                else ->
                                    "Expense Tracker reads bank alerts to log them. It never sends or changes a message."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                        if (!hasSmsPermission && permissionRefused && !blocked) {
                            Text(
                                text = "Permission was refused. Tap Enable to ask again.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }

                    if (!hasSmsPermission) {
                        Button(
                            onClick = {
                                if (permissionBlocked()) {
                                    context.startActivity(
                                        Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.fromParts("package", context.packageName, null)
                                        )
                                    )
                                } else {
                                    permissionLauncher.launch(arrayOf(Manifest.permission.RECEIVE_SMS))
                                }
                            },
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = if (permissionBlocked()) "Settings" else "Enable",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }
        }

        // Bank SMS Simulator Presets
        item {
            Text(
                text = "Bank SMS Simulator Presets",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BankSmsParser.PRESET_TEMPLATES.forEach { template ->
                    val isSelected = selectedPresetName == template.bankName
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            selectedPresetName = template.bankName
                            customSmsInput = template.exampleSms
                            activeParsedResult = viewModel.smsParser.parse(template.exampleSms)
                        },
                        label = { Text(template.bankName) }
                    )
                }
            }
        }

        // Custom SMS Input & Parse Trigger
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "Bank Notification Text",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = customSmsInput,
                        onValueChange = {
                            customSmsInput = it
                            if (it.isNotBlank()) {
                                activeParsedResult = viewModel.smsParser.parse(it)
                            }
                        },
                        placeholder = { Text("Paste or type bank SMS message...") },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        maxLines = 4
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Button(
                            onClick = {
                                activeParsedResult = viewModel.processBankSms(customSmsInput, selectedPresetName)
                            },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(imageVector = Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Analyze with Naive Bayes")
                        }
                    }
                }
            }
        }

        // Naive Bayes Classification Output & Math Inspector
        val parsed = activeParsedResult
        if (parsed != null) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(parsed.predictedCategory.color.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = parsed.predictedCategory.icon,
                                        contentDescription = null,
                                        tint = parsed.predictedCategory.color,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = parsed.predictedCategory.displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    // Where the category came from. A number is only shown for a
                                    // category the model itself chose.
                                    Text(
                                        text = when (parsed.categorySource) {
                                            CategorySource.YOUR_CORRECTION ->
                                                "From the category you set for this merchant"
                                            CategorySource.MERCHANT_WORDS ->
                                                "From the merchant name in the message"
                                            CategorySource.MODEL ->
                                                "Naive Bayes Confidence: " +
                                                    "${(displayConfidence(parsed.confidence) * 100).toInt()}%"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }

                            Text(
                                text = if (parsed.amount != null) "₹${String.format(Locale.US, "%.2f", parsed.amount)}" else "Amount pending",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (parsed.type == "INCOME") Color(0xFF16A34A) else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(start = 12.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // Extracted Details Grid
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceAround
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("Merchant", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                                Text(parsed.merchant ?: "None", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("Type", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                                Text(parsed.type, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("Account", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                                Text(parsed.accountMask ?: "N/A", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Record Button
                        Button(
                            onClick = {
                                viewModel.recordParsedSmsAsExpense(parsed)
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Add to Expense Ledger", fontWeight = FontWeight.Bold)
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // Toggle Math Explanation
                        TextButton(
                            onClick = { showMathInspector = !showMathInspector },
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Icon(imageVector = Icons.Default.Functions, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (showMathInspector) "Hide Naive Bayes Math Breakdown" else "View Naive Bayes Math Breakdown")
                        }

                        // Academic Algorithm Explainer
                        if (showMathInspector) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                                    .padding(12.dp)
                            ) {
                                Text(
                                    text = "Naive Bayes Formulation:",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "P(Category | Tokens) ∝ P(Category) × ∏ P(token | Category)",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "With Laplace smoothing: P(w|C) = (count + 1) / (totalWords + |V|)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline
                                )

                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = "Category Probabilities (Softmax):",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(modifier = Modifier.height(4.dp))

                                parsed.explanation.categoryProbabilities.toList()
                                    .sortedByDescending { it.second }
                                    .take(5)
                                    .forEach { (cat, prob) ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = cat.displayName,
                                                style = MaterialTheme.typography.labelSmall,
                                                modifier = Modifier.width(130.dp)
                                            )
                                            LinearProgressIndicator(
                                                progress = { prob.toFloat() },
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(6.dp)
                                                    .clip(RoundedCornerShape(3.dp)),
                                                color = cat.color
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = "${(prob * 100).toInt()}%",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.width(36.dp)
                                            )
                                        }
                                    }

                                if (parsed.explanation.topTokens.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = "Top Influential Tokens: " + parsed.explanation.topTokens.joinToString(", ") { "\"${it.token}\"" },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Detected SMS History. Only the messages that became a ledger row are listed here; the
        // ones that were dropped have nothing to edit, and the accounts sheet says what happened to
        // them under "Recent messages".
        val historyLogs = uiState.smsLogs.filter { it.expenseId != null || it.routing.isEmpty() }
        if (historyLogs.isNotEmpty()) {
            item {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "SMS History (${historyLogs.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            items(historyLogs) { log ->
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { editingLog = log }
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = log.sender,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    // A message that was dropped before it was read has no
                                    // category, and says so rather than claiming Miscellaneous.
                                    text = log.predictedCategory.ifBlank { "Not classified" },
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = log.body,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = log.parsedAmount?.let {
                                    String.format(Locale.getDefault(), "₹%.2f", it)
                                } ?: "No amount found",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = when {
                                    log.expenseId != null -> "Added to the ledger"
                                    // The message outlives its ledger row: deleting the entry
                                    // leaves the history entry in place and says so here.
                                    log.isProcessed -> "Ledger entry deleted, message kept"
                                    else -> "Not added"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    editingLog?.let { log ->
        SmsEntryDialog(
            log = log,
            onDismiss = { editingLog = null },
            onSave = { amount, category, type ->
                viewModel.updateSmsEntry(log, amount, category, type)
                editingLog = null
            },
            onDelete = {
                viewModel.deleteSmsEntry(log)
                editingLog = null
            }
        )
    }
}

/**
 * Edits the ledger row one bank message produced. The amount, the category and the direction are
 * all here, because all three are things a parser gets wrong and a person can see at a glance.
 * Deleting removes the ledger row only; the message stays in the history.
 */
@Composable
private fun SmsEntryDialog(
    log: SmsMessageLog,
    onDismiss: () -> Unit,
    onSave: (Double, ExpenseCategory, String) -> Unit,
    onDelete: () -> Unit
) {
    var amountText by remember(log.id) {
        mutableStateOf(log.parsedAmount?.let { String.format(Locale.US, "%.2f", it) } ?: "")
    }
    var category by remember(log.id) { mutableStateOf(ExpenseCategory.fromString(log.predictedCategory)) }
    var type by remember(log.id) { mutableStateOf(if (log.parsedType == "INCOME") "INCOME" else "EXPENSE") }
    var categoryMenuOpen by remember(log.id) { mutableStateOf(false) }

    val amount = amountText.trim().toDoubleOrNull()
    val canSave = log.expenseId != null && amount != null && amount > 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Bank SMS entry") },
        text = {
            Column {
                Text(
                    text = log.body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Amount") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = type == "EXPENSE",
                        onClick = { type = "EXPENSE" },
                        label = { Text("Spent") }
                    )
                    FilterChip(
                        selected = type == "INCOME",
                        onClick = { type = "INCOME" },
                        label = { Text("Income") }
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Box {
                    OutlinedButton(onClick = { categoryMenuOpen = true }) {
                        Text(category.displayName)
                    }
                    DropdownMenu(
                        expanded = categoryMenuOpen,
                        onDismissRequest = { categoryMenuOpen = false }
                    ) {
                        ExpenseCategory.entries.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(option.displayName) },
                                onClick = {
                                    category = option
                                    categoryMenuOpen = false
                                }
                            )
                        }
                    }
                }
                if (log.expenseId == null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "This message has no ledger entry. The message itself stays here.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (canSave) onSave(amount ?: 0.0, category, type) },
                enabled = canSave
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDelete, enabled = log.expenseId != null) {
                Text("Delete entry")
            }
        }
    )
}
