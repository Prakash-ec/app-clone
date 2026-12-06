package com.wavechord.core.network

import com.wavechord.core.model.AuthTier
import com.wavechord.core.model.ChannelDetailModel
import com.wavechord.core.model.MediaSourceKind
import com.wavechord.core.model.MediaTrack
import com.wavechord.core.model.ParsedRssFeed
import com.wavechord.core.model.PlaylistModel
import com.wavechord.core.model.RssAtomParser
import com.wavechord.core.model.VideoDetailModel
import com.wavechord.core.model.YouTubeFeedSource
import com.wavechord.core.model.YouTubeFeedType
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

class YouTubeRssFeedProvider(
    private val httpClient: OkHttpClient,
    private val baseFeedUrl: String = "https://www.youtube.com/feeds/videos.xml",
) : YouTubeFeedProvider {

    override suspend fun fetchFeed(feed: YouTubeFeedSource): Result<ParsedRssFeed> = withContext(Dispatchers.IO) {
        runCatching {
            val param = when (feed.feedType) {
                YouTubeFeedType.CHANNEL -> "channel_id=${urlEncode(feed.youtubeId)}"
                YouTubeFeedType.PLAYLIST -> "playlist_id=${urlEncode(feed.youtubeId)}"
            }
            val url = "$baseFeedUrl?$param"
            val req = Request.Builder().url(url).build()
            httpClient.newCall(req).execute().use { resp ->
                check(resp.isSuccessful) { "YouTube RSS HTTP ${resp.code}" }
                val xml = resp.body?.string().orEmpty()
                RssAtomParser.parse(xml, fallbackFeedTitle = feed.title)
            }
        }
    }
}

class YouTubeOEmbedProvider(
    private val httpClient: OkHttpClient,
    private val baseOEmbedUrl: String = "https://www.youtube.com/oembed",
) : YouTubeVideoMetadataProvider {

    override suspend fun fetchVideoOEmbed(videoId: String): Result<VideoDetailModel> = withContext(Dispatchers.IO) {
        runCatching {
            val watchUrl = "https://www.youtube.com/watch?v=$videoId"
            val url = "$baseOEmbedUrl?url=${urlEncode(watchUrl)}&format=json"
            val req = Request.Builder().url(url).build()
            httpClient.newCall(req).execute().use { resp ->
                check(resp.isSuccessful) { "YouTube oEmbed HTTP ${resp.code}" }
                val obj = JSONObject(resp.body?.string().orEmpty())
                val authorUrl = obj.optString("author_url").takeIf { it.isNotBlank() }
                VideoDetailModel(
                    videoId = videoId,
                    title = obj.optString("title", "YouTube Video"),
                    channelId = null,
                    channelTitle = obj.optString("author_name", "YouTube Creator"),
                    channelUrl = authorUrl,
                    description = "Resolved via official YouTube oEmbed interface (No API key required).",
                    thumbnailUrl = obj.optString("thumbnail_url")
                        .takeIf { it.isNotBlank() }
                        ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                    authTierUsed = AuthTier.NO_KEY,
                    oEmbedAvailable = true,
                )
            }
        }
    }
}

class YouTubeDataApiProvider(
    private val httpClient: OkHttpClient,
    private val baseApiUrl: String = "https://www.googleapis.com/youtube/v3",
) : YouTubeDataProvider {

    override suspend fun searchVideos(
        query: String,
        oauthAccessToken: String?,
        apiKey: String?,
        maxResults: Int,
    ): Result<List<MediaTrack>> = withContext(Dispatchers.IO) {
        runCatching {
            requireCreds(oauthAccessToken, apiKey)
            val url = buildAuthUrl(
                path = "search",
                params = mapOf(
                    "part" to "snippet",
                    "type" to "video",
                    "maxResults" to maxResults.coerceIn(1, 50).toString(),
                    "q" to query,
                ),
                oauthAccessToken = oauthAccessToken,
                apiKey = apiKey,
            )
            val obj = executeAuthorizedJson(url, oauthAccessToken)
            val items = obj.optJSONArray("items") ?: return@runCatching emptyList()
            buildList {
                for (i in 0 until items.length()) {
                    val item = items.optJSONObject(i) ?: continue
                    val videoId = item.optJSONObject("id")?.optString("videoId")?.takeIf { it.isNotBlank() }
                        ?: continue
                    val snippet = item.optJSONObject("snippet") ?: continue
                    val thumb = bestThumb(snippet.optJSONObject("thumbnails"), videoId)
                    add(
                        MediaTrack(
                            id = "yt:$videoId",
                            title = snippet.optString("title", "Video"),
                            artist = snippet.optString("channelTitle", "YouTube"),
                            artworkUrl = thumb,
                            sourceKind = MediaSourceKind.YOUTUBE_VIDEO,
                            youtubeVideoId = videoId,
                            channelId = snippet.optString("channelId").takeIf { it.isNotBlank() },
                            channelTitle = snippet.optString("channelTitle").takeIf { it.isNotBlank() },
                            publishedAt = snippet.optString("publishedAt").takeIf { it.isNotBlank() },
                            description = snippet.optString("description").takeIf { it.isNotBlank() },
                            licenseLabel = "YouTube Data API v3",
                        ),
                    )
                }
            }
        }
    }

    override suspend fun fetchVideoDetails(
        videoId: String,
        oauthAccessToken: String?,
        apiKey: String?,
    ): Result<VideoDetailModel> = withContext(Dispatchers.IO) {
        runCatching {
            requireCreds(oauthAccessToken, apiKey)
            val url = buildAuthUrl(
                path = "videos",
                params = mapOf(
                    "part" to "snippet,contentDetails,statistics",
                    "id" to videoId,
                ),
                oauthAccessToken = oauthAccessToken,
                apiKey = apiKey,
            )
            val obj = executeAuthorizedJson(url, oauthAccessToken)
            val item = obj.optJSONArray("items")?.optJSONObject(0)
                ?: error("Video not found in YouTube Data API v3")
            val snippet = item.optJSONObject("snippet") ?: JSONObject()
            val details = item.optJSONObject("contentDetails") ?: JSONObject()
            val stats = item.optJSONObject("statistics") ?: JSONObject()

            val tier = if (!oauthAccessToken.isNullOrBlank()) AuthTier.OAUTH_OPTIONAL else AuthTier.PROVIDER_API_KEY_OPTIONAL
            VideoDetailModel(
                videoId = videoId,
                title = snippet.optString("title", "YouTube Video"),
                channelId = snippet.optString("channelId").takeIf { it.isNotBlank() },
                channelTitle = snippet.optString("channelTitle", "YouTube Creator"),
                description = snippet.optString("description", ""),
                thumbnailUrl = bestThumb(snippet.optJSONObject("thumbnails"), videoId),
                publishedAt = snippet.optString("publishedAt").takeIf { it.isNotBlank() },
                durationMs = parseIso8601DurationMs(details.optString("duration")),
                viewCount = stats.optString("viewCount").toLongOrNull(),
                likeCount = stats.optString("likeCount").toLongOrNull(),
                hasCaptionsHint = details.optString("caption").equals("true", ignoreCase = true),
                authTierUsed = tier,
                oEmbedAvailable = true,
            )
        }
    }

    override suspend fun fetchChannelDetails(
        channelId: String,
        oauthAccessToken: String?,
        apiKey: String?,
    ): Result<ChannelDetailModel> = withContext(Dispatchers.IO) {
        runCatching {
            requireCreds(oauthAccessToken, apiKey)
            val url = buildAuthUrl(
                path = "channels",
                params = mapOf(
                    "part" to "snippet,statistics",
                    "id" to channelId,
                ),
                oauthAccessToken = oauthAccessToken,
                apiKey = apiKey,
            )
            val obj = executeAuthorizedJson(url, oauthAccessToken)
            val item = obj.optJSONArray("items")?.optJSONObject(0)
                ?: error("Channel not found in YouTube Data API v3")
            val snippet = item.optJSONObject("snippet") ?: JSONObject()
            val stats = item.optJSONObject("statistics") ?: JSONObject()
            val thumb = snippet.optJSONObject("thumbnails")
                ?.optJSONObject("high")
                ?.optString("url")
                ?.takeIf { it.isNotBlank() }

            val tier = if (!oauthAccessToken.isNullOrBlank()) AuthTier.OAUTH_OPTIONAL else AuthTier.PROVIDER_API_KEY_OPTIONAL
            ChannelDetailModel(
                channelId = channelId,
                title = snippet.optString("title", channelId),
                handle = snippet.optString("customUrl").takeIf { it.isNotBlank() },
                description = snippet.optString("description", ""),
                thumbnailUrl = thumb,
                subscriberCount = stats.optString("subscriberCount").toLongOrNull(),
                videoCount = stats.optString("videoCount").toLongOrNull(),
                authTierUsed = tier,
            )
        }
    }

    override suspend fun fetchUserPlaylists(oauthAccessToken: String): Result<List<PlaylistModel>> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(oauthAccessToken.isNotBlank()) { "OAuth token required for user YouTube playlists" }
                val url = buildAuthUrl(
                    path = "playlists",
                    params = mapOf(
                        "part" to "snippet,contentDetails",
                        "mine" to "true",
                        "maxResults" to "25",
                    ),
                    oauthAccessToken = oauthAccessToken,
                    apiKey = null,
                )
                val obj = executeAuthorizedJson(url, oauthAccessToken)
                val items = obj.optJSONArray("items") ?: return@runCatching emptyList()
                buildList {
                    for (i in 0 until items.length()) {
                        val item = items.optJSONObject(i) ?: continue
                        val pid = item.optString("id").takeIf { it.isNotBlank() } ?: continue
                        val snippet = item.optJSONObject("snippet") ?: continue
                        add(
                            PlaylistModel(
                                id = "ytpl:$pid",
                                title = snippet.optString("title", "YouTube Playlist"),
                                description = snippet.optString("description", ""),
                                isYouTubeRemote = true,
                                remotePlaylistId = pid,
                            ),
                        )
                    }
                }
            }
        }

    private fun requireCreds(oauthAccessToken: String?, apiKey: String?) {
        if (oauthAccessToken.isNullOrBlank() && apiKey.isNullOrBlank()) {
            throw IllegalStateException(
                "YouTube Data API v3 requires either an optional YouTube OAuth connection or an optional YouTube Data API v3 key in Settings.",
            )
        }
    }

    private fun buildAuthUrl(
        path: String,
        params: Map<String, String>,
        oauthAccessToken: String?,
        apiKey: String?,
    ): String {
        val qp = params.entries.joinToString("&") { (k, v) -> "${urlEncode(k)}=${urlEncode(v)}" }
        val keyPart = if (oauthAccessToken.isNullOrBlank() && !apiKey.isNullOrBlank()) {
            "&key=${urlEncode(apiKey)}"
        } else {
            ""
        }
        return "$baseApiUrl/$path?$qp$keyPart"
    }

    private fun executeAuthorizedJson(url: String, oauthAccessToken: String?): JSONObject {
        val builder = Request.Builder().url(url)
        if (!oauthAccessToken.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $oauthAccessToken")
        }
        httpClient.newCall(builder.build()).execute().use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val msg = runCatching {
                    JSONObject(bodyStr).optJSONObject("error")?.optString("message")
                }.getOrNull() ?: "HTTP ${resp.code}"
                error("YouTube Data API error: $msg")
            }
            return JSONObject(bodyStr)
        }
    }

    private fun bestThumb(thumbs: JSONObject?, videoId: String): String {
        return thumbs?.optJSONObject("high")?.optString("url")?.takeIf { it.isNotBlank() }
            ?: thumbs?.optJSONObject("medium")?.optString("url")?.takeIf { it.isNotBlank() }
            ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
    }

    companion object {
        private val isoDurationRegex = Regex("""^PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?$""")

        fun parseIso8601DurationMs(iso: String?): Long? {
            if (iso.isNullOrBlank()) return null
            val match = isoDurationRegex.matchEntire(iso.trim()) ?: return null
            val h = match.groupValues[1].toLongOrNull() ?: 0L
            val m = match.groupValues[2].toLongOrNull() ?: 0L
            val s = match.groupValues[3].toLongOrNull() ?: 0L
            return ((h * 3600L) + (m * 60L) + s) * 1000L
        }
    }
}

internal fun urlEncode(value: String): String =
    URLEncoder.encode(value, Charsets.UTF_8.name())
