package fi.esamatti.notification2ynab.ui.rules

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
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
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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

/** Which regex input receives inserted named capture group snippets. */
private enum class RegexTargetField {
    TITLE,
    MESSAGE,
}

/** Which template input receives inserted `{{variable}}` chips. */
private enum class TemplateTargetField {
    PAYEE,
    MEMO,
}

/** Ordered wizard sections inside [RuleEditorSheet]; users can step through or jump directly. */
private enum class RuleEditorStep(val label: String) {
    BASICS("Basics"),
    MATCHING("Matching"),
    TEMPLATES("Templates"),
    YNAB("YNAB"),
    LIVE_TEST("Live Test"),
    RECENT("Recent"),
}

/** Named capture group snippet inserted by the Amount quick-insert button. */
internal const val AMOUNT_CAPTURE_GROUP_SNIPPET =
    """(?<amount>(?:[-−+][ \u00A0\u202F]*)?\d+(?:[ \u00A0\u202F]\d{3})*(?:[.,]\d+)*)"""

/** Named capture group snippet inserted by the Payee quick-insert button. */
internal const val PAYEE_CAPTURE_GROUP_SNIPPET = """(?<payee>.+)"""

/**
 * Inserts [snippet] at the current cursor position in [value], replacing any active selection,
 * and places the cursor immediately after the inserted text.
 */
internal fun insertAtSelection(value: TextFieldValue, snippet: String): TextFieldValue {
    val start = value.selection.min.coerceIn(0, value.text.length)
    val end = value.selection.max.coerceIn(start, value.text.length)
    val updatedText = value.text.substring(0, start) + snippet + value.text.substring(end)
    return TextFieldValue(
        text = updatedText,
        selection = TextRange(start + snippet.length),
    )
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
 * Full-screen editor overlay for creating or editing a parsing rule with inline validation and a
 * real-time Live Test Panel against a custom sample and recent recorded notifications.
 *
 * Rendered directly inside the main activity's edge-to-edge Compose tree (rather than a platform
 * `Dialog`) so it fills the activity window and receives accurate status bar, navigation bar, and
 * IME insets across 3-button and gesture navigation.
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
    var currentStep by remember { mutableStateOf(RuleEditorStep.BASICS) }
    var appDropdownExpanded by remember { mutableStateOf(false) }
    var accountDropdownExpanded by remember { mutableStateOf(false) }
    var activeRegexField by remember { mutableStateOf(RegexTargetField.MESSAGE) }
    var activeTemplateField by remember { mutableStateOf(TemplateTargetField.PAYEE) }
    var validationBannerExpanded by remember { mutableStateOf(false) }

    var titleRegexValue by remember(draft.id) {
        mutableStateOf(TextFieldValue(draft.titleRegex, TextRange(draft.titleRegex.length)))
    }
    if (titleRegexValue.text != draft.titleRegex) {
        titleRegexValue = TextFieldValue(draft.titleRegex, TextRange(draft.titleRegex.length))
    }

    var messageRegexValue by remember(draft.id) {
        mutableStateOf(TextFieldValue(draft.messageRegex, TextRange(draft.messageRegex.length)))
    }
    if (messageRegexValue.text != draft.messageRegex) {
        messageRegexValue = TextFieldValue(draft.messageRegex, TextRange(draft.messageRegex.length))
    }

    fun insertRegexSnippet(snippet: String) {
        when (activeRegexField) {
            RegexTargetField.TITLE -> {
                val updated = insertAtSelection(titleRegexValue, snippet)
                titleRegexValue = updated
                onUpdateDraft { it.copy(titleRegex = updated.text) }
            }
            RegexTargetField.MESSAGE -> {
                val updated = insertAtSelection(messageRegexValue, snippet)
                messageRegexValue = updated
                onUpdateDraft { it.copy(messageRegex = updated.text) }
            }
        }
    }

    // Hoisted per-section scroll states so jumping between wizard sections preserves each position.
    val basicsScrollState = rememberScrollState()
    val matchingScrollState = rememberScrollState()
    val templatesScrollState = rememberScrollState()
    val ynabScrollState = rememberScrollState()
    val liveTestScrollState = rememberScrollState()
    val recentScrollState = rememberScrollState()

    val selectedApp = monitoredApps.firstOrNull { it.packageName == draft.packageName }
    val selectedAppLabel = selectedApp?.appName ?: draft.packageName.ifBlank { "Select app" }
    val selectedAccountLabel = openAccounts.firstOrNull { it.id == draft.ynabAccountId }?.name
        ?: draft.ynabAccountName?.takeIf { it.isNotBlank() }
        ?: "None selected"

    val matchedRecentCount = remember(editorState.recentResults) {
        editorState.recentResults.count { it.matchResult is RuleMatchResult.Matched }
    }
    val steps = RuleEditorStep.entries
    val canSave = !editorState.isSaving && editorState.validationErrors.isEmpty()

    BackHandler(onBack = onDismiss)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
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
                            enabled = canSave,
                        ) {
                            Text(if (editorState.isSaving) "Saving..." else "Save")
                        }
                    },
                )
            },
            bottomBar = {
                WizardBottomBar(
                    currentStep = currentStep,
                    totalSteps = steps.size,
                    validationErrors = editorState.validationErrors,
                    validationExpanded = validationBannerExpanded,
                    onToggleValidationExpanded = {
                        validationBannerExpanded = !validationBannerExpanded
                    },
                    canSave = canSave,
                    isSaving = editorState.isSaving,
                    onBack = {
                        val prev = currentStep.ordinal - 1
                        if (prev >= 0) currentStep = steps[prev]
                    },
                    onNext = {
                        val next = currentStep.ordinal + 1
                        if (next < steps.size) currentStep = steps[next]
                    },
                    onSave = { onSave(draft) },
                )
            },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                PrimaryScrollableTabRow(
                    selectedTabIndex = currentStep.ordinal,
                    edgePadding = 12.dp,
                ) {
                    steps.forEachIndexed { index, step ->
                        val tabTitle = if (step == RuleEditorStep.RECENT && editorState.recentResults.isNotEmpty()) {
                            "${index + 1}. ${step.label} ($matchedRecentCount/${editorState.recentResults.size})"
                        } else {
                            "${index + 1}. ${step.label}"
                        }
                        Tab(
                            selected = currentStep == step,
                            onClick = { currentStep = step },
                            text = { Text(tabTitle, maxLines = 1) },
                        )
                    }
                }

                when (currentStep) {
                    RuleEditorStep.BASICS -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(basicsScrollState)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                // Prominent rule enabled card at top
                Card(
                    onClick = { onUpdateDraft { it.copy(enabled = !it.enabled) } },
                    colors = CardDefaults.cardColors(
                        containerColor = if (draft.enabled) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        contentColor = if (draft.enabled) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = if (draft.enabled) "Rule enabled" else "Rule disabled",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = if (draft.enabled) {
                                    "Live notifications matching this rule will be imported to YNAB."
                                } else {
                                    "Disabled rules are skipped for live imports. Requires a YNAB account to enable."
                                },
                                style = MaterialTheme.typography.bodySmall,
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

                            Spacer(modifier = Modifier.height(16.dp))
                        }
                    }

                    RuleEditorStep.MATCHING -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(matchingScrollState)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "Matching Patterns",
                                style = MaterialTheme.typography.labelLarge,
                            )
                    Text(
                        text = "Any named group (?<name>...) becomes a {{name}} template variable. " +
                            "Names use letters and digits only, starting with a letter (no underscores). " +
                            "Avoid app, title, message and time, which would override the built-ins.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "Tap to insert a capture group into ${if (activeRegexField == RegexTargetField.TITLE) "Title" else "Message"} regex:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        AssistChip(
                            onClick = { insertRegexSnippet(AMOUNT_CAPTURE_GROUP_SNIPPET) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = {
                                Text(
                                    text = "Amount (?<amount>...)",
                                    fontFamily = FontFamily.Monospace,
                                )
                            },
                        )
                        AssistChip(
                            onClick = { insertRegexSnippet(PAYEE_CAPTURE_GROUP_SNIPPET) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = {
                                Text(
                                    text = "Payee (?<payee>...)",
                                    fontFamily = FontFamily.Monospace,
                                )
                            },
                        )
                    }
                    OutlinedTextField(
                        value = titleRegexValue,
                        onValueChange = { value ->
                            titleRegexValue = value
                            onUpdateDraft { it.copy(titleRegex = value.text) }
                        },
                        label = { Text("Title Regex (optional)") },
                        placeholder = { Text("e.g. Payment at (?<payee>.+)") },
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { focusState ->
                                if (focusState.isFocused) {
                                    activeRegexField = RegexTargetField.TITLE
                                }
                            },
                    )
                    OutlinedTextField(
                        value = messageRegexValue,
                        onValueChange = { value ->
                            messageRegexValue = value
                            onUpdateDraft { it.copy(messageRegex = value.text) }
                        },
                        label = { Text("Message Regex (optional)") },
                        // Message regexes are usually long; start the field four lines tall.
                        minLines = 4,
                        placeholder = { Text("e.g. (?<amount>-?\\d+[.,]\\d{2})\\s*€ at (?<payee>.+)") },
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace),
                        supportingText = {
                            Text("Include a (?<amount>...) named group in title or message regex.")
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { focusState ->
                                if (focusState.isFocused) {
                                    activeRegexField = RegexTargetField.MESSAGE
                                }
                            },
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
                            Spacer(modifier = Modifier.height(16.dp))
                        }
                    }

                    RuleEditorStep.TEMPLATES -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(templatesScrollState)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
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
                        placeholder = { Text("e.g. [{{time}}] {{title}}") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { focusState ->
                                if (focusState.isFocused) {
                                    activeTemplateField = TemplateTargetField.MEMO
                                }
                            },
                    )
                            Spacer(modifier = Modifier.height(16.dp))
                        }
                    }

                    RuleEditorStep.YNAB -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(ynabScrollState)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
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
                }

                            Spacer(modifier = Modifier.height(16.dp))
                        }
                    }

                    RuleEditorStep.LIVE_TEST -> {
                        LiveTestStepContent(
                            editorState = editorState,
                            scrollState = liveTestScrollState,
                            onUpdateCustomSample = onUpdateCustomSample,
                        )
                    }

                    RuleEditorStep.RECENT -> {
                        RecentNotificationsStepContent(
                            recentResults = editorState.recentResults,
                            scrollState = recentScrollState,
                            onSelectNotification = { title, message ->
                                onUpdateCustomSample(title, message)
                                currentStep = RuleEditorStep.LIVE_TEST
                            },
                        )
                    }
                }
            }
        }
}

/**
 * Bottom navigation bar for the Rule Editor wizard with an expandable validation error summary
 * and Back / Next / Save controls.
 */
@Composable
private fun WizardBottomBar(
    currentStep: RuleEditorStep,
    totalSteps: Int,
    validationErrors: List<String>,
    validationExpanded: Boolean,
    onToggleValidationExpanded: () -> Unit,
    canSave: Boolean,
    isSaving: Boolean,
    onBack: () -> Unit,
    onNext: () -> Unit,
    onSave: () -> Unit,
) {
    Surface(
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        // The surface extends edge-to-edge behind the navigation bar (and behind the
        // soft keyboard while animating) while the controls are inset above whichever
        // is taller. Chaining navigationBarsPadding() before imePadding() consumes the
        // navigation bar inset so the two do not double-pad when the keyboard is open.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            if (validationErrors.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onToggleValidationExpanded),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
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
                                Icon(
                                    imageVector = Icons.Default.ErrorOutline,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = if (validationErrors.size == 1) {
                                        validationErrors.first()
                                    } else {
                                        "${validationErrors.size} issues to fix before saving"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                imageVector = if (validationExpanded) {
                                    Icons.Default.ExpandMore
                                } else {
                                    Icons.Default.ExpandLess
                                },
                                contentDescription = if (validationExpanded) {
                                    "Collapse validation issues"
                                } else {
                                    "Expand validation issues"
                                },
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        if (validationExpanded) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 120.dp)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                validationErrors.forEach { error ->
                                    Text(
                                        text = "• $error",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                OutlinedButton(
                    onClick = onBack,
                    enabled = currentStep.ordinal > 0,
                ) {
                    Text("Back")
                }

                Text(
                    text = "Step ${currentStep.ordinal + 1} of $totalSteps",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (currentStep.ordinal < totalSteps - 1) {
                    Button(onClick = onNext) {
                        Text("Next")
                    }
                } else {
                    Button(
                        onClick = onSave,
                        enabled = canSave,
                    ) {
                        Text(if (isSaving) "Saving..." else "Save")
                    }
                }
            }
        }
    }
}

/**
 * Scrollable Live Test wizard step containing the custom sample tester, live match output,
 * and a table of available `{{variable}}` values.
 */
@Composable
private fun LiveTestStepContent(
    editorState: RuleEditorState,
    scrollState: ScrollState,
    onUpdateCustomSample: (title: String, message: String) -> Unit,
) {
    val customCapturedKeys = remember(editorState.customSampleResult) {
        when (val result = editorState.customSampleResult) {
            is RuleMatchResult.Matched -> result.captures.keys
            is RuleMatchResult.InvalidMatch -> result.captures.keys
            RuleMatchResult.NoMatch, null -> emptySet()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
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

                TemplateVariablesTable(
                    variables = editorState.customSampleVariables,
                    capturedKeys = customCapturedKeys,
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

/**
 * Scrollable Recent Recorded Notifications wizard step showing live match results and resolved
 * variable tables for historical notifications of the selected app.
 */
@Composable
private fun RecentNotificationsStepContent(
    recentResults: List<NotificationLiveTestResult>,
    scrollState: ScrollState,
    onSelectNotification: (title: String, message: String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Recent Recorded Notifications (${recentResults.size})",
            style = MaterialTheme.typography.labelLarge,
        )
        if (recentResults.isEmpty()) {
            Text(
                text = "No recorded notifications for this app yet. Once notifications arrive (or you send a Test Notification), they will appear here for live testing.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(
                text = "Tap any notification to load it into Live Test.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            recentResults.forEach { item ->
                RecentNotificationTestCard(
                    item = item,
                    onClick = {
                        onSelectNotification(
                            item.notification.title.orEmpty(),
                            item.notification.effectiveMessage(),
                        )
                    },
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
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
            val capturedKeys = when (val result = item.matchResult) {
                is RuleMatchResult.Matched -> result.captures.keys
                is RuleMatchResult.InvalidMatch -> result.captures.keys
                RuleMatchResult.NoMatch -> emptySet()
            }
            TemplateVariablesTable(
                variables = item.variables,
                capturedKeys = capturedKeys,
            )
        }
    }
}

/**
 * Compact two-column table displaying resolved `{{variable}}` names and values for a notification.
 * Variables extracted by regex capture groups ([capturedKeys]) are highlighted so users can
 * distinguish regex captures from built-in notification fields.
 */
@Composable
private fun TemplateVariablesTable(
    variables: Map<String, String>,
    capturedKeys: Set<String>,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Variable",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(0.38f),
                )
                Text(
                    text = "Value",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(0.62f),
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            val entries = variables.entries.toList()
            entries.forEachIndexed { index, (name, value) ->
                val isCaptured = name in capturedKeys
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        text = "{{$name}}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = if (isCaptured) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isCaptured) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.weight(0.38f),
                    )
                    Text(
                        text = value.ifEmpty { "—" },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (value.isEmpty()) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(0.62f),
                    )
                }
                if (index < entries.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                }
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
