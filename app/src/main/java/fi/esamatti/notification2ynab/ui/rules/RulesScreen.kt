package fi.esamatti.notification2ynab.ui.rules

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fi.esamatti.notification2ynab.data.db.ParsingRuleEntity
import fi.esamatti.notification2ynab.data.model.TransactionDirection

/**
 * Rules tab displaying parsing rules grouped by monitored app, with priority reordering,
 * enable/disable switches, rule creation/editing, and live testing via [RuleEditorSheet].
 */
@Composable
fun RulesScreen(
    viewModel: RulesViewModel,
    onShowSnackbar: (String) -> Unit,
    onNavigateToApps: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onOpenTestNotification: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var ruleToDelete by remember { mutableStateOf<ParsingRuleEntity?>(null) }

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
                    onPrimaryClick = { viewModel.openNewRule() },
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
                                canMoveUp = index > 0,
                                canMoveDown = index < group.rules.lastIndex,
                                onMoveUp = { viewModel.moveRuleUp(rule) },
                                onMoveDown = { viewModel.moveRuleDown(rule) },
                                onEdit = { viewModel.openEditRule(rule) },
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
                onClick = { viewModel.openNewRule() },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("New Rule") },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp),
            )
        }
    }

    uiState.editorState?.let { editorState ->
        RuleEditorSheet(
            editorState = editorState,
            monitoredApps = uiState.monitoredApps,
            openAccounts = uiState.openAccounts,
            hasYnabPlanConfigured = uiState.hasYnabPlanConfigured,
            onUpdateDraft = viewModel::updateDraft,
            onUpdateCustomSample = viewModel::updateCustomSample,
            onSave = viewModel::saveRule,
            onDismiss = viewModel::dismissEditor,
            onNavigateToSettings = onNavigateToSettings,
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

@Composable
private fun RuleCard(
    rule: ParsingRuleEntity,
    rank: Int,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
) {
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
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = "#$rank",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    Text(
                        text = rule.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = rule.enabled,
                    onCheckedChange = onToggleEnabled,
                )
            }

            // Direction + YNAB account + flag color row
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DirectionBadge(direction = rule.direction)

                if (!rule.ynabAccountName.isNullOrBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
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
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "No YNAB account",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }

            // Regex summary
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (!rule.titleRegex.isNullOrBlank()) {
                    Text(
                        text = "Title: ${rule.titleRegex}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!rule.messageRegex.isNullOrBlank()) {
                    Text(
                        text = "Msg: ${rule.messageRegex}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Actions row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onMoveUp,
                        enabled = canMoveUp,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.ArrowUpward,
                            contentDescription = "Move rule up",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    IconButton(
                        onClick = onMoveDown,
                        enabled = canMoveDown,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.ArrowDownward,
                            contentDescription = "Move rule down",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Edit rule",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Delete rule",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DirectionBadge(direction: TransactionDirection) {
    val isExpense = direction == TransactionDirection.EXPENSE
    Surface(
        color = if (isExpense) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
        } else {
            MaterialTheme.colorScheme.tertiaryContainer
        },
        contentColor = if (isExpense) {
            MaterialTheme.colorScheme.onErrorContainer
        } else {
            MaterialTheme.colorScheme.onTertiaryContainer
        },
        shape = RoundedCornerShape(10.dp),
    ) {
        Text(
            text = if (isExpense) "Expense" else "Inflow",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}
