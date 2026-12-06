# WaveChord Google Cloud, OAuth & Backend Configuration Guide

WaveChord builds and runs **out of the box with zero API keys** for YouTube RSS discovery, pasted YouTube URL oEmbed resolution, official YouTube IFrame playback, Audius, Internet Archive CC, iTunes Previews, MusicBrainz, LRCLIB lyrics, and local device audio.

To enable **Google Sign-In**, **YouTube OAuth (`youtube.readonly`)**, and **Global YouTube Data API v3 Search & Trending**, follow the steps below. Never commit real keys or client IDs to Git.

---

## 1. Google Cloud Project Setup
1. Open [Google Cloud Console](https://console.cloud.google.com/) and select or create a project for **WaveChord**.
2. Go to **APIs & Services -> Library** and enable:
   - **YouTube Data API v3**
3. Go to **Google Auth Platform / OAuth consent screen**:
   - Choose **External** (or Internal for Workspace).
   - App name: `WaveChord`
   - Support email & Developer contact email: your email.
   - Add Scopes:
     - `openid`
     - `email`
     - `profile`
     - `https://www.googleapis.com/auth/youtube.readonly`
   - While in **Testing** mode, add your Google account(s) under **Test users** (or submit for Google OAuth verification before public release because `youtube.readonly` is a sensitive scope).

---

## 2. Create OAuth 2.0 Client IDs

### A. Web Application Client ID (Required for Android Credential Manager Sign-In)
1. Go to **APIs & Services -> Credentials -> Create Credentials -> OAuth client ID**.
2. Application type: **Web application** (e.g., `WaveChord Credential Manager`).
3. Copy the generated **Client ID** (`...apps.googleusercontent.com`).
4. Add to `local.properties` (never committed):
   ```properties
   GOOGLE_SERVER_CLIENT_ID=<YOUR_WEB_CLIENT_ID>.apps.googleusercontent.com
   ```

### B. Android Client ID (Required for AppAuth YouTube OAuth PKCE)
1. Get your signing certificate SHA-1 (and SHA-256) fingerprint:
   ```powershell
   keytool -list -v -keystore "$env:USERPROFILE\.android\debug.keystore" -alias androiddebugkey -storepass android -keypass android
   ```
   *(If no debug keystore exists yet, Android Studio / Gradle creates it on first debug signing run, or check your release keystore for release builds.)*
2. Create an **Android** OAuth client ID for **each** package name you install:
   - Debug build package: `com.wavechord.app.debug` + Debug SHA-1
   - Release build package: `com.wavechord.app` + Release SHA-1
3. Enable **Custom URI scheme** / redirect support as handled by AppAuth (`com.wavechord.app:/oauth2redirect`, already configured via `appAuthRedirectScheme = "com.wavechord.app"` in `app/build.gradle.kts`).
4. Add to `local.properties` (or paste into **Settings -> Optional Provider Credentials** inside the app):
   ```properties
   GOOGLE_OAUTH_ANDROID_CLIENT_ID=<YOUR_ANDROID_CLIENT_ID>.apps.googleusercontent.com
   ```

---

## 3. Backend Server-Side YouTube API Key (`wavechord-backend` on Render)
Using a server-side API key on Render keeps the key out of the Android APK and enables response caching across users.

1. In Google Cloud Console -> **Credentials -> Create Credentials -> API key**.
2. Restrict the API key:
   - **API restrictions**: Restrict key to **YouTube Data API v3** only.
3. In your Render dashboard for **`wavechord-backend`** (`https://wavechord-backend.onrender.com`):
   - Add / update Environment Variables:
     - `YOUTUBE_DATA_API_KEY` = `<YOUR_YOUTUBE_DATA_API_KEY>`
     - `YOUTUBE_REGION_CODE` = `US` *(or your preferred ISO 3166-1 alpha-2 region)*
     - `CACHE_TTL_SECONDS` = `600`
     - `ALLOWED_ORIGINS` = `*`
4. Deploy the latest `main` branch (`rootDir: backend`, `startCommand: npm start`).
5. Verify live health:
   ```powershell
   Invoke-RestMethod "https://wavechord-backend.onrender.com/health"
   ```
   Confirm `"youtubeSearchConfigured": true`.

---

## 4. Optional Local Build Overrides (`local.properties`)
`local.properties` is git-ignored. Example full local setup:
```properties
sdk.dir=C\:\\Users\\<you>\\AppData\\Local\\Android\\Sdk
GOOGLE_SERVER_CLIENT_ID=<WEB_CLIENT_ID>.apps.googleusercontent.com
GOOGLE_OAUTH_ANDROID_CLIENT_ID=<ANDROID_CLIENT_ID>.apps.googleusercontent.com
# Optional only if you want direct client API calls without the Render backend:
# YOUTUBE_DATA_API_KEY=<YOUR_API_KEY>
```
