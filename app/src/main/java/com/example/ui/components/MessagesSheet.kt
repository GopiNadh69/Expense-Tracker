package com.example.ui.components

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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.BankAccount
import com.example.data.SmsRouting
import com.example.model.SmsMessageLog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The messages the app has handled lately, and where each one went.
 *
 * It is here to answer one question without guessing: a message came in, so did the balance move,
 * and if it did not, why not. Every row is read from the message record the receiver writes - the
 * same one the SMS history uses - so it says what really happened rather than what should have.
 *
 * Only messages from a bank sender are kept, so nothing from a personal number appears here.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessagesSheet(
    logs: List<SmsMessageLog>,
    accounts: List<BankAccount>,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = "Recent messages",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "The last messages from a bank, and where each one went. Nothing here is " +
                    "worked out again: it is what the app recorded when the message arrived.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline
            )

            Spacer(Modifier.height(12.dp))

            if (logs.isEmpty()) {
                Text(
                    text = "No bank messages yet. When one arrives it is listed here with the " +
                        "account it moved, or the reason it did not.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            }

            logs.forEach { log ->
                MessageRow(log = log, accounts = accounts)
            }
        }
    }
}

@Composable
private fun MessageRow(log: SmsMessageLog, accounts: List<BankAccount>) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .testTag("message_row_${log.id}"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = log.sender.ifBlank { "Unknown sender" },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = SmsRouting.label(log.routing, accounts),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = messageTimeText(log.receivedAtMillis),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
            Text(
                text = messageAmountText(log),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

/**
 * What the message carried, signed the way it moves an account. A message with no amount in it -
 * an OTP, a promotion - has nothing to show, so it shows a dash rather than a zero.
 */
internal fun messageAmountText(log: SmsMessageLog): String {
    val amount = log.parsedAmount ?: return "—"
    val sign = if (log.parsedType == "INCOME") "+" else "-"
    return sign + balanceAmountText(amount)
}

internal fun messageTimeText(millis: Long): String =
    SimpleDateFormat("d MMM, h:mm a", Locale.getDefault()).format(Date(millis))
