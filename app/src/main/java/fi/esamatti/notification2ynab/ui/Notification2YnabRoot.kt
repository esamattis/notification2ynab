package fi.esamatti.notification2ynab.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fi.esamatti.notification2ynab.AppContainer
import fi.esamatti.notification2ynab.service.BatteryOptimizationHelper
import fi.esamatti.notification2ynab.service.NotificationAccessHelper
import fi.esamatti.notification2ynab.service.NotificationDismissBus
import fi.esamatti.notification2ynab.ui.apps.AppsScreen
import fi.esamatti.notification2ynab.ui.apps.AppsViewModel
import fi.esamatti.notification2ynab.ui.history.HistoryScreen
import fi.esamatti.notification2ynab.ui.history.HistoryViewModel
import fi.esamatti.notification2ynab.ui.rules.RuleEditorSheet
import fi.esamatti.notification2ynab.ui.rules.RulesScreen
import fi.esamatti.notification2ynab.ui.rules.RulesViewModel
import fi.esamatti.notification2ynab.ui.settings.SettingsScreen
import fi.esamatti.notification2ynab.ui.settings.SettingsViewModel
import fi.esamatti.notification2ynab.ui.testnotification.TestNotificationDialog
import fi.esamatti.notification2ynab.ui.testnotification.TestNotificationViewModel
import kotlinx.coroutines.launch

/** Top-level destinations rendered in the bottom [NavigationBar], in display order. */
private enum class MainTab(
    val label: String,
    val icon: ImageVector,
) {
    RULES("Rules", Icons.Default.Tune),
    APPS("Apps", Icons.Default.Apps),
    HISTORY("History", Icons.Default.History),
    SETTINGS("Settings", Icons.Default.Settings),
}

/**
 * Root Compose navigation shell hosting the top app bar, listener status chip, test-notification
 * trigger, permission/battery banners, bottom navigation bar, and snackbar host.
 *
 * When [openHistoryEntryId] is non-null the History tab is selected and that entry's detail sheet
 * opened; [onHistoryEntryOpened] is then called so the request is handled only once.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Notification2YnabRoot(
    container: AppContainer,
    openHistoryEntryId: Long? = null,
    onHistoryEntryOpened: () -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    val viewModelFactory = remember(container) { AppViewModelFactory(container) }
    val appsViewModel: AppsViewModel = viewModel(factory = viewModelFactory)
    val rulesViewModel: RulesViewModel = viewModel(factory = viewModelFactory)
    val historyViewModel: HistoryViewModel = viewModel(factory = viewModelFactory)
    val settingsViewModel: SettingsViewModel = viewModel(factory = viewModelFactory)
    val testNotificationViewModel: TestNotificationViewModel = viewModel(factory = viewModelFactory)

    var selectedTab by rememberSaveable { mutableStateOf(MainTab.RULES) }
    var showTestNotificationDialog by rememberSaveable { mutableStateOf(false) }
    var historyEntryToOpen by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(openHistoryEntryId) {
        val entryId = openHistoryEntryId ?: return@LaunchedEffect
        selectedTab = MainTab.HISTORY
        historyEntryToOpen = entryId
        onHistoryEntryOpened()
    }
    var hasNotificationAccess by remember {
        mutableStateOf(NotificationAccessHelper.isNotificationAccessGranted(context))
    }
    var isIgnoringBatteryOptimizations by remember {
        mutableStateOf(BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context))
    }
    var batteryBannerDismissed by rememberSaveable { mutableStateOf(false) }
    val isListenerConnected by NotificationDismissBus.isListenerConnected.collectAsStateWithLifecycle()
    val rulesUiState by rulesViewModel.uiState.collectAsStateWithLifecycle()

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotificationAccess = NotificationAccessHelper.isNotificationAccessGranted(context)
                isIgnoringBatteryOptimizations =
                    BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val showSnackbar: (String) -> Unit = remember(snackbarHostState, coroutineScope) {
        { message ->
            coroutineScope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(message)
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(selectedTab.label) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                actions = {
                    IconButton(onClick = { showTestNotificationDialog = true }) {
                        Icon(
                            imageVector = Icons.Default.BugReport,
                            contentDescription = "Test notification",
                        )
                    }
                    ListenerStatusChip(
                        hasAccess = hasNotificationAccess,
                        isConnected = isListenerConnected,
                        modifier = Modifier.padding(end = 12.dp),
                    )
                },
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                MainTab.entries.forEach { tab ->
                    val selected = selectedTab == tab
                    NavigationBarItem(
                        selected = selected,
                        onClick = { selectedTab = tab },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = {
                            Text(
                                text = tab.label,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedTextColor = MaterialTheme.colorScheme.onSurface,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (!hasNotificationAccess) {
                NotificationAccessBanner(
                    onGrantAccess = {
                        context.startActivity(
                            NotificationAccessHelper.createNotificationAccessSettingsIntent(),
                        )
                    },
                )
            } else if (!isIgnoringBatteryOptimizations && !batteryBannerDismissed) {
                BatteryOptimizationBanner(
                    onAllowUnrestricted = {
                        BatteryOptimizationHelper.openBatteryOptimizationSettings(context)
                    },
                    onDismiss = { batteryBannerDismissed = true },
                )
            }

            when (selectedTab) {
                MainTab.APPS -> AppsScreen(
                    viewModel = appsViewModel,
                    modifier = Modifier.weight(1f),
                )

                MainTab.RULES -> RulesScreen(
                    viewModel = rulesViewModel,
                    onShowSnackbar = showSnackbar,
                    onNavigateToApps = { selectedTab = MainTab.APPS },
                    onOpenTestNotification = { showTestNotificationDialog = true },
                    modifier = Modifier.weight(1f),
                )

                MainTab.HISTORY -> HistoryScreen(
                    viewModel = historyViewModel,
                    onShowSnackbar = showSnackbar,
                    openEntryId = historyEntryToOpen,
                    onOpenEntryConsumed = { historyEntryToOpen = null },
                    onCreateRuleFromNotification = { packageName, title, message ->
                        selectedTab = MainTab.RULES
                        rulesViewModel.openNewRule(
                            prefillPackageName = packageName,
                            prefillSampleTitle = title,
                            prefillSampleMessage = message,
                        )
                    },
                    modifier = Modifier.weight(1f),
                )

                MainTab.SETTINGS -> SettingsScreen(
                    viewModel = settingsViewModel,
                    onShowSnackbar = showSnackbar,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        }

        // Hosted at the root above the main Scaffold rather than in a platform Dialog so
        // the full-screen editor inherits the activity's edge-to-edge window and insets.
        rulesUiState.editorState?.let { editorState ->
            RuleEditorSheet(
                editorState = editorState,
                monitoredApps = rulesUiState.monitoredApps,
                openAccounts = rulesUiState.openAccounts,
                hasYnabPlanConfigured = rulesUiState.hasYnabPlanConfigured,
                onUpdateDraft = rulesViewModel::updateDraft,
                onUpdateCustomSample = rulesViewModel::updateCustomSample,
                onSave = rulesViewModel::saveRule,
                onDismiss = rulesViewModel::dismissEditor,
                onNavigateToSettings = { selectedTab = MainTab.SETTINGS },
            )
        }
    }

    if (showTestNotificationDialog) {
        TestNotificationDialog(
            viewModel = testNotificationViewModel,
            onDismiss = { showTestNotificationDialog = false },
            onShowSnackbar = showSnackbar,
        )
    }
}

@Composable
private fun ListenerStatusChip(
    hasAccess: Boolean,
    isConnected: Boolean,
    modifier: Modifier = Modifier,
) {
    val visuals = when {
        hasAccess && isConnected -> StatusVisuals(
            label = "Active",
            icon = Icons.Default.CheckCircle,
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        )

        hasAccess -> StatusVisuals(
            label = "Connecting",
            icon = Icons.Default.Warning,
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        )

        else -> StatusVisuals(
            label = "Access needed",
            icon = Icons.Default.NotificationsOff,
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        )
    }

    Surface(
        color = visuals.containerColor,
        contentColor = visuals.contentColor,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = visuals.icon,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = visuals.label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

private data class StatusVisuals(
    val label: String,
    val icon: ImageVector,
    val containerColor: Color,
    val contentColor: Color,
)

@Composable
private fun NotificationAccessBanner(
    onGrantAccess: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Default.NotificationsOff,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Notification access required",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Grant access so Notification2YNAB can listen for and record notifications.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Button(
                onClick = onGrantAccess,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) {
                Text("Grant Access")
            }
        }
    }
}

@Composable
private fun BatteryOptimizationBanner(
    onAllowUnrestricted: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 10.dp, end = 4.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Default.BatteryAlert,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Battery optimization active",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Set battery usage to Unrestricted so notification listening stays reliable in the background.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            FilledTonalButton(onClick = onAllowUnrestricted) {
                Text("Allow")
            }
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Dismiss",
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
