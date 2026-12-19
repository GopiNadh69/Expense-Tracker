package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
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
import com.example.auth.GoogleAccount
import com.example.auth.GoogleAccountStore
import com.example.auth.GoogleSignInClient
import com.example.auth.GoogleSignInResult
import com.example.auth.LocalAccountStore
import com.example.auth.LocalCredential
import kotlinx.coroutines.launch

/**
 * The optional account screen. Nothing in the app is locked behind anything here: the app opens
 * straight into the dashboard, sign-in is a choice, and "Continue Without an Account" is one tap.
 *
 * Google sign-in is the obvious path. The local passphrase is still there, one quiet link away,
 * for anyone who does not want a Google account on the phone at all.
 */
@Composable
fun LocalAccountScreen(
    onContinueWithoutAccount: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val store = remember { LocalAccountStore(context) }
    val googleStore = remember { GoogleAccountStore(context) }
    val googleClient = remember { GoogleSignInClient(context) }
    val scope = rememberCoroutineScope()

    var googleAccount by remember { mutableStateOf(googleStore.current()) }
    var isSigningIn by remember { mutableStateOf(false) }
    var googleMessage by remember { mutableStateOf<String?>(null) }
    var googleMessageIsError by remember { mutableStateOf(false) }

    var hasAccount by remember { mutableStateOf(store.hasAccount()) }
    var showPassphraseSection by remember { mutableStateOf(store.hasAccount()) }
    var passphrase by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }

    fun report(text: String, isError: Boolean) {
        statusMessage = text
        statusIsError = isError
    }

    fun signInWithGoogle() {
        if (isSigningIn) return
        isSigningIn = true
        googleMessage = null
        scope.launch {
            when (val result = googleClient.signIn()) {
                is GoogleSignInResult.Success -> {
                    googleStore.save(result.account)
                    googleAccount = result.account
                    googleMessage = "Signed in. Your expenses are untouched."
                    googleMessageIsError = false
                }
                is GoogleSignInResult.Failure -> {
                    googleMessage = result.problem.message
                    googleMessageIsError = true
                }
            }
            isSigningIn = false
        }
    }

    fun signOut() {
        googleStore.clear()
        googleAccount = null
        googleMessage = "Signed out. Nothing else changed."
        googleMessageIsError = false
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("local_account_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Google is the obvious path.
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    val account: GoogleAccount? = googleAccount
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(
                                    if (account != null) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                                    else MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (account != null) Icons.Default.AccountCircle
                                else Icons.Default.Person,
                                contentDescription = null,
                                tint = if (account != null) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outline
                            )
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (account != null) "Signed in with Google"
                                else "Sign in with Google",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.testTag("google_sign_in_status")
                            )
                            Text(
                                text = if (account != null)
                                    listOf(account.displayName, account.email)
                                        .filter { it.isNotBlank() }
                                        .joinToString("\n")
                                else
                                    "Optional. Pick your Google account, or skip it and keep using the app as it is.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    if (account == null) {
                        Button(
                            onClick = { signInWithGoogle() },
                            enabled = !isSigningIn,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("google_sign_in_button")
                        ) {
                            Text(if (isSigningIn) "Signing in..." else "Sign in with Google")
                        }
                    } else {
                        OutlinedButton(
                            onClick = { signOut() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("google_sign_out_button")
                        ) {
                            Text("Sign out")
                        }
                    }

                    googleMessage?.let { message ->
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (googleMessageIsError) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("google_sign_in_message")
                        )
                    }
                }
            }
        }

        // What none of this is: it does not encrypt the ledger.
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
                        "anything that can read this app's files, so signing in is a convenience, " +
                        "not a lock on the data.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier
                        .padding(14.dp)
                        .testTag("local_account_data_note")
                )
            }
        }

        // The local passphrase, kept but quiet.
        if (!showPassphraseSection) {
            item {
                TextButton(
                    onClick = { showPassphraseSection = true },
                    modifier = Modifier.testTag("show_local_passphrase")
                ) {
                    Text("Use a local passphrase instead")
                }
            }
        } else {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.outline,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (hasAccount) "Local passphrase is on" else "Set a local passphrase",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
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
                                            report("Passphrase saved. Your expenses are untouched.", isError = false)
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
                                Text(if (hasAccount) "Check passphrase" else "Save passphrase")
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
                        if (hasAccount) {
                            TextButton(
                                onClick = { showResetDialog = true },
                                modifier = Modifier.testTag("local_account_reset")
                            ) {
                                Text("Forgot it? Reset the local passphrase")
                            }
                        }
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
                text = "No account is ever required. Expenses, budgets, bank SMS detection and receipt " +
                    "scanning work exactly the same whether or not you sign in, and none of it leaves " +
                    "this phone. Signing in only tells the app which Google account you used; it does " +
                    "not encrypt anything.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline
            )
        }
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("Reset the local passphrase?") },
            text = {
                Text(
                    "This forgets the passphrase saved on this phone. Your expenses, budgets and " +
                        "SMS records are not touched, and your Google account stays signed in."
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
                        report("Local passphrase removed. Your expenses are untouched.", isError = false)
                    }
                ) {
                    Text("Reset passphrase")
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
