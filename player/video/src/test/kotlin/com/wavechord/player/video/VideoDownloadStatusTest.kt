package com.wavechord.player.video

import androidx.media3.exoplayer.offline.Download
import org.junit.Assert.assertEquals
import org.junit.Test

class VideoDownloadStatusTest {

    @Test
    fun `maps every media3 download state to a ui status`() {
        assertEquals(VideoDownloadStatus.QUEUED, videoDownloadStatusOf(Download.STATE_QUEUED))
        assertEquals(VideoDownloadStatus.DOWNLOADING, videoDownloadStatusOf(Download.STATE_DOWNLOADING))
        assertEquals(VideoDownloadStatus.COMPLETED, videoDownloadStatusOf(Download.STATE_COMPLETED))
        assertEquals(VideoDownloadStatus.FAILED, videoDownloadStatusOf(Download.STATE_FAILED))
        assertEquals(VideoDownloadStatus.REMOVING, videoDownloadStatusOf(Download.STATE_REMOVING))
        assertEquals(VideoDownloadStatus.PAUSED, videoDownloadStatusOf(Download.STATE_STOPPED))
    }

    @Test
    fun `explicit failure overrides the state`() {
        assertEquals(
            VideoDownloadStatus.FAILED,
            videoDownloadStatusOf(Download.STATE_DOWNLOADING, hasFailure = true),
        )
        assertEquals(
            VideoDownloadStatus.FAILED,
            videoDownloadStatusOf(Download.STATE_STOPPED, hasFailure = true),
        )
    }
}
