#!/usr/bin/env bash
# Builds a release APK signed with the real release key, the same key CI uses for
# GitHub releases. The keystore password comes from emsecrets (secret
# ANDROID_KEYSTORE_PASSWORD); the key password is the same.
#
# Usage: scripts/build-release.sh [extra gradle args]
# Env:   ANDROID_KEYSTORE_PATH  keystore file (default: release.keystore in the repo root)
#        ANDROID_KEY_ALIAS      key alias (default: notification2ynab)
set -euo pipefail

cd "$(dirname "$0")/.."

export ANDROID_KEYSTORE_PATH="${ANDROID_KEYSTORE_PATH:-$PWD/release.keystore}"
export ANDROID_KEY_ALIAS="${ANDROID_KEY_ALIAS:-notification2ynab}"

if [ ! -f "$ANDROID_KEYSTORE_PATH" ]; then
    echo "Keystore not found: $ANDROID_KEYSTORE_PATH (set ANDROID_KEYSTORE_PATH)" >&2
    exit 1
fi

emsecrets env ANDROID_KEYSTORE_PASSWORD=ANDROID_KEYSTORE_PASSWORD -- ./gradlew assembleRelease "$@"

apksigner=$(ls -d "${ANDROID_HOME:-$HOME/Android/Sdk}"/build-tools/*/apksigner | sort -V | tail -n 1)
"$apksigner" verify --print-certs app/build/outputs/apk/release/*.apk
ls app/build/outputs/apk/release/*.apk
