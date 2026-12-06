# WaveChord YouTube Sign-In, Discovery, Playback & UI Implementation Report

## 1. Overview
WaveChord (`com.wavechord.app`, debug package `com.wavechord.app.debug`) has been upgraded into a fast, zero-key-first, YouTube-mobile-styled Android video and music player backed by the official YouTube IFrame Player API, official YouTube Data API v3 (via backend or optional user OAuth), public YouTube Atom RSS + oEmbed interfaces, and Android Credential Manager + AppAuth OAuth 2.0 PKCE.

All existing open-music and local features (Media3 playback service, 5-band parametric EQ, dual-deck crossfade, Audius, Internet Archive CC, iTunes 30s previews, MusicBrainz, LRCLIB synced lyrics, local MediaStore/SAF scanning, and authorized offline downloads) remain intact.

---

## 2. Startup Crash Audit & Fixes
1. **Removed `haze-android` / `haze-materials-android` (`1.6.10`)**:
   - `haze-android:1.6.10` targets `org.jetbrains.compose.ui:1.8.0` while `composeBom = "2026.03.01"` resolves `androidx.compose.ui:1.10.6`. Replacing Haze modifiers in `WaveChordApp.kt` and `SharedComponents.kt` with native Material 3 dark translucent surfaces eliminates Compose UI binary-mismatch crashes on launch and reduces runtime overhead.
2. **Hardened Keystore & Encrypted Vault Startup**:
   - `AndroidKeystoreCipher.isHardwareKeystoreBacked` (`KeystoreCrypto.kt`) and `EncryptedSessionStore.loadInitial()` (`EncryptedSessionStore.kt`) now catch `Throwable` safely so TEE/Keystore provider failures never crash `WaveChordApplication.onCreate()`.
   - Added `vault/wavechord_auth.enc` exclusions to `backup_rules.xml` and `data_extraction_rules.xml` to prevent invalid cross-device backup restoration of Keystore-encrypted data.
3. **Fixed OAuth Error Routing**:
   - `MainActivity.kt` previously passed `null` to `viewModel.handleYouTubeOAuthResult(null)` when `buildYouTubeOAuthIntent()` failed, masking configuration errors as `"YouTube OAuth cancelled."`. Now errors route cleanly to `viewModel.reportAuthMessage(...)`.
4. **Release R8 / ProGuard Rules**:
   - Updated `app/proguard-rules.pro` with Kotlinx Serialization (`$$serializer`, `Companion`) and AppAuth keep rules.
5. **Startup Verification**:
   - Added `MainActivityLaunchTest` (`MainActivity boots cleanly without startup crashes`) in `WaveChordAppIntegrationTest.kt` running `Robolectric.buildActivity(MainActivity::class.java).setup()`.

---

## 3. Implemented Features

### A. Google Sign-In & YouTube OAuth (`:core:model`, `:core:auth`)
- **Google Sign-In**: Android Credential Manager (`GetGoogleIdOption`) for account selection and identity sign-in (`openid`, `email`, `profile`).
- **On-Demand YouTube OAuth 2.0 PKCE**: Requests `https://www.googleapis.com/auth/youtube.readonly` via AppAuth Chrome Custom Tabs **only** when the user taps **YouTube OAuth** on the Account screen or sheet.
- **YouTube Channel Identity**: Added `refreshAuthorizedYouTubeProfile()` in `GoogleAuthManager.kt` calling `youtube/v3/channels?part=snippet,statistics&mine=true` to populate channel ID, title, handle, avatar, and subscriber count in `AccountSession` (stored encrypted in Android Keystore AES-256-GCM).
- **Token Expiration & Permission Handling**: Explicit handling for HTTP `401` (expired/revoked -> reconnect prompt), HTTP `403` (permission denied / API disabled), automatic refresh via `ensureValidYouTubeAccessToken()`, account switching, and sign-out (`logoutAccount`, `logoutAll`).
- **Zero Secrets in APK**: No client secrets, passwords, or private API keys are stored in source or APK.

### B. YouTube Video Discovery & Backend Integration (`:core:network`, `:app`, `backend/`)
- **Zero-Key Instant Home Feed**: Curated public YouTube Atom RSS feeds across category chips (**All**, **Music**, **Tech**, **Podcasts**, **Gaming**, **Science**, **News**, **Open Audio**) loaded in parallel with Room caching (`TTL_SHORT_MS = 15 min`) for fast startup and category switching without any API key.
- **Backend Client (`WaveChordBackendClient.kt`)**: Connects to `https://wavechord-backend.onrender.com` for:
  - `/api/capabilities`
  - `/api/auth/youtube/status`
  - `/api/youtube/search` (with `pageToken` pagination)
  - `/api/youtube/trending`
  - `/api/youtube/videos/:id`
  - `/api/youtube/channels/:id`
- **Search Suggestions & Pagination**: Instant search suggestions from recent queries and loaded feed titles/channels; `Load more YouTube results` pagination via `nextPageToken`; direct YouTube URL/video-ID playback via oEmbed; honest non-blocking banner when server `YOUTUBE_DATA_API_KEY` and user OAuth are both unconfigured.

### C. Official YouTube IFrame Player (`:player:youtube`)
- **Hardened WebView Host (`YouTubePlayerHost.kt` + `youtube_embed.html`)**:
  - Uses `WebViewAssetLoader` (`https://appassets.androidplatform.net/assets/youtube_embed.html`) for valid HTTPS `Origin` and `Referer`.
  - Disables file/content access, multiple windows, mixed content (`MIXED_CONTENT_NEVER_ALLOW`), and blocks navigation outside YouTube/Google embed domains.
  - Lifecycle-aware `webView.onPause()` / `webView.onResume()` (respecting PiP mode) and `WebChromeClient` fullscreen hooks.
  - Reuses the initialized `WebView` + `YT.Player` when switching to Up Next / Related videos for fast playback transitions.
- **Controls**: Play/pause, seek bar, `-10s` / `+10s`, mute & volume slider (`0..100%`), playback speed (`0.5x..2.0x`), captions toggle & font size, Picture-in-Picture, fullscreen + landscape orientation toggle, loading spinner while buffering, and error banner with **Retry** + **Open in YouTube** fallback for embed-restricted videos (`101`/`150`).

### D. YouTube Mobile-Style UI (`:app`)
- **YouTube Dark Theme (`WaveChordTheme.kt`)**: `#0F0F0F` canvas, `#181818` elevated surfaces, `#272727` chips, `#FF0033` play badge, `#3EA6FF` action accents.
- **Home Screen (`DiscoverScreen.kt`)**: WaveChord play-wave top bar, quick search pill, URL/subscribe dialog, profile avatar button, horizontal category chips, 16:9 `YouTubeVideoFeedCard` feed with channel avatars, duration badges, view counts, overflow actions, and loading skeletons.
- **Search Screen (`SearchScreen.kt`)**: Search bar with clear/submit, instant suggestions, filter chips, `YouTubeVideoCompactRow` results, pagination button, and multi-provider open-music/local tabs.
- **Player Screen (`VideoPlayerScreen.kt`)**: Sticky 16:9 player, compact playback + volume + speed + captions + PiP + fullscreen bar, expandable description, action pills (Favorite, Save, Share, Open in YouTube), Channel card with Subscribe toggle, and **Up Next** related videos.
- **Account & Settings (`SettingsAndAuthScreens.kt`)**: Dedicated `AccountScreen` tab showing Google account status, YouTube `youtube.readonly` status, YouTube channel card, multi-account switcher, sign-out, permissions disclosure, and 1-tap navigation to `SettingsScreen`.

---

## 4. Files Changed
- **Backend**:
  - `backend/server.mjs`
  - `backend/.env.example`
  - `backend/server.test.mjs`
- **Core & Player Modules**:
  - `core/model/src/main/kotlin/com/wavechord/core/model/AuthModels.kt`
  - `core/auth/src/main/kotlin/com/wavechord/core/auth/GoogleAuthManager.kt`
  - `core/auth/src/main/kotlin/com/wavechord/core/auth/KeystoreCrypto.kt`
  - `core/auth/src/main/kotlin/com/wavechord/core/auth/EncryptedSessionStore.kt`
  - `core/auth/src/test/kotlin/com/wavechord/core/auth/AuthVaultAndManagerTest.kt`
  - `core/network/src/main/kotlin/com/wavechord/core/network/YouTubePublicProviders.kt`
  - `core/network/src/main/kotlin/com/wavechord/core/network/WaveChordBackendClient.kt`
  - `core/network/src/test/kotlin/com/wavechord/core/network/NetworkProvidersTest.kt`
  - `player/youtube/build.gradle.kts`
  - `player/youtube/src/main/assets/youtube_embed.html`
  - `player/youtube/src/main/kotlin/com/wavechord/player/youtube/YouTubePlayerController.kt`
  - `player/youtube/src/main/kotlin/com/wavechord/player/youtube/YouTubePlayerHost.kt`
  - `player/youtube/src/test/kotlin/com/wavechord/player/youtube/YouTubePlayerStateTest.kt`
- **App Module**:
  - `app/build.gradle.kts`
  - `app/proguard-rules.pro`
  - `app/src/main/res/xml/backup_rules.xml`
  - `app/src/main/res/xml/data_extraction_rules.xml`
  - `app/src/main/kotlin/com/wavechord/app/AppContainer.kt`
  - `app/src/main/kotlin/com/wavechord/app/MainActivity.kt`
  - `app/src/main/kotlin/com/wavechord/app/data/WaveChordRepository.kt`
  - `app/src/main/kotlin/com/wavechord/app/ui/MainViewModel.kt`
  - `app/src/main/kotlin/com/wavechord/app/ui/WaveChordApp.kt`
  - `app/src/main/kotlin/com/wavechord/app/ui/theme/WaveChordTheme.kt`
  - `app/src/main/kotlin/com/wavechord/app/ui/components/SharedComponents.kt`
  - `app/src/main/kotlin/com/wavechord/app/ui/screens/DiscoverScreen.kt`
  - `app/src/main/kotlin/com/wavechord/app/ui/screens/SearchScreen.kt`
  - `app/src/main/kotlin/com/wavechord/app/ui/screens/VideoPlayerScreen.kt`
  - `app/src/main/kotlin/com/wavechord/app/ui/screens/SettingsAndAuthScreens.kt`
  - `app/src/test/kotlin/com/wavechord/app/WaveChordAppIntegrationTest.kt`

---

## 5. Backend API Endpoints Added / Modified (`backend/server.mjs`)
- `GET /api/auth/youtube/status` *(new)* — Validates optional `Authorization: Bearer` token via Google `tokeninfo`, reports `authenticated`, `youtubeAuthorized`, `scopes`, `expiresInSeconds`, and `serverApiKeyConfigured`.
- `GET /api/youtube/search` *(enhanced)* — Supports `q`, `maxResults`, `pageToken`, `order`, `regionCode`, optional Bearer forwarding, server-side `YOUTUBE_DATA_API_KEY`, TTL caching, and batched `videos?part=contentDetails,statistics` enrichment (durations & view counts). Returns `501` when neither key nor Bearer token is supplied.
- `GET /api/youtube/trending` *(new)* — Queries `videos?chart=mostPopular` with optional `videoCategoryId`, `pageToken`, and `regionCode` when key or Bearer token is present (`501` otherwise).
- `GET /api/youtube/videos/:id` *(new)* — Validates 11-char video ID, queries YouTube Data API v3 when key/Bearer is present, and falls back to official YouTube oEmbed (`authTier: "NO_KEY"`) otherwise.
- `GET /api/youtube/channels/:id` *(new)* — Validates `UC...` channel ID, enriches from YouTube Data API v3 when key/Bearer is present, and returns official public YouTube Atom RSS channel metadata & recent uploads (`authTier: "NO_KEY"`) otherwise.
- `GET /api/capabilities` *(updated)* — Advertises updated no-key and optional-API-key endpoint lists.

> **Deployment Note**: Live production `https://wavechord-backend.onrender.com` currently returns `youtubeSearchConfigured: false` for `/health` and does not yet include the newly added routes until the updated `backend/server.mjs` is deployed to Render and `YOUTUBE_DATA_API_KEY` is configured in Render environment variables.

---

## 6. Known YouTube Playback & Policy Limitations
- **No Ad Stripping / No Background YouTube Audio / No YouTube Video Downloads**: YouTube playback runs strictly inside the visible official YouTube IFrame Player API (or Android PiP) in compliance with YouTube Terms of Service.
- **Embed-Disabled Videos (Codes 101 / 150)**: Videos whose uploaders disable third-party embedding cannot play in any WebView embed; WaveChord displays a clear error message with a one-tap **Open in YouTube** button.
- **Global YouTube Search Without Keys**: Official global YouTube catalog search requires YouTube Data API v3 (`YOUTUBE_DATA_API_KEY` on Render or user `youtube.readonly` OAuth). Without either, WaveChord searches curated/subscribed YouTube RSS feeds, resolves pasted YouTube video links via oEmbed, and searches open audio catalogs immediately.

---

## 7. APK Artifact Location
- Debug APK: `D:\ai videos\app\build\outputs\apk\debug\app-debug.apk` (`30,558,219` bytes)
