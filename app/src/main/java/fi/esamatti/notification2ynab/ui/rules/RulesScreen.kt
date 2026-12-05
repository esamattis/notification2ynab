package fi.esamatti.notification2ynab.ui.rules

import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fi.esamatti.notification2ynab.ui.components.AppIcon
import fi.esamatti.notification2ynab.data.db.ParsingRuleEntity
import fi.esamatti.notification2ynab.data.model.TransactionDirection
import fi.esamatti.notification2ynab.domain.NotificationRegex

/**
 * Rules tab displaying parsing rules grouped by monitored app, with priority reordering,
 * enable/disable switches, rule creation/editing, and live testing via [RuleEditorSheet].
 */
@Composable
fun RulesScreen(
    viewModel: RulesViewModel,
    onShowSnackbar: (String) -> Unit,
    onNavigateToApps: () -> Unit,
    onOpenTestNotification: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var ruleToDelete by remember { mutableStateOf<ParsingRuleEntity?>(null) }
    var showNewRuleChooser by remember { mutableStateOf(false) }
    var showImportJsonDialog by remember { mutableStateOf(false) }

    LaunchedEffect(viewModel, onShowSnackbar) {
        viewModel.snackbarMessages.collect { message ->
            onShowSnackbar(message)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        when {
            !uiState.hasEnabledMonitoredApps && uiState.groups.isEmpty() -> {
                EmptyRulesState(
                    title = "No monitored apps enabled",
                    description = "Enable at least one app in the Apps tab before creating parsing rules.",
                    primaryLabel = "Go to Apps",
                    onPrimaryClick = onNavigateToApps,
                )
            }

            uiState.groups.isEmpty() -> {
                EmptyRulesState(
                    title = "No parsing rules yet",
                    description = "Create a regex and template rule to extract transaction amounts, payees, and memos for YNAB.",
                    primaryLabel = "New Rule",
                    onPrimaryClick = { showNewRuleChooser = true },
                    secondaryLabel = "Test Notification",
                    onSecondaryClick = onOpenTestNotification,
                )
            }

            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        top = 12.dp,
                        end = 16.dp,
                        bottom = 88.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    uiState.groups.forEach { group ->
                        item(key = "header_${group.packageName}") {
                            AppRuleGroupHeader(
                                group = group,
                                onAddRuleForApp = {
                                    viewModel.openNewRule(prefillPackageName = group.packageName)
                                },
                            )
                        }

                        itemsIndexed(
                            items = group.rules,
                            key = { _, rule -> rule.id },
                        ) { index, rule ->
                            RuleCard(
                                rule = rule,
                                rank = index + 1,
                                showRank = group.rules.size > 1,
                                canMoveUp = index > 0,
                                canMoveDown = index < group.rules.lastIndex,
                                onMoveUp = { viewModel.moveRuleUp(rule) },
                                onMoveDown = { viewModel.moveRuleDown(rule) },
                                onEdit = { viewModel.openEditRule(rule) },
                                onDuplicate = { viewModel.openDuplicateRule(rule) },
                                onDelete = { ruleToDelete = rule },
                                onToggleEnabled = { enabled ->
                                    viewModel.toggleRuleEnabled(rule, enabled)
                                },
                            )
                        }
                    }
                }
            }
        }

        if (uiState.monitoredApps.isNotEmpty() || uiState.groups.isNotEmpty()) {
            ExtendedFloatingActionButton(
                onClick = { showNewRuleChooser = true },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("New Rule") },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp),
            )
        }
    }

    if (showNewRuleChooser) {
        NewRuleChooserDialog(
            onCreateManually = {
                showNewRuleChooser = false
                viewModel.openNewRule()
            },
            onImportFromJson = {
                showNewRuleChooser = false
                showImportJsonDialog = true
            },
            onDismiss = { showNewRuleChooser = false },
        )
    }

    if (showImportJsonDialog) {
        ImportRuleJsonDialog(
            onImport = { rawJson ->
                val error = viewModel.openNewRuleFromJson(rawJson)
                if (error == null) {
                    showImportJsonDialog = false
                }
                error
            },
            onDismiss = { showImportJsonDialog = false },
        )
    }

    ruleToDelete?.let { pending ->
        AlertDialog(
            onDismissRequest = { ruleToDelete = null },
            title = { Text("Delete rule?") },
            text = {
                Text("Delete '${pending.name}'? Previously recorded notifications will remain in History.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteRule(pending)
                        ruleToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { ruleToDelete = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun EmptyRulesState(
    title: String,
    description: String,
    primaryLabel: String,
    onPrimaryClick: () -> Unit,
    secondaryLabel: String? = null,
    onSecondaryClick: (() -> Unit)? = null,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Tune,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(48.dp),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onPrimaryClick) {
                    Text(primaryLabel)
                }
                if (secondaryLabel != null && onSecondaryClick != null) {
                    FilledTonalButton(onClick = onSecondaryClick) {
                        Text(secondaryLabel)
                    }
                }
            }
        }
    }
}

@Composable
private fun AppRuleGroupHeader(
    group: AppRuleGroup,
    onAddRuleForApp: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        AppIcon(
            packageName = group.packageName,
            contentDescription = null,
            modifier = Modifier.size(40.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = group.appName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!group.appEnabled) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(
                            text = "App disabled",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Text(
                text = "${group.packageName} • ${group.rules.size} ${if (group.rules.size == 1) "rule" else "rules"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onAddRuleForApp) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = "Add rule for ${group.appName}",
            )
        }
    }
}

/**
 * Card for a single parsing rule.
 *
 * Shows what the rule produces (direction, target YNAB account, payee/memo templates) and a
 * its title/message regexes in very small monospace text, plus a one-line summary of which
 * notification fields it matches and which named groups it captures. Tapping the card opens the
 * editor; reordering and deletion live in an overflow menu. Disabled rules are faded, except for
 * the enable switch. [rank] is only shown when [showRank] is set (i.e. the app has several rules).
 */
@Composable
private fun RuleCard(
    rule: ParsingRuleEntity,
    rank: Int,
    showRank: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
) {
    val contentAlpha = if (rule.enabled) 1f else 0.6f
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit),
        colors = CardDefaults.cardColors(
            containerColor = if (rule.enabled) {
                MaterialTheme.colorScheme.surfaceContainerLow
            } else {
                MaterialTheme.colorScheme.surfaceContainerLowest
            },
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Name + rank + enable switch
            Row(
                modifier = Modifier.fillMaxWidth().padding(end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f).alpha(contentAlpha),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = rule.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (showRank) {
                        Text(
                            text = ordinal(rank),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 2.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = rule.enabled,
                    onCheckedChange = onToggleEnabled,
                )
            }

            Column(
                modifier = Modifier.alpha(contentAlpha).padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                DirectionAndAccountRow(rule)

                val templates = listOf(
                    "Payee" to rule.payeeTemplate,
                    "Memo" to rule.memoTemplate,
                ).filter { (_, value) -> value.isNotBlank() }
                if (templates.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        templates.forEach { (label, value) ->
                            TemplateLine(label = label, value = value)
                        }
                    }
                }

                val regexes = listOf(
                    "Title" to rule.titleRegex,
                    "Message" to rule.messageRegex,
                ).mapNotNull { (label, value) -> value?.takeIf { it.isNotBlank() }?.let { label to it } }
                if (regexes.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        regexes.forEach { (label, value) ->
                            RegexLine(label = label, regex = value)
                        }
                    }
                }
            }

            // Match summary + overflow menu
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = matchSummary(rule),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).alpha(contentAlpha),
                )
                RuleOverflowMenu(
                    canMoveUp = canMoveUp,
                    canMoveDown = canMoveDown,
                    onMoveUp = onMoveUp,
                    onMoveDown = onMoveDown,
                    onDuplicate = onDuplicate,
                    onDelete = onDelete,
                )
            }
        }
    }
}

/**
 * "Expense → ● Account" line. Shows a warning instead of the account when the rule has no YNAB
 * account selected, since such a rule cannot create transactions.
 */
@Composable
private fun DirectionAndAccountRow(rule: ParsingRuleEntity) {
    val isExpense = rule.direction == TransactionDirection.EXPENSE
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = if (isExpense) "Expense" else "Inflow",
            style = MaterialTheme.typography.labelLarge,
            color = if (isExpense) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.tertiary
            },
        )
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(14.dp),
        )
        if (!rule.ynabAccountName.isNullOrBlank()) {
            rule.ynabFlagColor?.let { flagColor ->
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(flagColor.displayColor()),
                )
            }
            Text(
                text = rule.ynabAccountName,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = "No YNAB account",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

/** A "Label  value" line for a payee/memo template; the value is monospace so `{{vars}}` stand out. */
@Composable
private fun TemplateLine(label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(52.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * A "Label  regex" line showing a rule's raw title/message regex in very small monospace text,
 * so the pattern is visible at a glance without opening the editor. Long patterns wrap and are
 * truncated after a few lines.
 */
@Composable
private fun RegexLine(label: String, regex: String) {
    Row(verticalAlignment = Alignment.Top) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(60.dp),
        )
        Text(
            text = regex,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp,
            lineHeight = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

/** Overflow (⋮) menu holding the rule's reorder, duplicate and delete actions. */
@Composable
private fun RuleOverflowMenu(
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = "Rule actions",
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            DropdownMenuItem(
                text = { Text("Move up") },
                leadingIcon = { Icon(Icons.Default.ArrowUpward, contentDescription = null) },
                enabled = canMoveUp,
                onClick = {
                    expanded = false
                    onMoveUp()
                },
            )
            DropdownMenuItem(
                text = { Text("Move down") },
                leadingIcon = { Icon(Icons.Default.ArrowDownward, contentDescription = null) },
                enabled = canMoveDown,
                onClick = {
                    expanded = false
                    onMoveDown()
                },
            )
            DropdownMenuItem(
                text = { Text("Duplicate") },
                leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                onClick = {
                    expanded = false
                    onDuplicate()
                },
            )
            DropdownMenuItem(
                text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                leadingIcon = {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                    )
                },
                onClick = {
                    expanded = false
                    onDelete()
                },
            )
        }
    }
}

/**
 * One-line summary of what a rule matches, e.g. "Message · captures amount, payee".
 * Lists the notification fields with a non-blank regex and the distinct named capture groups
 * across both regexes, in order of appearance.
 */
private fun matchSummary(rule: ParsingRuleEntity): String {
    val regexes = listOfNotNull(
        rule.titleRegex?.takeIf { it.isNotBlank() }?.let { "Title" to it },
        rule.messageRegex?.takeIf { it.isNotBlank() }?.let { "Message" to it },
    )
    if (regexes.isEmpty()) return "No regex"
    val fields = regexes.joinToString(" + ") { it.first }
    val groups = regexes
        .flatMap { NotificationRegex.extractNamedGroupNames(it.second) }
        .distinct()
    val captures = if (groups.isEmpty()) "no captures" else "captures ${groups.joinToString(", ")}"
    return "$fields · $captures"
}

/**
 * Chooser dialog triggered by "New Rule" allowing the user to start with a blank manual editor
 * or import a single AI-generated rule JSON to prefill the editor.
 */
@Composable
private fun NewRuleChooserDialog(
    onCreateManually: () -> Unit,
    onImportFromJson: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Rule") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                NewRuleOptionCard(
                    icon = Icons.Default.Edit,
                    title = "Create manually",
                    description = "Configure regex patterns, templates, and YNAB settings in the editor.",
                    onClick = onCreateManually,
                )
                NewRuleOptionCard(
                    icon = Icons.Default.DataObject,
                    title = "Import from AI JSON",
                    description = "Paste a rule JSON generated by an AI chat to prefill the editor.",
                    onClick = onImportFromJson,
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun NewRuleOptionCard(
    icon: ImageVector,
    title: String,
    description: String,
    onClick: () -> Unit,
) {
    OutlinedCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Dialog for pasting a single AI-generated rule JSON object (with clipboard paste support and
 * inline validation errors) before opening [RuleEditorSheet] prefilled with the parsed rule.
 */
@Composable
private fun ImportRuleJsonDialog(
    onImport: (String) -> String?,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var jsonText by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import Rule from JSON") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Paste a single rule JSON object from your AI chat. The rule editor will open prefilled so you can review and test it before saving.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                FilledTonalButton(
                    onClick = {
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        val clip = clipboard?.primaryClip
                        val pasted = if (clip != null && clip.itemCount > 0) {
                            clip.getItemAt(0).coerceToText(context)?.toString().orEmpty()
                        } else {
                            ""
                        }
                        if (pasted.isBlank()) {
                            errorMessage = "Clipboard is empty."
                        } else {
                            jsonText = pasted
                            errorMessage = null
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentPaste,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Paste from Clipboard")
                }

                OutlinedTextField(
                    value = jsonText,
                    onValueChange = { value ->
                        jsonText = value
                        if (errorMessage != null) errorMessage = null
                    },
                    label = { Text("Rule JSON") },
                    placeholder = { Text("{\"packageName\": \"...\", \"name\": \"...\"}") },
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace),
                    minLines = 6,
                    maxLines = 12,
                    trailingIcon = if (jsonText.isNotEmpty()) {
                        {
                            IconButton(onClick = {
                                jsonText = ""
                                errorMessage = null
                            }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear JSON")
                            }
                        }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                errorMessage?.let { error ->
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    errorMessage = onImport(jsonText)
                },
                enabled = jsonText.isNotBlank(),
            ) {
                Text("Prefill Editor")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

/** English ordinal for a 1-based rank: 1st, 2nd, 3rd, 4th, …, 11th, 12th, 13th, 21st, … */
private fun ordinal(n: Int): String {
    val suffix = if (n % 100 in 11..13) {
        "th"
    } else {
        when (n % 10) {
            1 -> "st"
            2 -> "nd"
            3 -> "rd"
            else -> "th"
        }
    }
    return "$n$suffix"
}
