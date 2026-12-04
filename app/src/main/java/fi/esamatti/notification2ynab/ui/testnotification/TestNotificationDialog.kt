package fi.esamatti.notification2ynab.ui.testnotification

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fi.esamatti.notification2ynab.domain.AmountParser
import fi.esamatti.notification2ynab.domain.RuleMatchResult
import fi.esamatti.notification2ynab.domain.effectiveMessage

/**
 * Reusable dialog allowing the user to test parsing rules (Dry Run) or run a synthetic
 * notification through the full YNAB import pipeline from anywhere in the app.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TestNotificationDialog(
    viewModel: TestNotificationViewModel,
    onDismiss: () -> Unit,
    onShowSnackbar: (String) -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var appDropdownExpanded by remember { mutableStateOf(false) }
    var recentDropdownExpanded by remember { mutableStateOf(false) }

    val hasMonitoredApps = uiState.monitoredApps.isNotEmpty()
    val showCustomPackageField = uiState.useCustomPackage || !hasMonitoredApps

    AlertDialog(
        onDismissRequest = {
            viewModel.clearResults()
            onDismiss()
        },
        title = { Text("Test Notification") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // App selector dropdown
                if (hasMonitoredApps) {
                    val selectedLabel = if (uiState.useCustomPackage) {
                        "Custom package..."
                    } else {
                        uiState.selectedAppName.ifBlank { uiState.selectedPackageName }
                    }

                    ExposedDropdownMenuBox(
                        expanded = appDropdownExpanded,
                        onExpandedChange = { appDropdownExpanded = it },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        OutlinedTextField(
                            value = selectedLabel,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("App") },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = appDropdownExpanded)
                            },
                            supportingText = if (!uiState.useCustomPackage && uiState.selectedPackageName.isNotBlank()) {
                                {
                                    Text(
                                        text = uiState.selectedPackageName,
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
                            uiState.monitoredApps.forEach { app ->
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(
                                                text = app.appName,
                                                style = MaterialTheme.typography.bodyLarge,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = app.packageName,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    },
                                    onClick = {
                                        appDropdownExpanded = false
                                        viewModel.selectMonitoredApp(app.packageName)
                                    },
                                )
                            }
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "Custom package...",
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                    )
                                },
                                onClick = {
                                    appDropdownExpanded = false
                                    viewModel.enableCustomPackageMode()
                                },
                            )
                        }
                    }
                }

                if (showCustomPackageField) {
                    OutlinedTextField(
                        value = uiState.customPackageName,
                        onValueChange = { value ->
                            if (!uiState.useCustomPackage) {
                                viewModel.enableCustomPackageMode()
                            }
                            viewModel.updateCustomPackageName(value)
                        },
                        label = { Text("Package name") },
                        placeholder = { Text("com.example.bank") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // Optional recent notification picker
                if (uiState.recentNotifications.isNotEmpty()) {
                    ExposedDropdownMenuBox(
                        expanded = recentDropdownExpanded,
                        onExpandedChange = { recentDropdownExpanded = it },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        OutlinedTextField(
                            value = "Load from recent notification (${uiState.recentNotifications.size})",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Recent fixture (optional)") },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = recentDropdownExpanded)
                            },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth(),
                        )
                        ExposedDropdownMenu(
                            expanded = recentDropdownExpanded,
                            onDismissRequest = { recentDropdownExpanded = false },
                        ) {
                            uiState.recentNotifications.forEach { recorded ->
                                val previewTitle = recorded.title?.takeIf { it.isNotBlank() } ?: "(No title)"
                                val previewBody = recorded.effectiveMessage().ifBlank { "(Empty body)" }
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(
                                                text = previewTitle,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = previewBody,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    },
                                    onClick = {
                                        recentDropdownExpanded = false
                                        viewModel.loadFromRecordedNotification(recorded)
                                    },
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = uiState.title,
                    onValueChange = viewModel::updateTitle,
                    label = { Text("Title") },
                    placeholder = { Text("Card purchase") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = uiState.message,
                    onValueChange = viewModel::updateMessage,
                    label = { Text("Message") },
                    placeholder = { Text("You spent 12,50 EUR at Sample Coffee") },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.setIncludeDisabledRules(!uiState.includeDisabledRules) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = uiState.includeDisabledRules,
                        onCheckedChange = viewModel::setIncludeDisabledRules,
                    )
                    Text(
                        text = "Include disabled rules in dry run",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                // Action buttons inside dialog body for clear separation
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = viewModel::runDryRun,
                        enabled = !uiState.isRunningDryRun && !uiState.isSendingToPipeline,
                        modifier = Modifier.weight(1f),
                    ) {
                        if (uiState.isRunningDryRun) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Dry Run", maxLines = 1)
                    }

                    Button(
                        onClick = { viewModel.sendToPipeline(onShowSnackbar) },
                        enabled = !uiState.isRunningDryRun && !uiState.isSendingToPipeline,
                        modifier = Modifier.weight(1f),
                    ) {
                        if (uiState.isSendingToPipeline) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Import", maxLines = 1)
                    }
                }

                uiState.dryRunError?.let { error ->
                    DialogResultCard(
                        title = "Validation Error",
                        isError = true,
                    ) {
                        Text(text = error, style = MaterialTheme.typography.bodySmall)
                    }
                }

                uiState.dryRunResult?.let { result ->
                    DryRunResultCard(result = result)
                }

                uiState.pipelineBanner?.let { banner ->
                    DialogResultCard(
                        title = if (banner.isError) "Pipeline Error" else "Pipeline Result",
                        isError = banner.isError,
                    ) {
                        Text(text = banner.message, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    viewModel.clearResults()
                    onDismiss()
                },
            ) {
                Text("Close")
            }
        },
    )
}

@Composable
private fun DryRunResultCard(result: RuleMatchResult) {
    when (result) {
        is RuleMatchResult.Matched -> {
            val tx = result.transaction
            val formattedAmount = AmountParser.formatMilliunits(tx.amountMilliunits)
            val ruleStatusSuffix = if (result.rule.enabled) "" else " (disabled)"

            DialogResultCard(
                title = "Matched: ${result.rule.name}$ruleStatusSuffix",
                isError = false,
            ) {
                ResultFieldRow(label = "Amount", value = "$formattedAmount (${tx.amountMilliunits} milliunits)")
                ResultFieldRow(label = "Payee", value = tx.payeeName)
                if (tx.memo.isNotBlank()) {
                    ResultFieldRow(label = "Memo", value = tx.memo)
                }
                ResultFieldRow(
                    label = "Account",
                    value = tx.ynabAccountName?.takeIf { it.isNotBlank() } ?: "Not selected",
                )
                tx.flagColor?.let { flag ->
                    ResultFieldRow(
                        label = "Flag",
                        value = flag.apiValue.replaceFirstChar { it.uppercase() },
                    )
                }
                ResultFieldRow(label = "Date", value = tx.dateIso)
            }
        }

        is RuleMatchResult.InvalidMatch -> {
            DialogResultCard(
                title = "Invalid Match: ${result.rule.name}",
                isError = true,
            ) {
                Text(text = result.reason, style = MaterialTheme.typography.bodySmall)
            }
        }

        RuleMatchResult.NoMatch -> {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "No matching rule for this app and notification text.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun DialogResultCard(
    title: String,
    isError: Boolean,
    content: @Composable () -> Unit,
) {
    val containerColor = if (isError) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.tertiaryContainer
    }
    val contentColor = if (isError) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onTertiaryContainer
    }

    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(10.dp),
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
                    imageVector = if (isError) Icons.Default.ErrorOutline else Icons.Default.CheckCircle,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            content()
        }
    }
}

@Composable
private fun ResultFieldRow(
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "$label:",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
        )
    }
}
