package com.wavechord.core.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.wavechord.core.model.MediaSourceKind
import com.wavechord.core.model.MediaTrack
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WaveChordDatabaseTest {

    private lateinit var db: WaveChordDatabase
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    @Before
    fun setup() {
        val context: Context = ApplicationProvider.getApplicationContext()
        db = WaveChordDatabase.buildInMemory(context)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `playlists support mixed media sources and cascade deletes`() = runTest {
        val playlist = PlaylistEntity(
            id = "p1",
            title = "Road Mix",
            createdAtMs = 1L,
            updatedAtMs = 1L,
        )
        db.playlistDao().upsertPlaylist(playlist)

        val t1 = MediaTrack(
            id = "local:1",
            title = "Morning Echo",
            artist = "Local Artist",
            sourceKind = MediaSourceKind.LOCAL_FILE,
            localUri = "content://media/external/audio/media/1",
        )
        val t2 = MediaTrack(
            id = "yt:dQw4w9WgXcQ",
            title = "Official Music Video",
            artist = "Rick Astley",
            sourceKind = MediaSourceKind.YOUTUBE_VIDEO,
            youtubeVideoId = "dQw4w9WgXcQ",
        )

        db.playlistDao().insertEntry(
            PlaylistEntryEntity(playlistId = "p1", position = 0, trackId = t1.id, trackJson = json.encodeToString(t1)),
        )
        db.playlistDao().insertEntry(
            PlaylistEntryEntity(playlistId = "p1", position = 1, trackId = t2.id, trackJson = json.encodeToString(t2)),
        )

        val entries = db.playlistDao().getEntries("p1")
        assertEquals(2, entries.size)

        db.playlistDao().deletePlaylist("p1")
        assertTrue(db.playlistDao().getEntries("p1").isEmpty())
    }

    @Test
    fun `favorites and local track search work cleanly`() = runTest {
        db.localTrackDao().replaceAll(
            listOf(
                LocalTrackEntity(
                    id = "local:10",
                    localUri = "content://media/external/audio/media/10",
                    title = "Midnight Jazz",
                    artist = "Quartet",
                    album = "Blue Room",
                    durationMs = 210_000L,
                ),
            ),
        )
        val found = db.localTrackDao().search("Jazz")
        assertEquals(1, found.size)
        assertEquals("Midnight Jazz", found.first().title)

        val track = MediaTrack(
            id = "audius:77",
            title = "Open Horizon",
            artist = "Indie Producer",
            sourceKind = MediaSourceKind.AUDIUS_STREAM,
        )
        db.favoriteDao().upsert(FavoriteEntity(track.id, json.encodeToString(track), 999L))
        assertTrue(db.favoriteDao().isFavorite(track.id))
        assertEquals(1, db.favoriteDao().observeAll().first().size)
    }
}
