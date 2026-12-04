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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.text.style.TextAlign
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
import fi.esamatti.notification2ynab.ui.settings.SettingsScreen
import fi.esamatti.notification2ynab.ui.settings.SettingsViewModel
import fi.esamatti.notification2ynab.ui.testnotification.TestNotificationDialog
import fi.esamatti.notification2ynab.ui.testnotification.TestNotificationViewModel
import kotlinx.coroutines.launch

/** Top-level destinations rendered in the bottom [NavigationBar]. */
private enum class MainTab(
    val label: String,
    val icon: ImageVector,
) {
    APPS("Apps", Icons.Default.Apps),
    RULES("Rules", Icons.Default.Tune),
    HISTORY("History", Icons.Default.History),
    SETTINGS("Settings", Icons.Default.Settings),
}

/**
 * Root Compose navigation shell hosting the top app bar, listener status chip, test-notification
 * trigger, permission/battery banners, bottom navigation bar, and snackbar host.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Notification2YnabRoot(
    container: AppContainer,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    val viewModelFactory = remember(container) { AppViewModelFactory(container) }
    val appsViewModel: AppsViewModel = viewModel(factory = viewModelFactory)
    val settingsViewModel: SettingsViewModel = viewModel(factory = viewModelFactory)
    val testNotificationViewModel: TestNotificationViewModel = viewModel(factory = viewModelFactory)

    var selectedTab by rememberSaveable { mutableStateOf(MainTab.APPS) }
    var showTestNotificationDialog by rememberSaveable { mutableStateOf(false) }
    var hasNotificationAccess by remember {
        mutableStateOf(NotificationAccessHelper.isNotificationAccessGranted(context))
    }
    var isIgnoringBatteryOptimizations by remember {
        mutableStateOf(BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context))
    }
    var batteryBannerDismissed by rememberSaveable { mutableStateOf(false) }
    val isListenerConnected by NotificationDismissBus.isListenerConnected.collectAsStateWithLifecycle()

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

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("Notification2YNAB") },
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
            NavigationBar {
                MainTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) },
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

                MainTab.RULES -> PlaceholderTabScreen(
                    icon = Icons.Default.Tune,
                    title = "Parsing Rules",
                    description = "Regex and template rules for monitored apps will appear here.",
                    modifier = Modifier.weight(1f),
                )

                MainTab.HISTORY -> PlaceholderTabScreen(
                    icon = Icons.Default.History,
                    title = "Notification History",
                    description = "Recorded notifications and YNAB import results will appear here.",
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

    if (showTestNotificationDialog) {
        TestNotificationDialog(
            viewModel = testNotificationViewModel,
            onDismiss = { showTestNotificationDialog = false },
            onShowSnackbar = showSnackbar,
        )
    }
}

@Composable
private fun PlaceholderTabScreen(
    icon: ImageVector,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(48.dp),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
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
        modifier = Modifier.fillMaxWidth(),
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
        modifier = Modifier.fillMaxWidth(),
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
