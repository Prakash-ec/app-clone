package com.wavechord.core.model

import kotlinx.serialization.Serializable

@Serializable
data class MediaTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val durationMs: Long = 0L,
    val artworkUrl: String? = null,
    val sourceKind: MediaSourceKind,
    val streamUrl: String? = null,
    val youtubeVideoId: String? = null,
    val channelId: String? = null,
    val channelTitle: String? = null,
    val isPreviewOnly: Boolean = false,
    val isDownloadable: Boolean = false,
    val licenseLabel: String? = null,
    val licenseUrl: String? = null,
    val publishedAt: String? = null,
    val viewCount: Long? = null,
    val description: String? = null,
    val localUri: String? = null,
    val mimeType: String? = null,
    val bitrateKbps: Int? = null,
) {
    val isYouTube: Boolean get() = sourceKind == MediaSourceKind.YOUTUBE_VIDEO && !youtubeVideoId.isNullOrBlank()
    val canBackgroundPlay: Boolean get() = SourceCapabilityMatrix.canPlayInMedia3Background(sourceKind)
    val canDownloadOffline: Boolean get() = SourceCapabilityMatrix.canDownloadOffline(sourceKind, isDownloadable, licenseUrl)
}

@Serializable
enum class YouTubeFeedType {
    CHANNEL,
    PLAYLIST,
}

@Serializable
data class YouTubeFeedSource(
    val id: String,
    val title: String,
    val feedType: YouTubeFeedType,
    val youtubeId: String,
    val authorName: String? = null,
    val isPinnedDefault: Boolean = false,
    val isAccountSubscription: Boolean = false,
) {
    val feedUrl: String
        get() = when (feedType) {
            YouTubeFeedType.CHANNEL -> "https://www.youtube.com/feeds/videos.xml?channel_id=$youtubeId"
            YouTubeFeedType.PLAYLIST -> "https://www.youtube.com/feeds/videos.xml?playlist_id=$youtubeId"
        }
}

@Serializable
data class VideoDetailModel(
    val videoId: String,
    val title: String,
    val channelId: String? = null,
    val channelTitle: String,
    val channelUrl: String? = null,
    val description: String = "",
    val thumbnailUrl: String,
    val publishedAt: String? = null,
    val durationMs: Long? = null,
    val viewCount: Long? = null,
    val likeCount: Long? = null,
    val subscriberCount: Long? = null,
    val hasCaptionsHint: Boolean? = null,
    val authTierUsed: AuthTier,
    val oEmbedAvailable: Boolean = true,
)

@Serializable
data class ChannelDetailModel(
    val channelId: String,
    val title: String,
    val handle: String? = null,
    val description: String = "",
    val thumbnailUrl: String? = null,
    val subscriberCount: Long? = null,
    val videoCount: Long? = null,
    val recentVideos: List<MediaTrack> = emptyList(),
    val authTierUsed: AuthTier,
) {
    val rssFeedUrl: String get() = "https://www.youtube.com/feeds/videos.xml?channel_id=$channelId"
}

@Serializable
data class AlbumSummary(
    val id: String,
    val title: String,
    val artistName: String,
    val releaseYear: String? = null,
    val artworkUrl: String? = null,
    val sourceKind: MediaSourceKind,
    val trackCount: Int = 0,
    val artistId: String? = null,
)

@Serializable
data class ArtistDetailModel(
    val id: String,
    val name: String,
    val sourceLabel: String,
    val disambiguation: String? = null,
    val country: String? = null,
    val genres: List<String> = emptyList(),
    val artworkUrl: String? = null,
    val topTracks: List<MediaTrack> = emptyList(),
    val albums: List<AlbumSummary> = emptyList(),
)

@Serializable
data class AlbumDetailModel(
    val summary: AlbumSummary,
    val tracks: List<MediaTrack>,
    val labelName: String? = null,
)

@Serializable
data class PlaylistModel(
    val id: String,
    val title: String,
    val description: String = "",
    val isYouTubeRemote: Boolean = false,
    val remotePlaylistId: String? = null,
    val items: List<MediaTrack> = emptyList(),
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
)

@Serializable
enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    COMPLETED,
    FAILED,
    CANCELLED,
}

@Serializable
data class OfflineDownloadItem(
    val trackId: String,
    val title: String,
    val artist: String,
    val sourceKind: MediaSourceKind,
    val licenseLabel: String,
    val localFileUri: String? = null,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val errorMessage: String? = null,
)
