package fi.esamatti.notification2ynab.ui.history

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fi.esamatti.notification2ynab.ui.components.AppIcon
import fi.esamatti.notification2ynab.data.db.RecordedNotificationEntity
import fi.esamatti.notification2ynab.data.model.NotificationStatus
import fi.esamatti.notification2ynab.ui.theme.amountColor
import fi.esamatti.notification2ynab.domain.AmountParser
import fi.esamatti.notification2ynab.domain.effectiveMessage
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val LIST_TIME_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d, HH:mm").withZone(ZoneId.systemDefault())

private val DETAIL_TIME_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())

/**
 * History tab listing recorded notifications with search, status filter chips, pending retry
 * action, and a detail bottom sheet supporting reprocessing, web-app opening, YNAB transaction
 * deletion, and rule creation.
 *
 * A non-null [openEntryId] opens that entry's detail sheet (resetting filters if needed) and is
 * acknowledged through [onOpenEntryConsumed].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    viewModel: HistoryViewModel,
    onShowSnackbar: (String) -> Unit,
    onCreateRuleFromNotification: (packageName: String, title: String, message: String) -> Unit,
    modifier: Modifier = Modifier,
    openEntryId: Long? = null,
    onOpenEntryConsumed: () -> Unit = {},
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var selectedEntryId by remember { mutableStateOf<Long?>(null) }
    var confirmYnabDeleteForId by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(openEntryId) {
        val entryId = openEntryId ?: return@LaunchedEffect
        viewModel.revealEntry(entryId)
        selectedEntryId = entryId
        onOpenEntryConsumed()
    }

    LaunchedEffect(viewModel, onShowSnackbar) {
        viewModel.snackbarMessages.collect { message ->
            onShowSnackbar(message)
        }
    }

    LaunchedEffect(viewModel, context, onShowSnackbar) {
        viewModel.copyPromptEvents.collect { event ->
            if (!viewModel.isPromptRequestActive(event.requestId)) return@collect
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            if (clipboard == null) {
                viewModel.onPromptCopyFinished(event.requestId, succeeded = false)
                onShowSnackbar("Clipboard is unavailable on this device.")
                return@collect
            }
            val copied = runCatching {
                val clip = ClipData.newPlainText(
                    "Notification2YNAB AI Rule Prompt",
                    event.prompt,
                ).apply {
                    description.extras = PersistableBundle().apply {
                        putBoolean(
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                ClipDescription.EXTRA_IS_SENSITIVE
                            } else {
                                "android.content.extra.IS_SENSITIVE"
                            },
                            true,
                        )
                    }
                }
                clipboard.setPrimaryClip(clip)
            }.isSuccess
            viewModel.onPromptCopyFinished(event.requestId, succeeded = copied)
            if (copied) {
                val countLabel = if (event.notificationCount == 1) {
                    "1 notification"
                } else {
                    "${event.notificationCount} notifications"
                }
                onShowSnackbar("Copied AI rule prompt for $countLabel.")
            } else {
                onShowSnackbar("Could not copy AI prompt (selection may be too large).")
            }
        }
    }

    val selectedEntry = remember(selectedEntryId, uiState.entries) {
        selectedEntryId?.let { id -> uiState.entries.firstOrNull { it.id == id } }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Search bar + multi-select toggle (icon button so the field keeps its width)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = viewModel::updateSearchQuery,
                modifier = Modifier.weight(1f),
                placeholder = {
                    Text(
                        "Search history",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search") },
                trailingIcon = {
                    if (uiState.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
            )
            if (uiState.totalCount > 0) {
                FilledTonalIconButton(
                    onClick = {
                        if (uiState.isSelectionMode) {
                            viewModel.exitSelectionMode()
                        } else {
                            viewModel.enterSelectionMode()
                        }
                    },
                    modifier = Modifier.size(56.dp),
                ) {
                    Icon(
                        imageVector = if (uiState.isSelectionMode) {
                            Icons.Default.Close
                        } else {
                            Icons.Default.Checklist
                        },
                        contentDescription = if (uiState.isSelectionMode) {
                            "Cancel selection"
                        } else {
                            "Select entries"
                        },
                    )
                }
            }
        }

        // Filter chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HistoryFilter.entries.forEach { filter ->
                FilterChip(
                    selected = uiState.selectedFilter == filter,
                    onClick = { viewModel.selectFilter(filter) },
                    label = { Text(filter.label) },
                )
            }
        }

        // Multi-select action bar for copying an AI rule-authoring prompt
        if (uiState.isSelectionMode) {
            val allVisibleSelected = uiState.entries.isNotEmpty() &&
                uiState.entries.all { it.id in uiState.selectedIds }
            SelectionActionBar(
                selectedCount = uiState.selectedIds.size,
                allVisibleSelected = allVisibleSelected,
                hasVisibleEntries = uiState.entries.isNotEmpty(),
                isGeneratingPrompt = uiState.isGeneratingPrompt,
                onSelectAllOrClear = {
                    if (allVisibleSelected) {
                        viewModel.clearSelection()
                    } else {
                        viewModel.selectAllVisible()
                    }
                },
                onCopyAiPrompt = viewModel::copyAiPromptForSelected,
            )
        }

        // Pending retry bar when queued items exist
        if (uiState.pendingCount > 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${uiState.pendingCount} pending ${if (uiState.pendingCount == 1) "import" else "imports"}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilledTonalButton(onClick = viewModel::retryAllPending) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Retry All Pending")
                }
            }
        }

        if (uiState.entries.isEmpty()) {
            EmptyHistoryState(
                hasAnyEntries = uiState.totalCount > 0,
                filter = uiState.selectedFilter,
                hasSearch = uiState.searchQuery.isNotBlank(),
                onResetFilters = {
                    viewModel.selectFilter(HistoryFilter.ALL)
                    viewModel.updateSearchQuery("")
                },
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(
                    items = uiState.entries,
                    key = { it.id },
                ) { entry ->
                    HistoryEntryCard(
                        entry = entry,
                        isSelectionMode = uiState.isSelectionMode,
                        isSelected = entry.id in uiState.selectedIds,
                        onClick = {
                            if (uiState.isSelectionMode) {
                                viewModel.toggleSelection(entry.id)
                            } else {
                                selectedEntryId = entry.id
                            }
                        },
                    )
                }
            }
        }
    }

    if (selectedEntry != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val transactionUrl = viewModel.renderTransactionUrl(selectedEntry)
        val isRetrying = selectedEntry.id in uiState.retryingIds
        val isDeletingFromYnab = selectedEntry.id in uiState.deletingIds

        ModalBottomSheet(
            onDismissRequest = { selectedEntryId = null },
            sheetState = sheetState,
        ) {
            HistoryDetailSheetContent(
                entry = selectedEntry,
                transactionUrl = transactionUrl,
                isRetrying = isRetrying,
                isDeletingFromYnab = isDeletingFromYnab,
                onDeleteFromYnab = { confirmYnabDeleteForId = selectedEntry.id },
                onOpenUrl = { url ->
                    val opened = runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    }.isSuccess
                    if (!opened) {
                        onShowSnackbar("Could not open URL in a browser.")
                    }
                },
                onRetry = { viewModel.retryNotification(selectedEntry.id) },
                onCreateRule = {
                    val pkg = selectedEntry.packageName
                    val title = selectedEntry.title.orEmpty()
                    val message = selectedEntry.effectiveMessage()
                    selectedEntryId = null
                    onCreateRuleFromNotification(pkg, title, message)
                },
                onDelete = {
                    val id = selectedEntry.id
                    selectedEntryId = null
                    viewModel.deleteNotification(id)
                },
            )
        }
    }

    val confirmEntry = confirmYnabDeleteForId?.let { id -> uiState.entries.firstOrNull { it.id == id } }
    if (confirmYnabDeleteForId != null && confirmEntry != null) {
        DeleteFromYnabConfirmDialog(
            entry = confirmEntry,
            onConfirm = {
                confirmYnabDeleteForId = null
                viewModel.deleteFromYnab(confirmEntry.id)
            },
            onDismiss = { confirmYnabDeleteForId = null },
        )
    }
}

/**
 * Confirmation dialog shown before deleting [entry]'s imported transaction from YNAB.
 */
@Composable
private fun DeleteFromYnabConfirmDialog(
    entry: RecordedNotificationEntity,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete from YNAB?") },
        text = { Text(describeTransactionForDeletion(entry)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Delete", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

/**
 * Human-readable summary of the transaction that deleting [entry] from YNAB would remove.
 */
internal fun describeTransactionForDeletion(entry: RecordedNotificationEntity): String {
    val payee = entry.parsedPayee?.takeIf { it.isNotBlank() } ?: "this transaction"
    val amount = entry.parsedAmountMilliunits?.let { " (${AmountParser.formatMilliunits(it)})" }.orEmpty()
    val account = entry.ynabAccountName?.takeIf { it.isNotBlank() }?.let { " in $it" }.orEmpty()
    return "The transaction for $payee$amount$account will be permanently deleted from YNAB. " +
        "The history entry is kept."
}

@Composable
private fun EmptyHistoryState(
    hasAnyEntries: Boolean,
    filter: HistoryFilter,
    hasSearch: Boolean,
    onResetFilters: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Default.History,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(48.dp),
            )
            Text(
                text = if (hasAnyEntries) "No matching notifications" else "No notifications recorded yet",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            Text(
                text = if (hasAnyEntries) {
                    "Try clearing your search or switching away from the '${filter.label}' filter."
                } else {
                    "Notifications from monitored apps (and synthetic test notifications) will appear here."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (hasAnyEntries && (filter != HistoryFilter.ALL || hasSearch)) {
                FilledTonalButton(onClick = onResetFilters) {
                    Text("Show All")
                }
            }
        }
    }
}

@Composable
private fun SelectionActionBar(
    selectedCount: Int,
    allVisibleSelected: Boolean,
    hasVisibleEntries: Boolean,
    isGeneratingPrompt: Boolean,
    onSelectAllOrClear: () -> Unit,
    onCopyAiPrompt: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (selectedCount == 0) {
                    "Tap entries to select"
                } else {
                    "$selectedCount selected"
                },
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            if (hasVisibleEntries) {
                TextButton(
                    onClick = onSelectAllOrClear,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(if (allVisibleSelected) "Clear" else "Select all")
                }
            }
            Button(
                onClick = onCopyAiPrompt,
                enabled = selectedCount > 0 && !isGeneratingPrompt,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                if (isGeneratingPrompt) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text("Copy AI Prompt")
            }
        }
    }
}

@Composable
private fun HistoryEntryCard(
    entry: RecordedNotificationEntity,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val message = entry.effectiveMessage()
    val timestamp = remember(entry.receivedAt) {
        LIST_TIME_FORMATTER.format(Instant.ofEpochMilli(entry.receivedAt))
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        border = if (isSelectionMode && isSelected) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        } else {
            null
        },
        colors = CardDefaults.cardColors(
            containerColor = if (isSelectionMode && isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = if (isSelectionMode) 6.dp else 14.dp,
                    end = 14.dp,
                    top = 14.dp,
                    bottom = 14.dp,
                ),
            verticalAlignment = Alignment.Top,
        ) {
            if (isSelectionMode) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onClick() },
                )
            }
            AppIcon(
                packageName = entry.packageName,
                contentDescription = null,
                modifier = Modifier.size(36.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = entry.appName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (entry.isTest) {
                        TestBadge()
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = timestamp,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusBadge(status = entry.status)
                if (!entry.matchedRuleName.isNullOrBlank()) {
                    Text(
                        text = entry.matchedRuleName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (!entry.title.isNullOrBlank()) {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (message.isNotBlank()) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Parsed transaction summary when available
            if (entry.parsedAmountMilliunits != null || !entry.parsedPayee.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            if (!entry.parsedPayee.isNullOrBlank()) {
                                Text(
                                    text = entry.parsedPayee,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            val accountAndCategory = listOfNotNull(
                                entry.ynabAccountName?.takeIf { it.isNotBlank() },
                                entry.ynabCategoryName?.takeIf { it.isNotBlank() },
                            ).joinToString(" · ")
                            if (accountAndCategory.isNotEmpty()) {
                                Text(
                                    text = accountAndCategory,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        entry.parsedAmountMilliunits?.let { amount ->
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = AmountParser.formatMilliunits(amount),
                                style = MaterialTheme.typography.bodyMedium,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = amountColor(amount),
                            )
                        }
                    }
                }
            }

            if (entry.status == NotificationStatus.FAILED && !entry.errorMessage.isNullOrBlank()) {
                Text(
                    text = entry.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            }
        }
    }
}

@Composable
private fun HistoryDetailSheetContent(
    entry: RecordedNotificationEntity,
    transactionUrl: String?,
    isRetrying: Boolean,
    isDeletingFromYnab: Boolean,
    onDeleteFromYnab: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onRetry: () -> Unit,
    onCreateRule: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusBadge(status = entry.status)
                if (entry.isTest) {
                    TestBadge()
                }
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Delete history entry",
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }

        // Notification details
        DetailSectionHeader("Notification")
        DetailField("App", entry.appName)
        DetailField("Package", entry.packageName, monospace = true)
        if (!entry.title.isNullOrBlank()) {
            DetailField("Title", entry.title)
        }
        if (!entry.text.isNullOrBlank()) {
            DetailField("Text", entry.text)
        }
        if (!entry.bigText.isNullOrBlank() && entry.bigText != entry.text) {
            DetailField("Big Text", entry.bigText)
        }
        if (entry.postTime > 0L) {
            DetailField("Posted At", formatFullTimestamp(entry.postTime))
        }
        DetailField("Received At", formatFullTimestamp(entry.receivedAt))

        HorizontalDivider()

        // Processing details
        DetailSectionHeader("Processing")
        DetailField("Status", entry.status.name)
        if (!entry.matchedRuleName.isNullOrBlank()) {
            DetailField("Matched Rule", entry.matchedRuleName)
        }
        if (entry.attemptCount > 0) {
            DetailField("Attempts", entry.attemptCount.toString())
        }
        entry.lastAttemptAt?.let { lastAttempt ->
            DetailField("Last Attempt", formatFullTimestamp(lastAttempt))
        }
        entry.duplicateOfId?.let { dupId ->
            DetailField("Duplicate Of", "Notification #$dupId")
        }
        if (!entry.errorMessage.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = entry.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }

        // Parsed transaction fields
        if (
            entry.parsedAmountMilliunits != null ||
            !entry.parsedPayee.isNullOrBlank() ||
            !entry.parsedMemo.isNullOrBlank() ||
            !entry.ynabAccountName.isNullOrBlank() ||
            !entry.ynabCategoryName.isNullOrBlank() ||
            !entry.ynabTransactionId.isNullOrBlank()
        ) {
            HorizontalDivider()
            DetailSectionHeader("Parsed Transaction")
            entry.parsedAmountMilliunits?.let { amount ->
                DetailField("Amount", AmountParser.formatMilliunits(amount), monospace = true)
            }
            if (!entry.parsedPayee.isNullOrBlank()) {
                DetailField("Payee", entry.parsedPayee)
            }
            if (!entry.parsedMemo.isNullOrBlank()) {
                DetailField("Memo", entry.parsedMemo)
            }
            if (!entry.ynabAccountName.isNullOrBlank()) {
                DetailField("YNAB Account", entry.ynabAccountName)
            }
            if (!entry.ynabCategoryName.isNullOrBlank()) {
                DetailField("YNAB Category", entry.ynabCategoryName)
            }
            if (!entry.ynabTransactionId.isNullOrBlank()) {
                DetailField("YNAB Transaction ID", entry.ynabTransactionId, monospace = true)
            }
        }

        HorizontalDivider()

        // Action buttons
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (transactionUrl != null) {
                Button(
                    onClick = { onOpenUrl(transactionUrl) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Open in Web App")
                }
            }

            if (entry.status == NotificationStatus.IMPORTED && !entry.ynabTransactionId.isNullOrBlank()) {
                OutlinedButton(
                    onClick = onDeleteFromYnab,
                    enabled = !isDeletingFromYnab,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    if (isDeletingFromYnab) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.DeleteForever,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (isDeletingFromYnab) "Deleting from YNAB..." else "Delete from YNAB")
                }
            }

            FilledTonalButton(
                onClick = onRetry,
                enabled = !isRetrying,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (isRetrying) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (isRetrying) "Re-running..." else "Retry / Re-run Rules")
            }

            OutlinedButton(
                onClick = onCreateRule,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Create Rule from Notification")
            }
        }

        Spacer(modifier = Modifier.height(20.dp))
    }
}

@Composable
private fun DetailSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun DetailField(
    label: String,
    value: String,
    monospace: Boolean = false,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
        )
    }
}

@Composable
private fun TestBadge() {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = RoundedCornerShape(6.dp),
    ) {
        Text(
            text = "TEST",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun StatusBadge(status: NotificationStatus) {
    val visuals = when (status) {
        NotificationStatus.IMPORTED -> StatusBadgeColors(
            label = "Imported",
            container = MaterialTheme.colorScheme.tertiaryContainer,
            content = MaterialTheme.colorScheme.onTertiaryContainer,
        )
        NotificationStatus.PENDING -> StatusBadgeColors(
            label = "Pending",
            container = MaterialTheme.colorScheme.primaryContainer,
            content = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        NotificationStatus.RETRYING -> StatusBadgeColors(
            label = "Retrying",
            container = MaterialTheme.colorScheme.primaryContainer,
            content = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        NotificationStatus.DUPLICATE -> StatusBadgeColors(
            label = "Duplicate",
            container = MaterialTheme.colorScheme.secondaryContainer,
            content = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        NotificationStatus.FAILED -> StatusBadgeColors(
            label = "Failed",
            container = MaterialTheme.colorScheme.errorContainer,
            content = MaterialTheme.colorScheme.onErrorContainer,
        )
        NotificationStatus.DELETED -> StatusBadgeColors(
            label = "Deleted",
            container = MaterialTheme.colorScheme.surfaceVariant,
            content = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        NotificationStatus.UNMATCHED -> StatusBadgeColors(
            label = "Unmatched",
            container = MaterialTheme.colorScheme.surfaceVariant,
            content = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    Surface(
        color = visuals.container,
        contentColor = visuals.content,
        shape = RoundedCornerShape(10.dp),
    ) {
        Text(
            text = visuals.label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

private data class StatusBadgeColors(
    val label: String,
    val container: Color,
    val content: Color,
)

private fun formatFullTimestamp(epochMillis: Long): String =
    DETAIL_TIME_FORMATTER.format(Instant.ofEpochMilli(epochMillis))
