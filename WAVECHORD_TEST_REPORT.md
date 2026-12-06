# WaveChord Test & Verification Report

## 1. Automated Verification Summary

| Suite | Command | Result | Scope & Counts |
|---|---|---|---|
| Backend Node Tests | `cd backend; npm test` | **PASS** | 5 / 5 passed (`node --test server.test.mjs`, 0 failures, 0 skipped) |
| Core Model JVM Tests | `.\gradlew.bat :core:model:test` | **PASS** | 6 / 6 passed (`ModelParsingAndRulesTest`) |
| Core Auth Robolectric Tests | `.\gradlew.bat :core:auth:testDebugUnitTest` | **PASS** | 3 / 3 passed (`AuthVaultAndManagerTest`, MockWebServer token refresh & YouTube channel 200/403) |
| Core Database Robolectric Tests | `.\gradlew.bat :core:database:testDebugUnitTest` | **PASS** | 2 / 2 passed (`WaveChordDatabaseTest`) |
| Core Library Robolectric Tests | `.\gradlew.bat :core:library:testDebugUnitTest` | **PASS** | 2 / 2 passed (`AuthorizedDownloadManagerTest`) |
| Core Network Robolectric Tests | `.\gradlew.bat :core:network:testDebugUnitTest` | **PASS** | 5 / 5 passed (`NetworkProvidersTest`, RSS, oEmbed, Data API, Audius, LRCLIB, Internet Archive, BackendClient) |
| Player Media3 Robolectric Tests | `.\gradlew.bat :player:media3:testDebugUnitTest` | **PASS** | 1 / 1 passed (`EqualizerAndMedia3Test`) |
| Player YouTube Robolectric Tests | `.\gradlew.bat :player:youtube:testDebugUnitTest` | **PASS** | 1 / 1 passed (`YouTubePlayerStateTest`, load, state ticks, captions, volume, mute, error 150, retry) |
| App Robolectric & Compose UI Tests | `.\gradlew.bat :app:testDebugUnitTest` | **PASS** | 7 / 7 passed (`WaveChordAppIntegrationTest`, including `MainActivity` startup smoke test) |
| Debug APK Build | `.\gradlew.bat assembleDebug` | **PASS** | `D:\ai videos\app\build\outputs\apk\debug\app-debug.apk` (`30,558,219` bytes) |

**Total Automated Tests Passed**: **32 / 32** (27 Gradle/JUnit/Robolectric tests + 5 Node backend tests), 0 failures, 0 skipped.

---

## 2. Security, Manifest, OAuth & WebView Review

- **Manifest & Permissions (`app/src/main/AndroidManifest.xml`, merged debug manifest)**:
  - `android:usesCleartextTraffic="false"` and `network_security_config.xml` (`cleartextTrafficPermitted="false"`).
  - `SystemForegroundService` (`dataSync`) and `WaveChordPlaybackService` (`mediaPlayback`) declare matching foreground service permissions.
  - `AppAuth` `RedirectUriReceiverActivity` uses `manifestPlaceholders["appAuthRedirectScheme"] = "com.wavechord.app"`.
  - Backup exclusions updated in `backup_rules.xml` and `data_extraction_rules.xml` to exclude `vault/wavechord_auth.enc`.
- **OAuth & Secret Hygiene**:
  - `BuildConfig` fields (`GOOGLE_SERVER_CLIENT_ID`, `GOOGLE_OAUTH_ANDROID_CLIENT_ID`, `YOUTUBE_DATA_API_KEY`) default to empty strings when not provided in `local.properties` / env.
  - No client secrets, passwords, or refresh tokens are stored in code or logged.
  - `youtube.readonly` scope is requested only on explicit user action via AppAuth PKCE.
- **WebView Security (`YouTubePlayerHost.kt`)**:
  - `allowFileAccess = false`, `allowContentAccess = false`, `setSupportMultipleWindows(false)`, `javaScriptCanOpenWindowsAutomatically = false`, `mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW`.
  - Local HTML served exclusively from `https://appassets.androidplatform.net/assets/youtube_embed.html` via `WebViewAssetLoader`.
  - External non-YouTube/non-Google URLs are blocked from in-WebView navigation and routed to `ACTION_VIEW`.

---

## 3. Scenario Coverage Matrix

| Scenario | Verification Status | Notes |
|---|---|---|
| Fresh installation & cold start | **Verified in Robolectric** (`MainActivityLaunchTest`) / **Not run on physical hardware** | No ADB device or emulator image available in local SDK (`adb devices` empty). |
| Google Sign-In (Credential Manager) | **Code & config-error path audited; UI tested** | Requires live Google Play Services + configured `GOOGLE_SERVER_CLIENT_ID` on a real device/emulator. |
| YouTube OAuth (`youtube.readonly`) | **Unit tested via MockWebServer** (token refresh, channel profile 200 & 403) | Live Chrome Custom Tab consent flow requires configured `GOOGLE_OAUTH_ANDROID_CLIENT_ID` + SHA-1 in Google Cloud Console. |
| Video discovery & search pagination | **Unit & Compose UI tested** (`NetworkProvidersTest`, `WaveChordAppIntegrationTest`, `server.test.mjs`) | Global YouTube Data API search requires setting `YOUTUBE_DATA_API_KEY` on Render or connecting YouTube OAuth. |
| Video player, play/pause, volume, retry, error 150 | **Unit & Compose UI tested** (`YouTubePlayerStateTest`, `WaveChordAppIntegrationTest`) | Live WebView video rendering requires device/emulator with Android System WebView + network. |
| Fullscreen, PiP, orientation, back navigation | **Code reviewed; Compose state wired** | Requires physical device/emulator verification for hardware orientation & PiP transitions. |
| Sign-out & multi-account switching | **Unit tested** (`AuthVaultAndManagerTest`) | Verified AES-256-GCM encryption at rest, switch journal, remove session, and `logoutAll`. |
| Network failure & unconfigured API fallback | **Unit tested** (`WaveChordBackendClient`, `WaveChordRepository`) | Verified 501 handling and key-free RSS/oEmbed fallback. |
