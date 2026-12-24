package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.AccountStore
import com.example.data.AccountsResolver
import com.example.data.BankAccount
import com.example.data.PendingBalance


/**
 * The accounts behind the balance card: what each one holds, when it was last seen, and the
 * balances from messages that named no account.
 *
 * Tapping an account sets or corrects its figure. Tapping a waiting balance assigns its sender to
 * an account, which is what makes later messages from that sender land in the right place.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountsSheet(
    rows: List<AccountsResolver.Row>,
    pending: List<PendingBalance>,
    total: Double?,
    onAccountClicked: (BankAccount) -> Unit,
    onPendingClicked: (PendingBalance) -> Unit,
    onAddAccount: () -> Unit,
    onDeleteAccount: (BankAccount) -> Unit,
    onRenameAccount: (BankAccount, String) -> Unit,
    onShowMessages: () -> Unit,
    onDismiss: () -> Unit
) {
    var pendingDelete by remember { mutableStateOf<BankAccount?>(null) }
    var pendingRename by remember { mutableStateOf<BankAccount?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // A long list scrolls inside the sheet rather than running off the screen.
                .heightIn(max = 520.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Accounts",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = balanceAmountText(total),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = "The card on the dashboard adds up the accounts that have a balance.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline
            )

            // What the app did with each message it has handled, for when a figure does not move
            // the way a message says it should.
            TextButton(
                onClick = onShowMessages,
                modifier = Modifier.testTag("accounts_messages_button")
            ) {
                Text("Recent messages")
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (rows.isEmpty()) {
                Text(
                    text = "No accounts yet. Add one to start keeping a balance.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            }

            rows.forEach { row ->
                AccountRow(
                    row = row,
                    onClick = { onAccountClicked(row.account) },
                    onRename = { pendingRename = row.account },
                    onDelete = { pendingDelete = row.account }
                )
            }

            if (pending.isNotEmpty()) {
                Spacer(modifier = Modifier.height(18.dp))
                Text(
                    text = "Not sure which account",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "These messages named no account. Assign one and later messages from " +
                        "the same sender will map on their own.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline
                )
                Spacer(modifier = Modifier.height(6.dp))
                pending.forEach { waiting ->
                    PendingRow(item = waiting, onClick = { onPendingClicked(waiting) })
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (rows.size >= AccountStore.MAX_ACCOUNTS) {
                // The cap is said in words where the button would be, so it never looks like a
                // button that did nothing.
                Text(
                    text = "You can track up to ${AccountStore.MAX_ACCOUNTS} accounts.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                        .testTag("accounts_limit_note")
                )
            } else {
                OutlinedButton(
                    onClick = onAddAccount,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("accounts_add_button")
                ) {
                    Text("Add account")
                }
            }
        }
    }

    // Renaming touches the label and nothing else, so the balance, its date and the digits a
    // message matches on all stay as they were.
    pendingRename?.let { account ->
        var name by remember(account.id) { mutableStateOf(account.label) }

        AlertDialog(
            onDismissRequest = { pendingRename = null },
            title = { Text("Rename account") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("account_rename_field")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRenameAccount(account, name)
                        pendingRename = null
                    },
                    enabled = name.isNotBlank(),
                    modifier = Modifier.testTag("account_rename_save")
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingRename = null },
                    modifier = Modifier.testTag("account_rename_cancel")
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    // Removing an account is confirmed first: it takes its balance and its place in the
    // breakdown with it, and the transactions behind it stay where they are.
    pendingDelete?.let { account ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Remove ${account.label}?") },
            text = {
                Text(
                    "Its balance and its place in the breakdown go. Your transactions are not " +
                        "touched."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteAccount(account)
                        pendingDelete = null
                    },
                    modifier = Modifier.testTag("account_delete_confirm")
                ) {
                    Text("Remove")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDelete = null },
                    modifier = Modifier.testTag("account_delete_cancel")
                ) {
                    Text("Keep it")
                }
            }
        )
    }
}

@Composable
private fun AccountRow(
    row: AccountsResolver.Row,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clickable { onClick() }
            .testTag("account_row_${row.account.id}"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                // The name is its own tap target: tapping it renames, tapping the row sets the
                // balance.
                Text(
                    text = row.account.label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clickable { onRename() }
                        .testTag("account_name_${row.account.id}")
                )
                Text(
                    text = balanceFootnoteText(row.source, row.asOfMillis),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
            Text(
                text = balanceAmountText(row.amount),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            IconButton(
                onClick = onDelete,
                modifier = Modifier.testTag("account_delete_${row.account.id}")
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Remove ${row.account.label}",
                    tint = MaterialTheme.colorScheme.outline
                )
            }
        }
    }
}

@Composable
private fun PendingRow(item: PendingBalance, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clickable { onClick() }
            .testTag("pending_row_${item.sender}"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.4f)
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.sender,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "tap to say which account this is",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
            Text(
                text = pendingAmountText(item),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}
