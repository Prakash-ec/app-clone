package com.wavechord.core.database

import androidx.room.Entity
import androidx.room.ColumnInfo
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "subscribed_feeds")
data class SubscribedFeedEntity(
    @PrimaryKey val id: String,
    val title: String,
    val feedType: String,
    val youtubeId: String,
    val authorName: String? = null,
    val isPinnedDefault: Boolean = false,
    val isAccountSubscription: Boolean = false,
    val accountSessionId: String? = null,
    val addedAtMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "discovery_cache")
data class DiscoveryCacheEntity(
    @PrimaryKey val cacheKey: String,
    val providerId: String,
    val payloadJson: String,
    val fetchedAtMs: Long,
    val ttlMs: Long,
)

@Entity(tableName = "local_tracks")
data class LocalTrackEntity(
    @PrimaryKey val id: String,
    val localUri: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val durationMs: Long,
    val artworkUri: String? = null,
    val mimeType: String? = null,
    val bitrateKbps: Int? = null,
    val dateModifiedSec: Long = 0L,
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey val id: String,
    val title: String,
    val description: String = "",
    val isYouTubeRemote: Boolean = false,
    val remotePlaylistId: String? = null,
    val createdAtMs: Long,
    val updatedAtMs: Long,
)

@Entity(
    tableName = "playlist_entries",
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("playlistId")],
)
data class PlaylistEntryEntity(
    @PrimaryKey(autoGenerate = true) val entryId: Long = 0L,
    val playlistId: String,
    val position: Int,
    val trackId: String,
    val trackJson: String,
)

@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey val trackId: String,
    val trackJson: String,
    val likedAtMs: Long,
)

@Entity(tableName = "playback_history")
data class PlaybackHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val trackId: String,
    val trackJson: String,
    val playedAtMs: Long,
)

@Entity(tableName = "offline_downloads")
data class OfflineDownloadEntity(
    @PrimaryKey val trackId: String,
    val title: String,
    val artist: String,
    val sourceKind: String,
    val licenseLabel: String,
    val streamUrl: String? = null,
    val mimeType: String? = null,
    val isDownloadable: Boolean = false,
    val licenseUrl: String? = null,
    val localFileUri: String? = null,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val status: String,
    val errorMessage: String? = null,
    val updatedAtMs: Long,
)

@Entity(
    tableName = "offline_videos",
    primaryKeys = ["mediaId", "ownerUserId"],
    indices = [Index(value = ["ownerUserId", "status"]), Index(value = ["authorizationState"]), Index(value = ["downloadRequestId"])],
)
data class OfflineVideoEntity(
    val mediaId: String,
    val ownerUserId: String,
    val title: String,
    val thumbnailUrl: String? = null,
    val selectedVariantId: String,
    @ColumnInfo(defaultValue = "''") val downloadRequestId: String = "",
    val variantsJson: String,
    val localFilePath: String? = null,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val downloadSpeedBytesPerSec: Long = 0L,
    val estimatedRemainingMs: Long? = null,
    val durationMs: Long = 0L,
    val lastPlaybackPositionMs: Long = 0L,
    val authorizationState: String,
    val authorizationEvidence: String? = null,
    val licenseReference: String? = null,
    val status: String,
    val errorMessage: String? = null,
    val createdAtMs: Long,
    val updatedAtMs: Long,
)


@Entity(tableName = "lyrics_cache")
data class LyricsCacheEntity(
    @PrimaryKey val trackKey: String,
    val providerName: String,
    val syncedLinesJson: String,
    val plainLyrics: String? = null,
    val fetchedAtMs: Long,
)

@Entity(tableName = "app_settings")
data class AppSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val settingsJson: String,
)
