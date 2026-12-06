package com.wavechord.core.library

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.wavechord.core.database.WaveChordDatabase
import com.wavechord.core.model.DownloadStatus
import com.wavechord.core.model.MediaSourceKind
import com.wavechord.core.model.MediaTrack
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AuthorizedDownloadManagerTest {

    private lateinit var context: Context
    private lateinit var db: WaveChordDatabase
    private lateinit var manager: AuthorizedDownloadManager

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = WaveChordDatabase.buildInMemory(context)
        manager = AuthorizedDownloadManager(context, db.downloadDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `rejects YouTube and iTunes preview downloads strictly`() = runTest {
        val ytTrack = MediaTrack(
            id = "yt:abc",
            title = "Video",
            artist = "Creator",
            sourceKind = MediaSourceKind.YOUTUBE_VIDEO,
            youtubeVideoId = "abc",
            streamUrl = "https://example.com/blocked.mp4",
        )
        val previewTrack = MediaTrack(
            id = "itunes:1",
            title = "Preview",
            artist = "Artist",
            sourceKind = MediaSourceKind.ITUNES_PREVIEW,
            streamUrl = "https://example.com/preview.m4a",
            isPreviewOnly = true,
        )

        assertTrue(manager.enqueueDownload(ytTrack).isFailure)
        assertTrue(manager.enqueueDownload(previewTrack).isFailure)
    }

    @Test
    fun `executes authorized CC audio download atomically via MockWebServer`() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("FAKE_MP3_PAYLOAD_BYTES_1234567890"))
        server.start()
        try {
            val outDir = java.io.File(context.filesDir, "test_dl").apply { mkdirs() }
            org.robolectric.shadows.ShadowStatFs.registerStats(
                outDir.absolutePath,
                100_000,
                100_000,
                100_000,
            )
            val result = AuthorizedDownloadWorker.executeDownload(
                dir = outDir,
                httpClient = OkHttpClient(),
                dao = db.downloadDao(),
                trackId = "ia:cc_demo",
                title = "CC Demo",
                artist = "Open Artist",
                sourceKind = MediaSourceKind.INTERNET_ARCHIVE_CC.name,
                licenseLabel = "Creative Commons",
                streamUrl = server.url("/track.mp3").toString(),
                mimeType = "audio/mpeg",
            )
            assertTrue(result is androidx.work.ListenableWorker.Result.Success)
            val saved = db.downloadDao().observeAll().first().firstOrNull()
            assertNotNull(saved)
            assertEquals(DownloadStatus.COMPLETED.name, saved!!.status)
            assertTrue(saved.bytesDownloaded > 0L)
        } finally {
            server.shutdown()
        }
    }
}
