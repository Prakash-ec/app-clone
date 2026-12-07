package com.wavechord.player.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadProgressTest {
    @Test
    fun `progress fraction stays in range when size becomes known`() {
        assertEquals(0f, DownloadProgress.fraction(12, 0), 0f)
        assertEquals(0.5f, DownloadProgress.fraction(50, 100), 0f)
        assertEquals(1f, DownloadProgress.fraction(120, 100), 0f)
    }

    @Test
    fun `remaining time is estimated only with measurable positive throughput`() {
        assertEquals(5_000L, DownloadProgress.estimatedRemainingMs(500, 1_000, 100))
        assertNull(DownloadProgress.estimatedRemainingMs(10, 100, 0))
        assertNull(DownloadProgress.estimatedRemainingMs(100, 100, 100))
    }
}
