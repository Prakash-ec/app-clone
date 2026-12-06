package com.wavechord.core.network

import com.wavechord.core.model.AuthTier
import com.wavechord.core.model.MediaSourceKind
import com.wavechord.core.model.YouTubeFeedSource
import com.wavechord.core.model.YouTubeFeedType
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NetworkProvidersTest {

    private lateinit var server: MockWebServer
    private lateinit var client: OkHttpClient

    @Before
    fun setup() {
        server = MockWebServer()
        server.start()
        client = OkHttpClient()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `YouTubeRssFeedProvider and YouTubeOEmbedProvider work without any API key`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <feed xmlns:yt="http://www.youtube.com/xml/schemas/2015"
                      xmlns:media="http://search.yahoo.com/mrss/"
                      xmlns="http://www.w3.org/2005/Atom">
                  <yt:channelId>UC_demo_channel_123456</yt:channelId>
                  <title>NPR Music</title>
                  <entry>
                    <yt:videoId>vid12345678</yt:videoId>
                    <title>Tiny Desk Live</title>
                    <author><name>NPR Music</name></author>
                    <published>2026-11-01T12:00:00Z</published>
                    <media:group>
                      <media:thumbnail url="https://i.ytimg.com/vi/vid12345678/hqdefault.jpg" />
                      <media:community><media:statistics views="55000"/></media:community>
                    </media:group>
                  </entry>
                </feed>
                """.trimIndent(),
            ),
        )
        val rssProvider = YouTubeRssFeedProvider(client, server.url("/feeds/videos.xml").toString())
        val feedRes = rssProvider.fetchFeed(
            YouTubeFeedSource("f1", "NPR Music", YouTubeFeedType.CHANNEL, "UC_demo_channel_123456"),
        )
        assertTrue(feedRes.isSuccess)
        val entries = feedRes.getOrThrow().entries
        assertEquals(1, entries.size)
        assertEquals("vid12345678", entries.first().youtubeVideoId)

        server.enqueue(
            MockResponse().setBody(
                """{"title":"Tiny Desk Live","author_name":"NPR Music","author_url":"https://www.youtube.com/@nprmusic","thumbnail_url":"https://i.ytimg.com/vi/vid12345678/hqdefault.jpg"}""",
            ),
        )
        val oEmbedProvider = YouTubeOEmbedProvider(client, server.url("/oembed").toString())
        val oEmbedRes = oEmbedProvider.fetchVideoOEmbed("vid12345678")
        assertTrue(oEmbedRes.isSuccess)
        assertEquals(AuthTier.NO_KEY, oEmbedRes.getOrThrow().authTierUsed)
        assertEquals("NPR Music", oEmbedRes.getOrThrow().channelTitle)
    }

    @Test
    fun `YouTubeDataApiProvider enforces explicit auth requirement instead of mocking`() = runTest {
        val api = YouTubeDataApiProvider(client, server.url("/youtube/v3").toString())
        val missingCreds = api.searchVideos("acoustic sessions", oauthAccessToken = null, apiKey = null)
        assertTrue(missingCreds.isFailure)

        server.enqueue(
            MockResponse().setBody(
                """{"items":[{"id":{"videoId":"xyz98765432"},"snippet":{"title":"Session 1","channelId":"UC1","channelTitle":"Studio"}}]}""",
            ),
        )
        val okRes = api.searchVideos("acoustic sessions", oauthAccessToken = "bearer_tok", apiKey = null)
        assertTrue(okRes.isSuccess)
        assertEquals(1, okRes.getOrThrow().size)
        val recorded = server.takeRequest()
        assertEquals("Bearer bearer_tok", recorded.getHeader("Authorization"))
        assertFalse(recorded.path.orEmpty().contains("key="))
    }

    @Test
    fun `AudiusProvider respects stream gating and downloadable flags`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "data": [
                    {
                      "id": "tr1",
                      "title": "Open Sunrise",
                      "duration": 185,
                      "is_available": true,
                      "is_streamable": true,
                      "is_stream_gated": false,
                      "is_downloadable": true,
                      "is_download_gated": false,
                      "access": {"stream": true, "download": true},
                      "user": {"id": "u1", "name": "Solar"},
                      "stream": {"url": "https://cdn.example/stream/tr1"},
                      "artwork": {"480x480": "https://cdn.example/art.jpg"}
                    },
                    {
                      "id": "tr2",
                      "title": "Gated Track",
                      "duration": 120,
                      "is_available": true,
                      "is_streamable": true,
                      "is_stream_gated": true,
                      "access": {"stream": false, "download": false},
                      "user": {"id": "u2", "name": "Locked"}
                    }
                  ]
                }
                """.trimIndent(),
            ),
        )

        val audius = AudiusProvider(client, server.url("/v1").toString())
        val tracks = audius.trending().getOrThrow()
        assertEquals(1, tracks.size)
        assertEquals("Open Sunrise", tracks.first().title)
        assertTrue(tracks.first().canBackgroundPlay)
        assertTrue(tracks.first().canDownloadOffline)
    }

    @Test
    fun `LrcLibProvider parses synced lyrics and InternetArchiveProvider filters CC audio`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"syncedLyrics":"[00:01.00]Hello wave\n[00:04.50]Second line","plainLyrics":"Hello wave\nSecond line"}""",
            ),
        )
        val lrcLib = LrcLibProvider(client, server.url("/api").toString())
        val lyrics = lrcLib.findLyrics("k1", "Song", "Artist", durationSeconds = 180).getOrThrow()
        assertNotNull(lyrics)
        assertTrue(lyrics!!.isSynced)
        assertEquals(2, lyrics.syncedLines.size)

        server.enqueue(
            MockResponse().setBody(
                """{"response":{"docs":[{"identifier":"ia_cc_1","title":"CC Jazz","creator":"Archive Band","licenseurl":"https://creativecommons.org/licenses/by/4.0/","downloads":500}]}}""",
            ),
        )
        server.enqueue(
            MockResponse().setBody(
                """{"server":"ia8001.us.archive.org","dir":"/download/ia_cc_1","metadata":{"title":"CC Jazz","creator":"Archive Band","licenseurl":"https://creativecommons.org/licenses/by/4.0/"},"files":[{"name":"track.mp3","length":"120.5"}]}""",
            ),
        )
        val ia = InternetArchiveProvider(client, server.url("").toString().trimEnd('/'))
        val iaTracks = ia.trending().getOrThrow()
        assertEquals(1, iaTracks.size)
        assertEquals(MediaSourceKind.INTERNET_ARCHIVE_CC, iaTracks.first().sourceKind)
        assertTrue(iaTracks.first().canDownloadOffline)
    }

    @Test
    fun `WaveChordBackendClient handles search pagination, 501 unconfigured state, video and channel details`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(501).setBody("""{"error":"YOUTUBE_DATA_API_KEY is not configured"}"""),
        )
        val backend = WaveChordBackendClient(client, server.url("").toString().trimEnd('/'))
        val unconfigured = backend.searchYouTube("lofi")
        assertTrue(unconfigured is BackendSearchOutcome.NotConfigured)

        server.enqueue(
            MockResponse().setBody(
                """{"nextPageToken":"PAGE2","items":[{"id":{"videoId":"dQw4w9WgXcQ"},"snippet":{"title":"Demo Clip","channelId":"UC1","channelTitle":"Studio"},"contentDetails":{"duration":"PT3M33S"},"statistics":{"viewCount":"9000"}}]}""",
            ),
        )
        val okSearch = backend.searchYouTube("demo")
        assertTrue(okSearch is BackendSearchOutcome.Success)
        val page = (okSearch as BackendSearchOutcome.Success).page
        assertEquals("PAGE2", page.nextPageToken)
        assertEquals(213_000L, page.items.first().durationMs)
        assertEquals(9000L, page.items.first().viewCount)

        server.enqueue(
            MockResponse().setBody(
                """{"videoId":"dQw4w9WgXcQ","title":"Demo Video","channelTitle":"Studio","thumbnailUrl":"https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg","authTier":"NO_KEY","oEmbedAvailable":true}""",
            ),
        )
        val vid = backend.fetchVideoDetail("dQw4w9WgXcQ").getOrThrow()
        assertEquals("Demo Video", vid.title)
        assertEquals(AuthTier.NO_KEY, vid.authTierUsed)
    }
}
