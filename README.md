# Usage Reminder

A standalone Android app that watches your AI usage limits — supporting **ChatGPT Codex**, **Claude**, **OpenCode Go**, and **Google Antigravity** — and notifies you the moment a limit window resets.

Built with Kotlin + Jetpack Compose, dark themed, and designed to run entirely on-device.

## Features

- **Multiple accounts and providers** — connect ChatGPT Codex (via OpenAI's OAuth device-code flow), Claude Pro/Max (via Anthropic's OAuth authorization-code + PKCE flow), and/or OpenCode Go (via an API key), including several accounts of the same provider. Google Antigravity is connected through the official Antigravity CLI in Termux (see [Google Antigravity setup](#google-antigravity-setup)). Switch between connected accounts from Home. Each account keeps its own credentials, usage history, per-window reminders, widgets, alarms, and notifications; signing in to an already-connected ChatGPT or Claude account updates it in place instead of creating a duplicate.
- **Claude quota tracking** — signs in through `claude.ai/oauth/authorize` with a localhost callback and manual redirect-URL/code fallback, refreshes access tokens like Claude Code at `platform.claude.com/v1/oauth/token`, and reads `GET https://api.anthropic.com/api/oauth/usage` to track the 5-hour (`five_hour` / `limits[]` `session`) and weekly (`seven_day` / `limits[]` `weekly_all`) windows. Subscription plan labels come from `/api/oauth/profile`.
- **OpenCode Go quota tracking** — uses the API key method against `GET https://opencode.ai/zen/go/v1/usage` to track the 5-hour (`rolling`), weekly, and monthly quotas, including `rate-limited` windows.
- **Google Antigravity quota tracking** — runs the official `agy usage --json` command in Termux to track each model group's limits: Gemini Models and Claude and GPT models, with 5-hour and weekly quotas where the plan provides them. Untouched buckets report 100% remaining and no reset time; grouped windows, reset times, and per-window reminders are supported. Google AI Ultra, Pro, and Plus are supported based on the quota buckets the CLI reports.
- **Live limit dashboard** — ring or meter-bar gauges (chosen in Settings) for every window of the active account's provider (5-hour and weekly for Codex and Claude; 5-hour, weekly, and monthly for OpenCode Go; each reported model-group window for Google Antigravity): percent used, status (Near limit / Limit reached), countdown to reset, and exact reset time.
- **Reset notifications** — high-priority, account-aware alerts when a window rolls over. Each meter on Home has its own reminder switch (per account and window), plus an optional "only alert when the limit was hit" mode, configurable quiet hours, and days off. Notifications name the account when one is available.
- **Reliable background tracking** — WorkManager periodic sync on a configurable schedule (every 15 minutes by default) plus exact `AlarmManager` alarms at each reset time, re-scheduled after reboot, app update, and clock/timezone changes.
- **Encrypted credentials** — Codex and Claude OAuth tokens and OpenCode Go API keys for every connected account are stored in one AES/GCM-encrypted blob whose key is held in the Android Keystore; app backups are disabled. Google Antigravity keeps its Google login inside Termux and stores only the local account link/email in the app.
- **Settings** — "only when limit was hit" mode, quiet hours and days off for muting notifications (for example, silent after 10 PM and on weekends), inverse display mode (free instead of used), gauge style (ring or meter bar), scheduled refresh interval with last-updated info, test notification, manual updates, and an Accounts section to add another account or sign out/remove a specific account.
- **Home-screen widgets** — one configurable widget: choose any connected account, show a single limit or all limits side by side, and pick ring or meter-bar gauges per widget. Resize it to switch between wide cards and compact layouts; widgets include a short account label so multiple accounts of the same provider stay distinguishable.
- **Manual in-app updates** — Settings → Check for updates fetches the latest signed APK from GitHub Releases. Updates install over the existing app, so you stay signed in and keep your settings and widgets.
- **Extensible core** — provider APIs/parsers, window state tracking, UI, and widgets are separated so more providers can be added later.

## Screens

1. **Welcome** — choose **Sign in with ChatGPT**, **Sign in with Claude**, **Connect OpenCode Go**, or **Connect Google Antigravity**.
2. **Sign in** — shows a monospace device code, copy button, and a button that opens `auth.openai.com/codex/device`; polls until approved.
3. **Sign in with Claude** — opens Claude's OAuth page in the browser with a localhost callback; can also copy the sign-in link, and falls back to pasting the final redirect URL or code when the browser cannot return to the app.
4. **Connect OpenCode Go** — paste an OpenCode Go API key (validated against the usage endpoint before saving), with a link to `opencode.ai/auth`.
5. **Connect Google Antigravity** — guided six-step setup: install Termux, paste the official Antigravity CLI installer command, sign in with Google, enable Termux external commands, grant the Termux command permission, keep Termux available in the background, then test and connect. Commands are copyable in one tap.
6. **Home** — account switcher when multiple accounts are connected, permission prompts (notifications and exact alarms), usage cards for the active account's windows with a per-meter reset reminder switch, reset credits (Codex), and manual refresh in the top bar.
7. **Settings** — "only when limit was hit" reminder mode, quiet hours (configurable start/end times) and days off to mute reset notifications, inverse display mode, gauge style (ring or meter bar), scheduled refresh interval with last-updated info, manual **Check for updates**, test notification, and an **Accounts** section to add another ChatGPT/Claude/OpenCode Go account, connect/reconnect Google Antigravity, or sign out/remove a specific account.

## Usage refresh and battery

In **Settings → Usage refresh**, choose an interval from 15 minutes to one day. The default is 15 minutes. These controls apply across accounts.

- **Wi-Fi only** is off by default. Turn it on to require Wi-Fi for automatic and manual refreshes, including the usage checks that connect OpenCode Go and Google Antigravity.
- **Pause on low battery** is on by default. Background refreshes wait until Android clears the low-battery condition.
- **Only while charging** is off by default. Turn it on to delay background refreshes until the device is charging.

Opening the app and tapping Refresh still work on battery power. All usage checks require an internet connection that Android has validated. When offline, the app keeps the last saved usage and reset times. Tapping Refresh explains what is blocking the request.

WorkManager schedules background checks according to these settings. Automatic checks can reuse a successful reading from the last minute unless a reset or precheck is due. Reset reminders still use saved times offline. If you enable **Only when limit was hit**, the app can only alert for a limit it observed before the reset.

## Home-screen widgets

Add **Usage Reminder** from the launcher's widget picker. Each widget is configured in-app:

- **Account** — any connected ChatGPT Codex, Claude, OpenCode Go, or Google Antigravity account. Widgets saved before multi-account support resolve to the migrated account for their provider, or the first connected account of that provider.
- **Limits shown** — 5-hour, weekly, or monthly (OpenCode Go only) individually, or **Both limits** for Codex and Claude (5-hour + weekly) / **All limits** for OpenCode Go (5-hour + weekly + monthly). For Google Antigravity, choose an individual model-group window or both limits of one model group (for example, both Gemini Models limits or both Claude and GPT limits); each group has independent 5-hour and weekly buckets.
- **Gauge style** — ring or horizontal meter bar, chosen per widget.
- **Square ring center** (single-limit ring widgets) — the reset clock (e.g. `6:02 AM`) or the usage percentage. Either way the footer carries the other value.

The widget adapts to its size and aspect ratio:

- **Wide** — a horizontal card with a provider/account header, gauges, and reset clocks. Showing both Codex or Claude limits uses two columns; showing all three OpenCode Go limits uses three columns.
- **Square** — compact small, regular, and large layouts for both rings and meter bars. Single-limit widgets show one gauge; multi-limit widgets stack one compact block per window with a provider/account header.

Gauge fill and percentages follow **Inverse mode** in Settings (used by default, free when enabled). Tapping a widget opens the app. Widgets refresh when usage, accounts or inverse mode change, and after a reboot, app update or change to the clock, time zone or locale. A widget configured for an account that is disconnected shows a "connect" prompt instead of usage.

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
│   ├── ResetAlarmScheduler.kt   # Schedules per-account reset (+ pre-check) alarms
│   ├── ResetAlarmReceiver.kt    # Marks reset notified, posts notification, triggers sync
│   └── BootReceiver.kt          # Reschedules after boot/time/package changes
├── data/
│   ├── Models.kt                # Account ids, providers, window kinds, state, snapshot, settings, credentials
│   ├── UsageStateMachine.kt     # Pure cycle-detection / reset-event logic
│   ├── CodexUsageParser.kt      # Pure `/wham/usage` payload parser
│   ├── ClaudeUsageParser.kt     # Pure Claude `/api/oauth/usage` + profile plan parser
│   ├── OpenCodeGoUsageParser.kt # Pure OpenCode Go `/zen/go/v1/usage` parser
│   ├── AntigravityUsageParser.kt # Pure `agy usage --json` grouped quota parser
│   ├── TokenUtils.kt            # Pure JWT claim extraction
│   ├── AuthStore.kt             # Keystore AES/GCM encrypted per-account credentials
│   ├── InstallIdStore.kt        # Stable install UUID for `x-opencode-session`
│   ├── UsageStore.kt            # Per-account persisted usage snapshots
│   └── SettingsStore.kt         # Reminder, display and refresh preferences, active account
├── network/
│   ├── CodexApi.kt              # Codex device flow, token refresh, usage fetch
│   ├── ClaudeApi.kt             # Claude OAuth exchange/refresh, profile, usage fetch
│   ├── ClaudeOAuth.kt           # Claude OAuth constants, PKCE, authorize URL, login flow
│   ├── LoopbackCallbackServer.kt # Localhost OAuth redirect listener + manual input parser
│   ├── OpenCodeGoApi.kt         # OpenCode Go API key usage fetch
│   ├── AntigravityCliClient.kt  # Termux RUN_COMMAND bridge for the official Antigravity CLI
│   ├── AntigravityResultReceiver.kt # Termux command result callback
│   ├── Http.kt                  # Shared OkHttp await helper
│   ├── UsageNetwork.kt          # Active internet and Wi-Fi checks
│   └── UsageFetchResult.kt      # Shared fetch result types
├── notifications/ResetNotifier.kt
├── repository/
│   ├── CodexAuthRepository.kt   # Codex login + serialized token refresh
│   ├── ClaudeAuthRepository.kt  # Claude OAuth login + serialized token refresh
│   ├── OpenCodeGoRepository.kt  # OpenCode Go key validation + encrypted storage
│   ├── AntigravityRepository.kt # Termux CLI link validation + local account metadata
│   ├── SessionExpiredException.kt # Shared dead-grant error
│   └── UsageRepository.kt       # Multi-account sync, state reduction, alarms, reset notifications
├── work/UsageSyncWorker.kt      # Configurable periodic worker + one-time syncs
├── widget/
│   ├── WidgetModels.kt          # Widget config, account resolution, layout selection, formatters
│   ├── WidgetConfigStore.kt     # Per-widget preferences (account, window, gauge style, ring center)
│   ├── WidgetRingRenderer.kt    # Cached ring bitmaps for RemoteViews
│   ├── WidgetMeterRenderer.kt   # Cached meter-bar bitmaps for RemoteViews
│   ├── WidgetRenderer.kt        # Binds account snapshot/settings into widget layouts
│   ├── UsageWidgetProvider.kt   # Single AppWidgetProvider for every variant
│   └── UsageWidgetConfigActivity.kt  # Compose setup screen shown by the launcher
├── update/
│   ├── UpdateModels.kt          # GitHub release feed parsing and comparison (pure JVM)
│   ├── UpdateRepository.kt      # Manual GitHub check + streaming APK download
│   └── ApkUpdateInstaller.kt    # APK signature/version verification + installer launch
├── ui/                          # Compose theme, components, screens, ViewModel
└── util/Formatters.kt
```

## Google Antigravity setup

Google Antigravity quotas come from the official Antigravity CLI (`agy`) running in Termux on the same device. Usage Reminder never receives your Google password or OAuth token: Termux keeps the CLI login, and the app asks Termux to run `agy usage --json` through Termux's `RUN_COMMAND` service.

1. Install the latest **Termux** from [F-Droid](https://f-droid.org/packages/com.termux/) or [GitHub releases](https://github.com/termux/termux-app/releases). Avoid the older Play Store build; it may lack `RUN_COMMAND`.
2. Open Termux and run:

   ```bash
   pkg update && pkg install -y curl coreutils && curl -fsSL https://antigravity.google/cli/install.sh | bash
   ```

   The official installer detects Android/Termux and selects Google's native `android_arm64` build. No glibc or proot setup is needed.
3. Sign in with Google:

   ```bash
   ~/.local/bin/agy login --no-browser
   ```

   Open the printed URL in a browser, approve access, and paste the authorization code into Termux. If the installer put `agy` somewhere else, run `agy login --no-browser` instead.
4. Enable `RUN_COMMAND` in Termux and Android. It has two parts:

   **Part 1 — allow external app commands in Termux:**

   ```bash
   mkdir -p ~/.termux
   grep -q '^allow-external-apps=true$' ~/.termux/termux.properties 2>/dev/null || echo 'allow-external-apps=true' >> ~/.termux/termux.properties
   termux-reload-settings
   ```

   If `termux-reload-settings` is unavailable, force-close and reopen Termux.

   **Part 2 — grant Usage Reminder the Android permission:**

   Tap **Grant RUN_COMMAND permission** in Step 4 of the Google Antigravity screen, or open Settings → Apps → Usage Reminder → Permissions → Additional permissions → **Run commands in Termux environment** → Allow. On some phones this is listed as `RUN_COMMAND`. The status card in the connect screen should show **Granted**.
5. For reliable background updates, set Termux's battery usage to **Unrestricted** (and allow auto-start/background activity on OEM skins such as Xiaomi, Oppo/Vivo, and Samsung).
6. In Usage Reminder, tap **Test & connect**. The app runs `agy usage --json` and `agy login --status`; the optional manual check in Termux is:

   ```bash
   ~/.local/bin/agy usage --json
   ```

The CLI output lists model-group buckets such as `gemini-weekly`, `gemini-5h`, `3p-weekly`, and `3p-5h`, each with `window`, `remaining_fraction`, and optional `reset_time`. Usage Reminder stores the account email and converts fractions to used percentages; unused buckets with `remaining_fraction: 1` and no reset time are shown with no countdown.

**Account limitation:** Termux holds one active `agy` login, so Usage Reminder supports one Google Antigravity link at a time. To switch accounts, run `agy logout` and `agy login --no-browser` in Termux, then reconnect in the app. Disconnecting in Settings removes the local link and its reminders; it does not revoke the Termux login.

**Background behaviour:** Usage Reminder sends a Termux `RUN_COMMAND` intent on each sync. Termux does not need an open terminal or a persistent daemon, but it must remain installed and Android/OEM battery restrictions must allow Termux to start its command service. If the device blocks that, keep Termux unrestricted or use manual refresh.

## How reset detection works

Each connected account has its own snapshot. Each sync runs every observed window through `UsageStateMachine`, which stores per window:

- `usedPercent`, `resetAtMs` — latest observed usage and upcoming reset time
- `notifiedResetAtMs` — the last reset time that has already been alerted
- `hitLimit` — whether the limit was reached during this cycle (100% or provider `rate-limited` status)
- `hasUsage` — whether any usage (even below 0.5%) has been seen in the current window

For Codex, while a window has 0% usage the API reports `reset_at` as a rolling "now + full window" placeholder (this happens for both the 5-hour and weekly windows). The app ignores that placeholder: a 0% window shows no active reset countdown and schedules no alarm until the first real usage establishes the actual reset time. OpenCode Go windows use the server-provided `resetsAt` timestamp; `status: rate-limited` marks the window as having hit its limit even if `percent` is below 100, and a monthly window anchors on the subscription anniversary rather than a fixed duration.

A reset is considered complete only when the previous window had usage and its reset time passed, or a new reset timestamp (more than 60s different) was reported. The alarm receiver and background sync coordinate through `notifiedResetAtMs` so each reset produces at most one notification, even if both fire around the same time. Syncs triggered from the app (opening the app, signing in, connecting a provider, or tapping refresh) and any background/alarm delivery while the app is visible stay silent because the user can already see the fresh usage; the reset is still marked handled so it is not announced later. Reset alerts during configured quiet hours or days off are likewise skipped and marked handled (not sent later); the manual test notification in Settings still sends.

## API flow

**Google Antigravity (Termux official CLI):**

- Connect: Usage Reminder checks that Termux includes the exported `RUN_COMMAND` service, then asks Termux to run `agy usage --json` and `agy login --status`.
- Usage: `GET` request is performed by the official CLI; the app parses `command.data.groups[]` where each group has `name` and `buckets[]` (`id`, `window`: `5h`/`weekly`, `remaining_fraction`, optional `reset_time`). The human-readable `response` table is ignored.
- Conversion: `usedPercent = round((1 - remaining_fraction) * 100)`, clamped to 0..100; `hasUsage = remaining_fraction < 1.0`; buckets at `remaining_fraction <= 0` mark the limit reached. Missing fractions (for example `remaining_amount`-only buckets) are skipped rather than treated as exhausted.
- Grouping: Antigravity windows keep their bucket IDs (`gemini-weekly`, `gemini-5h`, `3p-weekly`, `3p-5h`) and group names, so each model group has independent reminders, alarms, and snapshot state.
- Background sync: the app invokes Termux through `RUN_COMMAND` rather than HTTP; Termux must be allowed to run in the background and keep `allow-external-apps=true`.

**Claude (OAuth authorization code + PKCE):**

- Authorize: `GET https://claude.ai/oauth/authorize` with the public Claude Code client id, scopes (`user:profile`, `user:inference`, `user:sessions:claude_code`, ...), S256 PKCE challenge, state, `code=true`; redirects to `http://localhost:54545/callback` (random loopback port fallback) or accepts a pasted redirect URL/code
- Exchange: `POST https://api.anthropic.com/v1/oauth/token` with `grant_type=authorization_code`, `code`, `state`, `redirect_uri`, `client_id`, `code_verifier`; identity falls back to `GET https://api.anthropic.com/api/claude_cli/bootstrap` when the token response omits it
- Refresh: `POST https://platform.claude.com/v1/oauth/token` with `grant_type=refresh_token`, `refresh_token`, `client_id`, and Claude Code's refresh scopes (retried without `scope` on `invalid_scope`), using `Accept`/`User-Agent: axios/1.15.2`; refreshes 5 minutes before expiry, persists rotated refresh tokens, and treats `invalid_grant` (except `account_on_hold`) as an expired session
- Usage: `GET https://api.anthropic.com/api/oauth/usage` with `Authorization: Bearer`, `anthropic-beta: oauth-2025-04-20`, and Claude Code's User-Agent; reads `five_hour` and `seven_day` `{ utilization, resets_at }` buckets (falling back to `limits[]` rows `session` / `weekly_all`)
- Plan: `GET https://api.anthropic.com/api/oauth/profile` maps organization type and rate-limit tier to labels such as `Pro`, `Max 5x`, `Team 5x`, or `Enterprise`

**ChatGPT Codex (OAuth device flow):**

- Device code: `POST https://auth.openai.com/api/accounts/deviceauth/usercode`
- Poll: `POST https://auth.openai.com/api/accounts/deviceauth/token` (403/404 = pending)
- Exchange: `POST https://auth.openai.com/oauth/token` (authorization code + PKCE verifier)
- Refresh: `POST https://auth.openai.com/oauth/token` (`grant_type=refresh_token`, rotated refresh token persisted)
- Usage: `GET https://chatgpt.com/backend-api/wham/usage` with `Authorization` and `ChatGPT-Account-Id` headers

**OpenCode Go (API key):**

- Validate key: `GET https://opencode.ai/zen/go/v1/usage` (before saving the key encrypted)
- Usage: `GET https://opencode.ai/zen/go/v1/usage` with headers `Authorization: Bearer <api_key>`, `Accept: application/json`, a `User-Agent`, and `x-opencode-session` set to a stable per-install UUID
- Response windows: `usage.rolling` (5-hour), `usage.weekly`, and `usage.monthly`, each `{ status: "ok" | "rate-limited", percent: 0..100, resetsAt: "<ISO-8601>" }`; all three windows must decode successfully or the sync keeps the last good snapshot and reports a transient error
- `401`/`403` responses report an invalid key or missing Go subscription without discarding the saved key

## Building

Requirements: JDK 21 and the Android SDK with platform `android-37.2` (compileSdk 37.2) and build-tools `36.0.0`.

```bash
./gradlew testDebugUnitTest   # pure-JVM unit tests for parsers, state machine, JWT utils, widgets, update feed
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
- Google Antigravity requires Termux with the official Antigravity CLI. Usage Reminder stores only the local link/email; Google credentials stay inside Termux. Background checks rely on Termux's `RUN_COMMAND` service and can be blocked by aggressive OEM battery controls, so keep Termux unrestricted for reliable reset reminders.
- Google Antigravity supports one active account per Termux installation; sign out with `agy logout` in Termux to switch accounts.
- Legacy single-provider data (Codex credential blob, usage snapshot, active provider, per-provider reminder switches, and provider-only widget configs) is migrated transparently on first launch after updating. Migrated accounts keep the legacy provider key (`codex` / `opencode_go`) as their account id.
- Provider-specific API clients, parsers, and capabilities are isolated in `network/` and `data/`; adding another provider only requires registering it in `Provider`, wiring its auth/usage repository, and extending the account-aware UI/widget pickers.
