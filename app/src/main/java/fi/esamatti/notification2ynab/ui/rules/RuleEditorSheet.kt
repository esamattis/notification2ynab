package fi.esamatti.notification2ynab.ui.rules

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import fi.esamatti.notification2ynab.data.db.MonitoredAppEntity
import fi.esamatti.notification2ynab.data.db.YnabAccountEntity
import fi.esamatti.notification2ynab.data.model.TransactionDirection
import fi.esamatti.notification2ynab.data.model.YnabFlagColor
import fi.esamatti.notification2ynab.domain.AmountParser
import fi.esamatti.notification2ynab.domain.NotificationTemplate
import fi.esamatti.notification2ynab.domain.RuleMatchResult
import fi.esamatti.notification2ynab.domain.effectiveMessage
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Which template input receives inserted `{{variable}}` chips. */
private enum class TemplateTargetField {
    PAYEE,
    MEMO,
}

private val EDITOR_TIME_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d, HH:mm").withZone(ZoneId.systemDefault())

/**
 * Maps a [YnabFlagColor] to a distinct Material-friendly indicator color for chips and rule cards.
 */
internal fun YnabFlagColor.displayColor(): Color = when (this) {
    YnabFlagColor.RED -> Color(0xFFD32F2F)
    YnabFlagColor.ORANGE -> Color(0xFFEF6C00)
    YnabFlagColor.YELLOW -> Color(0xFFF9A825)
    YnabFlagColor.GREEN -> Color(0xFF2E7D32)
    YnabFlagColor.BLUE -> Color(0xFF1565C0)
    YnabFlagColor.PURPLE -> Color(0xFF7B1FA2)
}

/**
 * Returns a capitalized human-readable label for a [YnabFlagColor].
 */
internal fun YnabFlagColor.displayLabel(): String = when (this) {
    YnabFlagColor.RED -> "Red"
    YnabFlagColor.ORANGE -> "Orange"
    YnabFlagColor.YELLOW -> "Yellow"
    YnabFlagColor.GREEN -> "Green"
    YnabFlagColor.BLUE -> "Blue"
    YnabFlagColor.PURPLE -> "Purple"
}

/**
 * Full-screen dialog for creating or editing a parsing rule with inline validation and a
 * real-time Live Test Panel against a custom sample and recent recorded notifications.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RuleEditorSheet(
    editorState: RuleEditorState,
    monitoredApps: List<MonitoredAppEntity>,
    openAccounts: List<YnabAccountEntity>,
    hasYnabPlanConfigured: Boolean,
    onUpdateDraft: ((RuleDraft) -> RuleDraft) -> Unit,
    onUpdateCustomSample: (title: String, message: String) -> Unit,
    onSave: (RuleDraft) -> Unit,
    onDismiss: () -> Unit,
    onNavigateToSettings: () -> Unit,
) {
    val draft = editorState.draft
    var appDropdownExpanded by remember { mutableStateOf(false) }
    var accountDropdownExpanded by remember { mutableStateOf(false) }
    var activeTemplateField by remember { mutableStateOf(TemplateTargetField.PAYEE) }
    var liveTestExpanded by remember { mutableStateOf(true) }

    val selectedApp = monitoredApps.firstOrNull { it.packageName == draft.packageName }
    val selectedAppLabel = selectedApp?.appName ?: draft.packageName.ifBlank { "Select app" }
    val selectedAccountLabel = openAccounts.firstOrNull { it.id == draft.ynabAccountId }?.name
        ?: draft.ynabAccountName?.takeIf { it.isNotBlank() }
        ?: "None selected"

    val matchedRecentCount = remember(editorState.recentResults) {
        editorState.recentResults.count { it.matchResult is RuleMatchResult.Matched }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
        ),
    ) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = "Close editor")
                        }
                    },
                    title = {
                        Text(if (editorState.isEditing) "Edit Rule" else "New Rule")
                    },
                    actions = {
                        TextButton(
                            onClick = { onSave(draft) },
                            enabled = !editorState.isSaving && editorState.validationErrors.isEmpty(),
                        ) {
                            Text(if (editorState.isSaving) "Saving..." else "Save")
                        }
                    },
                )
            },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Rule name
                OutlinedTextField(
                    value = draft.name,
                    onValueChange = { value -> onUpdateDraft { it.copy(name = value) } },
                    label = { Text("Rule Name") },
                    placeholder = { Text("e.g. Card payment") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                // Monitored app selector
                ExposedDropdownMenuBox(
                    expanded = appDropdownExpanded,
                    onExpandedChange = { appDropdownExpanded = it },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    OutlinedTextField(
                        value = selectedAppLabel,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Monitored App") },
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = appDropdownExpanded)
                        },
                        supportingText = if (draft.packageName.isNotBlank()) {
                            {
                                Text(
                                    text = draft.packageName,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        } else {
                            null
                        },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth(),
                    )

                    ExposedDropdownMenu(
                        expanded = appDropdownExpanded,
                        onDismissRequest = { appDropdownExpanded = false },
                    ) {
                        if (monitoredApps.isEmpty()) {
                            DropdownMenuItem(
                                text = { Text("No monitored apps yet") },
                                onClick = { appDropdownExpanded = false },
                                enabled = false,
                            )
                        } else {
                            monitoredApps.forEach { app ->
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(
                                                text = if (app.enabled) app.appName else "${app.appName} (disabled)",
                                                fontWeight = FontWeight.Medium,
                                            )
                                            Text(
                                                text = app.packageName,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    },
                                    onClick = {
                                        onUpdateDraft { it.copy(packageName = app.packageName) }
                                        appDropdownExpanded = false
                                    },
                                )
                            }
                        }
                    }
                }

                // Direction selector
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Transaction Direction",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = draft.direction == TransactionDirection.EXPENSE,
                            onClick = {
                                onUpdateDraft { it.copy(direction = TransactionDirection.EXPENSE) }
                            },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        ) {
                            Text("Expense")
                        }
                        SegmentedButton(
                            selected = draft.direction == TransactionDirection.INFLOW,
                            onClick = {
                                onUpdateDraft { it.copy(direction = TransactionDirection.INFLOW) }
                            },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        ) {
                            Text("Inflow")
                        }
                    }
                    Text(
                        text = if (draft.direction == TransactionDirection.EXPENSE) {
                            "Expense negates positive amounts; negative amounts (e.g. refunds) become inflows."
                        } else {
                            "Inflow preserves the captured sign (positive stays inflow; negative becomes outflow)."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // Regex inputs
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Matching Patterns",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    OutlinedTextField(
                        value = draft.titleRegex,
                        onValueChange = { value -> onUpdateDraft { it.copy(titleRegex = value) } },
                        label = { Text("Title Regex (optional)") },
                        placeholder = { Text("e.g. Payment at (?<payee>.+)") },
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = draft.messageRegex,
                        onValueChange = { value -> onUpdateDraft { it.copy(messageRegex = value) } },
                        label = { Text("Message Regex (optional)") },
                        placeholder = { Text("e.g. (?<amount>-?\\d+[.,]\\d{2})\\s*€ at (?<payee>.+)") },
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace),
                        supportingText = {
                            Text("Include a (?<amount>...) named group in title or message regex.")
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Case-insensitive matching",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = "Ignore letter case when matching title and message patterns.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = draft.ignoreCase,
                            onCheckedChange = { checked ->
                                onUpdateDraft { it.copy(ignoreCase = checked) }
                            },
                        )
                    }
                }

                // Templates + variable chips
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Transaction Templates",
                        style = MaterialTheme.typography.labelLarge,
                    )

                    val builtIns = remember { NotificationTemplate.BUILT_IN_VARIABLES.toList() }
                    val customGroups = editorState.discoveredGroups.filterNot { it in builtIns }
                    val chipNames = customGroups + builtIns

                    Text(
                        text = "Tap a variable to insert into ${if (activeTemplateField == TemplateTargetField.PAYEE) "Payee" else "Memo"}:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        chipNames.forEach { variable ->
                            val isDiscovered = variable in editorState.discoveredGroups
                            AssistChip(
                                onClick = {
                                    val token = "{{$variable}}"
                                    onUpdateDraft { current ->
                                        when (activeTemplateField) {
                                            TemplateTargetField.PAYEE -> current.copy(
                                                payeeTemplate = current.payeeTemplate + token,
                                            )
                                            TemplateTargetField.MEMO -> current.copy(
                                                memoTemplate = current.memoTemplate + token,
                                            )
                                        }
                                    }
                                },
                                label = {
                                    Text(
                                        text = "{{$variable}}",
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = if (isDiscovered) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                },
                            )
                        }
                    }

                    OutlinedTextField(
                        value = draft.payeeTemplate,
                        onValueChange = { value -> onUpdateDraft { it.copy(payeeTemplate = value) } },
                        label = { Text("Payee Template") },
                        placeholder = { Text("e.g. {{payee}}") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { focusState ->
                                if (focusState.isFocused) {
                                    activeTemplateField = TemplateTargetField.PAYEE
                                }
                            },
                    )

                    OutlinedTextField(
                        value = draft.memoTemplate,
                        onValueChange = { value -> onUpdateDraft { it.copy(memoTemplate = value) } },
                        label = { Text("Memo Template (optional)") },
                        placeholder = { Text("e.g. {{app}} {{time}}: {{message}}") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { focusState ->
                                if (focusState.isFocused) {
                                    activeTemplateField = TemplateTargetField.MEMO
                                }
                            },
                    )
                }

                // Target YNAB Account
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "YNAB Destination",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    if (openAccounts.isEmpty()) {
                        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = if (hasYnabPlanConfigured) {
                                        "No cached YNAB accounts yet. Sync accounts in Settings to select a target account."
                                    } else {
                                        "Connect your YNAB account and select a plan in Settings before enabling rules."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                FilledTonalButton(
                                    onClick = {
                                        onDismiss()
                                        onNavigateToSettings()
                                    },
                                ) {
                                    Text("Open Settings")
                                }
                            }
                        }
                    } else {
                        ExposedDropdownMenuBox(
                            expanded = accountDropdownExpanded,
                            onExpandedChange = { accountDropdownExpanded = it },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            OutlinedTextField(
                                value = selectedAccountLabel,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("YNAB Account") },
                                trailingIcon = {
                                    ExposedDropdownMenuDefaults.TrailingIcon(
                                        expanded = accountDropdownExpanded,
                                    )
                                },
                                modifier = Modifier
                                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                    .fillMaxWidth(),
                            )

                            ExposedDropdownMenu(
                                expanded = accountDropdownExpanded,
                                onDismissRequest = { accountDropdownExpanded = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("None") },
                                    onClick = {
                                        onUpdateDraft {
                                            it.copy(ynabAccountId = null, ynabAccountName = null)
                                        }
                                        accountDropdownExpanded = false
                                    },
                                )
                                openAccounts.forEach { account ->
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(
                                                    text = account.name,
                                                    fontWeight = FontWeight.Medium,
                                                )
                                                Text(
                                                    text = account.type,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        },
                                        onClick = {
                                            onUpdateDraft {
                                                it.copy(
                                                    ynabAccountId = account.id,
                                                    ynabAccountName = account.name,
                                                )
                                            }
                                            accountDropdownExpanded = false
                                        },
                                    )
                                }
                            }
                        }
                    }

                    // Flag color chips
                    Text(
                        text = "YNAB Flag Color",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FilterChip(
                            selected = draft.ynabFlagColor == null,
                            onClick = { onUpdateDraft { it.copy(ynabFlagColor = null) } },
                            label = { Text("None") },
                        )
                        YnabFlagColor.entries.forEach { color ->
                            FilterChip(
                                selected = draft.ynabFlagColor == color,
                                onClick = { onUpdateDraft { it.copy(ynabFlagColor = color) } },
                                leadingIcon = {
                                    Box(
                                        modifier = Modifier
                                            .size(12.dp)
                                            .clip(CircleShape)
                                            .background(color.displayColor()),
                                    )
                                },
                                label = { Text(color.displayLabel()) },
                            )
                        }
                    }
                }

                // Toggles
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Dismiss notification after import",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = "Automatically clear the source notification once imported to YNAB.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = draft.dismissAfterImport,
                            onCheckedChange = { checked ->
                                onUpdateDraft { it.copy(dismissAfterImport = checked) }
                            },
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Rule enabled",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = "Only enabled rules import live notifications. Requires a YNAB account.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = draft.enabled,
                            onCheckedChange = { checked ->
                                onUpdateDraft { it.copy(enabled = checked) }
                            },
                        )
                    }
                }

                // Inline live validation errors
                if (editorState.validationErrors.isNotEmpty()) {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ErrorOutline,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Fix before saving",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            editorState.validationErrors.forEach { error ->
                                Text(
                                    text = "• $error",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }

                HorizontalDivider()

                // Live Test Panel
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { liveTestExpanded = !liveTestExpanded }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Science,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Column {
                                Text(
                                    text = "Live Test Panel",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = if (editorState.recentResults.isEmpty()) {
                                        "Test with a custom sample below"
                                    } else {
                                        "$matchedRecentCount / ${editorState.recentResults.size} recent notifications matched"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Icon(
                            imageVector = if (liveTestExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (liveTestExpanded) "Collapse live tester" else "Expand live tester",
                        )
                    }

                    if (liveTestExpanded) {
                        // Custom sample tester
                        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "Custom Sample",
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                OutlinedTextField(
                                    value = editorState.customSampleTitle,
                                    onValueChange = { title ->
                                        onUpdateCustomSample(title, editorState.customSampleMessage)
                                    },
                                    label = { Text("Sample Title") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = editorState.customSampleMessage,
                                    onValueChange = { message ->
                                        onUpdateCustomSample(editorState.customSampleTitle, message)
                                    },
                                    label = { Text("Sample Message") },
                                    minLines = 2,
                                    modifier = Modifier.fillMaxWidth(),
                                )

                                editorState.customSampleResult?.let { result ->
                                    LiveMatchResultBox(result = result)
                                }
                            }
                        }

                        // Recent recorded notifications for the selected package
                        Text(
                            text = "Recent Recorded Notifications (${editorState.recentResults.size})",
                            style = MaterialTheme.typography.labelLarge,
                        )
                        if (editorState.recentResults.isEmpty()) {
                            Text(
                                text = "No recorded notifications for this app yet. Once notifications arrive (or you send a Test Notification), they will appear here for live testing.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Text(
                                text = "Tap any notification to load it into the Custom Sample box above.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            editorState.recentResults.forEach { item ->
                                RecentNotificationTestCard(
                                    item = item,
                                    onClick = {
                                        onUpdateCustomSample(
                                            item.notification.title.orEmpty(),
                                            item.notification.effectiveMessage(),
                                        )
                                    },
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun RecentNotificationTestCard(
    item: NotificationLiveTestResult,
    onClick: () -> Unit,
) {
    val notification = item.notification
    val message = notification.effectiveMessage()
    val timestamp = remember(notification.receivedAt) {
        EDITOR_TIME_FORMATTER.format(Instant.ofEpochMilli(notification.receivedAt))
    }

    OutlinedCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                MatchStatusBadge(result = item.matchResult)
                Text(
                    text = timestamp,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!notification.title.isNullOrBlank()) {
                Text(
                    text = notification.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (message.isNotBlank()) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            when (val result = item.matchResult) {
                is RuleMatchResult.Matched -> {
                    LiveMatchResultBox(result = result)
                }
                is RuleMatchResult.InvalidMatch -> {
                    Text(
                        text = result.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                RuleMatchResult.NoMatch -> Unit
            }
        }
    }
}

@Composable
private fun LiveMatchResultBox(
    result: RuleMatchResult,
) {
    when (result) {
        is RuleMatchResult.Matched -> {
            val tx = result.transaction
            Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f),
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = tx.payeeName,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = AmountParser.formatMilliunits(tx.amountMilliunits),
                            style = MaterialTheme.typography.bodyMedium,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    if (tx.memo.isNotBlank()) {
                        Text(
                            text = "Memo: ${tx.memo}",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = "Date: ${tx.dateIso} • Time: ${tx.clockTime}",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }

        is RuleMatchResult.InvalidMatch -> {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Invalid match: ${result.reason}",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }

        RuleMatchResult.NoMatch -> {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "No match for this sample.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }
    }
}

@Composable
private fun MatchStatusBadge(
    result: RuleMatchResult,
) {
    val (label, icon, container, content) = when (result) {
        is RuleMatchResult.Matched -> Quadruple(
            "Match",
            Icons.Default.CheckCircle,
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
        )
        is RuleMatchResult.InvalidMatch -> Quadruple(
            "Invalid",
            Icons.Default.ErrorOutline,
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
        )
        RuleMatchResult.NoMatch -> Quadruple(
            "No match",
            Icons.Default.RemoveCircleOutline,
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    Surface(
        color = container,
        contentColor = content,
        shape = RoundedCornerShape(12.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

private data class Quadruple<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D,
)
