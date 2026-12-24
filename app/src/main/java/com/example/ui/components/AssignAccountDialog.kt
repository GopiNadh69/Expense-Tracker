package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.BankAccount

/**
 * Says which account a waiting balance belongs to.
 *
 * The choice is remembered against the sender, so later messages from the same sender land in the
 * same account without asking again.
 */
@Composable
fun AssignAccountDialog(
    sender: String,
    amount: Double,
    accounts: List<BankAccount>,
    onAssign: (accountId: String) -> Unit,
    onAddAccount: () -> Unit,
    onDismiss: () -> Unit,
    canAddAccount: Boolean = true
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Which account is this?") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "${balanceAmountText(amount)} from $sender",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Later messages from this sender will map here on their own.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline
                )
                Spacer(Modifier.height(10.dp))

                accounts.forEach { account ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .clickable { onAssign(account.id) }
                            .testTag("assign_to_${account.id}"),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        )
                    ) {
                        Text(
                            text = account.label,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (canAddAccount) {
                TextButton(onClick = onAddAccount, modifier = Modifier.testTag("assign_new_account")) {
                    Text("New account")
                }
            } else {
                Text(
                    text = "You can track up to ${com.example.data.AccountStore.MAX_ACCOUNTS} accounts.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("assign_cancel")) {
                Text("Cancel")
            }
        }
    )
}
