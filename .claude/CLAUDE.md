# ClipCascade (personal fork)

Fork of `Sathvik-Rao/ClipCascade` (remote `upstream`), mine is `sim-pez/ClipCascade` (`origin`, public).
Only the Android app is kept: desktop and server folders were removed and **the git history was rewritten**
to drop them (repo size). So `git merge upstream/main` does not work. To take an upstream release, apply
only the mobile diff: `git diff <old-tag> <new-tag> -- ClipCascade_Mobile | git apply` (take the tags from `upstream`).

Never put passwords or personal server details in tracked files: the repo is public.

## My additions (small, mostly new files, to ease porting on new upstream versions)

All in `ClipCascade_Mobile/src/android/app/src/main/java/com/clipcascade/` plus manifest/xml entries:

- `AutoSyncAccessibilityService.kt` (+ `res/xml/auto_sync_accessibility_config.xml`): optional accessibility
  service. After reboot, or if the app process dies, it opens the app and starts sync by itself (via the
  `ACCESSIBILITY_START` event handled in `HeadlessTask.js`), and presses "Allow one-time access" on the system
  log-access dialog (`com.android.systemui` `LogAccessDialogActivity`) only when the dialog is about ClipCascade.
  It checks every 60 s; while sync keeps failing the attempts slow down (2, 5, 15, 30 min). If no log dialog shows,
  it goes back to the home screen after 30 s.
  If sync is on but stuck (does not answer the `echo` ping for 2 checks, or no "✅ Connected" for 10 min while the
  phone has internet) it kills the app process; Android brings the service back and sync restarts. Kills are spaced
  0, 30, 60, 120 min while it stays stuck (counter in SharedPreferences `auto_sync_watchdog`, reset on connect).
  It also asks Android to rebind the OTP notification listener if it got detached.
  The app UI checks for a live service for ~3.5 s after opening and would stop a run started
  in that window, so the headless start is delayed by 10 s.
- `OtpNotificationListener.kt` + `OtpExtractor.kt`: notification-access service. Only for the default SMS app:
  if the SMS contains a one-time code it copies it to the clipboard (marked sensitive) and hands it straight to sync
  (`ClipboardListenerModule.deliverOwnClip`), because a background app cannot read the clipboard back (phone
  locked). Accessibility events do not carry the full notification text, that is why a notification listener is needed.
  Android 15+ hides OTP text from notification listeners: needs the `RECEIVE_SENSITIVE_NOTIFICATIONS` appop (below).
- Android's force stop (Settings) turns accessibility services off; a crash or kill does not.

## Build and install on the phone

- Dependencies: `npm ci` in `ClipCascade_Mobile/src`. `android/gradle.properties` is gitignored: copy
  `gradle.properties.ci` and set `reactNativeArchitectures=arm64-v8a` to build faster.
- Release build needs a keystore. Mine is in `private/` (gitignored): `clipcascade-simone.jks`, alias `simone`,
  password in `private/keystore-password.txt`. Back it up: without it, updates need an uninstall first.
  `cd ClipCascade_Mobile/src/android && ./gradlew assembleRelease -PMYAPP_UPLOAD_STORE_FILE=<jks> -PMYAPP_UPLOAD_KEY_ALIAS=simone -PMYAPP_UPLOAD_STORE_PASSWORD=<pw> -PMYAPP_UPLOAD_KEY_PASSWORD=<pw>`
  → `app/build/outputs/apk/release/app-release.apk`.
- **`scripts/install-android.sh`** does all of the below (build, `install -r`, every grant and service);
  `--no-build` to only install and grant.
- Install over ADB (wireless, phone Pixel 9). A different signature than the official app needs an uninstall first
  (login and permissions are lost). After installing give:
  - `pm grant com.clipcascade android.permission.READ_LOGS` and `...POST_NOTIFICATIONS`
  - `appops set com.clipcascade SYSTEM_ALERT_WINDOW allow`
  - `dumpsys deviceidle whitelist +com.clipcascade`
  - `cmd appops set com.clipcascade RUN_ANY_IN_BACKGROUND allow` and `AUTO_REVOKE_PERMISSIONS_IF_UNUSED ignore`
  - accessibility (sideloaded apps are blocked in the UI): `settings put secure enabled_accessibility_services com.clipcascade/com.clipcascade.AutoSyncAccessibilityService` + `settings put secure accessibility_enabled 1` (keep any services already in the list)
  - notification access: `cmd notification allow_listener com.clipcascade/com.clipcascade.OtpNotificationListener`
  - OTP text not hidden: `cmd appops set com.clipcascade RECEIVE_SENSITIVE_NOTIFICATIONS allow` (survives `install -r`)
  - A reinstall (`adb install -r`) switches these services off again: set them again.
- ADB quirks: `adb shell cmd ...` splits arguments on spaces, quote the whole command (`adb shell "cmd ... 'text'"`).
  `input text` with `!` needs no backslash inside double+single quotes. Phone must be unlocked to test the dialog.

## How to verify

1. `adb reboot`, unlock, no touch: app becomes "Connected" and the log dialog is accepted.
2. Copy on the Mac (`printf x | pbcopy`) → `adb shell dumpsys clipboard` shows a clip from `com.clipcascade`.
3. Lock the phone, get a real OTP by SMS → `pbpaste` on the Mac shows the code (adb test notifications are ignored:
   they do not come from the SMS app).
4. `adb shell am crash com.clipcascade` → sync restarts by itself within about a minute.
5. With the services off, the app behaves like the official one.
