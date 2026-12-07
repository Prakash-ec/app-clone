package com.wavechord.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WaveChordVideoModelsTest {

    @Test
    fun `only backend verified non YouTube authorizations are downloadable`() {
        assertTrue(VideoAuthorizationState.OWNED.canDownload(backendVerified = true))
        assertTrue(VideoAuthorizationState.LICENSED.canDownload(backendVerified = true))
        assertTrue(VideoAuthorizationState.PUBLIC_DOMAIN.canDownload(backendVerified = true))
        assertTrue(VideoAuthorizationState.DOWNLOAD_ALLOWED.canDownload(backendVerified = true))
        assertFalse(VideoAuthorizationState.OWNED.canDownload(backendVerified = false))
        assertFalse(VideoAuthorizationState.STREAM_ONLY.canDownload(backendVerified = true))
        assertFalse(VideoAuthorizationState.YOUTUBE_EMBEDDED.canDownload(backendVerified = true))
    }

    @Test
    fun `quality choices only include heights actually present in the source`() {
        val variants = listOf(
            VideoVariant("low", width = 640, height = 360, mimeType = "video/mp4", url = "https://cdn.test/360.mp4"),
            VideoVariant("hd", width = 1280, height = 720, mimeType = "video/mp4", url = "https://cdn.test/720.mp4"),
        )

        assertEquals(listOf("360p", "720p"), variants.availableQualityLabels())
        assertFalse(variants.availableQualityLabels().contains("1080p"))
    }
}
