# Notification2YNAB — Agent Guidelines

## Project Overview

Android app (`fi.esamatti.notification2ynab`) built with Kotlin, Jetpack Compose (Material 3), Room, WorkManager, OkHttp, and `kotlinx.serialization`. It listens to notifications from user-selected apps, records them locally so they can be used as test fixtures when authoring regex rules, extracts transaction fields using named capture groups and `{{variable}}` templates, and posts transactions directly to the YNAB REST API (`https://api.ynab.com/v1`, see `ynab-api.json`).

## Code Comments & Documentation

- Write concise, relevant KDoc comments (`/** ... */`) on all public/internal classes, interfaces, sealed hierarchies, objects, data classes, enums, DAOs, ViewModels, services, workers, top-level functions, and non-trivial methods.
- Focus comments on **purpose, invariants, contracts, and edge cases** (e.g. sign/milliunits conversion rules, Room cascade behavior, retry semantics, privacy/redaction rules) rather than restating obvious code.
- Keep comments accurate and update them whenever behavior changes.

## Project Conventions

- Keep the app generic: do **not** hardcode external web app URLs or `ynabber2`-specific strings in application code. Custom transaction URLs are configured by the user via URL templates in Settings.
- Store sensitive credentials (YNAB Personal Access Token) encrypted at rest via `SettingsStore` / `EncryptedSettingsStore` and redact tokens from all error messages and logs.
- Created YNAB transactions default to `cleared = "uncleared"` and `approved = false`.
- Signed amount semantics:
  - `EXPENSE` rules negate the parsed amount (positive captured amount -> negative YNAB milliunits; negative captured amount -> positive YNAB milliunits / inflow).
  - `INFLOW` rules preserve the parsed sign (positive -> positive milliunits; negative -> negative milliunits).

## Build & Test Commands

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
```
