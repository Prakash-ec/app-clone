package com.wavechord.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface FeedDao {
    @Query("SELECT * FROM subscribed_feeds ORDER BY isPinnedDefault DESC, addedAtMs DESC")
    fun observeAll(): Flow<List<SubscribedFeedEntity>>

    @Query("SELECT * FROM subscribed_feeds ORDER BY isPinnedDefault DESC, addedAtMs DESC")
    suspend fun getAll(): List<SubscribedFeedEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(feed: SubscribedFeedEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(feeds: List<SubscribedFeedEntity>)

    @Query("DELETE FROM subscribed_feeds WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM subscribed_feeds WHERE isAccountSubscription = 1")
    suspend fun deleteAccountSubscriptions()
}

@Dao
interface DiscoveryCacheDao {
    @Query("SELECT * FROM discovery_cache WHERE cacheKey = :cacheKey LIMIT 1")
    suspend fun get(cacheKey: String): DiscoveryCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DiscoveryCacheEntity)

    @Query("DELETE FROM discovery_cache WHERE cacheKey = :cacheKey")
    suspend fun delete(cacheKey: String)

    @Query("DELETE FROM discovery_cache")
    suspend fun clearAll()
}

@Dao
interface LocalTrackDao {
    @Query("SELECT * FROM local_tracks ORDER BY title COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<LocalTrackEntity>>

    @Query("SELECT * FROM local_tracks WHERE title LIKE '%' || :query || '%' OR artist LIKE '%' || :query || '%' OR COALESCE(album, '') LIKE '%' || :query || '%'")
    suspend fun search(query: String): List<LocalTrackEntity>

    @Transaction
    suspend fun replaceAll(tracks: List<LocalTrackEntity>) {
        deleteAll()
        insertAll(tracks)
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(tracks: List<LocalTrackEntity>)

    @Query("DELETE FROM local_tracks")
    suspend fun deleteAll()
}

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY updatedAtMs DESC")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlists WHERE id = :id LIMIT 1")
    suspend fun getPlaylist(id: String): PlaylistEntity?

    @Query("SELECT * FROM playlist_entries WHERE playlistId = :playlistId ORDER BY position ASC")
    fun observeEntries(playlistId: String): Flow<List<PlaylistEntryEntity>>

    @Query("SELECT * FROM playlist_entries WHERE playlistId = :playlistId ORDER BY position ASC")
    suspend fun getEntries(playlistId: String): List<PlaylistEntryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaylist(playlist: PlaylistEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntry(entry: PlaylistEntryEntity)

    @Query("DELETE FROM playlist_entries WHERE entryId = :entryId")
    suspend fun deleteEntry(entryId: Long)

    @Query("DELETE FROM playlist_entries WHERE playlistId = :playlistId")
    suspend fun deleteAllEntries(playlistId: String)

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: String)

    @Transaction
    suspend fun replaceEntries(playlistId: String, entries: List<PlaylistEntryEntity>) {
        deleteAllEntries(playlistId)
        entries.forEachIndexed { idx, entry ->
            insertEntry(entry.copy(entryId = 0L, playlistId = playlistId, position = idx))
        }
    }
}

@Dao
interface FavoriteDao {
    @Query("SELECT * FROM favorites ORDER BY likedAtMs DESC")
    fun observeAll(): Flow<List<FavoriteEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE trackId = :trackId)")
    fun observeIsFavorite(trackId: String): Flow<Boolean>

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE trackId = :trackId)")
    suspend fun isFavorite(trackId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(favorite: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE trackId = :trackId")
    suspend fun delete(trackId: String)
}

@Dao
interface HistoryDao {
    @Query("SELECT * FROM playback_history ORDER BY playedAtMs DESC LIMIT 100")
    fun observeRecent(): Flow<List<PlaybackHistoryEntity>>

    @Insert
    suspend fun insert(entry: PlaybackHistoryEntity)

    @Query("DELETE FROM playback_history WHERE trackId = :trackId")
    suspend fun deleteByTrackId(trackId: String)

    @Query("DELETE FROM playback_history")
    suspend fun clearAll()
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM offline_downloads ORDER BY updatedAtMs DESC")
    fun observeAll(): Flow<List<OfflineDownloadEntity>>

    @Query("SELECT * FROM offline_downloads WHERE trackId = :trackId LIMIT 1")
    suspend fun get(trackId: String): OfflineDownloadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: OfflineDownloadEntity)

    @Query("DELETE FROM offline_downloads WHERE trackId = :trackId")
    suspend fun delete(trackId: String)
}

@Dao
interface OfflineVideoDao {
    @Query("SELECT * FROM offline_videos ORDER BY updatedAtMs DESC")
    suspend fun getAll(): List<OfflineVideoEntity>

    @Query("SELECT * FROM offline_videos WHERE ownerUserId = :userId ORDER BY updatedAtMs DESC")
    fun observeForUser(userId: String): Flow<List<OfflineVideoEntity>>

    @Query("SELECT * FROM offline_videos WHERE ownerUserId = :userId")
    suspend fun getAllForUser(userId: String): List<OfflineVideoEntity>

    @Query("SELECT * FROM offline_videos WHERE mediaId = :mediaId AND ownerUserId = :userId LIMIT 1")
    suspend fun getForUser(mediaId: String, userId: String): OfflineVideoEntity?

    @Query("SELECT * FROM offline_videos WHERE downloadRequestId = :requestId")
    suspend fun getByDownloadRequestId(requestId: String): List<OfflineVideoEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: OfflineVideoEntity)

    @Query("DELETE FROM offline_videos WHERE mediaId = :mediaId AND ownerUserId = :userId")
    suspend fun deleteForUser(mediaId: String, userId: String)
}


@Dao
interface LyricsCacheDao {
    @Query("SELECT * FROM lyrics_cache WHERE trackKey = :trackKey LIMIT 1")
    suspend fun get(trackKey: String): LyricsCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LyricsCacheEntity)

    @Query("DELETE FROM lyrics_cache")
    suspend fun clearAll()
}

@Dao
interface SettingsDao {
    @Query("SELECT * FROM app_settings WHERE id = 1 LIMIT 1")
    fun observe(): Flow<AppSettingsEntity?>

    @Query("SELECT * FROM app_settings WHERE id = 1 LIMIT 1")
    suspend fun get(): AppSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AppSettingsEntity)
}
