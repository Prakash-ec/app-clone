import test from 'node:test';
import assert from 'node:assert/strict';
import { createAppServer } from './server.mjs';
import { createMediaService } from './media/media-service.mjs';
import { createDiscoveryService } from './discovery.mjs';

async function withServer(options, fn) {
  const server = createAppServer(options);
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  const addr = server.address();
  const baseUrl = `http://127.0.0.1:${addr.port}`;
  try {
    await fn(baseUrl);
  } finally {
    await new Promise((resolve) => server.close(resolve));
  }
}

const verifyGoogleIdToken = async () => ({
  getPayload: () => ({ sub: 'account-1', aud: 'server-id.apps.googleusercontent.com', iss: 'https://accounts.google.com' }),
});

test('health and capabilities report honest compliance state', async () => {
  await withServer({ env: {} }, async (baseUrl) => {
    const res = await fetch(`${baseUrl}/health`);
    assert.equal(res.status, 200);
    const body = await res.json();
    assert.equal(body.status, 'ok');
    assert.equal(body.youtubeSearchConfigured, false);
    assert.equal(body.complianceMode, 'official-public-interfaces-only');
  });
});

test('home feed refreshes latest uploads once, returns structured freshness and reuses shared cache', async () => {
  const upstream = [];
  const fetchImpl = async (url) => {
    const parsed = new URL(String(url));
    upstream.push(parsed);
    if (parsed.pathname.endsWith('/search')) {
      assert.equal(parsed.searchParams.get('order'), 'date');
      assert.equal(parsed.searchParams.get('regionCode'), 'IN');
      return new Response(JSON.stringify({ items: [{ id: { videoId: 'freshVid001' } }] }), { status: 200 });
    }
    return new Response(JSON.stringify({ items: [{
      id: 'freshVid001', snippet: { title: 'New upload', channelId: 'UC123', channelTitle: 'Studio', publishedAt: new Date().toISOString() },
      statistics: { viewCount: '1000' }, contentDetails: { duration: 'PT2M' },
    }] }), { status: 200 });
  };
  const discoveryService = createDiscoveryService({ env: { YOUTUBE_DATA_API_KEY: 'server-only', DISCOVERY_LATEST_TTL_SECONDS: '3600' }, fetchImpl });
  try {
    await withServer({ env: {}, fetchImpl, discoveryService }, async (baseUrl) => {
      const first = await fetch(`${baseUrl}/api/feed/home?feedType=latest&region=IN`);
      assert.equal(first.status, 200);
      const payload = await first.json();
      assert.equal(payload.region, 'IN');
      assert.equal(payload.isStale, false);
      assert.equal(payload.sections[0].id, 'latest-releases');
      assert.equal(payload.sections[0].videos[0].title, 'New upload');
      const second = await fetch(`${baseUrl}/api/feed/home?feedType=latest&region=IN`);
      assert.equal(second.status, 200);
      assert.equal(upstream.length, 2);
    });
  } finally {
    discoveryService.close();
  }
});

test('home feed returns configuration errors instead of successful empty sections', async () => {
  await withServer({ env: {} }, async (baseUrl) => {
    const response = await fetch(`${baseUrl}/api/feed/home?feedType=latest`);
    assert.equal(response.status, 501);
    const payload = await response.json();
    assert.equal(payload.sections.length, 0);
    assert.match(payload.error, /YOUTUBE_DATA_API_KEY/);

    const retryResponse = await fetch(`${baseUrl}/api/feed/home?feedType=latest`);
    assert.equal(retryResponse.status, 501);
    const retryPayload = await retryResponse.json();
    assert.match(retryPayload.error, /YOUTUBE_DATA_API_KEY/);
  });
});

test('discovery diagnostics require the admin token and never include the YouTube API key', async () => {
  const discoveryService = { getDiagnostics: () => ({ searchCallsToday: 4, searchDailyBudget: 40 }) };
  await withServer({ env: { DISCOVERY_ADMIN_TOKEN: 'admin-secret', YOUTUBE_DATA_API_KEY: 'youtube-secret' }, discoveryService }, async (baseUrl) => {
    const denied = await fetch(`${baseUrl}/api/admin/discovery`);
    assert.equal(denied.status, 401);
    const allowed = await fetch(`${baseUrl}/api/admin/discovery`, { headers: { Authorization: 'Bearer admin-secret' } });
    assert.equal(allowed.status, 200);
    const text = await allowed.text();
    assert.match(text, /searchCallsToday/);
    assert.doesNotMatch(text, /youtube-secret|admin-secret/);
  });
});

test('WaveChord upload authorization is derived server-side and requires an authenticated rights attestation', async () => {
  const dbCalls = [];
  const pool = { query: async (sql, params = []) => { dbCalls.push({ sql, params }); return { rows: [], rowCount: 1 }; } };
  const storage = {
    mode: 's3',
    createUploadUrl: async (_id, _key) => ({ uploadUrl: 'https://storage.example/signed-upload', uploadMethod: 'PUT' }),
  };
  const env = { NODE_ENV: 'production', DATABASE_URL: 'postgres://test', GOOGLE_SERVER_CLIENT_ID: 'server-id.apps.googleusercontent.com', GOOGLE_OAUTH_ANDROID_CLIENT_ID: 'android-id' };
  const mediaService = createMediaService({ env, pool, storage, verifyGoogleIdToken });

  await withServer({ env, mediaService }, async (baseUrl) => {
    const denied = await fetch(`${baseUrl}/api/media/uploads`, {
      method: 'POST',
      headers: { Authorization: 'Bearer valid-user-token', 'Content-Type': 'application/json' },
      body: JSON.stringify({ title: 'Clip', mimeType: 'video/mp4', sizeBytes: 20, rightsAttestation: false }),
    });
    assert.equal(denied.status, 403);

    const accepted = await fetch(`${baseUrl}/api/media/uploads`, {
      method: 'POST',
      headers: { Authorization: 'Bearer valid-user-token', 'Content-Type': 'application/json' },
      body: JSON.stringify({
        title: 'My upload', mimeType: 'video/mp4', sizeBytes: 20, rightsAttestation: true,
        authorization: 'YOUTUBE_EMBEDDED', downloadAllowed: false,
      }),
    });
    assert.equal(accepted.status, 201);
    const payload = await accepted.json();
    assert.equal(payload.authorization, 'OWNED');
    assert.equal(payload.uploadUrl, 'https://storage.example/signed-upload');
    const insert = dbCalls.find(({ sql }) => sql.includes('INSERT INTO wavechord_media'));
    assert.ok(insert);
    assert.equal(insert.params[1], 'account-1');
    assert.match(insert.sql, /'OWNED', FALSE/);
  });
});

test('WaveChord stream-only media cannot receive an offline download URL', async () => {
  let signedUrlCalls = 0;
  const row = {
    media_id: '4ac58821-3236-44b3-a5cf-cfc756e13abb', owner_user_id: 'account-1', title: 'Licensed stream',
    description: '', duration_ms: 10, authorization_state: 'STREAM_ONLY', authorization_verified: true,
    processing_status: 'READY', variants: [
      { id: '720p', mimeType: 'video/mp4', objectKey: 'media/720.mp4' },
      { id: 'hls-master', mimeType: 'application/vnd.apple.mpegurl', streamType: 'HLS', objectKey: 'media/master.m3u8' },
    ],
  };
  const pool = { query: async (sql) => sql.includes('SELECT * FROM wavechord_media')
    ? { rows: [row], rowCount: 1 }
    : { rows: [], rowCount: 0 } };
  const storage = {
    mode: 's3',
    createDownloadUrl: async () => { signedUrlCalls += 1; return { downloadUrl: 'https://storage.example/signed' }; },
  };
  const env = { NODE_ENV: 'production', DATABASE_URL: 'postgres://test', GOOGLE_SERVER_CLIENT_ID: 'server-id.apps.googleusercontent.com' };
  const mediaService = createMediaService({ env, pool, storage, verifyGoogleIdToken });

  await withServer({ env, mediaService }, async (baseUrl) => {
    const result = await fetch(`${baseUrl}/api/media/${row.media_id}/download-link`, {
      method: 'POST',
      headers: { Authorization: 'Bearer valid-user-token', 'Content-Type': 'application/json' },
      body: JSON.stringify({ variantId: '720p' }),
    });
    assert.equal(result.status, 403);
    assert.equal(signedUrlCalls, 0);
  });
});

test('WaveChord stream links permit online playback without granting offline download rights', async () => {
  const urlRequests = [];
  const row = {
    media_id: '4ac58821-3236-44b3-a5cf-cfc756e13abb', owner_user_id: 'account-1', title: 'Licensed stream',
    description: '', duration_ms: 10, authorization_state: 'STREAM_ONLY', authorization_verified: true,
    processing_status: 'READY', variants: [
      { id: '720p', mimeType: 'video/mp4', objectKey: 'media/720.mp4' },
      { id: 'hls-master', mimeType: 'application/vnd.apple.mpegurl', streamType: 'HLS', objectKey: 'media/master.m3u8' },
    ],
  };
  const pool = { query: async (sql) => sql.includes('SELECT * FROM wavechord_media')
    ? { rows: [row], rowCount: 1 }
    : { rows: [], rowCount: 1 } };
  const storage = {
    mode: 's3',
    createDownloadUrl: async (key, expiresIn) => { urlRequests.push({ key, expiresIn }); return { downloadUrl: 'https://storage.example/temporary' }; },
  };
  const env = { NODE_ENV: 'production', DATABASE_URL: 'postgres://test', GOOGLE_SERVER_CLIENT_ID: 'server-id.apps.googleusercontent.com' };
  const mediaService = createMediaService({ env, pool, storage, verifyGoogleIdToken });

  await withServer({ env, mediaService }, async (baseUrl) => {
    const stream = await fetch(`${baseUrl}/api/media/${row.media_id}/stream-link`, {
      method: 'POST', headers: { Authorization: 'Bearer valid-user-token', 'Content-Type': 'application/json' },
      body: JSON.stringify({ variantId: '720p' }),
    });
    assert.equal(stream.status, 200);
    assert.equal((await stream.json()).streamUrl, 'https://storage.example/temporary');
    const hls = await fetch(`${baseUrl}/api/media/${row.media_id}/stream-link`, {
      method: 'POST', headers: { Authorization: 'Bearer valid-user-token', 'Content-Type': 'application/json' },
      body: JSON.stringify({ variantId: 'hls-master' }),
    });
    assert.equal(hls.status, 200);
    assert.equal((await hls.json()).streamUrl, `${baseUrl}/api/media/${row.media_id}/stream/hls/master.m3u8`);
    assert.deepEqual(urlRequests, [{ key: 'media/720.mp4', expiresIn: 24 * 60 * 60 }]);
  });
});

test('YouTube auth status validates OAuth access tokens via Google tokeninfo and handles anonymous requests', async () => {
  const fakeFetch = async (url) => {
    if (String(url).includes('tokeninfo')) {
      return new Response(
        JSON.stringify({
          scope: 'openid email https://www.googleapis.com/auth/youtube.readonly',
          expires_in: '3500',
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } },
      );
    }
    return new Response('{}', { status: 404 });
  };

  await withServer({ env: { YOUTUBE_DATA_API_KEY: 'srv_key' }, fetchImpl: fakeFetch }, async (baseUrl) => {
    const anon = await fetch(`${baseUrl}/api/auth/youtube/status`);
    assert.equal(anon.status, 200);
    const anonJson = await anon.json();
    assert.equal(anonJson.authenticated, false);
    assert.equal(anonJson.youtubeAuthorized, false);
    assert.equal(anonJson.serverApiKeyConfigured, true);

    const malformed = await fetch(`${baseUrl}/api/auth/youtube/status`, {
      headers: { Authorization: 'Basic abc' },
    });
    assert.equal(malformed.status, 401);

    const authed = await fetch(`${baseUrl}/api/auth/youtube/status`, {
      headers: { Authorization: 'Bearer valid_oauth_tok' },
    });
    assert.equal(authed.status, 200);
    const authedJson = await authed.json();
    assert.equal(authedJson.authenticated, true);
    assert.equal(authedJson.youtubeAuthorized, true);
  });
});

test('youtube search returns 501 when unconfigured and caches + enriches durations when key is set', async () => {
  await withServer({ env: {} }, async (baseUrl) => {
    const res = await fetch(`${baseUrl}/api/youtube/search?q=lofi`);
    assert.equal(res.status, 501);
  });

  let searchCalls = 0;
  const fakeFetch = async (url) => {
    const u = String(url);
    if (u.includes('/youtube/v3/search')) {
      searchCalls += 1;
      return new Response(
        JSON.stringify({
          nextPageToken: 'PAGE_2',
          items: [{ id: { videoId: 'abc12345678' }, snippet: { title: 'Acoustic Demo', channelTitle: 'Studio' } }],
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } },
      );
    }
    if (u.includes('/youtube/v3/videos')) {
      return new Response(
        JSON.stringify({
          items: [{ id: 'abc12345678', contentDetails: { duration: 'PT4M12S' }, statistics: { viewCount: '4200' } }],
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } },
      );
    }
    return new Response('{}', { status: 404 });
  };

  await withServer(
    { env: { YOUTUBE_DATA_API_KEY: 'test_key', CACHE_TTL_SECONDS: '60' }, fetchImpl: fakeFetch },
    async (baseUrl) => {
      const r1 = await fetch(`${baseUrl}/api/youtube/search?q=acoustic`);
      assert.equal(r1.status, 200);
      assert.equal(r1.headers.get('x-cache'), 'MISS');
      const j1 = await r1.json();
      assert.equal(j1.nextPageToken, 'PAGE_2');
      assert.equal(j1.items[0].contentDetails.duration, 'PT4M12S');

      const r2 = await fetch(`${baseUrl}/api/youtube/search?q=acoustic`);
      assert.equal(r2.status, 200);
      assert.equal(r2.headers.get('x-cache'), 'HIT');
      assert.equal(searchCalls, 1);
    },
  );
});

test('youtube videos/:id and channels/:id validate ids and fall back cleanly to oEmbed/RSS without API key', async () => {
  const fakeFetch = async (url) => {
    const u = String(url);
    if (u.includes('youtube.com/oembed')) {
      return new Response(JSON.stringify({ title: 'Demo Video', author_name: 'Studio' }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      });
    }
    if (u.includes('feeds/videos.xml')) {
      return new Response(
        `<?xml version="1.0" encoding="UTF-8"?><feed xmlns:yt="http://www.youtube.com/xml/schemas/2015" xmlns:media="http://search.yahoo.com/mrss/"><title>Channel Demo</title><entry><yt:videoId>dQw4w9WgXcQ</yt:videoId><title>First Upload</title><author><name>Channel Demo</name></author></entry></feed>`,
        { status: 200, headers: { 'Content-Type': 'application/atom+xml' } },
      );
    }
    return new Response('{}', { status: 404 });
  };

  await withServer({ env: {}, fetchImpl: fakeFetch }, async (baseUrl) => {
    const badVid = await fetch(`${baseUrl}/api/youtube/videos/short`);
    assert.equal(badVid.status, 400);

    const okVid = await fetch(`${baseUrl}/api/youtube/videos/dQw4w9WgXcQ`);
    assert.equal(okVid.status, 200);
    const vidData = await okVid.json();
    assert.equal(vidData.title, 'Demo Video');
    assert.equal(vidData.authTier, 'NO_KEY');

    const badCh = await fetch(`${baseUrl}/api/youtube/channels/not_a_uc_id`);
    assert.equal(badCh.status, 400);

    const okCh = await fetch(`${baseUrl}/api/youtube/channels/UC4eYXhJI4-7wSWc8UNRwD4A`);
    assert.equal(okCh.status, 200);
    const chData = await okCh.json();
    assert.equal(chData.title, 'Channel Demo');
    assert.equal(chData.recentVideos.length, 1);
  });
});

test('oembed endpoint validates videoId and caches response', async () => {
  const fakeFetch = async () =>
    new Response(JSON.stringify({ title: 'Demo Video', author_name: 'Studio' }), {
      status: 200,
      headers: { 'Content-Type': 'application/json' },
    });

  await withServer({ env: {}, fetchImpl: fakeFetch }, async (baseUrl) => {
    const bad = await fetch(`${baseUrl}/api/youtube/oembed?videoId=short`);
    assert.equal(bad.status, 400);

    const ok = await fetch(`${baseUrl}/api/youtube/oembed?videoId=dQw4w9WgXcQ`);
    assert.equal(ok.status, 200);
    const data = await ok.json();
    assert.equal(data.title, 'Demo Video');
  });
});

test('backend handles quota exhaustion (403) and malformed upstream JSON cleanly without leaking keys', async () => {
  const quotaFetch = async () =>
    new Response(
      JSON.stringify({
        error: { code: 403, message: 'Quota exceeded', errors: [{ reason: 'quotaExceeded' }] },
      }),
      { status: 403, headers: { 'Content-Type': 'application/json' } },
    );

  await withServer({ env: { YOUTUBE_DATA_API_KEY: 'SECRET_TEST_KEY' }, fetchImpl: quotaFetch }, async (baseUrl) => {
    const res = await fetch(`${baseUrl}/api/youtube/search?q=lofi`);
    assert.equal(res.status, 403);
    const text = await res.text();
    assert.ok(!text.includes('SECRET_TEST_KEY'));
    const body = JSON.parse(text);
    assert.equal(body.reason, 'quotaExceeded');
  });

  const htmlFetch = async () =>
    new Response('<html><body>502 Bad Gateway</body></html>', {
      status: 502,
      headers: { 'Content-Type': 'text/html' },
    });

  await withServer({ env: { YOUTUBE_DATA_API_KEY: 'SECRET_TEST_KEY' }, fetchImpl: htmlFetch }, async (baseUrl) => {
    const res = await fetch(`${baseUrl}/api/youtube/search?q=jazz`);
    assert.equal(res.status, 502);
    const body = await res.json();
    assert.ok(body.error.includes('malformed JSON'));
  });
});

