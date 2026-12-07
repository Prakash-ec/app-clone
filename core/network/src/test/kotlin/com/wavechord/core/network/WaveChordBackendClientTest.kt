package com.wavechord.core.network

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WaveChordBackendClientTest {
    @Test
    fun parsesFeedSectionsAndFreshnessWithoutDuplicatingVideoIds() {
        val payload = JSONObject(
            """{
              "feedVersion":"1","region":"IN","generatedAt":"2026-12-07T10:00:00Z",
              "lastSuccessfulRefreshAt":"2026-12-07T09:58:00Z","isStale":false,"refreshError":null,
              "sections":[
                {"id":"trending-in","title":"Trending in IN","videos":[
                  {"videoId":"freshVideo01","channelId":"UC1","title":"New","channelName":"Studio",
                   "publishedAt":"2026-12-07T09:00:00Z","duration":"PT2M","viewCount":123,
                   "thumbnails":{"high":{"url":"https://img.test/high.jpg"}}}
                ]}
              ],"nextPageToken":null
            }""",
        )

        val feed = parseBackendHomeFeedPayload(payload)

        assertEquals("IN", feed.region)
        assertEquals("trending-in", feed.sections.single().id)
        assertEquals("yt:freshVideo01", feed.sections.single().videos.single().id)
        assertEquals(123L, feed.sections.single().videos.single().viewCount)
        assertTrue(!feed.isStale)
        assertEquals("2026-12-07T09:58:00Z", feed.lastSuccessfulRefreshAt)
    }
}
