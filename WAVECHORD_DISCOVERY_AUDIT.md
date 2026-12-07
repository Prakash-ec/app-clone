# WaveChord Discovery and Home Feed Audit

**Date:** 2026-12-07 (Asia/Calcutta)
**Scope:** Android repository, discovery UI and ViewModel; Room cache; backend YouTube routes, deployment configuration and tests.

## Executive finding

Home does attempt a forced refresh at application startup and exposes a manual refresh button. The stale appearance is caused by freshness being invisible and several cache layers retaining old content: Android deliberately emits stale Room cache immediately, while the backend independently serves shared YouTube RSS/trending responses from a 600-second in-memory TTL cache. A force refresh bypasses the Android cache but does not invalidate the backend cache. A refresh can therefore complete successfully with unchanged results. The Home screen has no “updated” metadata to distinguish that response from newly fetched content.

## Android flow

- `MainViewModel.init` calls `refreshDiscovery(force = true)` after loading the session. The Home refresh button calls the same operation. Category changes call it without force.
- `WaveChordRepository.observeDiscoveryHome` emits stale `discovery_cache` rows before making requests. This is intentional stale-while-revalidate behavior and does not block rendering.
- On forced refresh, RSS and Audius/Internet Archive skip their Android fresh-cache shortcut. RSS results are persisted to Room with a 15-minute TTL. Reads on refresh failure fall back to stale rows.
- The repository separately requests regional trending with `videos.list` and, when a user profile supplies keywords, runs a `search.list` query for personalization. Account subscriptions, likes and watch history inform query construction. There is no Home feed API or backend scheduler.
- Feed IDs are deduplicated in the in-memory combined list with `youtubeVideoId ?: id`. Room’s generic discovery cache has a primary key on cache key, but feed videos themselves are serialized payloads rather than individual indexed video rows. No Home pagination is wired through this flow.
- Room cache timestamps exist (`fetchedAtMs`, `ttlMs`) but are not included in `DiscoverySnapshot` or displayed by `DiscoverScreen`. Refresh status is a Boolean; the refresh job clears it in `finally`, while most upstream errors are folded into empty lists or notes. The Home empty state offers retry, but a stale non-empty result can hide a failed refresh.
- Database observation is lifecycle-independent for feed subscriptions, but Home discovery itself is a one-shot flow collected by the ViewModel; it is not backed by an observed Room feed table. This matches the current JSON cache storage model.

## Backend behavior

- `/api/youtube/rss` fetches official YouTube RSS and caches it in a process-local `TtlCache`. `render.yaml` sets `CACHE_TTL_SECONDS=600`. A client force refresh does not bypass this cache.
- `/api/youtube/trending` uses official `videos.list(chart=mostPopular)` and caches by region/category/page token for the same 600 seconds. It currently caps `maxResults` at 25 even though the upstream method supports up to 50.
- `/api/youtube/search` uses official `search.list`, caches only unauthenticated requests, and enriches search results with `videos.list`. The app’s discovery call uses relevance ordering, not date ordering. Search itself has no server request budget, rotation policy, or per-method diagnostics.
- The cache is per process, volatile, and has no refresh lock, stale-if-error, scheduler, persistent snapshots, ETag handling, or cache-age response header. Concurrent misses for the same key can duplicate upstream calls.
- Search/trending backend failures are represented as sealed client outcomes, but discovery often converts them to empty lists. The final screen can show stale content without an error indication.
- There is no `/api/feed/home`, rising-video measurement, snapshot history, diversity reranker, admin quota diagnostics, or backend personalization profile.
- Current deployments include uncommitted work in the same repository (notably media uploads/offline playback and account-scoped subscriptions). This audit did not modify or stage those existing changes.

## Quota and API constraints

The current official YouTube Data API documentation says projects have a default separate `search.list` bucket of 100 calls/day and a combined 10,000 units/day for other methods; each `search.list` call costs one unit in its separate bucket, and each additional page is another call. `videos.list` is a one-unit read method and supports up to 50 IDs per `id` request; `chart=mostPopular` accepts region and category parameters. These allocations are defaults and must be checked in the owning Google Cloud project. Sources: [quota calculator](https://developers.google.com/youtube/data/determine_quota_cost), [search.list](https://developers.google.com/youtube/data/reference/rest/v3/search/list), [videos.list](https://developers.google.com/youtube/data/reference/rest/v3/videos/list).

## Evidence-ranked root causes

1. **Backend cache masks a forced refresh (high confidence):** Android bypasses its own TTL on `forceRefresh`, while backend RSS/trending endpoints still return the same 10-minute cached response.
2. **Staleness is not visible (high confidence):** no fetched-at value reaches Home UI; old cached rows and fresh rows render identically.
3. **Discovery inputs do not prioritize newest uploads (high confidence):** curated channel RSS is chronological, but the personalized search query uses relevance; there is no date-ordered keyword discovery job.
4. **Errors disappear behind usable old data (high confidence):** several repository branches fall back to stale cache or empty lists and the UI does not expose refresh errors alongside existing content.
5. **Scale and resilience gaps (high confidence):** process-local cache, no refresh locking/scheduler/quota counters, no statistics history, and no cursor pagination in Home.

## Audit conclusion

The app does not simply skip refresh. It refreshes on startup and manually, but layered caching and relevance-first inputs can return the same videos while providing no timestamp or explicit stale/error state. A reliable fix needs a shared backend discovery cache with explicit freshness metadata and quota control, plus an Android response/cache contract that preserves the cached feed while surfacing refresh status and errors. Database migration is not required for an initial cache-contract correction; durable trending snapshots and rising scores would require deliberate backend storage and lifecycle design.

## Implemented in this pass

### Architecture

```mermaid
flowchart LR
  A[Android Home] -->|cached Room feed first| B[WaveChordRepository]
  B -->|GET /api/feed/home| C[WaveChord backend]
  C --> D[Shared process cache + refresh locks]
  D -->|videos.list mostPopular| E[YouTube Data API v3]
  D -->|search.list order=date, quota limited| E
  D --> F[Freshness, growth, rank and diversity]
  C -->|sections + generatedAt + stale/error| B
  B -->|deduplicated feed cache| G[Room discovery_cache]
  B --> H[local OAuth/search/favorite signals]
  H --> A
```

### Backend Home API

`GET /api/feed/home?region=IN&language=en&category=10&feedType=personalized&pageToken=...&refresh=1`

`region` accepts `IN`, `US`, `GB`, `JP`, and `KR`. Feed types are `personalized`, `latest`, `trending`, `music`, `movies`, `gaming`, `technology`, and `education`. Responses contain `feedVersion`, `region`, `generatedAt`, `lastSuccessfulRefreshAt`, `isStale`, `refreshError`, non-empty sections, and an opaque page token. Empty results or missing API configuration return an error status instead of successful empty content. `GET /api/admin/discovery` requires `Authorization: Bearer <DISCOVERY_ADMIN_TOKEN>` and reports method counters, daily search budget, cache age/count, failures, latency, active refreshes, ranking time and discovered-video count. It never returns credentials.

### Refresh and quota settings

- Trending snapshots refresh at a 15-minute TTL; one default-region chart call costs one `videos.list` unit. Scheduler checks every 60 seconds with up to 10% jitter.
- Latest discovery refreshes hourly, rotating through a seven-query registry. A query uses `search.list(order=date, publishedAfter=7 days ago, regionCode, relevanceLanguage)` followed by one batched `videos.list` for details.
- Explicit refresh is shared and cooled down for 120 seconds per region/category cache key. Refreshes deduplicate in flight and use bounded exponential retry backoff with jitter and stale-if-error.
- `YOUTUBE_SEARCH_DAILY_BUDGET` defaults to 40 and is capped at 100. The backend search route and scheduled discovery share this in-process counter. The quota day follows Pacific Time. Configure `DISCOVERY_TRENDING_TTL_SECONDS`, `DISCOVERY_LATEST_TTL_SECONDS`, `DISCOVERY_SCHEDULER_TICK_SECONDS`, `DISCOVERY_FORCE_COOLDOWN_SECONDS`, `DISCOVERY_WEIGHT_FRESHNESS`, `DISCOVERY_WEIGHT_TRENDING`, `DISCOVERY_WEIGHT_GROWTH`, `DISCOVERY_WEIGHT_PERSONAL`, and `DISCOVERY_WEIGHT_DISCOVERY` on Render to tune behavior.
- Expected steady-state for one region with no category browsing: about 96 chart `videos.list` calls/day, 24 latest `search.list` calls/day, and up to 24 batched detail `videos.list` calls/day (about 120 units/day in the combined read bucket). The separate search bucket uses about 24 of its 100 default daily calls, before user searches. Manual/category refreshes can increase this until the shared 40-call safety budget is reached. Official defaults and costs are subject to the Google Cloud project’s quota configuration. [Quota calculator](https://developers.google.com/youtube/data/determine_quota_cost).

### Ranking

`score = 0.25*freshness + 0.25*trending + 0.20*growth + 0.20*personal + 0.10*discovery`, with environment-configurable weights. Freshness is `100 * 2^(-ageHours / 24)`. Growth is a bounded combination of hourly absolute view growth and relative percentage growth; it requires at least a 15-minute sample interval, uses a one-hour-or-longer retained baseline, and ignores first observations and counter resets. New video IDs receive a discovery boost. The recommended section deduplicates IDs and reranks to avoid more than two adjacent videos from one channel. Chart sections retain YouTube chart order. Android keeps query/favorite signals local and places locally relevant results first; no watch history is uploaded.

### Android and storage

Android reads its last backend Home rows from the existing Room `discovery_cache`, shows them before network completion, calls the new endpoint, normalizes/deduplicates by video ID, writes refreshed rows back to Room, and publishes the returned freshness/error metadata. Home now shows “Updated X min ago” or an honest stale/refresh-failed label with retry. Existing RSS, OAuth search, player and other providers remain fallback paths. No Room schema migration was added: the cache is already JSON keyed by `cacheKey` and is sufficient for this response cache.

### Files changed for discovery

- Added `backend/discovery.mjs` and `backend/discovery.test.mjs`.
- Updated `backend/server.mjs`, `backend/server.test.mjs`, and `backend/package.json` for the endpoint, protected diagnostics, quota guard, integration tests, and test discovery.
- Updated `core/network/.../WaveChordBackendClient.kt` and added `WaveChordBackendClientTest.kt` for typed parsing.
- Updated `app/.../WaveChordRepository.kt` and `app/.../DiscoverScreen.kt` for cache-first feed integration and refresh metadata.
- Added `docs/superpowers/plans/2026-12-07-wavechord-discovery.md`.

## Verification and release status

- `npm test`: **18 passed, 0 failed**.
- `:core:network:testDebugUnitTest` and `:app:compileDebugKotlin`: passed.
- Requested Gradle tasks: after a standalone `clean`, `testDebugUnitTest :core:model:test assembleDebug` completed successfully. Running `clean` in the same parallel Gradle invocation initially raced output deletion with build tasks; the sequential rerun passed.
- `git diff --check`: passed.
- Physical device test: unavailable; `adb devices -l` reported no attached device.
- Production deployment: not performed. The live backend health endpoint is currently healthy and reports YouTube API configured, but the live `/api/feed/home` endpoint returns 404, confirming the deployed service has not received this change. The repository had pre-existing unrelated uncommitted changes across Android and backend files; none were discarded or bundled into a deployment.

## Known limitations

- Discovery cache, quota counters, retry state, and statistics baselines are process-local. Render restarts or multiple instances reset/split them; rising scores need repeat observations and do not persist across restart. No database migration was added for discovery history.
- Rising scores currently use view-count growth only. Like/comment growth and historical chart movement are returned as metadata candidates but are not used in the growth formula.
- The backend `for-you` list has no server-side user profile (`personal` is zero); Android’s existing local interest search and likes are prepended, but explicit category affinities, “not interested” suppression, seen-video suppression, reset/disable controls, and recommendation sections are not implemented.
- The Compose screen still renders a flat video list and the current category chips; it shows refresh age/error but does not yet render the backend sections as separate carousels or add the full requested Latest/Movies/Education chip set, new-content indicator, pull gesture, or Home pagination UI.
- The `language` request parameter is accepted but not used to alter discovery. Search query rotation and category mappings are intentionally small and need validation against the production audience.
- No Render deployment, quota-console inspection, admin token setup, or physical-device verification was possible from this checkout. The live endpoint must be deployed before the app can consume the new feed contract.
