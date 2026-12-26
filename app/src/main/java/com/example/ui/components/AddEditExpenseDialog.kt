package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.MerchantCategoryMemory
import com.example.ml.CategorySource
import com.example.ml.MerchantCategorizer
import com.example.ml.NaiveBayesClassifier
import com.example.ml.displayConfidence
import com.example.model.Expense
import com.example.model.ExpenseCategory

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddEditExpenseSheet(
    initialExpense: Expense? = null,
    classifier: NaiveBayesClassifier,
    // The merchants the user has put in a category himself, and the way to drop one again.
    merchantRules: Map<String, ExpenseCategory> = emptyMap(),
    onForgetMerchant: (String) -> Unit = {},
    onDismiss: () -> Unit,
    onSave: (Expense) -> Unit
) {
    var amountText by remember { mutableStateOf(if (initialExpense != null && initialExpense.amount > 0) initialExpense.amount.toString() else "") }
    var merchantText by remember { mutableStateOf(initialExpense?.merchant ?: "") }
    var selectedCategory by remember { mutableStateOf(ExpenseCategory.fromString(initialExpense?.category ?: ExpenseCategory.FOOD_AND_DINING.displayName)) }
    var txType by remember { mutableStateOf(initialExpense?.type ?: "EXPENSE") }
    var paymentMethod by remember { mutableStateOf(initialExpense?.paymentMethod ?: "Credit Card") }
    var notesText by remember { mutableStateOf(initialExpense?.notes ?: "") }

    var suggestion by remember { mutableStateOf<MerchantCategorizer.Answer?>(null) }
    var suggestionConfidence by remember { mutableStateOf(1.0) }

    // The category the user has already chosen for the merchant being typed, if any.
    val rememberedCategory = MerchantCategoryMemory.keyOf(merchantText)?.let { merchantRules[it] }

    // As the merchant is typed, the same steps the SMS path uses pick a category: his own
    // correction for this shop first, then a word that names what was bought, then the model.
    LaunchedEffect(merchantText) {
        if (merchantText.isNotBlank() && initialExpense == null) {
            val explanation = classifier.classify(merchantText)
            val answer = MerchantCategorizer.decide(merchantText, merchantText, explanation, null)
            val chosen = rememberedCategory ?: answer.category
            suggestion = MerchantCategorizer.Answer(
                chosen,
                if (rememberedCategory != null) CategorySource.YOUR_CORRECTION else answer.source
            )
            suggestionConfidence = explanation.confidence
            selectedCategory = chosen
        }
    }

    val paymentMethods = listOf("Credit Card", "Debit Card", "UPI / Transfer", "Cash", "Apple Pay")

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (initialExpense == null) "New Transaction" else "Edit Transaction",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                IconButton(onClick = onDismiss) {
                    Icon(imageVector = Icons.Default.Close, contentDescription = "Close")
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Expense vs Income toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(4.dp)
            ) {
                listOf("EXPENSE" to "Expense", "INCOME" to "Income").forEach { (typeKey, label) ->
                    val isSelected = txType == typeKey
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent
                            )
                            .clickable {
                                txType = typeKey
                                if (typeKey == "INCOME") {
                                    selectedCategory = ExpenseCategory.INCOME
                                }
                            }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Amount Input
            OutlinedTextField(
                value = amountText,
                onValueChange = { amountText = it },
                label = { Text("Amount (₹)") },
                prefix = { Text("₹ ") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Merchant / Payee
            OutlinedTextField(
                value = merchantText,
                onValueChange = { merchantText = it },
                label = { Text("Merchant / Description") },
                placeholder = { Text("e.g. Starbucks, Walmart, Uber") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )

            // Where the suggested category came from, in words rather than a bare number.
            val shownSuggestion = suggestion
            if (shownSuggestion != null && merchantText.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Psychology,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = when (shownSuggestion.source) {
                            CategorySource.YOUR_CORRECTION ->
                                "You put this merchant in ${shownSuggestion.category.displayName} before"
                            CategorySource.MERCHANT_WORDS ->
                                "Classified as ${shownSuggestion.category.displayName} from the merchant name"
                            CategorySource.MODEL ->
                                "Naive Bayes classified as ${shownSuggestion.category.displayName} " +
                                    "(${(displayConfidence(suggestionConfidence) * 100).toInt()}% conf)"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            // The rule behind the category, and the way to take it back.
            if (rememberedCategory != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Messages from this merchant use " +
                            "${rememberedCategory.displayName} because you set it.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { onForgetMerchant(merchantText) }) {
                        Text("Forget")
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Category Selection Chips
            Text(
                text = "Category",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ExpenseCategory.entries.forEach { category ->
                    val isSelected = selectedCategory == category
                    FilterChip(
                        selected = isSelected,
                        onClick = { selectedCategory = category },
                        label = { Text(category.displayName) },
                        leadingIcon = {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(category.color)
                            )
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Payment Method
            Text(
                text = "Payment Method",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                paymentMethods.forEach { method ->
                    val isSelected = paymentMethod == method
                    FilterChip(
                        selected = isSelected,
                        onClick = { paymentMethod = method },
                        label = { Text(method) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Notes
            OutlinedTextField(
                value = notesText,
                onValueChange = { notesText = it },
                label = { Text("Notes (optional)") },
                placeholder = { Text("Add any details or tags...") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                maxLines = 2
            )

            Spacer(modifier = Modifier.height(20.dp))

            val validAmount = amountText.toDoubleOrNull() ?: 0.0
            val isValid = validAmount > 0 && merchantText.isNotBlank()

            Button(
                onClick = {
                    val exp = (initialExpense ?: Expense()).copy(
                        amount = validAmount,
                        merchant = merchantText.trim(),
                        category = selectedCategory.displayName,
                        type = txType,
                        paymentMethod = paymentMethod,
                        notes = notesText.trim(),
                        source = initialExpense?.source ?: "MANUAL",
                        // An edit keeps the confidence the row already had; a new row carries the
                        // confidence of the suggestion that filled its category in.
                        confidence = initialExpense?.confidence ?: suggestionConfidence
                    )
                    // Feedback to Naive Bayes model for online personalization!
                    classifier.train(merchantText, selectedCategory)
                    onSave(exp)
                },
                enabled = isValid,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Text(
                    text = if (initialExpense == null) "Save Expense" else "Update Expense",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}
