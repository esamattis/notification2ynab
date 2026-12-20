package fi.esamatti.notification2ynab.domain

import fi.esamatti.notification2ynab.data.db.MonitoredAppEntity
import fi.esamatti.notification2ynab.data.db.ParsingRuleEntity
import fi.esamatti.notification2ynab.data.db.RecordedNotificationEntity
import fi.esamatti.notification2ynab.data.model.AppSettings
import fi.esamatti.notification2ynab.data.model.NotificationPayload
import fi.esamatti.notification2ynab.data.model.NotificationStatus
import fi.esamatti.notification2ynab.data.model.TransactionDirection
import fi.esamatti.notification2ynab.data.settings.SettingsStore
import fi.esamatti.notification2ynab.service.FeedbackNotifier
import fi.esamatti.notification2ynab.worker.ImportScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.ZoneOffset

class NotificationProcessorTest {

    private lateinit var storage: FakeNotificationStorage
    private lateinit var settingsStore: FakeSettingsStore
    private lateinit var scheduler: FakeImportScheduler
    private lateinit var notifier: FakeFeedbackNotifier
    private lateinit var dismissedKeys: MutableList<String>
    private lateinit var processor: NotificationProcessor

    @Before
    fun setUp() {
        storage = FakeNotificationStorage()
        settingsStore = FakeSettingsStore(
            AppSettings(
                ynabApiToken = "test-token",
                ynabPlanId = "plan-1",
                duplicateWindowSeconds = 120,
                feedbackNotificationsEnabled = true,
            ),
        )
        scheduler = FakeImportScheduler()
        notifier = FakeFeedbackNotifier()
        dismissedKeys = mutableListOf()
        processor = NotificationProcessor(
            storage = storage,
            settingsStore = settingsStore,
            importScheduler = scheduler,
            feedbackNotifier = notifier,
            zoneId = ZoneOffset.UTC,
            onDismissNotification = { dismissedKeys += it },
        )
    }

    @Test
    fun ignoresUnmonitoredAndDisabledApps() = runTest {
        val unmonitoredOutcome = processor.processIncomingNotification(
            payload = samplePayload(packageName = "com.unknown.bank"),
            notificationKey = "key-1",
        )
        assertEquals(ProcessOutcome.IgnoredApp, unmonitoredOutcome)
        assertTrue(storage.notifications.isEmpty())
        assertTrue(scheduler.scheduledIds.isEmpty())

        storage.monitoredApps["com.disabled.bank"] = monitoredApp(
            packageName = "com.disabled.bank",
            enabled = false,
        )
        val disabledOutcome = processor.processIncomingNotification(
            payload = samplePayload(packageName = "com.disabled.bank"),
            notificationKey = "key-2",
        )
        assertEquals(ProcessOutcome.IgnoredApp, disabledOutcome)
        assertTrue(storage.notifications.isEmpty())
    }

    @Test
    fun filtersOngoingAndGroupSummaryNotifications() = runTest {
        storage.monitoredApps[BANK_PACKAGE] = monitoredApp(
            packageName = BANK_PACKAGE,
            enabled = true,
            ignoreOngoing = true,
            ignoreGroupSummary = true,
        )

        val ongoingOutcome = processor.processIncomingNotification(
            payload = samplePayload(isOngoing = true),
            notificationKey = "key-ongoing",
        )
        assertEquals(ProcessOutcome.FilteredOut, ongoingOutcome)

        val summaryOutcome = processor.processIncomingNotification(
            payload = samplePayload(isGroupSummary = true),
            notificationKey = "key-summary",
        )
        assertEquals(ProcessOutcome.FilteredOut, summaryOutcome)

        assertTrue(storage.notifications.isEmpty())
        assertTrue(scheduler.scheduledIds.isEmpty())
    }

    @Test
    fun recordsUnmatchedNotificationWithoutScheduling() = runTest {
        storage.monitoredApps[BANK_PACKAGE] = monitoredApp(packageName = BANK_PACKAGE)
        storage.rules += sampleRule(
            id = 1L,
            messageRegex = """Paid (?<amount>[0-9.,]+) EUR at (?<merchant>.+)""",
        )

        val outcome = processor.processIncomingNotification(
            payload = samplePayload(text = "Your monthly statement is ready"),
            notificationKey = "key-unmatched",
        )

        assertTrue(outcome is ProcessOutcome.Unmatched)
        val unmatched = outcome as ProcessOutcome.Unmatched
        val saved = storage.getNotificationById(unmatched.notificationId)!!
        assertEquals(NotificationStatus.UNMATCHED, saved.status)
        assertNull(saved.matchedRuleId)
        assertTrue(scheduler.scheduledIds.isEmpty())
        assertTrue(notifier.failedCalls.isEmpty())
    }

    @Test
    fun matchesRuleUpdatesPendingAndSchedulesImport() = runTest {
        storage.monitoredApps[BANK_PACKAGE] = monitoredApp(packageName = BANK_PACKAGE)
        storage.rules += sampleRule(
            id = 10L,
            name = "Card purchase",
            messageRegex = """Paid (?<amount>[0-9.,]+) EUR at (?<merchant>.+)""",
            payeeTemplate = "{{merchant}}",
            memoTemplate = "{{app}} {{time}}",
            ynabAccountId = "acc-checking",
            ynabAccountName = "Checking",
        )

        val outcome = processor.processIncomingNotification(
            payload = samplePayload(
                text = "Paid 6,70 EUR at Coffee Roasters",
                postTime = 1_700_000_000_000L,
                receivedAt = 1_700_000_001_000L,
            ),
            notificationKey = "key-match",
        )

        assertTrue(outcome is ProcessOutcome.Scheduled)
        val scheduled = outcome as ProcessOutcome.Scheduled
        assertEquals(-6700L, scheduled.transaction.amountMilliunits)
        assertEquals("Coffee Roasters", scheduled.transaction.payeeName)
        assertEquals(listOf(scheduled.notificationId), scheduler.scheduledIds)

        val saved = storage.getNotificationById(scheduled.notificationId)!!
        assertEquals(NotificationStatus.PENDING, saved.status)
        assertEquals(10L, saved.matchedRuleId)
        assertEquals("Card purchase", saved.matchedRuleName)
        assertEquals(-6700L, saved.parsedAmountMilliunits)
        assertEquals("Coffee Roasters", saved.parsedPayee)
        assertEquals("acc-checking", saved.ynabAccountId)
        assertEquals("Checking", saved.ynabAccountName)
        assertNull(saved.errorMessage)
    }

    @Test
    fun suppressesRecentDuplicateAndNotifies() = runTest {
        storage.monitoredApps[BANK_PACKAGE] = monitoredApp(packageName = BANK_PACKAGE)
        storage.rules += sampleRule(
            id = 10L,
            messageRegex = """Paid (?<amount>[0-9.,]+) EUR at (?<merchant>.+)""",
            payeeTemplate = "{{merchant}}",
            ynabAccountId = "acc-checking",
            ynabAccountName = "Checking",
        )

        val originalId = storage.insertNotification(
            RecordedNotificationEntity(
                packageName = BANK_PACKAGE,
                appName = "My Bank",
                title = "Card payment",
                text = "Paid 6,70 EUR at Coffee Roasters",
                bigText = null,
                payloadJson = "{}",
                notificationKey = "key-original",
                postTime = 1_700_000_000_000L,
                receivedAt = 1_700_000_000_000L,
                status = NotificationStatus.IMPORTED,
                matchedRuleId = 10L,
                matchedRuleName = "Card purchase",
                parsedAmountMilliunits = -6700L,
                parsedPayee = "Coffee Roasters",
                ynabAccountId = "acc-checking",
                ynabAccountName = "Checking",
                ynabTransactionId = "ynab-tx-99",
                isTest = false,
            ),
        )

        val outcome = processor.processIncomingNotification(
            payload = samplePayload(
                text = "Paid 6,70 EUR at coffee roasters",
                postTime = 1_700_000_030_000L,
                receivedAt = 1_700_000_030_000L,
            ),
            notificationKey = "key-dup",
        )

        assertTrue(outcome is ProcessOutcome.Duplicate)
        val duplicate = outcome as ProcessOutcome.Duplicate
        assertEquals(originalId, duplicate.duplicateOfId)
        assertTrue(scheduler.scheduledIds.isEmpty())

        val saved = storage.getNotificationById(duplicate.notificationId)!!
        assertEquals(NotificationStatus.DUPLICATE, saved.status)
        assertEquals(originalId, saved.duplicateOfId)
        assertEquals(-6700L, saved.parsedAmountMilliunits)
        assertEquals(1, notifier.duplicateCalls.size)
        assertEquals("ynab-tx-99", notifier.duplicateCalls.single().originalTransactionId)
        assertTrue(dismissedKeys.isEmpty())
    }

    @Test
    fun dismissesSourceNotificationOnDuplicateWhenRuleEnablesDismissAfterImport() = runTest {
        storage.monitoredApps[BANK_PACKAGE] = monitoredApp(packageName = BANK_PACKAGE)
        storage.rules += sampleRule(
            id = 10L,
            messageRegex = """Paid (?<amount>[0-9.,]+) EUR at (?<merchant>.+)""",
            payeeTemplate = "{{merchant}}",
            ynabAccountId = "acc-checking",
            ynabAccountName = "Checking",
            dismissAfterImport = true,
        )

        storage.insertNotification(
            RecordedNotificationEntity(
                packageName = BANK_PACKAGE,
                appName = "My Bank",
                title = "Card payment",
                text = "Paid 6,70 EUR at Coffee Roasters",
                bigText = null,
                payloadJson = "{}",
                notificationKey = "key-original",
                postTime = 1_700_000_000_000L,
                receivedAt = 1_700_000_000_000L,
                status = NotificationStatus.IMPORTED,
                matchedRuleId = 10L,
                matchedRuleName = "Card purchase",
                parsedAmountMilliunits = -6700L,
                parsedPayee = "Coffee Roasters",
                ynabAccountId = "acc-checking",
                ynabAccountName = "Checking",
                ynabTransactionId = "ynab-tx-99",
                isTest = false,
            ),
        )

        val outcome = processor.processIncomingNotification(
            payload = samplePayload(
                text = "Paid 6,70 EUR at Coffee Roasters",
                postTime = 1_700_000_030_000L,
                receivedAt = 1_700_000_030_000L,
            ),
            notificationKey = "key-dup",
        )

        assertTrue(outcome is ProcessOutcome.Duplicate)
        assertEquals(listOf("key-dup"), dismissedKeys)
        assertEquals(1, notifier.duplicateCalls.size)
    }

    @Test
    fun doesNotDismissTestNotificationOnDuplicate() = runTest {
        storage.rules += sampleRule(
            id = 10L,
            messageRegex = """Paid (?<amount>[0-9.,]+) EUR at (?<merchant>.+)""",
            payeeTemplate = "{{merchant}}",
            ynabAccountId = "acc-checking",
            ynabAccountName = "Checking",
            dismissAfterImport = true,
        )
        storage.insertNotification(
            RecordedNotificationEntity(
                packageName = BANK_PACKAGE,
                appName = "My Bank",
                title = "Card payment",
                text = "Paid 6,70 EUR at Coffee Roasters",
                bigText = null,
                payloadJson = "{}",
                notificationKey = "key-original",
                postTime = 1_700_000_000_000L,
                receivedAt = 1_700_000_000_000L,
                status = NotificationStatus.IMPORTED,
                matchedRuleId = 10L,
                parsedAmountMilliunits = -6700L,
                parsedPayee = "Coffee Roasters",
                ynabAccountId = "acc-checking",
                isTest = false,
            ),
        )

        val outcome = processor.processIncomingNotification(
            payload = samplePayload(
                text = "Paid 6,70 EUR at Coffee Roasters",
                postTime = 1_700_000_030_000L,
                receivedAt = 1_700_000_030_000L,
            ),
            notificationKey = "key-test-dup",
            isTest = true,
        )

        assertTrue(outcome is ProcessOutcome.Duplicate)
        assertTrue(dismissedKeys.isEmpty())
    }

    @Test
    fun silentlyIgnoresUnchangedInPlaceNotificationUpdate() = runTest {
        storage.monitoredApps[BANK_PACKAGE] = monitoredApp(packageName = BANK_PACKAGE)
        storage.rules += sampleRule(
            id = 10L,
            messageRegex = """Paid (?<amount>[0-9.,]+) EUR at (?<merchant>.+)""",
            payeeTemplate = "{{merchant}}",
            ynabAccountId = "acc-checking",
            ynabAccountName = "Checking",
        )

        val firstOutcome = processor.processIncomingNotification(
            payload = samplePayload(
                title = "Card payment",
                text = "Paid 2,35 EUR at K-Market",
                postTime = 1_700_000_000_000L,
                receivedAt = 1_700_000_000_000L,
            ),
            notificationKey = "0|$BANK_PACKAGE|42|null|10001",
        )
        assertTrue(firstOutcome is ProcessOutcome.Scheduled)

        val updateOutcome = processor.processIncomingNotification(
            payload = samplePayload(
                title = "Card payment",
                text = "Paid 2,35 EUR at K-Market",
                postTime = 1_700_000_005_000L,
                receivedAt = 1_700_000_005_000L,
            ),
            notificationKey = "0|$BANK_PACKAGE|42|null|10001",
        )

        assertEquals(ProcessOutcome.FilteredOut, updateOutcome)
        assertEquals(1, storage.notifications.size)
        assertEquals(1, scheduler.scheduledIds.size)
        assertTrue(notifier.duplicateCalls.isEmpty())
    }

    @Test
    fun processesInPlaceNotificationUpdateWhenContentChanges() = runTest {
        storage.monitoredApps[BANK_PACKAGE] = monitoredApp(packageName = BANK_PACKAGE)
        storage.rules += sampleRule(
            id = 10L,
            messageRegex = """Paid (?<amount>[0-9.,]+) EUR at (?<merchant>.+)""",
            payeeTemplate = "{{merchant}}",
            ynabAccountId = "acc-checking",
            ynabAccountName = "Checking",
        )

        val firstOutcome = processor.processIncomingNotification(
            payload = samplePayload(
                title = "Card payment",
                text = "Paid 2,35 EUR at K-Market",
                postTime = 1_700_000_000_000L,
                receivedAt = 1_700_000_000_000L,
            ),
            notificationKey = "0|$BANK_PACKAGE|1|null|10001",
        )
        assertTrue(firstOutcome is ProcessOutcome.Scheduled)

        val changedOutcome = processor.processIncomingNotification(
            payload = samplePayload(
                title = "Card payment",
                text = "Paid 4,50 EUR at K-Market",
                postTime = 1_700_000_010_000L,
                receivedAt = 1_700_000_010_000L,
            ),
            notificationKey = "0|$BANK_PACKAGE|1|null|10001",
        )

        assertTrue(changedOutcome is ProcessOutcome.Scheduled)
        assertEquals(2, storage.notifications.size)
        assertEquals(2, scheduler.scheduledIds.size)
        assertTrue(notifier.duplicateCalls.isEmpty())
    }

    @Test
    fun marksInvalidMatchAsFailedAndNotifies() = runTest {
        storage.monitoredApps[BANK_PACKAGE] = monitoredApp(packageName = BANK_PACKAGE)
        storage.rules += sampleRule(
            id = 20L,
            name = "Broken amount rule",
            messageRegex = """Paid (?<amount>\S+) EUR at (?<merchant>.+)""",
            payeeTemplate = "{{merchant}}",
            ynabAccountId = "acc-checking",
            ynabAccountName = "Checking",
        )

        val outcome = processor.processIncomingNotification(
            payload = samplePayload(text = "Paid N/A EUR at Coffee Roasters"),
            notificationKey = "key-invalid",
        )

        assertTrue(outcome is ProcessOutcome.InvalidMatch)
        val invalid = outcome as ProcessOutcome.InvalidMatch
        assertTrue(invalid.reason.contains("Could not parse amount"))
        assertTrue(scheduler.scheduledIds.isEmpty())

        val saved = storage.getNotificationById(invalid.notificationId)!!
        assertEquals(NotificationStatus.FAILED, saved.status)
        assertEquals(20L, saved.matchedRuleId)
        assertEquals("Broken amount rule", saved.matchedRuleName)
        assertEquals(invalid.reason, saved.errorMessage)
        assertEquals(1, notifier.failedCalls.size)
    }

    @Test
    fun syntheticTestNotificationBypassesMonitoredAppAndFilters() = runTest {
        // Note: BANK_PACKAGE is intentionally NOT in storage.monitoredApps.
        storage.rules += sampleRule(
            id = 30L,
            messageRegex = """Paid (?<amount>[0-9.,]+) EUR at (?<merchant>.+)""",
            payeeTemplate = "{{merchant}}",
            ynabAccountId = "acc-checking",
            ynabAccountName = "Checking",
        )

        val outcome = processor.processIncomingNotification(
            payload = samplePayload(
                text = "Paid 12.50 EUR at Test Bakery",
                isOngoing = true,
                isGroupSummary = true,
            ),
            notificationKey = null,
            isTest = true,
        )

        assertTrue(outcome is ProcessOutcome.Scheduled)
        val scheduled = outcome as ProcessOutcome.Scheduled
        val saved = storage.getNotificationById(scheduled.notificationId)!!
        assertTrue(saved.isTest)
        assertEquals(NotificationStatus.PENDING, saved.status)
        assertEquals(-12500L, saved.parsedAmountMilliunits)
        assertEquals(listOf(scheduled.notificationId), scheduler.scheduledIds)
    }

    @Test
    fun recordsRepostOfRemovedKeyWithUnchangedContentAndNewPostTime() = runTest {
        storage.monitoredApps[BANK_PACKAGE] = monitoredApp(packageName = BANK_PACKAGE)
        val key = "0|$BANK_PACKAGE|42|null|10001"
        val firstPayload = samplePayload(
            title = "Card payment",
            text = "Paid 2,35 EUR at K-Market",
            postTime = 1_700_000_000_000L,
            receivedAt = 1_700_000_000_000L,
        )
        val secondPayload = samplePayload(
            title = "Card payment",
            text = "Paid 2,35 EUR at K-Market",
            postTime = 1_700_000_060_000L,
            receivedAt = 1_700_000_060_000L,
        )

        processor.processIncomingNotification(payload = firstPayload, notificationKey = key)
        val repostOutcome = processor.processIncomingNotification(
            payload = secondPayload,
            notificationKey = key,
            suppressUnchangedUpdate = false,
        )

        assertTrue(repostOutcome != ProcessOutcome.FilteredOut)
        assertEquals(2, storage.notifications.size)
    }

    @Test
    fun filtersExactRedeliveryOfRemovedKeyWithSamePostTimeAndRedismissesWhenImported() = runTest {
        storage.monitoredApps[BANK_PACKAGE] = monitoredApp(packageName = BANK_PACKAGE)
        storage.rules += sampleRule(
            id = 10L,
            messageRegex = """Paid (?<amount>[0-9.,]+) EUR at (?<merchant>.+)""",
            payeeTemplate = "{{merchant}}",
            ynabAccountId = "acc-checking",
            ynabAccountName = "Checking",
            dismissAfterImport = true,
        )
        val key = "0|$BANK_PACKAGE|42|null|10001"
        storage.insertNotification(
            RecordedNotificationEntity(
                packageName = BANK_PACKAGE,
                appName = "My Bank",
                title = "Card payment",
                text = "Paid 2,35 EUR at K-Market",
                bigText = null,
                payloadJson = "{}",
                notificationKey = key,
                postTime = 1_700_000_000_000L,
                receivedAt = 1_700_000_000_000L,
                status = NotificationStatus.IMPORTED,
                matchedRuleId = 10L,
                parsedAmountMilliunits = -2350L,
                parsedPayee = "K-Market",
                ynabAccountId = "acc-checking",
                ynabTransactionId = "ynab-tx-1",
                isTest = false,
            ),
        )

        val redeliveryOutcome = processor.processIncomingNotification(
            payload = samplePayload(
                title = "Card payment",
                text = "Paid 2,35 EUR at K-Market",
                postTime = 1_700_000_000_000L,
                receivedAt = 1_700_000_300_000L,
            ),
            notificationKey = key,
            suppressUnchangedUpdate = false,
        )

        assertEquals(ProcessOutcome.FilteredOut, redeliveryOutcome)
        assertEquals(1, storage.notifications.size)
        assertTrue(scheduler.scheduledIds.isEmpty())
        assertTrue(notifier.duplicateCalls.isEmpty())
        assertEquals(listOf(key), dismissedKeys)
    }

    @Test
    fun exactRedeliveryDoesNotDismissWhenPriorNotificationIsStillPending() = runTest {
        storage.monitoredApps[BANK_PACKAGE] = monitoredApp(packageName = BANK_PACKAGE)
        storage.rules += sampleRule(
            id = 10L,
            messageRegex = """Paid (?<amount>[0-9.,]+) EUR at (?<merchant>.+)""",
            payeeTemplate = "{{merchant}}",
            ynabAccountId = "acc-checking",
            ynabAccountName = "Checking",
            dismissAfterImport = true,
        )
        val key = "0|$BANK_PACKAGE|42|null|10001"
        val payload = samplePayload(
            title = "Card payment",
            text = "Paid 2,35 EUR at K-Market",
            postTime = 1_700_000_000_000L,
            receivedAt = 1_700_000_000_000L,
        )

        val first = processor.processIncomingNotification(payload = payload, notificationKey = key)
        assertTrue(first is ProcessOutcome.Scheduled)

        val redelivery = processor.processIncomingNotification(
            payload = payload.copy(receivedAt = 1_700_000_010_000L),
            notificationKey = key,
            suppressUnchangedUpdate = false,
        )

        assertEquals(ProcessOutcome.FilteredOut, redelivery)
        assertTrue(dismissedKeys.isEmpty())
    }

    @Test
    fun reprocessNotificationDoesNotRequeueImportedRow() = runTest {
        val id = storage.insertNotification(
            RecordedNotificationEntity(
                packageName = BANK_PACKAGE,
                appName = "My Bank",
                title = "Card payment",
                text = "Paid 15.00 EUR at Grocery Store",
                bigText = null,
                payloadJson = "{}",
                notificationKey = "key-imported",
                postTime = 1_700_000_000_000L,
                receivedAt = 1_700_000_000_000L,
                status = NotificationStatus.IMPORTED,
                parsedAmountMilliunits = -15000L,
                parsedPayee = "Grocery Store",
                ynabAccountId = "acc-checking",
                ynabTransactionId = "ynab-existing",
                isTest = false,
            ),
        )
        storage.rules += sampleRule(
            id = 41L,
            messageRegex = """Paid (?<amount>[0-9.,]+) EUR at (?<merchant>.+)""",
            payeeTemplate = "{{merchant}}",
            ynabAccountId = "acc-checking",
            ynabAccountName = "Checking",
        )

        assertEquals(ProcessOutcome.AlreadyImported(id), processor.reprocessNotification(id))
        assertTrue(scheduler.scheduledIds.isEmpty())
        assertEquals(NotificationStatus.IMPORTED, storage.getNotificationById(id)!!.status)
    }

    @Test
    fun reprocessNotificationMatchesNewlyAddedRuleAndSkipsDuplicateCheck() = runTest {
        storage.monitoredApps[BANK_PACKAGE] = monitoredApp(packageName = BANK_PACKAGE)

        val initialOutcome = processor.processIncomingNotification(
            payload = samplePayload(
                text = "Paid 15.00 EUR at Grocery Store",
                receivedAt = 1_700_000_010_000L,
            ),
            notificationKey = "key-reprocess",
        )
        val notificationId = (initialOutcome as ProcessOutcome.Unmatched).notificationId

        // Seed an identical recent imported transaction to verify manual reprocess skips duplicate check.
        storage.insertNotification(
            RecordedNotificationEntity(
                packageName = BANK_PACKAGE,
                appName = "My Bank",
                title = "Card payment",
                text = "Paid 15.00 EUR at Grocery Store",
                bigText = null,
                payloadJson = "{}",
                notificationKey = "key-existing",
                postTime = 1_700_000_000_000L,
                receivedAt = 1_700_000_000_000L,
                status = NotificationStatus.IMPORTED,
                parsedAmountMilliunits = -15000L,
                parsedPayee = "Grocery Store",
                ynabAccountId = "acc-checking",
                ynabTransactionId = "ynab-existing",
                isTest = false,
            ),
        )

        storage.rules += sampleRule(
            id = 40L,
            messageRegex = """Paid (?<amount>[0-9.,]+) EUR at (?<merchant>.+)""",
            payeeTemplate = "{{merchant}}",
            ynabAccountId = "acc-checking",
            ynabAccountName = "Checking",
        )

        val reprocessOutcome = processor.reprocessNotification(notificationId)
        assertTrue(reprocessOutcome is ProcessOutcome.Scheduled)
        assertEquals(listOf(notificationId), scheduler.scheduledIds)

        val updated = storage.getNotificationById(notificationId)!!
        assertEquals(NotificationStatus.PENDING, updated.status)
        assertEquals(40L, updated.matchedRuleId)
        assertNull(updated.duplicateOfId)
        assertNull(updated.errorMessage)
    }

    @Test
    fun suppressesRepostUnderSameKeyWithNewPostTimeAndRenamedPayee() = runTest {
        setUpKeyRepeatRule(dismissAfterImport = true)
        val originalId = insertImportedKeyRow(key = WALLET_KEY, payee = "Titityy", receivedAt = T0)

        val outcome = processor.processIncomingNotification(
            payload = samplePayload(
                text = "Paid 39,99 EUR at Lankakauppa Titityy",
                postTime = T0 + 50 * MINUTE,
                receivedAt = T0 + 50 * MINUTE,
            ),
            notificationKey = WALLET_KEY,
            suppressUnchangedUpdate = false,
        )

        assertTrue(outcome is ProcessOutcome.Duplicate)
        outcome as ProcessOutcome.Duplicate
        assertEquals(originalId, outcome.duplicateOfId)
        val saved = storage.getNotificationById(outcome.notificationId)!!
        assertEquals(NotificationStatus.DUPLICATE, saved.status)
        assertEquals(originalId, saved.duplicateOfId)
        assertTrue(scheduler.scheduledIds.isEmpty())
        assertEquals(listOf(WALLET_KEY), dismissedKeys)
        assertEquals("ynab-tx-original", notifier.duplicateCalls.single().originalTransactionId)
    }

    @Test
    fun repeatedRepostUnderSameKeyPointsAtOriginalImport() = runTest {
        setUpKeyRepeatRule()
        val originalId = insertImportedKeyRow(key = WALLET_KEY, payee = "Titityy", receivedAt = T0)

        val first = processor.processIncomingNotification(
            payload = samplePayload(
                text = "Paid 39,99 EUR at Titityy",
                postTime = T0 + 40 * MINUTE,
                receivedAt = T0 + 40 * MINUTE,
            ),
            notificationKey = WALLET_KEY,
            suppressUnchangedUpdate = false,
        )
        val second = processor.processIncomingNotification(
            payload = samplePayload(
                text = "Paid 39,99 EUR at Titityy",
                postTime = T0 + 45 * MINUTE,
                receivedAt = T0 + 45 * MINUTE,
            ),
            notificationKey = WALLET_KEY,
            suppressUnchangedUpdate = false,
        )

        assertEquals(originalId, (first as ProcessOutcome.Duplicate).duplicateOfId)
        assertEquals(originalId, (second as ProcessOutcome.Duplicate).duplicateOfId)
        assertEquals(
            listOf("ynab-tx-original", "ynab-tx-original"),
            notifier.duplicateCalls.map { it.originalTransactionId },
        )
    }

    @Test
    fun importsRepostUnderSameKeyWhenAmountDiffers() = runTest {
        setUpKeyRepeatRule()
        insertImportedKeyRow(key = WALLET_KEY, payee = "Titityy", receivedAt = T0)

        val outcome = processor.processIncomingNotification(
            payload = samplePayload(
                text = "Paid 42,00 EUR at Titityy",
                postTime = T0 + 30 * MINUTE,
                receivedAt = T0 + 30 * MINUTE,
            ),
            notificationKey = WALLET_KEY,
            suppressUnchangedUpdate = false,
        )

        assertTrue(outcome is ProcessOutcome.Scheduled)
    }

    @Test
    fun importsSameKeyAgainAfterKeyRepeatWindow() = runTest {
        setUpKeyRepeatRule()
        insertImportedKeyRow(key = WALLET_KEY, payee = "Titityy", receivedAt = T0)

        val outcome = processor.processIncomingNotification(
            payload = samplePayload(
                text = "Paid 39,99 EUR at Titityy",
                postTime = T0 + NotificationProcessor.KEY_REPEAT_WINDOW_MILLIS + MINUTE,
                receivedAt = T0 + NotificationProcessor.KEY_REPEAT_WINDOW_MILLIS + MINUTE,
            ),
            notificationKey = WALLET_KEY,
            suppressUnchangedUpdate = false,
        )

        assertTrue(outcome is ProcessOutcome.Scheduled)
    }

    @Test
    fun importsSameAmountUnderDifferentKeyOutsideDuplicateWindow() = runTest {
        setUpKeyRepeatRule()
        insertImportedKeyRow(key = WALLET_KEY, payee = "Titityy", receivedAt = T0)

        val outcome = processor.processIncomingNotification(
            payload = samplePayload(
                text = "Paid 39,99 EUR at Titityy",
                postTime = T0 + 30 * MINUTE,
                receivedAt = T0 + 30 * MINUTE,
            ),
            notificationKey = "0|$BANK_PACKAGE|1001|999|10370",
            suppressUnchangedUpdate = false,
        )

        assertTrue(outcome is ProcessOutcome.Scheduled)
    }

    @Test
    fun suppressesRepostOfDeletedImportWithoutLinkingDeletedTransaction() = runTest {
        setUpKeyRepeatRule()
        val originalId = insertImportedKeyRow(
            key = WALLET_KEY,
            payee = "Titityy",
            receivedAt = T0,
            status = NotificationStatus.DELETED,
        )

        val outcome = processor.processIncomingNotification(
            payload = samplePayload(
                text = "Paid 39,99 EUR at Titityy",
                postTime = T0 + 10 * MINUTE,
                receivedAt = T0 + 10 * MINUTE,
            ),
            notificationKey = WALLET_KEY,
            suppressUnchangedUpdate = false,
        )

        assertEquals(originalId, (outcome as ProcessOutcome.Duplicate).duplicateOfId)
        assertEquals(null, notifier.duplicateCalls.single().originalTransactionId)
    }

    @Test
    fun keyRepeatCheckIsSkippedWhenDuplicateDetectionIsOff() = runTest {
        settingsStore.update { it.copy(duplicateWindowSeconds = 0) }
        setUpKeyRepeatRule()
        insertImportedKeyRow(key = WALLET_KEY, payee = "Titityy", receivedAt = T0)

        val outcome = processor.processIncomingNotification(
            payload = samplePayload(
                text = "Paid 39,99 EUR at Titityy",
                postTime = T0 + 10 * MINUTE,
                receivedAt = T0 + 10 * MINUTE,
            ),
            notificationKey = WALLET_KEY,
            suppressUnchangedUpdate = false,
        )

        assertTrue(outcome is ProcessOutcome.Scheduled)
    }

    private fun setUpKeyRepeatRule(dismissAfterImport: Boolean = false) {
        storage.monitoredApps[BANK_PACKAGE] = monitoredApp(packageName = BANK_PACKAGE)
        storage.rules += sampleRule(
            id = 10L,
            messageRegex = """Paid (?<amount>[0-9.,]+) EUR at (?<merchant>.+)""",
            payeeTemplate = "{{merchant}}",
            ynabAccountId = "acc-checking",
            ynabAccountName = "Checking",
            dismissAfterImport = dismissAfterImport,
        )
    }

    private suspend fun insertImportedKeyRow(
        key: String,
        payee: String,
        receivedAt: Long,
        status: NotificationStatus = NotificationStatus.IMPORTED,
    ): Long = storage.insertNotification(
        RecordedNotificationEntity(
            packageName = BANK_PACKAGE,
            appName = "My Bank",
            title = "Card payment",
            text = "Paid 39,99 EUR at $payee",
            bigText = null,
            payloadJson = "{}",
            notificationKey = key,
            postTime = receivedAt,
            receivedAt = receivedAt,
            status = status,
            matchedRuleId = 10L,
            matchedRuleName = "Rule 10",
            parsedAmountMilliunits = -39990L,
            parsedPayee = payee,
            ynabAccountId = "acc-checking",
            ynabAccountName = "Checking",
            ynabTransactionId = "ynab-tx-original",
            isTest = false,
        ),
    )

    private fun monitoredApp(
        packageName: String,
        enabled: Boolean = true,
        ignoreOngoing: Boolean = true,
        ignoreGroupSummary: Boolean = true,
    ) = MonitoredAppEntity(
        packageName = packageName,
        appName = "My Bank",
        enabled = enabled,
        ignoreOngoing = ignoreOngoing,
        ignoreGroupSummary = ignoreGroupSummary,
        updatedAt = 1_700_000_000_000L,
    )

    private fun sampleRule(
        id: Long,
        packageName: String = BANK_PACKAGE,
        name: String = "Rule $id",
        enabled: Boolean = true,
        priority: Int = 0,
        titleRegex: String? = null,
        messageRegex: String? = null,
        payeeTemplate: String = "{{merchant}}",
        memoTemplate: String = "",
        ynabAccountId: String? = "acc-1",
        ynabAccountName: String? = "Checking",
        dismissAfterImport: Boolean = false,
    ) = ParsingRuleEntity(
        id = id,
        packageName = packageName,
        name = name,
        enabled = enabled,
        priority = priority,
        titleRegex = titleRegex,
        messageRegex = messageRegex,
        ignoreCase = true,
        direction = TransactionDirection.EXPENSE,
        payeeTemplate = payeeTemplate,
        memoTemplate = memoTemplate,
        ynabAccountId = ynabAccountId,
        ynabAccountName = ynabAccountName,
        dismissAfterImport = dismissAfterImport,
        createdAt = 1_700_000_000_000L,
        updatedAt = 1_700_000_000_000L,
    )

    private fun samplePayload(
        packageName: String = BANK_PACKAGE,
        title: String? = "Card payment",
        text: String? = "Paid 6,70 EUR at Coffee Roasters",
        isOngoing: Boolean = false,
        isGroupSummary: Boolean = false,
        postTime: Long = 1_700_000_000_000L,
        receivedAt: Long = 1_700_000_000_000L,
    ) = NotificationPayload(
        packageName = packageName,
        appName = "My Bank",
        title = title,
        text = text,
        isOngoing = isOngoing,
        isGroupSummary = isGroupSummary,
        postTime = postTime,
        receivedAt = receivedAt,
    )

    private class FakeNotificationStorage : NotificationStorage {
        val monitoredApps = linkedMapOf<String, MonitoredAppEntity>()
        val rules = mutableListOf<ParsingRuleEntity>()
        val notifications = linkedMapOf<Long, RecordedNotificationEntity>()
        private var nextId = 1L

        override suspend fun getMonitoredApp(packageName: String): MonitoredAppEntity? =
            monitoredApps[packageName]

        override suspend fun getEnabledRulesForPackage(packageName: String): List<ParsingRuleEntity> =
            rules.filter { it.packageName == packageName && it.enabled }
                .sortedWith(compareBy({ it.priority }, { it.id }))

        override suspend fun getRuleById(id: Long): ParsingRuleEntity? =
            rules.firstOrNull { it.id == id }

        override suspend fun getNotificationById(id: Long): RecordedNotificationEntity? =
            notifications[id]

        override suspend fun findLatestByNotificationKey(notificationKey: String): RecordedNotificationEntity? =
            notifications.values
                .filter { !it.isTest && it.notificationKey == notificationKey }
                .maxWithOrNull(compareBy({ it.receivedAt }, { it.id }))

        override suspend fun insertNotification(entity: RecordedNotificationEntity): Long {
            val id = nextId++
            notifications[id] = entity.copy(id = id)
            return id
        }

        override suspend fun updateNotification(entity: RecordedNotificationEntity) {
            notifications[entity.id] = entity
        }

        override suspend fun findRecentDuplicate(
            accountId: String,
            amountMilliunits: Long,
            payee: String,
            sinceTimestamp: Long,
            excludeId: Long,
        ): RecordedNotificationEntity? =
            notifications.values
                .filter {
                    !it.isTest &&
                        it.status in setOf(
                            NotificationStatus.IMPORTED,
                            NotificationStatus.PENDING,
                            NotificationStatus.RETRYING,
                        ) &&
                        it.ynabAccountId == accountId &&
                        it.parsedAmountMilliunits == amountMilliunits &&
                        it.parsedPayee.orEmpty().equals(payee, ignoreCase = true) &&
                        it.receivedAt >= sinceTimestamp &&
                        it.id != excludeId
                }
                .maxWithOrNull(compareBy({ it.receivedAt }, { it.id }))

        override suspend fun findRecentByNotificationKey(
            notificationKey: String,
            amountMilliunits: Long,
            sinceTimestamp: Long,
            excludeId: Long,
        ): RecordedNotificationEntity? =
            notifications.values
                .filter {
                    !it.isTest &&
                        it.notificationKey == notificationKey &&
                        it.status in setOf(
                            NotificationStatus.IMPORTED,
                            NotificationStatus.PENDING,
                            NotificationStatus.RETRYING,
                            NotificationStatus.DUPLICATE,
                            NotificationStatus.DELETED,
                        ) &&
                        it.parsedAmountMilliunits == amountMilliunits &&
                        it.receivedAt >= sinceTimestamp &&
                        it.id != excludeId
                }
                .maxWithOrNull(compareBy({ it.receivedAt }, { it.id }))
    }

    private class FakeSettingsStore(initial: AppSettings) : SettingsStore {
        private val state = MutableStateFlow(initial)
        override val settings: StateFlow<AppSettings> = state
        override fun update(transform: (AppSettings) -> AppSettings) {
            state.value = transform(state.value)
        }
    }

    private class FakeImportScheduler : ImportScheduler {
        val scheduledIds = mutableListOf<Long>()
        var retryAllCount = 0

        override fun scheduleImport(notificationId: Long) {
            scheduledIds += notificationId
        }

        override fun retryAllPending() {
            retryAllCount++
        }
    }

    private class FakeFeedbackNotifier : FeedbackNotifier {
        data class FailedCall(val appName: String, val title: String?, val errorMessage: String)
        data class DuplicateCall(
            val payee: String,
            val amountMilliunits: Long,
            val originalTransactionId: String?,
            val accountId: String?,
            val planId: String?,
        )

        val failedCalls = mutableListOf<FailedCall>()
        val duplicateCalls = mutableListOf<DuplicateCall>()

        override fun notifyImported(
            notificationId: Long,
            payee: String,
            amountMilliunits: Long,
            accountName: String?,
            transactionId: String,
            categoryName: String?,
            accountId: String?,
            planId: String?,
        ) = Unit

        override fun notifyFailed(appName: String, title: String?, errorMessage: String) {
            failedCalls += FailedCall(appName, title, errorMessage)
        }

        override fun notifyDuplicate(
            notificationId: Long,
            payee: String,
            amountMilliunits: Long,
            originalTransactionId: String?,
            accountId: String?,
            planId: String?,
        ) {
            duplicateCalls += DuplicateCall(
                payee = payee,
                amountMilliunits = amountMilliunits,
                originalTransactionId = originalTransactionId,
                accountId = accountId,
                planId = planId,
            )
        }

        override fun cancelImportNotification(notificationId: Long) = Unit

        override fun sendTestFeedbackNotification(customUrlTemplate: String): Boolean = true
    }

    companion object {
        private const val BANK_PACKAGE = "fi.example.bank"
        private const val WALLET_KEY = "0|$BANK_PACKAGE|1001|1393011354|10370"
        private const val T0 = 1_700_000_000_000L
        private const val MINUTE = 60_000L
    }
}
