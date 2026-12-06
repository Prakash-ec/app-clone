# WaveChord — Policy-Compliant Android Music & Video Player + Render Backend

WaveChord is a clean-room, API-key-free-first Android application (Kotlin, Jetpack Compose, Material 3, Media3, Room, WorkManager, Credential Manager, Android Keystore) paired with an optional lightweight Node.js backend ready for Render deployment.

## Architecture & Modules

- `:core:model` — Pure Kotlin domain models, `AuthTier` capability matrix, `LrcParser`, `YouTubeUrlParser`, XXE-safe `RssAtomParser`, `AccountTransitionRules`, and constant-power `CrossfadeMath`.
- `:core:auth` — Android Keystore AES-256-GCM encrypted token vault (`EncryptedSessionStore`), official Android Credential Manager Google Sign-In, and AppAuth-Android OAuth 2.0 PKCE (`youtube.readonly`).
- `:core:database` — Room SQLite persistence for subscribed RSS feeds, discovery cache, local tracks, mixed-source playlists, favorites, playback history, authorized downloads, and cached lyrics.
- `:core:network` — Independent, replaceable providers:
  - **No API Key**: YouTube Public Atom RSS Feeds, YouTube oEmbed, Audius Open Music, MusicBrainz + Cover Art Archive, iTunes 30s Previews, Internet Archive Creative Commons Audio, LRCLIB Synced Lyrics.
  - **Optional OAuth / Optional API Key**: YouTube Data API v3 (`search.list`, `videos.list`, `channels.list`, `playlists.list`).
- `:core:library` — `MediaStore.Audio.Media` + Storage Access Framework (SAF) scanner, local `.lrc` sidecar reader, and `WorkManager` offline download engine strictly limited to Creative Commons / Public Domain / creator-downloadable audio.
- `:player:youtube` — Hardened `WebViewAssetLoader` host running the official YouTube IFrame Player API with custom Compose overlay controls, captions, playback speed, fullscreen, and native Android Picture-in-Picture (`PictureInPictureParams`).
- `:player:media3` — `MediaLibraryService` (`WaveChordPlaybackService`), `SessionPlayerFacade` (`SimpleBasePlayer`), dual-`ExoPlayer` constant-power `CrossfadeEngine` (0–12s), pure-Kotlin 5-band parametric `WaveChordEqualizerProcessor`, and `AudioCacheManager` scoped strictly to authorized open audio.
- `:app` — Jetpack Compose Material 3 UI with Haze frosted-glass bars, Palette dynamic artwork tinting, and full Discovery, Search, Video, Music, Library, Playlists, and Settings flows.
- `backend/` — Zero-dependency Node 20+ server + `render.yaml` + `.env.example` for optional Render deployment.

## Honest Compliance Boundaries & Unsupported Features

WaveChord strictly avoids YouTube Terms of Service violations and GPL/AGPL contamination:
- **No ad stripping or ad blocking**: Ad-free YouTube playback occurs only if YouTube serves ad-free streams for an account holding a genuine YouTube Premium entitlement inside the official embed.
- **No background screen-off YouTube audio / no YouTube video downloading**: YouTube videos play only inside the visible official IFrame embed or Android Picture-in-Picture. Background playback and offline downloads apply strictly to local device audio, Internet Archive CC/Public Domain tracks, and creator-downloadable Audius tracks.
- **No forced 4K override / no BotGuard or cipher extraction**: YouTube IFrame API controls adaptive resolution automatically (`setPlaybackQuality` was deprecated by YouTube).

## Deploying Backend on Render

1. Push this repository to `https://github.com/Prakash-ec/app-clone`.
2. In Render, create a new **Blueprint** or **Web Service** pointing at the repository (`render.yaml` configures `rootDir: backend`, `npm start`, and `/health`).
3. Optional Environment Variables in Render:
   - `YOUTUBE_DATA_API_KEY` — Enables cached `/api/youtube/search` without baking a key into the APK.
   - `APK_DOWNLOAD_URL` — Public release APK link returned by `/api/apk-info`.

## Building the Android APK

```bash
./gradlew testDebugUnitTest :core:model:test assembleDebug assembleRelease
```

Optional build-time credentials in `local.properties` (never committed):
```properties
GOOGLE_SERVER_CLIENT_ID=...
GOOGLE_OAUTH_ANDROID_CLIENT_ID=...
YOUTUBE_DATA_API_KEY=...
```
