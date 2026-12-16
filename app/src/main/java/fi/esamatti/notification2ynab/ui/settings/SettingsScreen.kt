package fi.esamatti.notification2ynab.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fi.esamatti.notification2ynab.BuildConfig
import fi.esamatti.notification2ynab.service.FeedbackNotificationChannels
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val DUPLICATE_WINDOW_PRESETS = listOf(
    0 to "Off (0s)",
    60 to "1m",
    120 to "2m",
    300 to "5m",
    600 to "10m",
    900 to "15m",
)

private const val YNAB_DEVELOPER_SETTINGS_URL = "https://app.ynab.com/settings/developer"

private val SYNC_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/**
 * Settings tab for configuring the YNAB API connection, active budget plan, cached accounts,
 * duplicate suppression window, import feedback notifications and their sound settings, custom
 * transaction URL template, recorded history cleanup, and backup export/import.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onShowSnackbar: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var tokenVisible by rememberSaveable { mutableStateOf(false) }
    var planDropdownExpanded by remember { mutableStateOf(false) }
    var showClearHistoryDialog by remember { mutableStateOf(false) }
    var showImportConfirmDialog by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        viewModel.exportBackup(
            write = { json ->
                val stream = context.contentResolver.openOutputStream(uri, "wt")
                    ?: error("Unable to open the selected file.")
                stream.bufferedWriter(Charsets.UTF_8).use { it.write(json) }
            },
            onResult = onShowSnackbar,
        )
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        viewModel.importBackup(
            read = {
                val stream = context.contentResolver.openInputStream(uri)
                    ?: error("Unable to open the selected file.")
                stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            },
            onResult = onShowSnackbar,
        )
    }

    var hasPostNotificationsPermission by remember {
        mutableStateOf(isPostNotificationsGranted(context))
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasPostNotificationsPermission = isPostNotificationsGranted(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasPostNotificationsPermission = granted || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
        if (granted) {
            onShowSnackbar("Notification permission granted.")
        } else {
            onShowSnackbar("Notification permission denied. Feedback notifications won't be shown.")
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        AppBuildInfo()

        // --- YNAB Connection Section ---
        SettingsSectionCard(title = "YNAB Connection") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Create a \"Personal Access Token\" in YNAB Developer Settings and paste it below:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .clickable {
                            runCatching { uriHandler.openUri(YNAB_DEVELOPER_SETTINGS_URL) }
                                .onFailure { onShowSnackbar("Unable to open browser for YNAB Developer Settings.") }
                        }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = YNAB_DEVELOPER_SETTINGS_URL,
                        style = MaterialTheme.typography.bodySmall.copy(
                            textDecoration = TextDecoration.Underline,
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = "Open YNAB Developer Settings",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }

            OutlinedTextField(
                value = uiState.tokenInput,
                onValueChange = viewModel::updateTokenInput,
                label = { Text("YNAB Personal Access Token") },
                placeholder = { Text("Paste your YNAB token") },
                singleLine = true,
                visualTransformation = if (tokenVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                trailingIcon = {
                    IconButton(onClick = { tokenVisible = !tokenVisible }) {
                        Icon(
                            imageVector = if (tokenVisible) {
                                Icons.Default.VisibilityOff
                            } else {
                                Icons.Default.Visibility
                            },
                            contentDescription = if (tokenVisible) "Hide token" else "Show token",
                        )
                    }
                },
                supportingText = {
                    Text("Stored encrypted on this device and never included in logs or errors.")
                },
                modifier = Modifier.fillMaxWidth(),
            )

            Button(
                onClick = viewModel::saveAndTestConnection,
                enabled = !uiState.isTestingConnection && !uiState.isRefreshingAccounts,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (uiState.isTestingConnection) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Testing Connection...")
                } else {
                    Text("Save & Test Connection")
                }
            }

            uiState.connectionError?.let { error ->
                StatusBanner(
                    text = error,
                    isError = true,
                )
            }

            uiState.connectionSuccess?.let { message ->
                StatusBanner(
                    text = message,
                    isError = false,
                )
            }

            // Active Plan Selector
            val planDisplayLabel = uiState.ynabPlanName
                ?: uiState.ynabPlanId
                ?: "No plan selected"
            val hasSelectablePlans = uiState.availablePlans.isNotEmpty()

            ExposedDropdownMenuBox(
                expanded = planDropdownExpanded && hasSelectablePlans,
                onExpandedChange = { expanded ->
                    if (hasSelectablePlans) {
                        planDropdownExpanded = expanded
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedTextField(
                    value = planDisplayLabel,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Active Plan (Budget)") },
                    trailingIcon = {
                        if (hasSelectablePlans) {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = planDropdownExpanded)
                        }
                    },
                    supportingText = {
                        if (!hasSelectablePlans) {
                            Text("Tap \"Save & Test Connection\" to load available plans.")
                        }
                    },
                    modifier = Modifier
                        .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth(),
                )
                ExposedDropdownMenu(
                    expanded = planDropdownExpanded && hasSelectablePlans,
                    onDismissRequest = { planDropdownExpanded = false },
                ) {
                    uiState.availablePlans.forEach { plan ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = plan.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            onClick = {
                                planDropdownExpanded = false
                                viewModel.selectPlan(plan)
                            },
                        )
                    }
                }
            }

            // Accounts Summary + Refresh Button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    val accountCount = uiState.openAccounts.size
                    val countText = when (accountCount) {
                        0 -> "No open accounts cached"
                        1 -> "1 open account synced"
                        else -> "$accountCount open accounts synced"
                    }
                    val syncSuffix = uiState.lastAccountsSyncAt?.let { millis ->
                        val formatted = SYNC_TIME_FORMATTER.format(
                            Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()),
                        )
                        " · Last synced $formatted"
                    }.orEmpty()
                    Text(
                        text = countText + syncSuffix,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                OutlinedButton(
                    onClick = viewModel::refreshAccounts,
                    enabled = !uiState.isRefreshingAccounts &&
                        !uiState.isTestingConnection &&
                        !uiState.ynabPlanId.isNullOrBlank(),
                ) {
                    if (uiState.isRefreshingAccounts) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Refresh Accounts")
                }
            }
        }

        // --- Import & Deduplication Section ---
        SettingsSectionCard(title = "Import & Deduplication") {
            Text(
                text = "Duplicate suppression window",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = "Ignore matching notifications (same account, amount, and payee) received within this window.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                DUPLICATE_WINDOW_PRESETS.forEach { (seconds, label) ->
                    FilterChip(
                        selected = uiState.duplicateWindowSeconds == seconds,
                        onClick = { viewModel.setDuplicateWindowSeconds(seconds) },
                        label = { Text(label) },
                    )
                }
            }

            OutlinedTextField(
                value = uiState.duplicateWindowInput,
                onValueChange = viewModel::updateDuplicateWindowInput,
                label = { Text("Window (seconds)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                supportingText = {
                    Text(
                        if (uiState.duplicateWindowSeconds == 0) {
                            "Duplicate suppression is disabled."
                        } else {
                            "Active window: ${uiState.duplicateWindowSeconds} seconds."
                        },
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // --- Feedback Notifications & Custom URL Section ---
        SettingsSectionCard(title = "Feedback Notifications & Custom URL") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        val nextEnabled = !uiState.feedbackNotificationsEnabled
                        viewModel.setFeedbackNotificationsEnabled(nextEnabled)
                        if (nextEnabled &&
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            !hasPostNotificationsPermission
                        ) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Show import feedback notifications",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = "Notify when transactions are imported, duplicated, or fail to import.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = uiState.feedbackNotificationsEnabled,
                    onCheckedChange = { checked ->
                        viewModel.setFeedbackNotificationsEnabled(checked)
                        if (checked &&
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            !hasPostNotificationsPermission
                        ) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                )
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasPostNotificationsPermission) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Notification permission is not granted on Android 13+.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            },
                        ) {
                            Text("Grant")
                        }
                    }
                }
            }

            OutlinedTextField(
                value = uiState.customUrlTemplate,
                onValueChange = viewModel::updateCustomUrlTemplate,
                label = { Text("Custom transaction URL template (optional)") },
                placeholder = { Text("https://example.com/transactions/{transaction_id}") },
                singleLine = true,
                isError = !uiState.isCustomUrlValid,
                supportingText = {
                    if (!uiState.isCustomUrlValid) {
                        Text("Warning: Template does not render to a valid http:// or https:// URL.")
                    } else {
                        Text(
                            "Placeholders: {transaction_id}, {account_id}, {plan_id}. " +
                                "Example: https://example.com/transactions/{transaction_id}",
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedButton(
                onClick = {
                    val sent = viewModel.sendTestFeedbackNotification()
                    if (sent) {
                        onShowSnackbar("Test feedback notification sent.")
                    } else {
                        onShowSnackbar("Grant notification permission to send feedback notifications.")
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            !hasPostNotificationsPermission
                        ) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Default.NotificationsActive,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Send Test Feedback Notification")
            }

            Text(
                text = "Notification sounds",
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = "Change the sound, vibration and importance of each notification type in Android settings.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FeedbackNotificationChannels.Channel.entries.forEach { channel ->
                    OutlinedButton(
                        onClick = { FeedbackNotificationChannels.openSettings(context, channel) },
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(channel.label)
                    }
                }
            }
        }

        // --- Data Management Section ---
        SettingsSectionCard(title = "Data Management") {
            Text(
                text = "Remove all recorded notifications from local history. Monitored apps and parsing rules are kept.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedButton(
                onClick = { showClearHistoryDialog = true },
                enabled = !uiState.isClearingHistory,
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Default.DeleteOutline,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Clear Recorded History")
            }
        }

        // --- Backup Section ---
        SettingsSectionCard(title = "Backup") {
            Text(
                text = "Export monitored apps, rules, recorded notifications and settings to a JSON file. " +
                    "The YNAB token is not included.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedButton(
                onClick = { exportLauncher.launch("notification2ynab-backup-${LocalDate.now()}.json") },
                enabled = !uiState.isBackupInProgress,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Default.FileUpload,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Export Backup")
            }

            OutlinedButton(
                onClick = { showImportConfirmDialog = true },
                enabled = !uiState.isBackupInProgress,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Default.FileDownload,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Import Backup")
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }

    if (showImportConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showImportConfirmDialog = false },
            title = { Text("Import backup?") },
            text = {
                Text(
                    "Importing replaces all monitored apps, rules, recorded notifications and settings " +
                        "on this device with the backup. Your YNAB token is kept.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showImportConfirmDialog = false
                        // JSON files often lack a JSON MIME type in Downloads, so accept any file.
                        importLauncher.launch(arrayOf("*/*"))
                    },
                ) {
                    Text("Choose File")
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportConfirmDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    if (showClearHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showClearHistoryDialog = false },
            title = { Text("Clear recorded history?") },
            text = {
                Text(
                    "This permanently deletes all recorded notifications from this device. " +
                        "Transactions already created in YNAB and your parsing rules will not be affected.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearHistoryDialog = false
                        viewModel.clearRecordedHistory {
                            onShowSnackbar("Recorded notification history cleared.")
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text("Clear")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistoryDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

/**
 * Shows the app version, build time and the git commit the APK was built from, so the
 * installed build can be identified (e.g. a local release build vs. a published one).
 * A `-dirty` commit suffix means the build included uncommitted changes.
 */
@Composable
private fun AppBuildInfo() {
    val buildTime = remember {
        runCatching {
            Instant.parse(BuildConfig.BUILD_TIME)
                .atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
        }.getOrDefault(BuildConfig.BUILD_TIME)
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = "Notification2YNAB ${BuildConfig.VERSION_NAME}",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "Built $buildTime · ${BuildConfig.GIT_COMMIT}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    // YNAB-style grouping: a bold heading sits above the rounded card instead of inside it.
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = 4.dp, top = 8.dp),
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                content()
            }
        }
    }
}

@Composable
private fun StatusBanner(
    text: String,
    isError: Boolean,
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
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = if (isError) Icons.Default.ErrorOutline else Icons.Default.CheckCircle,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private fun isPostNotificationsGranted(context: android.content.Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
    return ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS,
    ) == PackageManager.PERMISSION_GRANTED
}
