const DEFAULT_WEIGHTS = Object.freeze({ freshness: 0.25, trending: 0.25, growth: 0.20, personal: 0.20, discovery: 0.10 });
const VIDEO_ID_REGEX = /^[A-Za-z0-9_-]{11}$/;
const KEYWORDS = [
  { q: 'Tamil movie trailer teaser', language: 'ta' },
  { q: 'Tamil new song music video', language: 'ta' },
  { q: 'India technology science', language: 'en' },
  { q: 'India gaming esports', language: 'en' },
  { q: 'India education news sports', language: 'en' },
  { q: 'Indian cinema music', language: 'en' },
  { q: 'global trending topics', language: 'en' },
];

export function freshnessScore(ageHours) {
  if (!Number.isFinite(ageHours)) return 0;
  return Math.max(0, Math.min(100, 100 * (2 ** (-Math.max(0, ageHours) / 24))));
}

export function growthScore(previous, current, elapsedHours) {
  if (!previous || !current || !Number.isFinite(elapsedHours) || elapsedHours < 0.25) return 0;
  const before = Number(previous.viewCount);
  const after = Number(current.viewCount);
  if (!Number.isFinite(before) || !Number.isFinite(after) || before < 0 || after < before) return 0;
  const viewsPerHour = (after - before) / elapsedHours;
  const relativePercent = (after - before) / Math.max(before, 1);
  return Math.max(0, Math.min(100, (Math.log1p(viewsPerHour) / Math.log1p(100_000)) * 75 + Math.min(relativePercent, 1) * 25));
}

function weightedScore(video, weights) {
  return ['freshness', 'trending', 'growth', 'personal', 'discovery']
    .reduce((score, key) => score + (Number(video[key]) || 0) * (Number(weights[key]) || 0), 0);
}

export function rankVideos(videos, { weights = DEFAULT_WEIGHTS, maxPerChannel = 2 } = {}) {
  const unique = [...new Map(videos.filter((video) => video?.videoId).map((video) => [video.videoId, video])).values()]
    .map((video) => ({ ...video, score: weightedScore(video, weights) }))
    .sort((a, b) => b.score - a.score);
  const ranked = [];
  let streakChannel = null;
  let streak = 0;
  while (unique.length) {
    let index = unique.findIndex((video) => video.channelId !== streakChannel || streak < maxPerChannel);
    if (index < 0) index = 0;
    const [next] = unique.splice(index, 1);
    ranked.push(next);
    if (next.channelId && next.channelId === streakChannel) streak += 1;
    else { streakChannel = next.channelId || null; streak = next.channelId ? 1 : 0; }
  }
  return ranked;
}

function dayKey(now) {
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'America/Los_Angeles', year: 'numeric', month: '2-digit', day: '2-digit' }).format(new Date(now));
}

function safePageOffset(token) {
  if (!token) return 0;
  try {
    const offset = Number(Buffer.from(token, 'base64url').toString('utf8'));
    return Number.isInteger(offset) && offset >= 0 ? offset : 0;
  } catch { return 0; }
}

export function createDiscoveryService({ env = process.env, fetchImpl = globalThis.fetch, now = Date.now } = {}) {
  const apiKey = env.YOUTUBE_DATA_API_KEY?.trim() || '';
  const latestTtlMs = Math.max(5, Number(env.DISCOVERY_LATEST_TTL_SECONDS) || 3600) * 1000;
  const trendingTtlMs = Math.max(2, Number(env.DISCOVERY_TRENDING_TTL_SECONDS) || 900) * 1000;
  const searchBudget = Math.min(100, Math.max(1, Number(env.YOUTUBE_SEARCH_DAILY_BUDGET) || 40));
  const weights = Object.fromEntries(Object.keys(DEFAULT_WEIGHTS).map((key) => [
    key,
    Number.isFinite(Number(env[`DISCOVERY_WEIGHT_${key.toUpperCase()}`]))
      ? Math.max(0, Number(env[`DISCOVERY_WEIGHT_${key.toUpperCase()}`]))
      : DEFAULT_WEIGHTS[key],
  ]));
  const cache = new Map();
  const snapshots = new Map();
  const discovered = new Map();
  const chartRanks = new Map();
  const inFlight = new Map();
  const lastForcedRefresh = new Map();
  const retryAfter = new Map();
  const retryDelay = new Map();
  const retryErrors = new Map();
  const forceCooldownMs = Math.max(30, Number(env.DISCOVERY_FORCE_COOLDOWN_SECONDS) || 120) * 1000;
  const counters = { search: 0, videos: 0, failures: 0, cacheHits: 0, deduplicated: 0, upstreamLatencyMs: 0, rankingMs: 0 };
  let counterDay = dayKey(now());
  let rotation = 0;

  const resetQuotaDay = () => {
    const day = dayKey(now());
    if (day !== counterDay) { counterDay = day; counters.search = 0; counters.videos = 0; }
  };
  const reserveSearchCall = () => {
    resetQuotaDay();
    if (counters.search >= searchBudget) return false;
    counters.search += 1;
    return true;
  };
  const request = async (method, params) => {
    if (!apiKey) throw new Error('YOUTUBE_DATA_API_KEY is not configured on the backend.');
    if (method === 'search' && !reserveSearchCall()) throw Object.assign(new Error('Daily YouTube search safety budget is exhausted.'), { quotaExhausted: true });
    if (method === 'videos') counters.videos += 1;
    const url = new URL(`https://www.googleapis.com/youtube/v3/${method}`);
    for (const [key, value] of Object.entries(params)) url.searchParams.set(key, String(value));
    url.searchParams.set('key', apiKey);
    const startedAt = Date.now();
    let response;
    let payload;
    try {
      response = await fetchImpl(url, { headers: { 'User-Agent': 'WaveChordBackend/1.0' } });
      payload = await response.json().catch(() => null);
    } finally {
      counters.upstreamLatencyMs += Date.now() - startedAt;
    }
    if (!response.ok || !payload || typeof payload !== 'object') {
      const reason = payload?.error?.errors?.[0]?.reason;
      throw Object.assign(new Error(payload?.error?.message || `YouTube ${method}.list failed (HTTP ${response.status}).`), {
        statusCode: response.status || 502, reason,
      });
    }
    return payload;
  };

  const normalizeVideos = (items, { region, isChart = false } = {}) => items.map((item, index) => {
    const id = typeof item.id === 'string' ? item.id : item.id?.videoId;
    if (typeof id !== 'string' || !VIDEO_ID_REGEX.test(id)) return null;
    const observedAt = now();
    const firstDiscoveredAt = discovered.get(id) || new Date(observedAt).toISOString();
    discovered.set(id, firstDiscoveredAt);
    const stats = item.statistics || {};
    const previous = snapshots.get(id);
    const elapsedHours = previous ? (observedAt - previous.observedAt) / 3_600_000 : 0;
    const growth = previous ? growthScore(previous, { viewCount: Number(stats.viewCount) }, elapsedHours) : 0;
    const publishedAt = item.snippet?.publishedAt || null;
    const ageHours = publishedAt ? (observedAt - Date.parse(publishedAt)) / 3_600_000 : Number.NaN;
    const row = {
      videoId: id,
      channelId: item.snippet?.channelId || null,
      title: item.snippet?.title || 'YouTube Video',
      description: item.snippet?.description || '',
      thumbnails: item.snippet?.thumbnails || {},
      channelName: item.snippet?.channelTitle || 'YouTube Creator',
      publishedAt,
      duration: item.contentDetails?.duration || null,
      categoryId: item.snippet?.categoryId || null,
      region,
      viewCount: Number.isFinite(Number(stats.viewCount)) ? Number(stats.viewCount) : null,
      likeCount: Number.isFinite(Number(stats.likeCount)) ? Number(stats.likeCount) : null,
      commentCount: Number.isFinite(Number(stats.commentCount)) ? Number(stats.commentCount) : null,
      firstDiscoveredAt,
      lastVerifiedAt: new Date(observedAt).toISOString(),
      chartRank: isChart ? index + 1 : null,
      chartRankMovement: isChart && chartRanks.has(id) ? chartRanks.get(id) - (index + 1) : null,
      freshness: freshnessScore(ageHours),
      trending: Math.max(0, 100 - index * 2),
      growth,
      personal: 0,
      discovery: previous ? 10 : 50,
    };
    if (row.viewCount !== null && (!previous || elapsedHours >= 1 || row.viewCount < previous.viewCount)) {
      snapshots.set(id, { viewCount: row.viewCount, observedAt });
    }
    if (isChart) chartRanks.set(id, index + 1);
    return row;
  }).filter(Boolean);

  const refreshTrending = async (region, category = '') => {
    const key = `trending:${region}:${category}`;
    return deduplicate(key, async () => {
      const params = { part: 'snippet,statistics,contentDetails', chart: 'mostPopular', regionCode: region, maxResults: 50 };
      if (category) params.videoCategoryId = category;
      const payload = await request('videos', params);
      const videos = normalizeVideos(payload.items || [], { region, isChart: true });
      const entry = { videos, fetchedAt: now(), error: null, nextPageToken: payload.nextPageToken || null };
      cache.set(key, entry);
      return entry;
    });
  };

  const refreshLatest = async (region, category = '') => {
    const key = `latest:${region}:${category}`;
    return deduplicate(key, async () => {
      const keyword = category
        ? ({ '10': KEYWORDS[1], '20': KEYWORDS[3], '28': KEYWORDS[2], '25': KEYWORDS[4] }[category] || KEYWORDS[5])
        : KEYWORDS[rotation++ % KEYWORDS.length];
      const publishedAfter = new Date(now() - 7 * 86_400_000).toISOString();
      const search = await request('search', {
        part: 'snippet', type: 'video', order: 'date', publishedAfter,
        regionCode: region, relevanceLanguage: keyword.language, q: keyword.q, maxResults: 25,
      });
      const ids = [...new Set((search.items || []).map((item) => item.id?.videoId).filter(Boolean))];
      let details = [];
      if (ids.length) {
        const payload = await request('videos', { part: 'snippet,statistics,contentDetails', id: ids.join(','), maxResults: 50 });
        details = payload.items || [];
      }
      const entry = { videos: normalizeVideos(details, { region }), fetchedAt: now(), error: null, nextPageToken: search.nextPageToken || null };
      cache.set(key, entry);
      return entry;
    });
  };

  async function deduplicate(key, work) {
    if (inFlight.has(key)) return inFlight.get(key);
    const run = work().then((value) => {
      retryAfter.delete(key);
      retryDelay.delete(key);
      retryErrors.delete(key);
      return value;
    }).catch((error) => {
      counters.failures += 1;
      retryErrors.set(key, error.message);
      const delay = Math.min(15 * 60_000, retryDelay.get(key) || 5_000);
      retryDelay.set(key, Math.min(15 * 60_000, delay * 2));
      retryAfter.set(key, now() + delay + Math.floor(Math.random() * Math.max(1, delay * 0.2)));
      const stale = cache.get(key);
      if (stale) { stale.error = error.message; return stale; }
      return { videos: [], fetchedAt: 0, error: error.message, nextPageToken: null };
    }).finally(() => inFlight.delete(key));
    inFlight.set(key, run);
    return run;
  }

  const section = (id, title, videos) => videos.length ? { id, title, videos } : null;
  async function getHomeFeed({ region = 'IN', feedType = 'personalized', category = '', pageToken = null, forceRefresh = false } = {}) {
    const safeRegion = /^[A-Z]{2}$/.test(region) ? region : 'IN';
    const selectedCategory = String(category || ({ music: '10', movies: '1', gaming: '20', technology: '28', education: '27' }[feedType] || '')).slice(0, 4);
    const includeTrending = feedType !== 'latest';
    const includeLatest = !['trending'].includes(feedType);
    const trendKey = `trending:${safeRegion}:${selectedCategory}`;
    const latestKey = `latest:${safeRegion}:${selectedCategory}`;
    const needs = [];
    const trendCached = cache.get(trendKey);
    const latestCached = cache.get(latestKey);
    const refreshed = new Map();
    const valid = (entry, ttl) => entry && now() - entry.fetchedAt < ttl;
    const shouldRefresh = (key, entry, ttl) => {
      if (now() < (retryAfter.get(key) || 0)) return false;
      const expired = !valid(entry, ttl);
      const lastRefreshAt = Math.max(lastForcedRefresh.get(key) || Number.NEGATIVE_INFINITY, entry?.fetchedAt || Number.NEGATIVE_INFINITY);
      const force = forceRefresh && now() - lastRefreshAt >= forceCooldownMs;
      if (!expired && !force) return false;
      if (force) lastForcedRefresh.set(key, now());
      return true;
    };
    if (includeTrending && shouldRefresh(trendKey, trendCached, trendingTtlMs)) {
      needs.push(refreshTrending(safeRegion, selectedCategory).then((entry) => { refreshed.set(trendKey, entry); }));
    }
    if (includeLatest && shouldRefresh(latestKey, latestCached, latestTtlMs)) {
      needs.push(refreshLatest(safeRegion, selectedCategory).then((entry) => { refreshed.set(latestKey, entry); }));
    }
    await Promise.all(needs);
    if (!needs.length) counters.cacheHits += 1;
    const trend = cache.get(trendKey) || trendCached || refreshed.get(trendKey) || {
      videos: [], fetchedAt: 0, error: retryErrors.get(trendKey),
    };
    const latest = cache.get(latestKey) || latestCached || refreshed.get(latestKey) || {
      videos: [], fetchedAt: 0, error: retryErrors.get(latestKey),
    };
    const start = safePageOffset(pageToken);
    const pageSize = 20;
    const unique = (items) => {
      const deduped = [...new Map(items.map((v) => [v.videoId, v])).values()];
      counters.deduplicated += items.length - deduped.length;
      return deduped;
    };
    const began = now();
    const rising = rankVideos(unique([...trend.videos, ...latest.videos]).filter((v) => v.growth >= 20), { weights });
    const recommended = rankVideos(unique([...latest.videos, ...trend.videos]), { weights });
    counters.rankingMs += now() - began;
    const candidates = [
      includeTrending && section('trending-in', `Trending in ${safeRegion}`, trend.videos),
      includeLatest && section('latest-releases', 'Latest releases', latest.videos),
      includeTrending && section('rising-now', 'Rising fast', rising),
      feedType === 'personalized' && section('for-you', 'Recommended for you', recommended),
    ].filter(Boolean);
    const sections = candidates.map((item) => ({ ...item, videos: item.videos.slice(start, start + pageSize) })).filter((item) => item.videos.length);
    const hasMore = candidates.some((item) => item.videos.length > start + pageSize);
    const successfulTimes = [includeTrending && trend.fetchedAt, includeLatest && latest.fetchedAt].filter(Boolean);
    const errors = [includeTrending && trend.error, includeLatest && latest.error].filter(Boolean);
    const lastSuccessfulRefreshAt = successfulTimes.length ? new Date(Math.max(...successfulTimes)).toISOString() : null;
    const emptyError = candidates.length ? null : 'No videos are available from discovery sources right now.';
    const isStale = Boolean(
      errors.length || emptyError ||
      (includeTrending && now() - trend.fetchedAt >= trendingTtlMs) ||
      (includeLatest && now() - latest.fetchedAt >= latestTtlMs),
    );
    return {
      feedVersion: '1', region: safeRegion, generatedAt: new Date(now()).toISOString(),
      lastSuccessfulRefreshAt, isStale,
      refreshError: errors[0] || emptyError, sections,
      nextPageToken: hasMore ? Buffer.from(String(start + pageSize)).toString('base64url') : null,
    };
  }

  const schedulerIntervalMs = Math.max(30, Number(env.DISCOVERY_SCHEDULER_TICK_SECONDS) || 60) * 1000;
  let timer;
  const scheduleNextRefresh = () => {
    timer = setTimeout(() => {
    const region = env.YOUTUBE_REGION_CODE?.trim() || 'IN';
    const trend = cache.get(`trending:${region}:`);
    const latest = cache.get(`latest:${region}:`);
    if ((!trend || now() - trend.fetchedAt >= trendingTtlMs) && now() >= (retryAfter.get(`trending:${region}:`) || 0)) {
      refreshTrending(region).catch(() => {});
    }
    if ((!latest || now() - latest.fetchedAt >= latestTtlMs) && now() >= (retryAfter.get(`latest:${region}:`) || 0)) {
      refreshLatest(region).catch(() => {});
    }
      scheduleNextRefresh();
    }, schedulerIntervalMs + Math.floor(Math.random() * schedulerIntervalMs * 0.1));
    timer.unref?.();
  };
  scheduleNextRefresh();

  return {
    getHomeFeed,
    reserveSearchCall,
    getDiagnostics() {
      resetQuotaDay();
      return {
        counters: { ...counters }, searchCallsToday: counters.search,
        searchDailyBudget: searchBudget, discoveredVideos: discovered.size,
        cache: [...cache.entries()].map(([key, value]) => ({ key, ageMs: now() - value.fetchedAt, count: value.videos.length })),
        activeRefreshes: inFlight.size,
        lastSuccessfulRefreshAt: [...cache.values()].reduce((a, v) => Math.max(a, v.fetchedAt), 0)
          ? new Date([...cache.values()].reduce((a, v) => Math.max(a, v.fetchedAt), 0)).toISOString() : null,
      };
    },
    close: () => clearTimeout(timer),
  };
}
