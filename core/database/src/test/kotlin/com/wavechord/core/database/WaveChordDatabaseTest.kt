package com.wavechord.core.database

import android.content.Context
import android.database.sqlite.SQLiteDatabase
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
import org.json.JSONObject
import java.io.File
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

    @Test
    fun `offline videos with same media id remain isolated per account`() = runTest {
        val alice = OfflineVideoEntity(
            mediaId = "media-1",
            ownerUserId = "alice",
            title = "Alice copy",
            selectedVariantId = "720p",
            variantsJson = "[]",
            authorizationState = "OWNED",
            status = "COMPLETED",
            createdAtMs = 1L,
            updatedAtMs = 1L,
        )
        val bob = alice.copy(ownerUserId = "bob", title = "Bob copy")
        db.offlineVideoDao().upsert(alice)
        db.offlineVideoDao().upsert(bob)

        assertEquals(listOf(alice), db.offlineVideoDao().observeForUser("alice").first())
        assertEquals("Bob copy", db.offlineVideoDao().getForUser("media-1", "bob")?.title)
    }

    @Test
    fun `version 3 offline database migrates to version 4 without dropping tables`() = runTest {
        val context: Context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase("wavechord.db")
        val schemaFile = File("schemas/com.wavechord.core.database.WaveChordDatabase/3.json")
        assertTrue("Room v3 schema fixture must be available", schemaFile.isFile)
        val dbSchema = JSONObject(schemaFile.readText()).getJSONObject("database")
        val file = context.getDatabasePath("wavechord.db")
        file.parentFile?.mkdirs()
        val legacy = SQLiteDatabase.openOrCreateDatabase(file, null)
        val entities = dbSchema.getJSONArray("entities")
        for (index in 0 until entities.length()) {
            val entity = entities.getJSONObject(index)
            val tableName = entity.getString("tableName")
            legacy.execSQL(entity.getString("createSql").replace("`${'$'}{TABLE_NAME}`", "`$tableName`"))
            val indexes = entity.optJSONArray("indices") ?: continue
            for (indexNumber in 0 until indexes.length()) {
                val sql = indexes.getJSONObject(indexNumber).optString("createSql")
                if (sql.isNotBlank()) legacy.execSQL(sql.replace("`${'$'}{TABLE_NAME}`", "`$tableName`"))
            }
        }
        legacy.execSQL("PRAGMA user_version = 3")
        legacy.close()

        val migrated = WaveChordDatabase.buildPersistent(context)
        try {
            val columns = migrated.openHelper.writableDatabase.query("PRAGMA table_info(`offline_videos`)")
            val names = mutableSetOf<String>()
            columns.use { while (it.moveToNext()) names += it.getString(it.getColumnIndexOrThrow("name")) }
            assertTrue("downloadRequestId must be added by migration", "downloadRequestId" in names)
            assertTrue("existing offline downloads table must survive migration", migrated.openHelper.writableDatabase.query("SELECT name FROM sqlite_master WHERE type='table' AND name='offline_downloads'").use { it.moveToFirst() })
        } finally {
            migrated.close()
            context.deleteDatabase("wavechord.db")
        }
    }
}
