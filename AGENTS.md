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

### Signed release builds

`scripts/build-release.sh` builds a release APK signed with the real release key, the same key CI signs GitHub releases with. It reads the keystore password from the emsecrets secret `ANDROID_KEYSTORE_PASSWORD` (the key password is the same) and expects the keystore at `release.keystore` in the repo root, which is git-ignored and must never be committed. Override with `ANDROID_KEYSTORE_PATH` and `ANDROID_KEY_ALIAS`. It prints the signing certificate; the SHA-256 must be `F0:22:9A:64:50:D8:7C:FE:85:08:E9:E4:81:3E:7E:44:B7:44:7D:36:EF:5C:85:95:59:FA:87:44:9D:1A:6A:54`.

```bash
scripts/build-release.sh
```

**Always** run `scripts/build-release.sh` after making changes to the app, and present the built APK to the user as a redoor link: `https://redoor.lab.esamatti.fi/agents/<hostname>/browser<absolute APK path>?view=details`, e.g. `https://redoor.lab.esamatti.fi/agents/devbox/browser/home/esamatti/code/notification2ynab/app/build/outputs/apk/release/notification2ynab-<version>-release.apk?view=details` (`<hostname>` is the output of `hostname`).

Without the signing environment variables, `./gradlew assembleRelease` signs with the local debug key; such APKs are for local testing only and cannot update a released install.

Publishing releases goes through the `make-release` skill, not local builds.
