# Changelog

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
