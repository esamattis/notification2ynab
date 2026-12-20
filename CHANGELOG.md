# Changelog

## v0.7.1

_2026-12-20_

### Fixes

- Notifications that an app posts again for the same transaction, such as Google Wallet re-posting earlier payments when a new one arrives, are now ignored as duplicates for 24 hours when the amount is the same, even if the merchant name changed or the duplicate window has passed. A changed amount is still imported, and a re-post of a transaction you deleted from YNAB does not bring it back. Turning the duplicate window Off also turns this check off.
- The "Duplicate ignored" notification's web link now opens the original transaction in the right account.

## v0.7.0

_2026-12-16_

### Features

- Restyled the app with a YNAB-inspired dark palette, rounder cards, bolder headings, and app icons in Rules and History.
- History entries and rule editor test cards now group fields into labeled Notification and YNAB transaction sections, show the matched rule name, and include a heading and hint for template variables.
- History cards now have a direct "Open in web app" button when a custom transaction URL template is configured in Settings.
- Added 10m and 15m presets for the duplicate suppression window in Settings and increased the default window for new installs to 5 minutes.

### Fixes

- Rules with "Dismiss notification after import" enabled now also dismiss the source notification when a matching notification is ignored as a duplicate.
- Exact re-deliveries of previously dismissed notifications (same key, content and post time) are now silently ignored instead of being recorded as duplicates, and are re-dismissed if their rule has auto-dismiss enabled.

## v0.6.0

_2026-12-05_

### Features

- Tapping an import notification opens its entry in History. The notification also has "Delete from YNAB" (asks for confirmation) and "Open in web" actions, and the History detail sheet has a matching Delete from YNAB button. Deleted transactions show a new Deleted status.
- Settings has Success, Failure and Duplicate buttons under Notification sounds that open Android's settings for each notification type, so you can give them different sounds.

## v0.5.0

_2026-12-04_

### Features

- The import notification and History now show the category YNAB assigned to the transaction. History search also matches categories. Transactions imported before this update have no category.

## v0.4.0

_2026-12-04_

### Features

- Rule cards show the title and message regexes in small monospace text.
- The app now opens on Rules, which comes before Apps in the bottom bar.
- The Message Regex field in the Rule Editor is four lines tall, so longer patterns are easier to read.

## v0.3.0

_2026-12-04_

### Features

- The Rule Editor is now a step-by-step wizard you can jump around in. It has buttons that insert Amount and Payee capture groups, a short guide to naming capture groups, and tables listing the template variables available in Live Test and recorded notifications. New rules start with the memo template `[{{time}}] {{title}}`.
- Select notifications in History and copy a ready-made prompt for an AI chat to write a rule for them. You can then import the JSON rule it returns from the New Rule menu in Rules.
- Settings shows the app version, build time and commit.

### Fixes

- The Rule Editor's bottom bar no longer hides behind the navigation bar or the keyboard.
- The History search field no longer wraps its placeholder onto several lines.

## v0.2.0

_2026-12-04_

### Features

- Export and import backups from Settings. A backup holds your monitored apps, rules, recorded notifications and settings, so you can reinstall the app without losing them. Your YNAB token is not included, so enter it again after importing into a new install. Importing replaces all data on the device.

### Fixes

- Rules whose regex mentions a named group inside an `(?x)` comment now match instead of failing.
- A second identical payment is no longer dropped as an in-place update when the earlier notification was removed while the app was not listening, such as across a reboot.

## v0.1.0

_2026-12-04_

First release.

### Features

- Listen to notifications from the apps you choose, and keep a local history of them to use as test cases when writing rules.
- Parse amounts and other fields with regex rules using named capture groups, and build payee and memo text with `{{variable}}` templates. Expense rules turn negative amounts into inflows; inflow rules keep the sign.
- Import matched transactions straight into YNAB as uncleared and unapproved, with automatic retries, duplicate suppression, optional dismissal of the source notification, and the Personal Access Token encrypted on the device.
- Optional notifications when an import succeeds or fails, with a configurable URL template for opening the imported transaction.
- A preconfigured Google Wallet app and starter rule, including refunds written with either a hyphen or a Unicode minus sign.
- Rules editor with a live tester against recorded notifications, rule cards that summarize templates and captures, and a Duplicate action for rules.
- Dry-run rules or send synthetic test notifications through the full pipeline.

### Fixes

- Repair garbled characters in notification text that was decoded with the wrong encoding.
- In-place updates of an unchanged notification are ignored, while a repeated notification posted after the previous one was removed, such as a second identical payment, is still recorded.
- Reprocessing a notification that was already imported no longer posts a second YNAB transaction.
