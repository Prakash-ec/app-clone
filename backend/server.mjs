import http from 'node:http';
import { URL } from 'node:url';
import fs from 'node:fs';
import path from 'node:path';
import { timingSafeEqual } from 'node:crypto';
import { createMediaService } from './media/media-service.mjs';
import { createDiscoveryService } from './discovery.mjs';

const VIDEO_ID_REGEX = /^[A-Za-z0-9_-]{11}$/;
const CHANNEL_ID_REGEX = /^UC[A-Za-z0-9_-]{20,}$/;
const PLAYLIST_ID_REGEX = /^(PL|UU|UULF|UUSH|OLAK5uy_|RD|LL)[A-Za-z0-9_-]{8,}$/;
const YOUTUBE_READONLY_SCOPE = 'https://www.googleapis.com/auth/youtube.readonly';

/**
 * Load .env file if present in local development (never overrides existing env vars).
 */
export function loadLocalEnv(envPath = path.resolve(process.cwd(), '.env')) {
  if (!fs.existsSync(envPath)) return;
  const lines = fs.readFileSync(envPath, 'utf8').split(/\r?\n/);
  for (const rawLine of lines) {
    const line = rawLine.trim();
    if (!line || line.startsWith('#')) continue;
    const eq = line.indexOf('=');
    if (eq <= 0) continue;
    const key = line.slice(0, eq).trim();
    const val = line.slice(eq + 1).trim();
    if (!(key in process.env)) {
      process.env[key] = val;
    }
  }
}

class TtlCache {
  constructor(ttlMs = 600_000, maxEntries = 250) {
    this.ttlMs = ttlMs;
    this.maxEntries = maxEntries;
    this.map = new Map();
  }

  get(key) {
    const hit = this.map.get(key);
    if (!hit) return null;
    if (Date.now() > hit.expiresAt) {
      this.map.delete(key);
      return null;
    }
    return hit.value;
  }

  set(key, value) {
    if (this.map.size >= this.maxEntries) {
      const oldest = this.map.keys().next().value;
      if (oldest) this.map.delete(oldest);
    }
    this.map.set(key, { value, expiresAt: Date.now() + this.ttlMs });
  }

  get size() {
    return this.map.size;
  }
}

function extractBearerToken(req) {
  const raw = req.headers.authorization;
  if (!raw) return { token: null, malformed: false };
  const match = /^Bearer\s+([A-Za-z0-9._~+/=-]+)$/i.exec(raw.trim());
  if (!match) return { token: null, malformed: true };
  return { token: match[1], malformed: false };
}

function timingSafeTokenEqual(left, right) {
  return timingSafeEqual(Buffer.from(left), Buffer.from(right));
}

function decodeXml(str) {
  return String(str || '')
    .replace(/&amp;/g, '&')
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&quot;/g, '"')
    .replace(/&#39;|&apos;/g, "'")
    .replace(/&#x([0-9a-fA-F]+);/g, (_, hex) => {
      const cp = Number.parseInt(hex, 16);
      return Number.isFinite(cp) ? String.fromCodePoint(cp) : _;
    })
    .replace(/&#(\d+);/g, (_, dec) => {
      const cp = Number.parseInt(dec, 10);
      return Number.isFinite(cp) ? String.fromCodePoint(cp) : _;
    });
}

function parseRssBasic(xml) {
  const entries = [];
  const feedTitleMatch = /<title>([^<]+)<\/title>/.exec(xml);
  const feedTitle = feedTitleMatch ? decodeXml(feedTitleMatch[1].trim()) : 'YouTube Channel';
  const entryRegex = /<entry>([\s\S]*?)<\/entry>/g;
  let m;
  while ((m = entryRegex.exec(xml)) !== null) {
    const block = m[1];
    const vid = /<yt:videoId>([^<]+)<\/yt:videoId>/.exec(block)?.[1]?.trim();
    if (!vid || !VIDEO_ID_REGEX.test(vid)) continue;
    const title = decodeXml(/<title>([^<]*)<\/title>/.exec(block)?.[1]?.trim() || 'YouTube Video');
    const author = decodeXml(/<author>[\s\S]*?<name>([^<]*)<\/name>[\s\S]*?<\/author>/.exec(block)?.[1]?.trim() || feedTitle);
    const publishedAt = /<published>([^<]+)<\/published>/.exec(block)?.[1]?.trim() || null;
    const thumb = /<media:thumbnail[^>]+url="([^"]+)"/.exec(block)?.[1] || `https://i.ytimg.com/vi/${vid}/hqdefault.jpg`;
    const viewsRaw = /<media:statistics[^>]+views="(\d+)"/.exec(block)?.[1];
    entries.push({
      videoId: vid,
      title,
      channelTitle: author,
      thumbnailUrl: thumb,
      publishedAt,
      viewCount: viewsRaw ? Number(viewsRaw) : null,
    });
  }
  return { feedTitle, entries };
}

function bestThumbnail(thumbnails, videoId) {
  return (
    thumbnails?.maxres?.url ||
    thumbnails?.high?.url ||
    thumbnails?.medium?.url ||
    thumbnails?.default?.url ||
    (videoId ? `https://i.ytimg.com/vi/${videoId}/hqdefault.jpg` : null)
  );
}

async function parseJsonSafe(resp) {
  const text = await resp.text();
  try {
    return { ok: true, data: JSON.parse(text) };
  } catch {
    return { ok: false, rawPreview: text.slice(0, 120) };
  }
}

export function createAppServer({
  fetchImpl = globalThis.fetch,
  env = process.env,
  mediaService: injectedMediaService = null,
  discoveryService: injectedDiscoveryService = null,
} = {}) {
  const ttlMs = (Number(env.CACHE_TTL_SECONDS) || 600) * 1000;
  const upstreamTimeoutMs = Math.max(Number(env.UPSTREAM_TIMEOUT_MS) || 8500, 1000);
  const cache = new TtlCache(ttlMs);
  const defaultRegion = env.YOUTUBE_REGION_CODE?.trim() || 'US';
  const mediaService = injectedMediaService || createMediaService({ env });

  const sendJson = (res, status, data, extraHeaders = {}) => {
    const body = JSON.stringify(data);
    res.writeHead(status, {
      'Content-Type': 'application/json; charset=utf-8',
      'X-Content-Type-Options': 'nosniff',
      'Access-Control-Allow-Origin': env.ALLOWED_ORIGINS || '*',
      ...extraHeaders,
    });
    res.end(body);
  };

  const fetchWithTimeout = async (url, init = {}) => {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(new Error('Upstream timeout')), upstreamTimeoutMs);
    try {
      return await fetchImpl(url, {
        ...init,
        signal: init.signal || controller.signal,
      });
    } finally {
      clearTimeout(timer);
    }
  };

  const discoveryService = injectedDiscoveryService || createDiscoveryService({ env, fetchImpl: fetchWithTimeout });

  const fetchYouTubeApi = async (apiPath, params, { bearerToken, apiKey }) => {
    const qs = new URLSearchParams(params);
    if (!bearerToken && apiKey) {
      qs.set('key', apiKey);
    }
    const headers = { 'User-Agent': 'WaveChordBackend/1.0' };
    if (bearerToken) {
      headers.Authorization = `Bearer ${bearerToken}`;
    }
    let upstream;
    try {
      upstream = await fetchWithTimeout(`https://www.googleapis.com/youtube/v3/${apiPath}?${qs.toString()}`, { headers });
    } catch (err) {
      return {
        ok: false,
        status: 504,
        payload: { error: 'Upstream YouTube API request timed out.', detail: err?.name || 'TimeoutError' },
      };
    }
    const parsed = await parseJsonSafe(upstream);
    if (!parsed.ok) {
      return {
        ok: false,
        status: 502,
        payload: { error: `Upstream YouTube API returned malformed JSON (HTTP ${upstream.status}).` },
      };
    }
    if (!upstream.ok) {
      const apiErr = parsed.data?.error;
      const reason = apiErr?.errors?.[0]?.reason || null;
      const message = apiErr?.message || `YouTube API error (HTTP ${upstream.status})`;
      return {
        ok: false,
        status: upstream.status,
        payload: { error: message, reason, status: upstream.status },
      };
    }
    return { ok: true, status: upstream.status, payload: parsed.data };
  };

  return http.createServer(async (req, res) => {
    try {
      const reqUrl = new URL(req.url || '/', `http://${req.headers.host || 'localhost'}`);
      const p = reqUrl.pathname;

      if (req.method === 'OPTIONS') {
        res.writeHead(204, {
          'Access-Control-Allow-Origin': env.ALLOWED_ORIGINS || '*',
          'Access-Control-Allow-Methods': 'GET, POST, PUT, OPTIONS',
          'Access-Control-Allow-Headers': 'Content-Type, Authorization',
        });
        res.end();
        return;
      }

      const { token: bearerToken, malformed: malformedAuth } = extractBearerToken(req);
      if (malformedAuth) {
        sendJson(res, 401, { error: 'Invalid Authorization header format. Expected Bearer token.' });
        return;
      }
      const serverApiKey = env.YOUTUBE_DATA_API_KEY?.trim() || null;

      if (p.startsWith('/api/media/')) {
        const handled = await mediaService.handle(req, res, reqUrl, { sendJson, fetchWithTimeout });
        if (handled) return;
      }

      if (req.method !== 'GET') {
        sendJson(res, 405, { error: 'Method not allowed' });
        return;
      }

      if (p === '/' || p === '/health') {
        sendJson(res, 200, {
          service: 'wavechord-backend',
          status: 'ok',
          youtubeSearchConfigured: Boolean(serverApiKey),
          mediaStorageConfigured: mediaService.isConfigured(),
          regionCode: defaultRegion,
          cacheEntries: cache.size,
          uptimeSeconds: Math.floor(process.uptime()),
          complianceMode: 'official-public-interfaces-only',
        });
        return;
      }

      if (p === '/api/feed/home') {
        const allowedTypes = new Set(['personalized', 'latest', 'trending', 'music', 'movies', 'gaming', 'technology', 'education']);
        const requestedType = reqUrl.searchParams.get('feedType')?.trim() || 'personalized';
        if (!allowedTypes.has(requestedType)) {
          sendJson(res, 400, { error: 'Unsupported feedType.' });
          return;
        }
        const region = (reqUrl.searchParams.get('region')?.trim() || env.YOUTUBE_REGION_CODE?.trim() || 'IN').toUpperCase();
        if (!['IN', 'US', 'GB', 'JP', 'KR'].includes(region)) {
          sendJson(res, 400, { error: 'region must be one of IN, US, GB, JP, or KR.' });
          return;
        }
        const category = reqUrl.searchParams.get('category')?.trim() || '';
        const payload = await discoveryService.getHomeFeed({
          region,
          language: reqUrl.searchParams.get('language')?.trim() || '',
          category,
          feedType: requestedType,
          pageToken: reqUrl.searchParams.get('pageToken')?.trim() || null,
          forceRefresh: reqUrl.searchParams.get('refresh') === '1',
        });
        if (!payload.sections.length && payload.refreshError) {
          const status = payload.refreshError.includes('not configured') ? 501
            : payload.refreshError.includes('safety budget') ? 429 : 502;
          sendJson(res, status, { ...payload, error: payload.refreshError });
          return;
        }
        sendJson(res, 200, payload, { 'Cache-Control': 'private, no-store' });
        return;
      }

      if (p === '/api/admin/discovery') {
        const adminToken = env.DISCOVERY_ADMIN_TOKEN?.trim();
        if (!adminToken) { sendJson(res, 404, { error: 'Not found' }); return; }
        if (!bearerToken || bearerToken.length !== adminToken.length || !timingSafeTokenEqual(bearerToken, adminToken)) {
          sendJson(res, 401, { error: 'Unauthorized' });
          return;
        }
        sendJson(res, 200, discoveryService.getDiagnostics(), { 'Cache-Control': 'no-store' });
        return;
      }

      if (p === '/api/capabilities') {
        sendJson(res, 200, {
          noKeyEndpoints: [
            '/api/youtube/rss',
            '/api/youtube/oembed',
            '/api/youtube/videos/:id',
            '/api/youtube/channels/:id',
            '/api/auth/youtube/status',
            '/api/music/audius/trending',
            '/api/lyrics/search',
          ],
          optionalApiKeyEndpoints: ['/api/youtube/search', '/api/youtube/trending', '/api/feed/home'],
          discovery: {
            scheduled: true,
            sharedCache: true,
            personalization: 'computed locally in the Android app',
          },
          youtubeSearchConfigured: Boolean(serverApiKey),
          policy: {
            adStripping: false,
            protectedStreamExtraction: false,
            botGuardBypass: false,
          },
        });
        return;
      }

      if (p === '/api/apk-info') {
        sendJson(res, 200, {
          appName: 'WaveChord',
          minSdk: 26,
          targetSdk: 36,
          apkDownloadUrl: env.APK_DOWNLOAD_URL?.trim() || null,
          buildNote: env.APK_DOWNLOAD_URL?.trim()
            ? 'Hosted APK release configured.'
            : 'Set APK_DOWNLOAD_URL in Render environment variables to point to your GitHub Release APK.',
        });
        return;
      }

      if (p === '/api/auth/youtube/status') {
        if (!bearerToken) {
          sendJson(res, 200, {
            authenticated: false,
            youtubeAuthorized: false,
            requiredScope: YOUTUBE_READONLY_SCOPE,
            serverApiKeyConfigured: Boolean(serverApiKey),
          });
          return;
        }
        const tokenInfoResp = await fetchWithTimeout(
          `https://www.googleapis.com/oauth2/v3/tokeninfo?access_token=${encodeURIComponent(bearerToken)}`,
          { headers: { 'User-Agent': 'WaveChordBackend/1.0' } },
        );
        if (!tokenInfoResp.ok) {
          sendJson(res, 401, {
            authenticated: false,
            youtubeAuthorized: false,
            error: 'Google OAuth token is invalid or expired.',
            serverApiKeyConfigured: Boolean(serverApiKey),
          });
          return;
        }
        const parsed = await parseJsonSafe(tokenInfoResp);
        if (!parsed.ok) {
          sendJson(res, 502, { error: 'Google tokeninfo returned malformed response.' });
          return;
        }
        const info = parsed.data;
        const scopeList = String(info.scope || '')
          .split(/\s+/)
          .filter(Boolean);
        const youtubeAuthorized = scopeList.some((s) => s.includes('youtube'));
        sendJson(res, 200, {
          authenticated: true,
          youtubeAuthorized,
          scopes: scopeList,
          expiresInSeconds: Number(info.expires_in) || 0,
          requiredScope: YOUTUBE_READONLY_SCOPE,
          serverApiKeyConfigured: Boolean(serverApiKey),
        });
        return;
      }

      if (p === '/api/youtube/rss') {
        const channelId = reqUrl.searchParams.get('channelId')?.trim();
        const playlistId = reqUrl.searchParams.get('playlistId')?.trim();
        if (!channelId && !playlistId) {
          sendJson(res, 400, { error: 'Provide channelId or playlistId query parameter.' });
          return;
        }
        if (channelId && !CHANNEL_ID_REGEX.test(channelId)) {
          sendJson(res, 400, { error: 'Invalid YouTube channelId format.' });
          return;
        }
        if (playlistId && !PLAYLIST_ID_REGEX.test(playlistId)) {
          sendJson(res, 400, { error: 'Invalid YouTube playlistId format.' });
          return;
        }
        const qs = channelId
          ? `channel_id=${encodeURIComponent(channelId)}`
          : `playlist_id=${encodeURIComponent(playlistId)}`;
        const cacheKey = `rss:${qs}`;
        const cached = cache.get(cacheKey);
        if (cached) {
          res.writeHead(200, {
            'Content-Type': 'application/atom+xml; charset=utf-8',
            'X-Cache': 'HIT',
          });
          res.end(cached);
          return;
        }
        const upstream = await fetchWithTimeout(`https://www.youtube.com/feeds/videos.xml?${qs}`, {
          headers: { 'User-Agent': 'WaveChordBackend/1.0' },
        });
        if (!upstream.ok) {
          sendJson(res, upstream.status, { error: `Upstream YouTube RSS returned HTTP ${upstream.status}` });
          return;
        }
        const xml = await upstream.text();
        cache.set(cacheKey, xml);
        res.writeHead(200, {
          'Content-Type': 'application/atom+xml; charset=utf-8',
          'X-Cache': 'MISS',
        });
        res.end(xml);
        return;
      }

      if (p === '/api/youtube/oembed') {
        const videoId = reqUrl.searchParams.get('videoId')?.trim();
        if (!videoId || !VIDEO_ID_REGEX.test(videoId)) {
          sendJson(res, 400, { error: 'Valid 11-character videoId is required.' });
          return;
        }
        const cacheKey = `oembed:${videoId}`;
        const cached = cache.get(cacheKey);
        if (cached) {
          sendJson(res, 200, cached, { 'X-Cache': 'HIT' });
          return;
        }
        const target = `https://www.youtube.com/watch?v=${videoId}`;
        const upstream = await fetchWithTimeout(
          `https://www.youtube.com/oembed?url=${encodeURIComponent(target)}&format=json`,
          { headers: { 'User-Agent': 'WaveChordBackend/1.0' } },
        );
        if (!upstream.ok) {
          sendJson(res, upstream.status, { error: `YouTube oEmbed returned HTTP ${upstream.status}` });
          return;
        }
        const parsed = await parseJsonSafe(upstream);
        if (!parsed.ok) {
          sendJson(res, 502, { error: 'YouTube oEmbed returned malformed JSON.' });
          return;
        }
        cache.set(cacheKey, parsed.data);
        sendJson(res, 200, parsed.data, { 'X-Cache': 'MISS' });
        return;
      }

      if (p === '/api/youtube/search') {
        if (!bearerToken && !serverApiKey) {
          sendJson(res, 501, {
            error: 'YOUTUBE_DATA_API_KEY is not configured in Render environment variables.',
            tier: 'PROVIDER_API_KEY_OPTIONAL',
            fallbackEndpoints: ['/api/youtube/rss', '/api/youtube/oembed'],
          });
          return;
        }
        const q = reqUrl.searchParams.get('q')?.trim();
        if (!q) {
          sendJson(res, 400, { error: 'Query parameter q is required.' });
          return;
        }
        const maxResults = Math.min(Math.max(Number(reqUrl.searchParams.get('maxResults')) || 15, 1), 25);
        const pageToken = reqUrl.searchParams.get('pageToken')?.trim() || '';
        const order = reqUrl.searchParams.get('order')?.trim() || 'relevance';
        const regionCode = reqUrl.searchParams.get('regionCode')?.trim() || defaultRegion;

        const cacheKey = `ytsearch:${q.toLowerCase()}:${maxResults}:${pageToken}:${order}:${regionCode}`;
        if (!bearerToken) {
          const cached = cache.get(cacheKey);
          if (cached) {
            sendJson(res, 200, cached, { 'X-Cache': 'HIT' });
            return;
          }
        }

        if (!discoveryService.reserveSearchCall()) {
          sendJson(res, 429, { error: 'Daily YouTube search safety budget is exhausted.', reason: 'quotaSafetyBudgetExceeded' });
          return;
        }

        const params = {
          part: 'snippet',
          type: 'video',
          maxResults: String(maxResults),
          q,
          order,
          regionCode,
        };
        if (pageToken) params.pageToken = pageToken;

        const searchResp = await fetchYouTubeApi('search', params, { bearerToken, apiKey: serverApiKey });
        if (!searchResp.ok) {
          sendJson(res, searchResp.status, searchResp.payload);
          return;
        }

        const payload = searchResp.payload;
        const ids = (payload.items || [])
          .map((item) => item?.id?.videoId)
          .filter((id) => typeof id === 'string' && VIDEO_ID_REGEX.test(id));

        if (ids.length > 0) {
          try {
            const detailResp = await fetchYouTubeApi(
              'videos',
              { part: 'contentDetails,statistics', id: ids.join(',') },
              { bearerToken, apiKey: serverApiKey },
            );
            if (detailResp.ok && Array.isArray(detailResp.payload?.items)) {
              const byId = new Map(detailResp.payload.items.map((v) => [v.id, v]));
              payload.items = payload.items.map((item) => {
                const detail = byId.get(item?.id?.videoId);
                return detail
                  ? { ...item, contentDetails: detail.contentDetails, statistics: detail.statistics }
                  : item;
              });
            }
          } catch {
            // Keep basic snippet search results if details enrichment fails
          }
        }

        if (!bearerToken) {
          cache.set(cacheKey, payload);
        }
        sendJson(res, 200, payload, { 'X-Cache': bearerToken ? 'BYPASS' : 'MISS' });
        return;
      }

      if (p === '/api/youtube/trending') {
        if (!bearerToken && !serverApiKey) {
          sendJson(res, 501, {
            error: 'YOUTUBE_DATA_API_KEY is not configured in Render environment variables.',
            tier: 'PROVIDER_API_KEY_OPTIONAL',
          });
          return;
        }
        const maxResults = Math.min(Math.max(Number(reqUrl.searchParams.get('maxResults')) || 15, 1), 25);
        const categoryId = reqUrl.searchParams.get('videoCategoryId')?.trim() || '';
        const pageToken = reqUrl.searchParams.get('pageToken')?.trim() || '';
        const regionCode = reqUrl.searchParams.get('regionCode')?.trim() || defaultRegion;

        const cacheKey = `yttrending:${regionCode}:${categoryId}:${maxResults}:${pageToken}`;
        if (!bearerToken) {
          const cached = cache.get(cacheKey);
          if (cached) {
            sendJson(res, 200, cached, { 'X-Cache': 'HIT' });
            return;
          }
        }

        const params = {
          part: 'snippet,contentDetails,statistics',
          chart: 'mostPopular',
          maxResults: String(maxResults),
          regionCode,
        };
        if (categoryId) params.videoCategoryId = categoryId;
        if (pageToken) params.pageToken = pageToken;

        const trendResp = await fetchYouTubeApi('videos', params, { bearerToken, apiKey: serverApiKey });
        if (!trendResp.ok) {
          sendJson(res, trendResp.status, trendResp.payload);
          return;
        }
        if (!bearerToken) {
          cache.set(cacheKey, trendResp.payload);
        }
        sendJson(res, 200, trendResp.payload, { 'X-Cache': bearerToken ? 'BYPASS' : 'MISS' });
        return;
      }

      if (p.startsWith('/api/youtube/videos/')) {
        const videoId = decodeURIComponent(p.slice('/api/youtube/videos/'.length)).trim();
        if (!VIDEO_ID_REGEX.test(videoId)) {
          sendJson(res, 400, { error: 'Valid 11-character YouTube video ID is required.' });
          return;
        }

        const cacheKey = `ytvideo:${videoId}:${bearerToken ? 'oauth' : serverApiKey ? 'key' : 'oembed'}`;
        if (!bearerToken) {
          const cached = cache.get(cacheKey);
          if (cached) {
            sendJson(res, 200, cached, { 'X-Cache': 'HIT' });
            return;
          }
        }

        if (bearerToken || serverApiKey) {
          const apiResp = await fetchYouTubeApi(
            'videos',
            { part: 'snippet,contentDetails,statistics', id: videoId },
            { bearerToken, apiKey: serverApiKey },
          );
          if (apiResp.ok && Array.isArray(apiResp.payload?.items) && apiResp.payload.items.length > 0) {
            const item = apiResp.payload.items[0];
            const out = {
              videoId,
              title: item.snippet?.title || 'YouTube Video',
              channelId: item.snippet?.channelId || null,
              channelTitle: item.snippet?.channelTitle || 'YouTube Creator',
              description: item.snippet?.description || '',
              thumbnailUrl: bestThumbnail(item.snippet?.thumbnails, videoId),
              publishedAt: item.snippet?.publishedAt || null,
              duration: item.contentDetails?.duration || null,
              hasCaptions: item.contentDetails?.caption === 'true',
              viewCount: item.statistics?.viewCount ? Number(item.statistics.viewCount) : null,
              likeCount: item.statistics?.likeCount ? Number(item.statistics.likeCount) : null,
              authTier: bearerToken ? 'OAUTH_OPTIONAL' : 'PROVIDER_API_KEY_OPTIONAL',
              source: 'youtube-data-api-v3',
              items: apiResp.payload.items,
            };
            if (!bearerToken) cache.set(cacheKey, out);
            sendJson(res, 200, out, { 'X-Cache': bearerToken ? 'BYPASS' : 'MISS' });
            return;
          }
        }

        const target = `https://www.youtube.com/watch?v=${videoId}`;
        const oembedResp = await fetchWithTimeout(
          `https://www.youtube.com/oembed?url=${encodeURIComponent(target)}&format=json`,
          { headers: { 'User-Agent': 'WaveChordBackend/1.0' } },
        );
        if (!oembedResp.ok) {
          sendJson(res, oembedResp.status, { error: `Video metadata unavailable (HTTP ${oembedResp.status})` });
          return;
        }
        const parsedOembed = await parseJsonSafe(oembedResp);
        if (!parsedOembed.ok) {
          sendJson(res, 502, { error: 'YouTube oEmbed returned malformed JSON.' });
          return;
        }
        const oembed = parsedOembed.data;
        const fallback = {
          videoId,
          title: oembed.title || 'YouTube Video',
          channelId: null,
          channelTitle: oembed.author_name || 'YouTube Creator',
          channelUrl: oembed.author_url || null,
          description: 'Resolved via official YouTube oEmbed interface (No API key required).',
          thumbnailUrl: oembed.thumbnail_url || `https://i.ytimg.com/vi/${videoId}/hqdefault.jpg`,
          authTier: 'NO_KEY',
          source: 'oembed',
          oEmbedAvailable: true,
        };
        cache.set(`ytvideo:${videoId}:oembed`, fallback);
        sendJson(res, 200, fallback, { 'X-Cache': 'MISS' });
        return;
      }

      if (p.startsWith('/api/youtube/channels/')) {
        const channelId = decodeURIComponent(p.slice('/api/youtube/channels/'.length)).trim();
        if (!CHANNEL_ID_REGEX.test(channelId)) {
          sendJson(res, 400, { error: 'Valid YouTube channel ID (starting with UC) is required.' });
          return;
        }

        const cacheKey = `ytchannel:${channelId}:${bearerToken ? 'oauth' : serverApiKey ? 'key' : 'rss'}`;
        if (!bearerToken) {
          const cached = cache.get(cacheKey);
          if (cached) {
            sendJson(res, 200, cached, { 'X-Cache': 'HIT' });
            return;
          }
        }

        let rssParsed = null;
        try {
          const rssResp = await fetchWithTimeout(
            `https://www.youtube.com/feeds/videos.xml?channel_id=${encodeURIComponent(channelId)}`,
            { headers: { 'User-Agent': 'WaveChordBackend/1.0' } },
          );
          if (rssResp.ok) {
            rssParsed = parseRssBasic(await rssResp.text());
          }
        } catch {
          // Optional RSS enrichment
        }

        if (bearerToken || serverApiKey) {
          const apiResp = await fetchYouTubeApi(
            'channels',
            { part: 'snippet,statistics', id: channelId },
            { bearerToken, apiKey: serverApiKey },
          );
          if (apiResp.ok && Array.isArray(apiResp.payload?.items) && apiResp.payload.items.length > 0) {
            const ch = apiResp.payload.items[0];
            const out = {
              channelId,
              title: ch.snippet?.title || rssParsed?.feedTitle || channelId,
              handle: ch.snippet?.customUrl || null,
              description: ch.snippet?.description || '',
              thumbnailUrl: bestThumbnail(ch.snippet?.thumbnails, null),
              subscriberCount: ch.statistics?.subscriberCount ? Number(ch.statistics.subscriberCount) : null,
              videoCount: ch.statistics?.videoCount ? Number(ch.statistics.videoCount) : null,
              recentVideos: rssParsed?.entries || [],
              authTier: bearerToken ? 'OAUTH_OPTIONAL' : 'PROVIDER_API_KEY_OPTIONAL',
              source: 'youtube-data-api-v3',
            };
            if (!bearerToken) cache.set(cacheKey, out);
            sendJson(res, 200, out, { 'X-Cache': bearerToken ? 'BYPASS' : 'MISS' });
            return;
          }
        }

        if (!rssParsed) {
          sendJson(res, 404, { error: 'Channel feed unavailable.' });
          return;
        }
        const rssOut = {
          channelId,
          title: rssParsed.feedTitle,
          handle: null,
          description: 'Channel uploads resolved via official public YouTube Atom RSS (No API key required).',
          thumbnailUrl: rssParsed.entries[0]?.thumbnailUrl || null,
          subscriberCount: null,
          videoCount: null,
          recentVideos: rssParsed.entries,
          authTier: 'NO_KEY',
          source: 'youtube-rss',
        };
        cache.set(`ytchannel:${channelId}:rss`, rssOut);
        sendJson(res, 200, rssOut, { 'X-Cache': 'MISS' });
        return;
      }

      if (p === '/api/music/audius/trending') {
        const limit = Math.min(Math.max(Number(reqUrl.searchParams.get('limit')) || 15, 1), 30);
        const cacheKey = `audius:trending:${limit}`;
        const cached = cache.get(cacheKey);
        if (cached) {
          sendJson(res, 200, cached, { 'X-Cache': 'HIT' });
          return;
        }
        const upstream = await fetchWithTimeout(`https://api.audius.co/v1/tracks/trending?limit=${limit}`, {
          headers: { 'User-Agent': 'WaveChordBackend/1.0' },
        });
        const parsed = await parseJsonSafe(upstream);
        if (!parsed.ok) {
          sendJson(res, 502, { error: 'Audius API returned malformed JSON.' });
          return;
        }
        if (!upstream.ok) {
          sendJson(res, upstream.status, parsed.data);
          return;
        }
        cache.set(cacheKey, parsed.data);
        sendJson(res, 200, parsed.data, { 'X-Cache': 'MISS' });
        return;
      }

      if (p === '/api/lyrics/search') {
        const q = reqUrl.searchParams.get('q')?.trim();
        if (!q) {
          sendJson(res, 400, { error: 'Query parameter q is required.' });
          return;
        }
        const cacheKey = `lyrics:${q.toLowerCase()}`;
        const cached = cache.get(cacheKey);
        if (cached) {
          sendJson(res, 200, cached, { 'X-Cache': 'HIT' });
          return;
        }
        const upstream = await fetchWithTimeout(`https://lrclib.net/api/search?q=${encodeURIComponent(q)}`, {
          headers: { 'User-Agent': 'WaveChordBackend/1.0 (https://github.com/Prakash-ec/app-clone)' },
        });
        const parsed = await parseJsonSafe(upstream);
        if (!parsed.ok) {
          sendJson(res, 502, { error: 'LRCLIB returned malformed JSON.' });
          return;
        }
        if (!upstream.ok) {
          sendJson(res, upstream.status, parsed.data);
          return;
        }
        cache.set(cacheKey, parsed.data);
        sendJson(res, 200, parsed.data, { 'X-Cache': 'MISS' });
        return;
      }

      sendJson(res, 404, { error: 'Not found' });
    } catch (err) {
      if (err?.name === 'AbortError' || err?.message === 'Upstream timeout') {
        sendJson(res, 504, { error: 'Upstream request timed out.' });
        return;
      }
      sendJson(res, Number.isInteger(err?.statusCode) ? err.statusCode : 500, { error: err?.message || 'Internal server error' });
    }
  });
}

if (import.meta.url === `file://${process.argv[1]?.replace(/\\/g, '/')}` || process.argv[1]?.endsWith('server.mjs')) {
  loadLocalEnv();
  const port = Number(process.env.PORT) || 10000;
  const server = createAppServer();
  server.listen(port, '0.0.0.0', () => {
    console.log(`WaveChord compliant backend listening on 0.0.0.0:${port}`);
  });
}
