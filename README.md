# Usage Reminder

A standalone Android app that watches your OpenAI Codex usage limits and notifies you the moment your **5-hour** or **weekly** limit resets.

Built with Kotlin + Jetpack Compose, dark themed, and designed to run entirely on-device.

## Features

- **ChatGPT Codex sign-in** using OpenAI's OAuth device-code flow (no loopback server, no password shared with the app).
- **Live limit dashboard** with ring gauges for the 5-hour and weekly windows: percent used, status (Available / Near limit / Limit reached), countdown to reset, and exact reset time.
- **Reset notifications** — high-priority alerts when a window rolls over, with optional "only alert when the limit was hit" mode.
- **Reliable background tracking** — WorkManager periodic sync every 15 minutes plus exact `AlarmManager` alarms at each reset time, re-scheduled after reboot, app update, and clock/timezone changes.
- **Encrypted credentials** — tokens are encrypted with an AES/GCM key held in the Android Keystore; app backups are disabled.
- **Settings** — per-window reminder toggles, "only when limit was hit" mode, inverse display mode (free instead of used), test notification, and sign out.
- **Home-screen widgets** — one configurable widget for the 5-hour limit, weekly limit, or both, with the next reset time. Resize it to switch between wide cards and compact rings.
- **Manual in-app updates** — Settings → Check for updates fetches the latest signed APK from GitHub Releases. Updates install over the existing app, so you stay signed in and keep your settings and widgets.
- **Extensible core** — parsing and state tracking are separated from the UI, so additional providers can be added later.

## Screens

1. **Welcome** — sign in with ChatGPT.
2. **Sign in** — shows a monospace device code, copy button, and a button that opens `auth.openai.com/codex/device`; polls until approved.
3. **Home** — plan and account email, permission prompts (notifications and exact alarms), usage cards, reset credits, last-updated time, manual refresh.
4. **Settings** — reminder preferences, inverse display mode, manual **Check for updates**, test notification, account info, sign out.

## Home-screen widgets

Add **Usage Reminder** from the launcher's widget picker. Each widget is configured in-app:

- **Limit shown** — 5-hour, weekly, or both.
- **Square ring center** (single-limit widgets) — the reset clock (e.g. `6:02 AM`) or the usage percentage. Either way the footer carries the other value.

The widget adapts to its size and aspect ratio:

- **Wide** — a horizontal card with the ring, status, and a large reset clock (or two columns when showing both limits).
- **Square** — compact small, regular, and large ring layouts; the ring center shows a single one-line value: the reset time (e.g. `6:02 PM`) or the percent, while the footer carries the other value. Compact two-limit rings show just the percent.

Ring fill and percentages follow **Inverse mode** in Settings (used by default, free when enabled). Tapping a widget opens the app; widgets refresh after every sync, settings change, sign-in/out, reboot, app update, and clock/timezone/locale change.

## In-app updates and release signing

Update checks are **manual only**: open **Settings → Check for updates**. Nothing checks for updates in the background. The app asks the public GitHub Releases API for `SokvisalMong/usage-reminder`, picks the release with the highest `versionCode`, and offers **Download update** when it is newer than the installed build. After downloading it verifies the SHA-256 checksum from the release's `update.json`, checks the APK's package name, `versionCode`, and signing certificate, then hands the file to Android's package installer. The first time, Android asks you to allow **Install unknown apps** for Usage Reminder.

Because the update is installed *over* the existing app, Android keeps all app data: you stay signed in, and settings, usage history, and widgets are preserved.

Requirements:

- The GitHub repository must be **public** (the updater calls unauthenticated `api.github.com` endpoints).
- The same signing key must sign every build; otherwise Android refuses to install an update over the existing app. CI therefore signs release builds with a keystore stored in four repository secrets:

| Secret | Value |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | Base64 of the release keystore (single line) |
| `ANDROID_KEYSTORE_PASSWORD` | Keystore password |
| `ANDROID_KEY_ALIAS` | Key alias inside the keystore |
| `ANDROID_KEY_PASSWORD` | Key password (same as the keystore password for PKCS12) |

Add them under **Settings → Secrets and variables → Actions**, or with the GitHub CLI:

```bash
gh secret set ANDROID_KEYSTORE_BASE64 < signing/keystore.b64
gh secret set ANDROID_KEYSTORE_PASSWORD < signing/password.txt
gh secret set ANDROID_KEY_ALIAS --body usagereminder
gh secret set ANDROID_KEY_PASSWORD < signing/password.txt
```

The generated signing files live in `signing/`, which is **gitignored** — never commit that folder. If you generate your own keystore, put it there (or anywhere outside the repository) and keep a secure backup.

To create a keystore (keep it and its password safe — losing them means future builds can no longer update installed copies):

```bash
keytool -genkeypair -v -keystore release.keystore -storetype PKCS12 \
  -alias usagereminder -keyalg RSA -keysize 4096 -validity 10000 \
  -storepass 'YOUR_PASSWORD' -keypass 'YOUR_PASSWORD' \
  -dname "CN=Usage Reminder, O=Personal, C=US"
base64 < release.keystore | tr -d '\n' > keystore.b64
```

Versioning: every workflow run gets `versionCode = github.run_number`, which only increases. `main` builds use `versionName = 1.0.<run_number>`; `v*` tags use the tag without the leading `v`. If secrets are missing on a publishing ref, the workflow fails at **Validate signing secrets** instead of publishing an APK that can't be updated in place.

One-time migration: builds published before this change were debug-signed with a key generated fresh on each CI run, so uninstall that copy and install `usage-reminder.apk` from the latest release once. After that, updates install in place and you stay signed in.

## Project structure

```
app/src/main/java/com/vizzy/usagereminder/
├── AppGraph.kt                  # Manual dependency graph
├── UsageReminderApp.kt          # Application: channel, periodic work, alarms
├── MainActivity.kt              # Edge-to-edge Compose host
├── alarms/
│   ├── ResetAlarmScheduler.kt   # Schedules reset (+ optional pre-check) alarms
│   ├── ResetAlarmReceiver.kt    # Marks reset notified, posts notification, triggers sync
│   └── BootReceiver.kt          # Reschedules after boot/time/package changes
├── data/
│   ├── Models.kt                # Window kinds, state, snapshot, settings, credential
│   ├── UsageStateMachine.kt     # Pure cycle-detection / reset-event logic
│   ├── CodexUsageParser.kt      # Pure `/wham/usage` payload parser
│   ├── TokenUtils.kt            # Pure JWT claim extraction
│   ├── AuthStore.kt             # Keystore AES/GCM encrypted credential storage
│   ├── UsageStore.kt            # Persisted usage snapshot + per-window state
│   └── SettingsStore.kt         # Reminder preferences
├── network/CodexApi.kt          # Device flow, token refresh, usage fetch (OkHttp)
├── notifications/ResetNotifier.kt
├── repository/
│   ├── CodexAuthRepository.kt   # Login + serialized token refresh
│   └── UsageRepository.kt       # Sync, state reduction, alarms, reset notifications
├── work/UsageSyncWorker.kt      # 15-minute periodic worker + one-time syncs
├── widget/
│   ├── WidgetModels.kt          # Widget config, layout selection, pure-JVM formatters
│   ├── WidgetConfigStore.kt     # Per-widget preferences
│   ├── WidgetRingRenderer.kt    # Cached ring bitmaps for RemoteViews
│   ├── WidgetRenderer.kt        # Binds snapshot/settings into each widget layout
│   ├── UsageWidgetProvider.kt   # Single AppWidgetProvider for every variant
│   └── UsageWidgetConfigActivity.kt  # Compose setup screen shown by the launcher
├── update/
│   ├── UpdateModels.kt          # GitHub release feed parsing and comparison (pure JVM)
│   ├── UpdateRepository.kt      # Manual GitHub check + streaming APK download
│   └── ApkUpdateInstaller.kt    # APK signature/version verification + installer launch
├── ui/                          # Compose theme, components, screens, ViewModel
└── util/Formatters.kt
```

## How reset detection works

Each sync runs the observed window through `UsageStateMachine`, which stores per window:

- `usedPercent`, `resetAtMs` — latest observed usage and upcoming reset time
- `notifiedResetAtMs` — the last reset time that has already been alerted
- `hitLimit` — whether 100% was reached during this cycle
- `hasUsage` — whether any usage (even below 0.5%) has been seen in the current window

While a window has 0% usage, the API reports `reset_at` as a rolling "now + full window" placeholder (this happens for both the 5-hour and weekly windows). The app ignores that placeholder: a 0% window shows no active reset countdown and schedules no alarm until the first real usage establishes the actual reset time. A reset is considered complete only when the previous window had usage and its reset time passed, a new reset timestamp (more than 60s different) was reported, or the window disappeared.

The alarm receiver and background sync coordinate through `notifiedResetAtMs` so each reset produces at most one notification, even if both fire around the same time. Syncs triggered from the app (opening the app, signing in, or tapping refresh) and any background/alarm delivery while the app is visible stay silent because the user can already see the fresh usage; the reset is still marked handled so it is not announced later.

## API flow

- Device code: `POST https://auth.openai.com/api/accounts/deviceauth/usercode`
- Poll: `POST https://auth.openai.com/api/accounts/deviceauth/token` (403/404 = pending)
- Exchange: `POST https://auth.openai.com/oauth/token` (authorization code + PKCE verifier)
- Refresh: `POST https://auth.openai.com/oauth/token` (`grant_type=refresh_token`, rotated refresh token persisted)
- Usage: `GET https://chatgpt.com/backend-api/wham/usage` with `Authorization` and `ChatGPT-Account-Id` headers

## Building

Requirements: JDK 21 and the Android SDK with platform `android-37.2` (compileSdk 37.2) and build-tools `36.0.0`.

```bash
./gradlew testDebugUnitTest   # pure-JVM unit tests for parser, state machine, JWT utils, widgets, update feed
./gradlew assembleDebug       # debug APK → app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease     # minified release APK; signs with ANDROID_KEYSTORE_* env vars if set, else debug key
```

`local.properties` must point at your SDK (`sdk.dir=...`) or `ANDROID_HOME` must be set.

## CI

`.github/workflows/build.yml` runs on pushes to `main`, pull requests, manual dispatch, and `v*` tags:

1. Installs JDK 21, the Android SDK, platform `android-37.2`, and build-tools `36.0.0`.
2. Runs unit tests and builds the APK: debug for pull requests; signed, minified release (`assembleRelease`, versioned by `github.run_number`) for `main` and `v*` tags.
3. Uploads the APK as a workflow artifact (`usage-reminder-debug-apk` for PRs; `usage-reminder-apk` plus `update.json` for published builds).
4. Publishes releases:
   - Every push to `main` creates/updates the rolling **Latest build** pre-release (tag `latest`) with `usage-reminder.apk` and `update.json`.
   - Pushing a `v*` tag (e.g. `git tag v1.0.0 && git push origin v1.0.0`) creates a versioned release with the same assets and marks it as the latest release.
   - Publishing requires the four signing secrets listed under [In-app updates and release signing](#in-app-updates-and-release-signing).

## Notes

- `SCHEDULE_EXACT_ALARM` is granted by the user on Android 12+ ("Alarms & reminders"). Without it, the app falls back to inexact alarms, which can be delayed by a few minutes; the Home screen shows a card to grant access.
- Notifications on Android 13+ require the `POST_NOTIFICATIONS` runtime permission, requested from the Home screen card.
- The app is currently wired to OpenAI Codex only, but the provider-specific pieces (API, parser, state keys) are isolated so other providers can be added without touching the state machine or UI shell.
