package fi.esamatti.notification2ynab.ui.delete

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import fi.esamatti.notification2ynab.Notification2YnabApp
import fi.esamatti.notification2ynab.data.db.RecordedNotificationEntity
import fi.esamatti.notification2ynab.data.model.NotificationStatus
import fi.esamatti.notification2ynab.domain.DeleteTransactionResult
import fi.esamatti.notification2ynab.ui.history.describeTransactionForDeletion
import fi.esamatti.notification2ynab.ui.theme.Notification2YnabTheme
import kotlinx.coroutines.launch

/**
 * Translucent dialog activity behind the "Delete from YNAB" action of import feedback
 * notifications. It asks for confirmation before deleting the row's YNAB transaction through
 * [fi.esamatti.notification2ynab.domain.YnabTransactionDeleter], then closes.
 *
 * Runs in its own task (empty `taskAffinity` in the manifest) so confirming or cancelling returns
 * the user to wherever they were instead of bringing the main app forward.
 */
class DeleteTransactionActivity : ComponentActivity() {

    private var uiState by mutableStateOf<DeleteUiState>(DeleteUiState.Loading)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val notificationId = intent.getLongExtra(EXTRA_NOTIFICATION_ID, -1L)
        val container = (application as Notification2YnabApp).container

        lifecycleScope.launch {
            val entry = if (notificationId > 0L) {
                container.repository.getNotificationById(notificationId)
            } else {
                null
            }
            uiState = when {
                entry == null -> DeleteUiState.Message("This history entry no longer exists.")
                entry.status == NotificationStatus.DELETED -> {
                    container.feedbackNotifier.cancelImportNotification(entry.id)
                    DeleteUiState.Message("This transaction was already deleted from YNAB.")
                }
                entry.status != NotificationStatus.IMPORTED || entry.ynabTransactionId.isNullOrBlank() ->
                    DeleteUiState.Message("This entry has no imported YNAB transaction.")
                else -> DeleteUiState.Confirm(entry)
            }
        }

        setContent {
            Notification2YnabTheme {
                DeleteDialog(
                    state = uiState,
                    onConfirm = { entry ->
                        uiState = DeleteUiState.Deleting(entry)
                        lifecycleScope.launch {
                            when (
                                val result = container.ynabTransactionDeleter
                                    .deleteImportedTransaction(entry.id)
                            ) {
                                DeleteTransactionResult.Deleted -> {
                                    Toast.makeText(
                                        applicationContext,
                                        "Deleted transaction from YNAB.",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                    finish()
                                }
                                is DeleteTransactionResult.Failed -> {
                                    uiState = DeleteUiState.Message(result.message)
                                }
                            }
                        }
                    },
                    onDismiss = { finish() },
                )
            }
        }
    }

    companion object {
        private const val EXTRA_NOTIFICATION_ID: String =
            "fi.esamatti.notification2ynab.extra.DELETE_NOTIFICATION_ID"

        /**
         * Builds the intent for confirming deletion of the YNAB transaction recorded on row
         * [notificationId]. A per-row data URI keeps pending intents for different rows distinct.
         */
        fun createIntent(context: Context, notificationId: Long): Intent =
            Intent(context, DeleteTransactionActivity::class.java).apply {
                data = Uri.parse("notification2ynab://delete-transaction/$notificationId")
                putExtra(EXTRA_NOTIFICATION_ID, notificationId)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
    }
}

/** Dialog states for [DeleteTransactionActivity]. */
private sealed interface DeleteUiState {
    /** Loading the history row. */
    data object Loading : DeleteUiState

    /** Waiting for the user to confirm deleting [entry]'s transaction. */
    data class Confirm(val entry: RecordedNotificationEntity) : DeleteUiState

    /** Delete request in flight. */
    data class Deleting(val entry: RecordedNotificationEntity) : DeleteUiState

    /** Terminal informational or error [text]; the only action closes the dialog. */
    data class Message(val text: String) : DeleteUiState
}

@androidx.compose.runtime.Composable
private fun DeleteDialog(
    state: DeleteUiState,
    onConfirm: (RecordedNotificationEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    if (state == DeleteUiState.Loading) return
    val isDeleting = state is DeleteUiState.Deleting

    AlertDialog(
        onDismissRequest = { if (!isDeleting) onDismiss() },
        title = {
            Text(if (state is DeleteUiState.Message) "Delete from YNAB" else "Delete from YNAB?")
        },
        text = {
            when (state) {
                is DeleteUiState.Confirm -> Text(describeTransactionForDeletion(state.entry))
                is DeleteUiState.Deleting -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("Deleting from YNAB...")
                }
                is DeleteUiState.Message -> Text(state.text)
                DeleteUiState.Loading -> Unit
            }
        },
        confirmButton = {
            when (state) {
                is DeleteUiState.Confirm -> TextButton(onClick = { onConfirm(state.entry) }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
                is DeleteUiState.Message -> TextButton(onClick = onDismiss) { Text("Close") }
                else -> Unit
            }
        },
        dismissButton = {
            if (state is DeleteUiState.Confirm) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
