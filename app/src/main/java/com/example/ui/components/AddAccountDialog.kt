package com.example.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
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

/**
 * Adds an account by hand: a name, the last four digits when the user knows them, and the balance
 * when they want to set one now.
 *
 * The last four are what lets a bank message find this account later, so the field says so. The
 * balance can be left empty: an account with no figure simply does not count towards the total
 * until a message or a typed figure gives it one.
 */
@Composable
fun AddAccountDialog(
    onSave: (label: String, lastFour: String?, balance: Double?) -> Unit,
    onDismiss: () -> Unit
) {
    var label by remember { mutableStateOf("") }
    var lastFour by remember { mutableStateOf("") }
    var balanceText by remember { mutableStateOf("") }

    val digits = lastFour.filter { it.isDigit() }.take(4)
    val balance = balanceText.trim().toDoubleOrNull()
    val canSave = label.isNotBlank() &&
        (lastFour.isBlank() || digits.length == 4) &&
        (balanceText.isBlank() || (balance != null && balance >= 0.0))

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add an account") },
        text = {
            Column {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("add_account_name")
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = lastFour,
                    onValueChange = { lastFour = it },
                    label = { Text("Last four digits (optional)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("add_account_last_four")
                )
                Text(
                    "A message that names this account will find it by these digits.",
                    style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                    color = androidx.compose.material3.MaterialTheme.colorScheme.outline
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = balanceText,
                    onValueChange = { balanceText = it },
                    label = { Text("Balance now (optional)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("add_account_balance")
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        label.trim(),
                        digits.takeIf { it.length == 4 },
                        balance
                    )
                },
                enabled = canSave,
                modifier = Modifier.testTag("add_account_save")
            ) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("add_account_cancel")) {
                Text("Cancel")
            }
        }
    )
}
