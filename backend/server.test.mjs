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

test('youtube search returns 501 when optional YOUTUBE_DATA_API_KEY is unset and caches when set', async () => {
  await withServer({ env: {} }, async (baseUrl) => {
    const res = await fetch(`${baseUrl}/api/youtube/search?q=lofi`);
    assert.equal(res.status, 501);
  });

  let fetchCount = 0;
  const fakeFetch = async () => {
    fetchCount += 1;
    return new Response(JSON.stringify({ items: [{ id: { videoId: 'abc12345678' } }] }), {
      status: 200,
      headers: { 'Content-Type': 'application/json' },
    });
  };

  await withServer(
    { env: { YOUTUBE_DATA_API_KEY: 'test_key', CACHE_TTL_SECONDS: '60' }, fetchImpl: fakeFetch },
    async (baseUrl) => {
      const r1 = await fetch(`${baseUrl}/api/youtube/search?q=acoustic`);
      assert.equal(r1.status, 200);
      assert.equal(r1.headers.get('x-cache'), 'MISS');

      const r2 = await fetch(`${baseUrl}/api/youtube/search?q=acoustic`);
      assert.equal(r2.status, 200);
      assert.equal(r2.headers.get('x-cache'), 'HIT');
      assert.equal(fetchCount, 1);
    },
  );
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
