import test from 'node:test';
import assert from 'node:assert/strict';
import { freshnessScore, growthScore, rankVideos } from './discovery.mjs';
import { createDiscoveryService } from './discovery.mjs';

test('freshness decays by half every 24 hours and clamps invalid ages', () => {
  assert.equal(freshnessScore(0), 100);
  assert.equal(freshnessScore(24), 50);
  assert.equal(freshnessScore(-3), 100);
  assert.equal(freshnessScore(Number.NaN), 0);
});

test('growth score rejects first samples, resets and short intervals', () => {
  assert.equal(growthScore(null, { viewCount: 100 }, 1), 0);
  assert.equal(growthScore({ viewCount: 200 }, { viewCount: 100 }, 1), 0);
  assert.equal(growthScore({ viewCount: 100 }, { viewCount: 200 }, 0.1), 0);
  assert.ok(growthScore({ viewCount: 20_000 }, { viewCount: 35_000 }, 1) > 50);
});

test('ranking balances signal score and avoids three adjacent videos from one channel', () => {
  const ranked = rankVideos([
    { videoId: 'a', channelId: 'one', freshness: 100, trending: 100, growth: 100, personal: 100, discovery: 0 },
    { videoId: 'b', channelId: 'one', freshness: 90, trending: 90, growth: 90, personal: 90, discovery: 0 },
    { videoId: 'b', channelId: 'one', freshness: 90, trending: 90, growth: 90, personal: 90, discovery: 0 },
    { videoId: 'c', channelId: 'one', freshness: 80, trending: 80, growth: 80, personal: 80, discovery: 0 },
    { videoId: 'd', channelId: 'two', freshness: 20, trending: 20, growth: 20, personal: 20, discovery: 100 },
  ]);
  assert.equal(ranked[0].videoId, 'a');
  assert.deepEqual(ranked.map(({ videoId }) => videoId), ['a', 'b', 'd', 'c']);
  assert.equal(ranked.length, new Set(ranked.map(({ videoId }) => videoId)).size);
});

test('concurrent latest refreshes share one search request and stale cache survives upstream errors', async () => {
  let clock = Date.now();
  let searchCalls = 0;
  let fail = false;
  const fetchImpl = async (url) => {
    const parsed = new URL(String(url));
    if (parsed.pathname.endsWith('/search')) {
      searchCalls += 1;
      if (fail) return new Response(JSON.stringify({ error: { message: 'temporary outage' } }), { status: 503 });
      return new Response(JSON.stringify({ items: [{ id: { videoId: 'cachedVid01' } }] }), { status: 200 });
    }
    return new Response(JSON.stringify({ items: [{ id: 'cachedVid01', snippet: { title: 'Cached', channelTitle: 'Creator', publishedAt: new Date(clock).toISOString() }, statistics: { viewCount: '100' } }] }), { status: 200 });
  };
  const service = createDiscoveryService({
    env: { YOUTUBE_DATA_API_KEY: 'key', DISCOVERY_LATEST_TTL_SECONDS: '5' },
    fetchImpl, now: () => clock,
  });
  try {
    const firstPair = await Promise.all([
      service.getHomeFeed({ region: 'IN', feedType: 'latest' }),
      service.getHomeFeed({ region: 'IN', feedType: 'latest' }),
    ]);
    assert.equal(searchCalls, 1);
    assert.equal(firstPair[0].sections[0].videos[0].videoId, 'cachedVid01');
    clock += 10_000;
    fail = true;
    const stale = await service.getHomeFeed({ region: 'IN', feedType: 'latest' });
    assert.equal(stale.isStale, true);
    assert.equal(stale.sections[0].videos[0].videoId, 'cachedVid01');
    assert.match(stale.refreshError, /temporary outage/);
  } finally { service.close(); }
});

test('search quota budget stops discovery calls before the upstream request', async () => {
  let upstreamCalls = 0;
  const service = createDiscoveryService({
    env: { YOUTUBE_DATA_API_KEY: 'key', YOUTUBE_SEARCH_DAILY_BUDGET: '1' },
    fetchImpl: async () => { upstreamCalls += 1; return new Response(JSON.stringify({ items: [] }), { status: 200 }); },
  });
  try {
    assert.equal(service.reserveSearchCall(), true);
    assert.equal(service.reserveSearchCall(), false);
    assert.equal(upstreamCalls, 0);
    assert.equal(service.getDiagnostics().searchCallsToday, 1);
  } finally { service.close(); }
});

test('regional trending uses videos.list mostPopular and drops invalid upstream video IDs', async () => {
  let requested;
  const service = createDiscoveryService({
    env: { YOUTUBE_DATA_API_KEY: 'key' },
    fetchImpl: async (url) => {
      requested = new URL(String(url));
      return new Response(JSON.stringify({ items: [
        { id: 'validVid001', snippet: { title: 'Popular', channelTitle: 'Creator', publishedAt: new Date().toISOString() }, statistics: { viewCount: '100' } },
        { id: 'invalid', snippet: { title: 'Bad row' } },
      ] }), { status: 200 });
    },
  });
  try {
    const feed = await service.getHomeFeed({ region: 'JP', feedType: 'trending' });
    assert.equal(requested.pathname.endsWith('/videos'), true);
    assert.equal(requested.searchParams.get('chart'), 'mostPopular');
    assert.equal(requested.searchParams.get('regionCode'), 'JP');
    assert.equal(requested.searchParams.get('maxResults'), '50');
    assert.deepEqual(feed.sections[0].videos.map(({ videoId }) => videoId), ['validVid001']);
  } finally { service.close(); }
});

test('manual refresh is shared and throttled while cursors page through cached results', async () => {
  let clock = Date.now();
  let searchCalls = 0;
  const fetchImpl = async (url) => {
    const parsed = new URL(String(url));
    if (parsed.pathname.endsWith('/search')) {
      searchCalls += 1;
      return new Response(JSON.stringify({ items: Array.from({ length: 25 }, (_, i) => ({ id: { videoId: `abcde${String(i).padStart(6, '0')}` } })) }), { status: 200 });
    }
    const ids = parsed.searchParams.get('id').split(',');
    return new Response(JSON.stringify({ items: ids.map((id, i) => ({ id, snippet: { title: `Video ${i}`, channelTitle: 'Creator', publishedAt: new Date(clock).toISOString() }, statistics: { viewCount: '100' } })) }), { status: 200 });
  };
  const service = createDiscoveryService({ env: { YOUTUBE_DATA_API_KEY: 'key', DISCOVERY_LATEST_TTL_SECONDS: '3600' }, fetchImpl, now: () => clock });
  try {
    const first = await service.getHomeFeed({ feedType: 'latest' });
    const second = await service.getHomeFeed({ feedType: 'latest', pageToken: first.nextPageToken });
    assert.equal(first.sections[0].videos.length, 20);
    assert.equal(second.sections[0].videos.length, 5);
    assert.equal(second.sections[0].videos[0].videoId, 'abcde000020');
    await service.getHomeFeed({ feedType: 'latest', forceRefresh: true });
    assert.equal(searchCalls, 1);
    clock += 121_000;
    await service.getHomeFeed({ feedType: 'latest', forceRefresh: true });
    assert.equal(searchCalls, 2);
  } finally { service.close(); }
});
