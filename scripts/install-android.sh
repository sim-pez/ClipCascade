#!/usr/bin/env bash
# Build the release APK, install it on the phone over ADB and give back every
# permission and service that a (re)install switches off.
# Usage: scripts/install-android.sh [--no-build]
# Needs private/<keystore>.jks and private/keystore-password.txt (gitignored).
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ANDROID="$ROOT/ClipCascade_Mobile/src/android"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
APK="$ANDROID/app/build/outputs/apk/release/app-release.apk"
PKG=com.clipcascade
A11Y="$PKG/$PKG.AutoSyncAccessibilityService"
LISTENER="$PKG/$PKG.OtpNotificationListener"

if [[ "${1:-}" != "--no-build" ]]; then
  KEYSTORE="${KEYSTORE:-$(ls "$ROOT"/private/*.jks | head -1)}"
  KEY_ALIAS="${KEY_ALIAS:-simone}"
  PASSWORD="$(tr -d '\n' < "$ROOT/private/keystore-password.txt")"
  if [[ ! -f "$ANDROID/gradle.properties" ]]; then
    sed 's/^reactNativeArchitectures=.*/reactNativeArchitectures=arm64-v8a/' \
      "$ANDROID/gradle.properties.ci" > "$ANDROID/gradle.properties"
  fi
  (cd "$ANDROID" && ./gradlew assembleRelease \
    -PMYAPP_UPLOAD_STORE_FILE="$KEYSTORE" -PMYAPP_UPLOAD_KEY_ALIAS="$KEY_ALIAS" \
    -PMYAPP_UPLOAD_STORE_PASSWORD="$PASSWORD" -PMYAPP_UPLOAD_KEY_PASSWORD="$PASSWORD")
fi

adb get-state >/dev/null
adb install -r "$APK"

phone() { adb shell "$@"; }
phone pm grant $PKG android.permission.READ_LOGS
phone pm grant $PKG android.permission.POST_NOTIFICATIONS
phone appops set $PKG SYSTEM_ALERT_WINDOW allow
phone dumpsys deviceidle whitelist +$PKG >/dev/null
phone cmd appops set $PKG RUN_ANY_IN_BACKGROUND allow
phone cmd appops set $PKG AUTO_REVOKE_PERMISSIONS_IF_UNUSED ignore
phone cmd appops set $PKG RECEIVE_SENSITIVE_NOTIFICATIONS allow || true

# Accessibility: keep the services already enabled, add ours once.
current="$(phone settings get secure enabled_accessibility_services | tr -d '\r')"
[[ "$current" == "null" ]] && current=""
if [[ ":$current:" != *":$A11Y:"* ]]; then
  current="${current:+$current:}$A11Y"
fi
phone settings put secure enabled_accessibility_services "$current"
phone settings put secure accessibility_enabled 1

phone cmd notification allow_listener "$LISTENER"

echo "Installed. Open the app once if sync is not running yet."
