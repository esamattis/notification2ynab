# Notification2YNAB

Android app that listens to payment notifications from selected apps and inserts transactions directly into [YNAB](https://www.ynab.com/) via the YNAB REST API (`https://api.ynab.com/v1`).

## Features

- **Selective app monitoring**: Toggle which installed apps to listen to (includes a preconfigured Google Wallet starter rule).
- **Local notification history**: Records all notifications from monitored apps so you can use real past notifications as live test fixtures when writing rules.
- **Regex & template rules**: Extract amounts and fields with named capture groups (`(?<amount>...)`) and build payee/memo strings using `{{variable}}` templates. Supports Expense and Inflow rules (negative expenses automatically become inflows).
- **Direct YNAB import**: Creates uncleared, unapproved transactions via WorkManager with automatic retries, duplicate suppression, optional notification dismissal, and encrypted on-device token storage.
- **Feedback notifications & custom URLs**: Optional local notifications on import success/failure, with a configurable URL template (e.g. `https://example.com/transactions/{transaction_id}`) to open imported transactions in your preferred web app.
- **Test notifications**: Dry-run rules or send synthetic test notifications through the full pipeline.

## Setup

1. Open **Settings**, create a **Personal Access Token** at `https://app.ynab.com/settings/developer`, paste it in, and tap **Save & Test Connection** to select your plan and sync accounts.
2. Grant **Notification Access** when prompted.
3. Enable your banking/wallet apps in **Apps**.
4. Configure and enable parsing rules in **Rules** (testing them live against recorded notifications).

## Build & Test

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
```


<img width="500" alt="image" src="https://github.com/user-attachments/assets/4334cb85-f165-4803-87cb-992c3c09f58c" />

<img width="500" alt="image" src="https://github.com/user-attachments/assets/315d8d89-9f54-4b60-a062-3bf88d297952" />

<img width="500" alt="image" src="https://github.com/user-attachments/assets/5a474c55-696a-4eaa-a9d2-9543eff69130" />

<img width="500" alt="image" src="https://github.com/user-attachments/assets/6a06685e-f6cb-4044-ac02-08f8196fef27" />
