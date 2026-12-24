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
 * The one question the app asks when it first opens: what is in the account right now.
 *
 * It is optional, and it is the only question. Income is not asked for, because the Income card
 * already counts money coming in and a typed monthly figure would count the same money twice.
 * Whatever is entered here is only a starting point: the first bank message that states a balance
 * replaces it, so nothing depends on this being exact.
 */
@Composable
fun StartingBalanceDialog(
    onSave: (Double) -> Unit,
    onSkip: () -> Unit
) {
    var text by remember { mutableStateOf("") }
    val amount = text.trim().toDoubleOrNull()
    val canSave = amount != null && amount >= 0.0

    AlertDialog(
        onDismissRequest = onSkip,
        title = { Text("What's your balance right now?") },
        text = {
            Column {
                Text(
                    "Optional. It is the figure the app counts from until a bank message tells " +
                        "it the balance. Skipping is fine: the card stays blank until then."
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
                        .testTag("starting_balance_field")
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { amount?.let(onSave) },
                enabled = canSave,
                modifier = Modifier.testTag("starting_balance_save")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onSkip,
                modifier = Modifier.testTag("starting_balance_skip")
            ) {
                Text("Skip")
            }
        }
    )
}
