package com.wavechord.core.network

import com.wavechord.core.model.AlbumDetailModel
import com.wavechord.core.model.AlbumSummary
import com.wavechord.core.model.ArtistDetailModel
import com.wavechord.core.model.ChannelDetailModel
import com.wavechord.core.model.LyricsDocument
import com.wavechord.core.model.MediaTrack
import com.wavechord.core.model.ParsedRssFeed
import com.wavechord.core.model.PlaylistModel
import com.wavechord.core.model.ProviderId
import com.wavechord.core.model.VideoDetailModel
import com.wavechord.core.model.YouTubeFeedSource

interface YouTubeFeedProvider {
    val providerId: ProviderId get() = ProviderId.YOUTUBE_RSS
    suspend fun fetchFeed(feed: YouTubeFeedSource): Result<ParsedRssFeed>
}

interface YouTubeVideoMetadataProvider {
    suspend fun fetchVideoOEmbed(videoId: String): Result<VideoDetailModel>
}

interface YouTubeDataProvider {
    suspend fun searchVideos(
        query: String,
        oauthAccessToken: String? = null,
        apiKey: String? = null,
        maxResults: Int = 20,
    ): Result<List<MediaTrack>>

    suspend fun fetchVideoDetails(
        videoId: String,
        oauthAccessToken: String? = null,
        apiKey: String? = null,
    ): Result<VideoDetailModel>

    suspend fun fetchChannelDetails(
        channelId: String,
        oauthAccessToken: String? = null,
        apiKey: String? = null,
    ): Result<ChannelDetailModel>

    suspend fun fetchUserPlaylists(oauthAccessToken: String): Result<List<PlaylistModel>>
}

interface OpenMusicProvider {
    val providerId: ProviderId
    suspend fun trending(limit: Int = 20): Result<List<MediaTrack>>
    suspend fun searchTracks(query: String, limit: Int = 20): Result<List<MediaTrack>>
}

interface MusicEncyclopediaProvider {
    suspend fun searchArtists(query: String, limit: Int = 10): Result<List<ArtistDetailModel>>
    suspend fun searchAlbums(query: String, limit: Int = 12): Result<List<AlbumSummary>>
    suspend fun fetchArtistDetail(artistId: String): Result<ArtistDetailModel>
    suspend fun fetchAlbumDetail(albumId: String): Result<AlbumDetailModel>
}

interface LyricsSearchProvider {
    suspend fun findLyrics(
        trackKey: String,
        title: String,
        artist: String,
        album: String? = null,
        durationSeconds: Int? = null,
    ): Result<LyricsDocument?>
}
