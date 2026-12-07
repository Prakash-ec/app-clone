package com.wavechord.player.video

import com.wavechord.core.model.VideoAuthorizationState
import com.wavechord.core.model.VideoStreamType
import com.wavechord.core.model.VideoVariant
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoDownloadPolicyTest {
    private val video = VideoVariant(
        id = "720p", width = 1280, height = 720, mimeType = "video/mp4",
        url = "https://backend.example/signed-download",
    )

    @Test
    fun `only server verified downloadable content with an available HTTPS variant is queued`() {
        assertTrue(VideoDownloadPolicy.canQueue(VideoAuthorizationState.OWNED, true, listOf(video), video, video.url))
        assertTrue(VideoDownloadPolicy.canQueue(VideoAuthorizationState.LICENSED, true, listOf(video), video, video.url))
        assertFalse(VideoDownloadPolicy.canQueue(VideoAuthorizationState.OWNED, false, listOf(video), video, video.url))
        assertFalse(VideoDownloadPolicy.canQueue(VideoAuthorizationState.STREAM_ONLY, true, listOf(video), video, video.url))
        assertFalse(VideoDownloadPolicy.canQueue(VideoAuthorizationState.YOUTUBE_EMBEDDED, true, listOf(video), video, video.url))
        assertFalse(VideoDownloadPolicy.canQueue(VideoAuthorizationState.OWNED, true, emptyList(), video, video.url))
        assertFalse(VideoDownloadPolicy.canQueue(VideoAuthorizationState.OWNED, true, listOf(video), video, "http://backend.example/video.mp4"))
    }

    @Test
    fun `Media3 formats are accepted only when variant type and MIME type agree`() {
        val hls = video.copy(id = "hls", mimeType = "application/vnd.apple.mpegurl", streamType = VideoStreamType.HLS)
        val dash = video.copy(id = "dash", mimeType = "application/dash+xml", streamType = VideoStreamType.DASH)
        val malformed = hls.copy(mimeType = "application/octet-stream")
        assertTrue(VideoDownloadPolicy.canQueue(VideoAuthorizationState.PUBLIC_DOMAIN, true, listOf(hls), hls, hls.url))
        assertTrue(VideoDownloadPolicy.canQueue(VideoAuthorizationState.DOWNLOAD_ALLOWED, true, listOf(dash), dash, dash.url))
        assertFalse(VideoDownloadPolicy.canQueue(VideoAuthorizationState.OWNED, true, listOf(malformed), malformed, malformed.url))
    }

    @Test
    fun `offline cache keys are stable and scoped to the signed in account`() {
        val first = VideoDownloadEngine.cacheKey("account-one", "media-1", "720p")
        assertEquals(first, VideoDownloadEngine.cacheKey("account-one", "media-1", "720p"))
        assertNotEquals(first, VideoDownloadEngine.cacheKey("account-two", "media-1", "720p"))
        assertNotEquals(
            VideoDownloadEngine.downloadRequestId("account-one", "media-1", "720p"),
            VideoDownloadEngine.downloadRequestId("account-two", "media-1", "720p"),
        )
    }
}
