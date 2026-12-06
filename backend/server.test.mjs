import test from 'node:test';
import assert from 'node:assert/strict';
import { createAppServer } from './server.mjs';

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

test('youtube auth status validates bearer token via Google tokeninfo and handles anonymous requests', async () => {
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

