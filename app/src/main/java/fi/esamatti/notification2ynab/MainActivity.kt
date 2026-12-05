package fi.esamatti.notification2ynab

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fi.esamatti.notification2ynab.ui.Notification2YnabRoot
import fi.esamatti.notification2ynab.ui.theme.Notification2YnabTheme

/**
 * Single-activity Compose entry point for Notification2YNAB.
 *
 * Launched with [EXTRA_HISTORY_ENTRY_ID] (see [createHistoryEntryIntent]) it switches to the
 * History tab and opens that entry's detail sheet. Feedback notifications use this on tap.
 */
class MainActivity : ComponentActivity() {

    /** History row requested by the launching intent, cleared once the UI has opened it. */
    private var pendingHistoryEntryId by mutableStateOf<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Skip on recreation so a rotation does not reopen an already-handled entry.
        if (savedInstanceState == null) {
            handleIntent(intent)
        }
        val container = (application as Notification2YnabApp).container
        setContent {
            Notification2YnabTheme {
                Notification2YnabRoot(
                    container = container,
                    openHistoryEntryId = pendingHistoryEntryId,
                    onHistoryEntryOpened = { pendingHistoryEntryId = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val entryId = intent?.getLongExtra(EXTRA_HISTORY_ENTRY_ID, -1L) ?: -1L
        if (entryId > 0L) {
            pendingHistoryEntryId = entryId
        }
    }

    companion object {
        /** Intent extra holding the `recorded_notifications.id` row to open in History. */
        const val EXTRA_HISTORY_ENTRY_ID: String = "fi.esamatti.notification2ynab.extra.HISTORY_ENTRY_ID"

        /**
         * Builds an intent that brings the app to front and opens the History detail sheet for
         * [notificationId]. A per-row data URI keeps pending intents for different rows distinct.
         */
        fun createHistoryEntryIntent(context: Context, notificationId: Long): Intent =
            Intent(context, MainActivity::class.java).apply {
                data = Uri.parse("notification2ynab://history/$notificationId")
                putExtra(EXTRA_HISTORY_ENTRY_ID, notificationId)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                )
            }
    }
}
