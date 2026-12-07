# WaveChord Discovery Feed Implementation Plan

**Goal:** Make WaveChord Home return fresh, ranked public YouTube metadata with honest cache and refresh state while preserving the app’s local personalization and existing playback.

**Architecture:** Add a backend discovery service that owns shared trending/latest caches, scheduled refreshes, locks, quota counters, snapshot-based rising scores and a structured Home endpoint. Extend the Android backend client and repository to consume that response without removing cached Room results or local history-based signals. Keep existing RSS and media/player paths intact.

**Tech Stack:** Node.js 20, YouTube Data API v3, Kotlin, OkHttp, Room, Jetpack Compose, existing test runners.

**Spec:** `WAVECHORD_DISCOVERY_AUDIT.md` and the user-pasted WaveChord discovery request.

## Global Constraints

- Search calls are limited and must be budgeted; API keys stay on Render.
- All recommendations use public YouTube metadata and user-authorized/local signals.
- Preserve official YouTube IFrame Player, OAuth, Media3, Audius, Internet Archive, local media, library, playlists, favorites, lyrics, navigation, and security configuration.
- Preserve all pre-existing uncommitted changes in the checkout.

## Review Focus

- Backend restart loses in-memory snapshots; response must identify missing/stale refresh state.
- Search quota exhaustion must return stale usable data and explain the state.
- Zero/negative view deltas and first observations must not create false rising labels.
- Duplicate IDs across sections must not cause duplicate Home rows.
- Missing API configuration and unsupported chart/category must fail gracefully.

### Task 1: Backend discovery and feed contract

**Files:**
- Create `backend/discovery.mjs`
- Modify `backend/server.mjs`
- Modify `backend/server.test.mjs`
- Create `backend/discovery.test.mjs`

**Interfaces:**
- `createDiscoveryService({ env, fetchImpl, now })`
- `getHomeFeed({ region, feedType, category, pageToken })`
- Export pure `freshnessScore`, `growthScore`, and `rankVideos` helpers.
- `GET /api/feed/home` returns feed version, region, generated/last-success times, stale/error metadata, sections, and cursor.

- [x] Test regional chart calls, latest-date search/cache, stale-if-error, refresh lock, quota, pagination/force cooldown, growth/freshness, diversity, invalid IDs and protected diagnostics.
- [x] Run tests to observe the expected failures.
- [x] Implement shared scheduled caches and endpoint.
- [x] Run backend tests.

### Task 2: Android feed integration and truthful refresh state

**Files:**
- Modify `core/network/src/main/kotlin/com/wavechord/core/network/WaveChordBackendClient.kt`
- Modify `app/src/main/kotlin/com/wavechord/app/data/WaveChordRepository.kt`
- Modify `app/src/main/kotlin/com/wavechord/app/ui/MainViewModel.kt`
- Modify `app/src/main/kotlin/com/wavechord/app/ui/screens/DiscoverScreen.kt`
- Add focused repository/client tests where existing seams allow.

**Interfaces:**
- Add a typed backend Home feed result carrying freshness, stale/error state, and sections.
- Retain cached Room fallback immediately and publish fresh rows by stable video ID.

- [x] Add tests for parsing the structured backend response and refresh metadata.
- [x] Run the tests to observe expected failures.
- [x] Consume the endpoint while retaining RSS/offline fallback and local personalization.
- [x] Surface “updated”/stale/error/retry state without blocking initial rendering.
- [x] Run Android unit tests and assemble Debug.

### Task 3: Diagnostics and final audit

**Files:**
- Modify backend diagnostics and deployment configuration only when required.
- Update `WAVECHORD_DISCOVERY_AUDIT.md` with delivered scope and measured results.

- [x] Verify quota counters are protected and no key is exposed.
- [x] Run requested backend and Android commands; record device test/deployment blockers honestly.
- [x] Review the final diff against the existing dirty working tree.

## Scope boundary

This initial delivery uses process-local backend metadata and statistics snapshots because no discovery database abstraction exists in the audited repository. Rising scores become available after repeated successful backend snapshots; persistence across Render restarts and synchronized user profiles remain future work unless existing production storage is explicitly suitable and available.
