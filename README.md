# Notification2YNAB

Android app that listens to payment notifications from selected apps and inserts transactions directly into [YNAB](https://www.ynab.com/) via the YNAB REST API (`https://api.ynab.com/v1`).

**Download:** Get the latest `.apk` from [GitHub Releases](https://github.com/esamattis/notification2ynab/releases).

## Features

- **Selective app monitoring**: Toggle which installed apps to listen to (includes a preconfigured Google Wallet starter rule).
- **Local notification history**: Records all notifications from monitored apps so you can use real past notifications as live test fixtures when writing rules.
- **Regex & template rules**: Extract amounts and fields with named capture groups (`(?<amount>...)`) and build payee/memo strings using `{{variable}}` templates. Supports Expense and Inflow rules (negative expenses automatically become inflows).
- **AI-assisted rule generation**: Select recorded notifications in **History** to copy a self-contained prompt for any AI chat, then import the generated rule JSON directly into the Rule Editor for review and live testing.
- **Direct YNAB import**: Creates uncleared, unapproved transactions in the background with automatic retries, duplicate suppression, optional notification dismissal, and encrypted on-device token storage.
- **Automatic resume after reboots**: Android automatically restarts notification monitoring after you unlock your phone following a reboot, and queued imports resume once the network is available (disabling battery optimization for the app is recommended on phones with aggressive background restrictions).
- **Test notifications**: Dry-run rules or send synthetic test notifications through the full pipeline.

## Setup

1. Open **Settings**, create a **Personal Access Token** at `https://app.ynab.com/settings/developer`, paste it in, and tap **Save & Test Connection** to select your plan and sync accounts.
2. Grant **Notification Access** when prompted.
3. Enable your banking/wallet apps in **Apps**.
4. Configure and enable parsing rules in **Rules** (manually or using [AI-assisted rule generation](#ai-assisted-rule-generation), testing them live against recorded notifications).

## AI-Assisted Rule Generation

You can use any external AI chat (ChatGPT, Claude, Gemini, etc.) to write regex patterns and templates from real recorded notifications — no AI API key or in-app integration required:

1. **Copy an AI prompt from History**: Open **History**, tap the checklist (**Select entries**) button next to the search bar, select one or more notifications (or tap **Select all**), and tap **Copy AI Prompt**. The copied prompt automatically includes:
   - The selected notification samples (app, package name, title, message, and current status)
   - Any existing rules for those apps (so the AI can avoid conflicts and suggest edits or reordering)
   - Your synced open YNAB account names
   - Notification2YNAB's regex, named capture group (`(?<amount>...)`), template (`{{variable}}`), and JSON format instructions
2. **Generate rule JSON**: Paste the prompt into your preferred AI chat. The assistant outputs a minimal JSON object for each rule (each in its own code block if multiple rules are needed).
3. **Import & test in Rules**: Open **Rules**, tap **New Rule** → **Import from AI JSON**, and tap **Paste from Clipboard** (or paste manually — surrounding ```` ```json ```` Markdown code fences are stripped automatically). The Rule Editor opens prefilled without saving so you can inspect the regex, verify the matched YNAB account, and live-test against recorded notifications before saving.

## Build & Test

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
```


## Screenshots

<img width="500" alt="image" src="https://github.com/user-attachments/assets/4334cb85-f165-4803-87cb-992c3c09f58c" />

<img width="500" alt="image" src="https://github.com/user-attachments/assets/315d8d89-9f54-4b60-a062-3bf88d297952" />

<img width="500" alt="image" src="https://github.com/user-attachments/assets/5a474c55-696a-4eaa-a9d2-9543eff69130" />

<img width="500" alt="image" src="https://github.com/user-attachments/assets/6a06685e-f6cb-4044-ac02-08f8196fef27" />
