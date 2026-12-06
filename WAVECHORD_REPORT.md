# WaveChord Architecture, License & Compliance Report

## 1. Executive Summary

WaveChord (`com.wavechord.app`) is an original, clean-room Android music and video discovery application inspired by BitChord's multi-provider architecture, Media3 `SimpleBasePlayer` session stability, dual-deck crossfading, frosted-glass Material 3 aesthetic, and crash-safe multi-account switching—built strictly on permissive licenses and official public interfaces.

- **Minimum / Target Android SDK**: `minSdk = 26` (Android 8.0+) / `targetSdk = 36` / `compileSdk = 36`
- **APKs Built & Signature-Verified**:
  - Debug APK: `app/build/outputs/apk/debug/app-debug.apk` (`27,362,130` bytes)
  - Release APK (R8 minified + resource-shrunk): `app/build/outputs/apk/release/app-release.apk` (`3,831,711` bytes, `apksigner` verified)
- **Automated Verification**: `21/21` Android JVM/Robolectric/Room/MockWebServer/Media3/Compose unit tests passed + `3/3` Node backend tests passed (`0` failures, `0` skipped).
- **Render Backend**: `backend/server.mjs` + `render.yaml` + `backend/.env.example` ready for deployment.

---

## 2. Research Synthesis (BitChord & 7 Architecture Reports)

Direct inspection of BitChord (`main` at `a085ac6fa7690f017f10ad49a22992c68061cd5f`) and the seven reports in `C:\Users\velmu\Downloads\youtube preminum` identified both strong engineering patterns to adopt clean-room and severe legal/policy liabilities to exclude:

### Patterns Adopted Clean-Room
- **Facade `SimpleBasePlayer` (`SessionPlayerFacade`)**: Keeps `MediaLibrarySession` stable across dual-`ExoPlayer` crossfade deck swaps without notification flicker or controller disconnect.
- **Dual-`ExoPlayer` Equal-Power Crossfade (`CrossfadeEngine`)**: Implements `cos(theta)` / `sin(theta)` overlap (`0–12s`) with midpoint session handoff and instant cancel on manual seek.
- **Zero-Hot-Path Network Monitor (`NetworkMonitor`)**: Tracks `ConnectivityManager` metered/offline state asynchronously via `StateFlow<Boolean?>`.
- **Crash-Safe Account Transition Journal (`AccountTransitionRules` + `EncryptedSessionStore`)**: Persists multi-account transitions before switching active sessions and recovers deterministically on startup.
- **XXE-Hardened XML Parsing (`RssAtomParser`)**: Prohibits `DOCTYPE`/`ENTITY` declarations and applies `FEATURE_SECURE_PROCESSING` safely across JVM and Android parsers.
- **Lazy WorkManager Initialization (`WaveChordApplication`)**: Implements `Configuration.Provider` and removes eager `WorkManagerInitializer` from `AndroidManifest.xml`.

### BitChord Components Strictly Excluded
- `InnerTubeX` (`v0.7.0`), `NewPipeExtractor` (`v0.26.3`), `PoTokenWebView`, `ChunkedDataSource`, and private `/youtubei/v1/` client spoofing (`WEB_REMIX`, `ANDROID_MUSIC`, `IOS`, `ANDROID_VR`).
- Unofficial cookie/token extractors (`YtMusicLoginScreen` `ytcfg` scraping, `SpotifyLoginScreen` `sp_dc`, `DiscordLoginScreen` `localStorage.token`).
- Viral copyleft & proprietary assets (`librempeg` GPLv3, `Orchard` AGPL-3.0, `Mornye` LGPL-3.0-only, `libusb` LGPL-2.1, `sfsymbols-android`, Apple `SF Pro Display`, Google `Google Sans`, Mojang `Minecraft`).

---

## 3. Verified Dependency & License Audit

Every dependency in `gradle/libs.versions.toml` was verified directly against official Google Maven / Maven Central POM metadata:

| Artifact | Version | Verified License | Official Repository / Source |
|---|---|---|---|
| `androidx.media3:media3-{exoplayer,session,datasource-okhttp,ui}` | `1.11.1` | Apache-2.0 | `https://github.com/androidx/media` |
| `androidx.room:room-{runtime,ktx,compiler,testing}` | `2.8.5` | Apache-2.0 | `https://cs.android.com/androidx/platform/frameworks/support` |
| `androidx.work:work-runtime-ktx` | `2.12.0` | Apache-2.0 | `https://cs.android.com/androidx/platform/frameworks/support` |
| `androidx.credentials:credentials` (+ `play-services-auth`) | `1.6.0` | Apache-2.0 | `https://cs.android.com/androidx/platform/frameworks/support` |
| `com.google.android.libraries.identity.googleid:googleid` | `1.2.1` | Android SDK License | Google Identity Services |
| `net.openid:appauth` | `0.11.1` | Apache-2.0 | `https://github.com/openid/AppAuth-Android/` |
| `androidx.webkit:webkit` | `1.18.0` | Apache-2.0 | `https://cs.android.com/androidx/platform/frameworks/support` |
| `androidx.palette:palette-ktx` | `1.1.0` | Apache-2.0 | `https://cs.android.com/androidx/platform/frameworks/support` |
| `androidx.navigation:navigation-compose` | `2.9.8` | Apache-2.0 | `https://cs.android.com/androidx/platform/frameworks/support` |
| `dev.chrisbanes.haze:haze-android` (+ `haze-materials-android`) | `1.6.10` | Apache-2.0 | `https://github.com/chrisbanes/haze/` |
| `io.coil-kt.coil3:coil-compose` (+ `coil-network-okhttp`) | `3.1.0` | Apache-2.0 | `https://github.com/coil-kt/coil` |
| `com.squareup.okhttp3:okhttp` (+ `mockwebserver`) | `4.12.0` | Apache-2.0 | `https://github.com/square/okhttp` |
| `org.jetbrains.kotlinx:kotlinx-serialization-json` | `1.11.0` | Apache-2.0 | `https://github.com/Kotlin/kotlinx.serialization` |
| `org.jetbrains.kotlinx:kotlinx-coroutines-{core,android,guava,test}` | `1.10.2` | Apache-2.0 | `https://github.com/Kotlin/kotlinx.coroutines` |
| `org.robolectric:robolectric` *(test only)* | `4.16.1` | MIT | `https://github.com/robolectric/robolectric` |
| `junit:junit` *(test only)* | `4.13.2` | EPL-1.0 | `https://github.com/junit-team/junit4` |

**Zero GPL, AGPL, LGPL, or proprietary font/icon dependencies are present anywhere in the project.**

---

## 4. Feature & Auth-Tier Matrix

| Feature | Required Auth Tier | Implementation |
|---|---|---|
| App startup, navigation, settings, local media & playlists | **No API Key** | Works completely offline or anonymously via Room + `MediaStore` + SAF |
| Curated & user-subscribed YouTube channel/playlist discovery | **No API Key** | Official `youtube.com/feeds/videos.xml` Atom RSS feeds (`YouTubeRssFeedProvider`) |
| Paste/share any YouTube URL -> metadata & playback | **No API Key** | Official `youtube.com/oembed` + `WebViewAssetLoader` `youtube.com/iframe_api` + Android PiP |
| Open music streaming, trending, artist/album pages & lyrics | **No API Key** | `AudiusProvider`, `MusicBrainzProvider` + Cover Art Archive, `ITunesCatalogProvider`, `InternetArchiveProvider`, `LrcLibProvider` |
| Background Media3 playback, 5-band EQ, 0–12s crossfade | **Authorized Playback Only** | `WaveChordPlaybackService` strictly for local device files, Audius open streams, and Internet Archive CC/PD |
| Offline audio saving (`WorkManager` + `StatFs` + `.part` commit) | **Authorized Playback Only** | Strictly permits creator-downloadable Audius tracks and Internet Archive CC/PD audio; blocks YouTube and iTunes previews |
| Google Sign-In & multi-account switching | **OAuth Optional** | Android Credential Manager (`GetGoogleIdOption`) + Keystore AES-256-GCM encrypted vault (`EncryptedSessionStore`); never collects passwords |
| Connect personal YouTube playlists & authenticated quota | **OAuth Optional** | AppAuth-Android OAuth 2.0 PKCE (`youtube.readonly`) via Chrome Custom Tabs |
| Global YouTube keyword search (`search.list`), full video/channel stats | **Optional Provider API Key** (or OAuth) | User-supplied YouTube Data API v3 key in Settings (or Render backend `YOUTUBE_DATA_API_KEY`); returns explicit capability prompt rather than mock data when unconfigured |

---

## 5. Documented Unsupported & Refused Features

In accordance with project requirements for transparency and policy compliance:

1. **Ad Stripping / Ad-Free Bypass for YouTube & YouTube Music — Refused / Not Supported**:
   WaveChord does not inject ad-blocking scripts into YouTube playback or strip server/client ads. Ad-free YouTube playback inside the official YouTube embed occurs only if the user's Google account genuinely holds an active YouTube Premium entitlement honored by YouTube's embed server.
2. **Background Screen-Off YouTube Playback — Refused / Not Supported**:
   Extracting raw `googlevideo.com` audio streams or playing YouTube `WebView` streams with the screen off without an official YouTube Partner SDK violates YouTube ToS. YouTube videos pause when leaving the app unless Android Picture-in-Picture (PiP) keeps the video visibly displayed on screen. Screen-off background audio is reserved for local device files and explicitly authorized open music (Audius, Internet Archive).
3. **Downloading YouTube Videos or iTunes Previews — Refused / Not Supported**:
   `AuthorizedDownloadManager` programmatically rejects `YOUTUBE_VIDEO` and `ITUNES_PREVIEW` items. Offline downloads work only for Internet Archive Creative Commons / Public Domain files and creator-permitted Audius tracks.
4. **Forced 4K Stream Override via IFrame API — Not Supported by YouTube**:
   YouTube deprecated `setPlaybackQuality()` in the official IFrame Player API; YouTube automatically selects adaptive resolution up to the highest bitrate supported by bandwidth and viewport size. WaveChord displays the active/available quality metadata reported by the player without bypassing stream protections.
5. **Global YouTube Keyword Search Without Credentials — Requires Optional OAuth or API Key**:
   Official YouTube Data API v3 `search.list` requires either an OAuth Bearer token or a YouTube Data API v3 key. Without either, WaveChord searches subscribed YouTube RSS feeds, resolves pasted YouTube URLs via oEmbed, and searches open music catalogs (Audius, MusicBrainz, iTunes, Internet Archive, Local MediaStore)—never silently substituting mock results.
6. **Live Emulator / Physical Device Runtime Execution — Not Executed in This Environment**:
   Hardware CPU virtualization is disabled on this host (`VirtualizationFirmwareEnabled = False`) and no physical Android device is attached over ADB (`adb devices` empty). Verification covers full compilation, R8 release minification, `apksigner` verification, and `21` automated JVM/Robolectric/Room/MockWebServer/Compose tests plus `3` Node backend tests. Live on-device WebView YouTube IFrame playback, Google Play Services Credential Manager dialogs, and system PiP transitions should be smoke-tested on a physical Android phone by installing `app-debug.apk` or `app-release.apk`.
