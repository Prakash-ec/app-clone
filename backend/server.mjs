import http from 'node:http';
import { URL } from 'node:url';
import fs from 'node:fs';
import path from 'node:path';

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
}

export function createAppServer({
  fetchImpl = globalThis.fetch,
  env = process.env,
} = {}) {
  const ttlMs = (Number(env.CACHE_TTL_SECONDS) || 600) * 1000;
  const cache = new TtlCache(ttlMs);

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

  return http.createServer(async (req, res) => {
    try {
      const reqUrl = new URL(req.url || '/', `http://${req.headers.host || 'localhost'}`);
      const p = reqUrl.pathname;

      if (req.method === 'OPTIONS') {
        res.writeHead(204, {
          'Access-Control-Allow-Origin': env.ALLOWED_ORIGINS || '*',
          'Access-Control-Allow-Methods': 'GET, OPTIONS',
          'Access-Control-Allow-Headers': 'Content-Type, Authorization',
        });
        res.end();
        return;
      }

      if (req.method !== 'GET') {
        sendJson(res, 405, { error: 'Method not allowed' });
        return;
      }

      if (p === '/' || p === '/health') {
        sendJson(res, 200, {
          service: 'wavechord-backend',
          status: 'ok',
          youtubeSearchConfigured: Boolean(env.YOUTUBE_DATA_API_KEY?.trim()),
          complianceMode: 'official-public-interfaces-only',
        });
        return;
      }

      if (p === '/api/capabilities') {
        sendJson(res, 200, {
          noKeyEndpoints: [
            '/api/youtube/rss',
            '/api/youtube/oembed',
            '/api/music/audius/trending',
            '/api/lyrics/search',
          ],
          optionalApiKeyEndpoints: ['/api/youtube/search'],
          youtubeSearchConfigured: Boolean(env.YOUTUBE_DATA_API_KEY?.trim()),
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

      if (p === '/api/youtube/rss') {
        const channelId = reqUrl.searchParams.get('channelId')?.trim();
        const playlistId = reqUrl.searchParams.get('playlistId')?.trim();
        if (!channelId && !playlistId) {
          sendJson(res, 400, { error: 'Provide channelId or playlistId query parameter.' });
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
        const upstream = await fetchImpl(`https://www.youtube.com/feeds/videos.xml?${qs}`, {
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
        if (!videoId || !/^[A-Za-z0-9_-]{11}$/.test(videoId)) {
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
        const upstream = await fetchImpl(
          `https://www.youtube.com/oembed?url=${encodeURIComponent(target)}&format=json`,
          { headers: { 'User-Agent': 'WaveChordBackend/1.0' } },
        );
        if (!upstream.ok) {
          sendJson(res, upstream.status, { error: `YouTube oEmbed returned HTTP ${upstream.status}` });
          return;
        }
        const data = await upstream.json();
        cache.set(cacheKey, data);
        sendJson(res, 200, data, { 'X-Cache': 'MISS' });
        return;
      }

      if (p === '/api/youtube/search') {
        const apiKey = env.YOUTUBE_DATA_API_KEY?.trim();
        if (!apiKey) {
          sendJson(res, 501, {
            error: 'YOUTUBE_DATA_API_KEY is not configured in Render environment variables.',
            tier: 'PROVIDER_API_KEY_OPTIONAL',
          });
          return;
        }
        const q = reqUrl.searchParams.get('q')?.trim();
        if (!q) {
          sendJson(res, 400, { error: 'Query parameter q is required.' });
          return;
        }
        const maxResults = Math.min(Math.max(Number(reqUrl.searchParams.get('maxResults')) || 15, 1), 25);
        const cacheKey = `ytsearch:${q.toLowerCase()}:${maxResults}`;
        const cached = cache.get(cacheKey);
        if (cached) {
          sendJson(res, 200, cached, { 'X-Cache': 'HIT' });
          return;
        }
        const apiUrl =
          `https://www.googleapis.com/youtube/v3/search?part=snippet&type=video&maxResults=${maxResults}` +
          `&q=${encodeURIComponent(q)}&key=${encodeURIComponent(apiKey)}`;
        const upstream = await fetchImpl(apiUrl);
        const payload = await upstream.json();
        if (!upstream.ok) {
          sendJson(res, upstream.status, payload);
          return;
        }
        cache.set(cacheKey, payload);
        sendJson(res, 200, payload, { 'X-Cache': 'MISS' });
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
        const upstream = await fetchImpl(`https://api.audius.co/v1/tracks/trending?limit=${limit}`, {
          headers: { 'User-Agent': 'WaveChordBackend/1.0' },
        });
        const payload = await upstream.json();
        if (!upstream.ok) {
          sendJson(res, upstream.status, payload);
          return;
        }
        cache.set(cacheKey, payload);
        sendJson(res, 200, payload, { 'X-Cache': 'MISS' });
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
        const upstream = await fetchImpl(`https://lrclib.net/api/search?q=${encodeURIComponent(q)}`, {
          headers: { 'User-Agent': 'WaveChordBackend/1.0 (https://github.com/Prakash-ec/app-clone)' },
        });
        const payload = await upstream.json();
        if (!upstream.ok) {
          sendJson(res, upstream.status, payload);
          return;
        }
        cache.set(cacheKey, payload);
        sendJson(res, 200, payload, { 'X-Cache': 'MISS' });
        return;
      }

      sendJson(res, 404, { error: 'Not found' });
    } catch (err) {
      sendJson(res, 500, { error: err?.message || 'Internal server error' });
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
