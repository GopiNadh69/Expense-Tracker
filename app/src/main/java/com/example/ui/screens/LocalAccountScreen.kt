package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.auth.LocalAccountStore
import com.example.auth.LocalCredential

/**
 * The optional local login. Nothing in the app is locked behind it: this screen can set up a
 * passphrase, check it, or forget it, and the app stays fully usable the whole time. Everything
 * happens on the phone, so it works with no network and no account anywhere.
 */
@Composable
fun LocalAccountScreen(
    onContinueWithoutAccount: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val store = remember { LocalAccountStore(context) }

    var hasAccount by remember { mutableStateOf(store.hasAccount()) }
    var passphrase by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }

    fun report(text: String, isError: Boolean) {
        statusMessage = text
        statusIsError = isError
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("local_account_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Current state, in plain words.
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(
                                if (hasAccount) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                                else MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (hasAccount) Icons.Default.Lock else Icons.Default.Person,
                            contentDescription = null,
                            tint = if (hasAccount) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outline
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (hasAccount) "Local Login Is On" else "No Login On This Phone",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.testTag("local_account_status")
                        )
                        Text(
                            text = if (hasAccount)
                                "A passphrase is saved on this phone. It is optional and nothing is locked behind it."
                            else
                                "Optional. The app opens straight to your expenses with or without a login.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }
            }
        }

        // What this login is not: it does not encrypt the ledger.
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Text(
                    text = "This does not encrypt your expenses. The ledger is still readable by " +
                        "anything that can read this app's files, so the passphrase is a check you " +
                        "choose to use, not a lock on the data.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier
                        .padding(14.dp)
                        .testTag("local_account_data_note")
                )
            }
        }

        // Set up, or check, the passphrase.
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = if (hasAccount) "Enter your passphrase" else "Set a local passphrase",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = passphrase,
                        onValueChange = {
                            passphrase = it
                            statusMessage = null
                        },
                        label = { Text("Passphrase") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("local_account_passphrase"),
                        shape = RoundedCornerShape(12.dp)
                    )
                    if (!hasAccount) {
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = confirmation,
                            onValueChange = {
                                confirmation = it
                                statusMessage = null
                            },
                            label = { Text("Confirm passphrase") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Kept on this phone only. The passphrase itself is never stored, only a " +
                            "PBKDF2 digest with a random salt and an iteration count.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Button(
                            onClick = {
                                if (!LocalCredential.isUsable(passphrase)) {
                                    report(
                                        "Use at least ${LocalCredential.MIN_LENGTH} characters.",
                                        isError = true
                                    )
                                } else if (!hasAccount) {
                                    if (passphrase.trim() != confirmation.trim()) {
                                        report("The two passphrases do not match.", isError = true)
                                    } else {
                                        store.setUp(passphrase)
                                        hasAccount = true
                                        passphrase = ""
                                        confirmation = ""
                                        report("Login is on. Your expenses are untouched.", isError = false)
                                    }
                                } else {
                                    if (store.verify(passphrase)) {
                                        passphrase = ""
                                        report("That matches the passphrase saved on this phone.", isError = false)
                                    } else {
                                        report(
                                            "That does not match the passphrase saved here. You can reset it below.",
                                            isError = true
                                        )
                                    }
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("local_account_action")
                        ) {
                            Text(if (hasAccount) "Sign In" else "Turn On Login")
                        }
                    }
                    statusMessage?.let { message ->
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (statusIsError) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("local_account_message")
                        )
                    }
                }
            }
        }

        // One tap out, always.
        item {
            OutlinedButton(
                onClick = onContinueWithoutAccount,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("local_account_continue")
            ) {
                Text("Continue Without an Account")
            }
        }

        item {
            Text(
                text = "No login is ever required. Expenses, budgets, bank SMS detection and receipt " +
                    "scanning work exactly the same whether or not a login is set, and none of it " +
                    "leaves this phone. The login only remembers a passphrase you chose; it does not " +
                    "encrypt anything.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline
            )
        }

        if (hasAccount) {
            item {
                TextButton(
                    onClick = { showResetDialog = true },
                    modifier = Modifier.testTag("local_account_reset")
                ) {
                    Text("Forgot it? Reset the local login")
                }
            }
        }
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("Reset the local login?") },
            text = {
                Text(
                    "This forgets the passphrase saved on this phone. Your expenses, budgets and " +
                        "SMS records are not touched."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        store.reset()
                        hasAccount = false
                        passphrase = ""
                        confirmation = ""
                        showResetDialog = false
                        report("Local login removed. Your expenses are untouched.", isError = false)
                    }
                ) {
                    Text("Reset login")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text("Keep it")
                }
            }
        )
    }
}
