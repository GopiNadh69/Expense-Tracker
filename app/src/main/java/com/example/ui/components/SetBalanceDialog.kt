package com.example.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.AccountStore
import java.util.Locale

/**
 * Sets or corrects the balance by hand, from the card on the dashboard.
 *
 * Whatever is typed counts as a stated balance: it wins over the calculated figure and is stamped
 * with the moment it was typed, which is what the card shows underneath. Clearing it is only
 * offered when there is a typed figure to clear, and it falls back to the balance the last bank
 * message stated, and to the calculated figure when there is no message balance either.
 */
@Composable
fun SetBalanceDialog(
    currentAmount: Double?,
    canClear: Boolean,
    onSave: (Double) -> Unit,
    onClear: () -> Unit,
    onAddAnotherAccount: () -> Unit,
    canAddAccount: Boolean = true,
    onDismiss: () -> Unit,
    accountLabel: String? = null
) {
    var text by remember {
        mutableStateOf(currentAmount?.let { String.format(Locale.US, "%.2f", it) } ?: "")
    }
    val amount = text.trim().toDoubleOrNull()
    val canSave = amount != null && amount >= 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (accountLabel == null) "Set your balance" else "Set balance · $accountLabel") },
        text = {
            Column {
                Text(
                    "This is the figure the card shows until a bank message states a newer one. " +
                        "Clear it to go back to the balance from your messages."
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Current balance (₹)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("set_balance_field")
                )
                if (canClear) {
                    TextButton(
                        onClick = onClear,
                        modifier = Modifier.testTag("set_balance_clear")
                    ) {
                        Text("Clear the balance I typed")
                    }
                }
                if (canAddAccount) {
                    TextButton(
                        onClick = onAddAnotherAccount,
                        modifier = Modifier.testTag("set_balance_add_account")
                    ) {
                        Text("Add another account")
                    }
                } else {
                    Text(
                        text = "You can track up to ${AccountStore.MAX_ACCOUNTS} accounts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { amount?.let(onSave) },
                enabled = canSave,
                modifier = Modifier.testTag("set_balance_save")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("set_balance_cancel")
            ) {
                Text("Cancel")
            }
        }
    )
}
