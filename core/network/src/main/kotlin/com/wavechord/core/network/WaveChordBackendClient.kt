package com.wavechord.core.network

import com.wavechord.core.model.AuthTier
import com.wavechord.core.model.ChannelDetailModel
import com.wavechord.core.model.MediaSourceKind
import com.wavechord.core.model.MediaTrack
import com.wavechord.core.model.RssAtomParser
import com.wavechord.core.model.VideoDetailModel
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

data class BackendCapabilities(
    val youtubeSearchConfigured: Boolean = false,
)

data class BackendHealthSnapshot(
    val online: Boolean,
    val youtubeSearchConfigured: Boolean = false,
    val latencyMs: Long = 0L,
    val message: String = "",
)

data class BackendAuthStatus(
    val authenticated: Boolean = false,
    val youtubeAuthorized: Boolean = false,
    val serverApiKeyConfigured: Boolean = false,
)

data class BackendHomeSection(
    val id: String,
    val title: String,
    val videos: List<MediaTrack>,
)

data class BackendHomeFeed(
    val region: String,
    val generatedAt: String?,
    val lastSuccessfulRefreshAt: String?,
    val isStale: Boolean,
    val refreshError: String?,
    val sections: List<BackendHomeSection>,
    val nextPageToken: String?,
)

sealed interface BackendSearchOutcome {
    data class Success(val page: YouTubeSearchPage) : BackendSearchOutcome
    data class NotConfigured(val message: String) : BackendSearchOutcome
    data class Failure(val message: String) : BackendSearchOutcome
}

class WaveChordBackendClient(
    httpClient: OkHttpClient,
    private val baseUrl: String = DEFAULT_BACKEND_URL,
) {
    private val trimmedBase = baseUrl.trimEnd('/')
    // Dedicated timeout tolerant of Render free-tier cold start without blocking direct RSS calls
    private val backendClient: OkHttpClient = httpClient.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun fetchHomeFeed(
        region: String = "IN",
        language: String? = null,
        category: String? = null,
        feedType: String = "personalized",
        pageToken: String? = null,
        forceRefresh: Boolean = false,
    ): Result<BackendHomeFeed> = withContext(Dispatchers.IO) {
        runCatching {
            val params = buildList {
                add("region=${urlEncode(region)}")
                add("feedType=${urlEncode(feedType)}")
                if (forceRefresh) add("refresh=1")
                if (!language.isNullOrBlank()) add("language=${urlEncode(language)}")
                if (!category.isNullOrBlank()) add("category=${urlEncode(category)}")
                if (!pageToken.isNullOrBlank()) add("pageToken=${urlEncode(pageToken)}")
            }.joinToString("&")
            val req = Request.Builder().url("$trimmedBase/api/feed/home?$params").build()
            backendClient.newCall(req).execute().use { response ->
                val body = response.body?.string().orEmpty()
                check(response.isSuccessful) {
                    runCatching { JSONObject(body).optString("error") }
                        .getOrNull()?.takeIf { it.isNotBlank() } ?: "Home feed HTTP ${response.code}"
                }
                parseBackendHomeFeedPayload(JSONObject(body))
            }
        }
    }

    suspend fun pingHealth(): BackendHealthSnapshot = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        try {
            val req = Request.Builder().url("$trimmedBase/health").build()
            executeWithRetry(backendClient, req, maxAttempts = 2) { resp ->
                val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                if (!resp.isSuccessful) {
                    return@executeWithRetry BackendHealthSnapshot(
                        online = false,
                        latencyMs = latency,
                        message = "Backend returned HTTP ${resp.code}",
                    )
                }
                val obj = JSONObject(resp.body?.string().orEmpty())
                BackendHealthSnapshot(
                    online = obj.optString("status") == "ok",
                    youtubeSearchConfigured = obj.optBoolean("youtubeSearchConfigured", false),
                    latencyMs = latency,
                    message = "Connected (${latency} ms)",
                )
            }
        } catch (err: Exception) {
            BackendHealthSnapshot(
                online = false,
                latencyMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L),
                message = err.message ?: "Unable to reach backend",
            )
        }
    }

    suspend fun fetchCapabilities(): Result<BackendCapabilities> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("$trimmedBase/api/capabilities").build()
            executeWithRetry(backendClient, req, maxAttempts = 2) { resp ->
                check(resp.isSuccessful) { "Backend capabilities HTTP ${resp.code}" }
                val obj = JSONObject(resp.body?.string().orEmpty())
                BackendCapabilities(
                    youtubeSearchConfigured = obj.optBoolean("youtubeSearchConfigured", false),
                )
            }
        }
    }

    suspend fun fetchYouTubeAuthStatus(oauthAccessToken: String?): Result<BackendAuthStatus> =
        withContext(Dispatchers.IO) {
            runCatching {
                val builder = Request.Builder().url("$trimmedBase/api/auth/youtube/status")
                if (!oauthAccessToken.isNullOrBlank()) {
                    builder.header("Authorization", "Bearer $oauthAccessToken")
                }
                backendClient.newCall(builder.build()).execute().use { resp ->
                    if (resp.code == 401) {
                        return@runCatching BackendAuthStatus(
                            authenticated = false,
                            youtubeAuthorized = false,
                        )
                    }
                    check(resp.isSuccessful) { "Auth status HTTP ${resp.code}" }
                    val obj = JSONObject(resp.body?.string().orEmpty())
                    BackendAuthStatus(
                        authenticated = obj.optBoolean("authenticated", false),
                        youtubeAuthorized = obj.optBoolean("youtubeAuthorized", false),
                        serverApiKeyConfigured = obj.optBoolean("serverApiKeyConfigured", false),
                    )
                }
            }
        }

    suspend fun searchYouTube(
        query: String,
        maxResults: Int = 15,
        pageToken: String? = null,
        oauthAccessToken: String? = null,
    ): BackendSearchOutcome = withContext(Dispatchers.IO) {
        try {
            val ptPart = if (!pageToken.isNullOrBlank()) "&pageToken=${urlEncode(pageToken)}" else ""
            val url = "$trimmedBase/api/youtube/search?q=${urlEncode(query)}&maxResults=${maxResults.coerceIn(1, 25)}$ptPart"
            val builder = Request.Builder().url(url)
            if (!oauthAccessToken.isNullOrBlank()) {
                builder.header("Authorization", "Bearer $oauthAccessToken")
            }
            executeWithRetry(backendClient, builder.build(), maxAttempts = 2) { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code == 501) {
                    val msg = runCatching { JSONObject(body).optString("error") }.getOrNull()
                        ?.takeIf { it.isNotBlank() }
                        ?: "Server YOUTUBE_DATA_API_KEY is not configured."
                    return@executeWithRetry BackendSearchOutcome.NotConfigured(msg)
                }
                if (!resp.isSuccessful) {
                    val msg = runCatching { JSONObject(body).optString("error") }.getOrNull()
                        ?.takeIf { it.isNotBlank() }
                        ?: "Backend YouTube search failed (HTTP ${resp.code})"
                    return@executeWithRetry BackendSearchOutcome.Failure(msg)
                }
                val obj = JSONObject(body)
                val items = obj.optJSONArray("items") ?: JSONArray()
                val nextPage = obj.optString("nextPageToken").takeIf { it.isNotBlank() }
                val total = obj.optJSONObject("pageInfo")?.optInt("totalResults")?.takeIf { it > 0 }
                val tracks = parseSearchArray(items)
                BackendSearchOutcome.Success(
                    YouTubeSearchPage(items = tracks, nextPageToken = nextPage, totalResults = total),
                )
            }
        } catch (err: Exception) {
            BackendSearchOutcome.Failure(err.message ?: "Unable to reach WaveChord backend")
        }
    }

    suspend fun fetchTrendingVideos(
        categoryId: String? = null,
        maxResults: Int = 15,
        pageToken: String? = null,
        oauthAccessToken: String? = null,
    ): BackendSearchOutcome = withContext(Dispatchers.IO) {
        try {
            val catPart = if (!categoryId.isNullOrBlank()) "&videoCategoryId=${urlEncode(categoryId)}" else ""
            val ptPart = if (!pageToken.isNullOrBlank()) "&pageToken=${urlEncode(pageToken)}" else ""
            val url = "$trimmedBase/api/youtube/trending?maxResults=${maxResults.coerceIn(1, 25)}$catPart$ptPart"
            val builder = Request.Builder().url(url)
            if (!oauthAccessToken.isNullOrBlank()) {
                builder.header("Authorization", "Bearer $oauthAccessToken")
            }
            backendClient.newCall(builder.build()).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code == 501 || resp.code == 404) {
                    return@withContext BackendSearchOutcome.NotConfigured("Trending endpoint requires backend API key or OAuth.")
                }
                if (!resp.isSuccessful) {
                    return@withContext BackendSearchOutcome.Failure("Trending HTTP ${resp.code}")
                }
                val obj = JSONObject(body)
                val items = obj.optJSONArray("items") ?: JSONArray()
                val nextPage = obj.optString("nextPageToken").takeIf { it.isNotBlank() }
                val tracks = parseSearchArray(items)
                BackendSearchOutcome.Success(YouTubeSearchPage(items = tracks, nextPageToken = nextPage))
            }
        } catch (err: Exception) {
            BackendSearchOutcome.Failure(err.message ?: "Unable to reach backend")
        }
    }

    suspend fun fetchVideoDetail(
        videoId: String,
        oauthAccessToken: String? = null,
    ): Result<VideoDetailModel> = withContext(Dispatchers.IO) {
        runCatching {
            val builder = Request.Builder().url("$trimmedBase/api/youtube/videos/${urlEncode(videoId)}")
            if (!oauthAccessToken.isNullOrBlank()) {
                builder.header("Authorization", "Bearer $oauthAccessToken")
            }
            backendClient.newCall(builder.build()).execute().use { resp ->
                check(resp.isSuccessful) { "Backend video detail HTTP ${resp.code}" }
                val obj = JSONObject(resp.body?.string().orEmpty())
                val tier = when (obj.optString("authTier")) {
                    "OAUTH_OPTIONAL" -> AuthTier.OAUTH_OPTIONAL
                    "PROVIDER_API_KEY_OPTIONAL" -> AuthTier.PROVIDER_API_KEY_OPTIONAL
                    else -> AuthTier.NO_KEY
                }
                VideoDetailModel(
                    videoId = obj.optString("videoId", videoId),
                    title = RssAtomParser.decodeHtmlEntities(obj.optString("title", "YouTube Video")),
                    channelId = obj.optString("channelId").takeIf { it.isNotBlank() },
                    channelTitle = RssAtomParser.decodeHtmlEntities(obj.optString("channelTitle", "YouTube Creator")),
                    channelUrl = obj.optString("channelUrl").takeIf { it.isNotBlank() },
                    description = RssAtomParser.decodeHtmlEntities(obj.optString("description", "")),
                    thumbnailUrl = obj.optString("thumbnailUrl").takeIf { it.isNotBlank() }
                        ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                    publishedAt = obj.optString("publishedAt").takeIf { it.isNotBlank() },
                    durationMs = YouTubeDataApiProvider.parseIso8601DurationMs(obj.optString("duration")),
                    viewCount = obj.optLong("viewCount", -1L).takeIf { it >= 0L },
                    likeCount = obj.optLong("likeCount", -1L).takeIf { it >= 0L },
                    hasCaptionsHint = if (obj.has("hasCaptions")) obj.optBoolean("hasCaptions") else null,
                    authTierUsed = tier,
                    oEmbedAvailable = obj.optBoolean("oEmbedAvailable", true),
                )
            }
        }
    }

    suspend fun fetchChannelDetail(
        channelId: String,
        oauthAccessToken: String? = null,
    ): Result<ChannelDetailModel> = withContext(Dispatchers.IO) {
        runCatching {
            val builder = Request.Builder().url("$trimmedBase/api/youtube/channels/${urlEncode(channelId)}")
            if (!oauthAccessToken.isNullOrBlank()) {
                builder.header("Authorization", "Bearer $oauthAccessToken")
            }
            backendClient.newCall(builder.build()).execute().use { resp ->
                check(resp.isSuccessful) { "Backend channel detail HTTP ${resp.code}" }
                val obj = JSONObject(resp.body?.string().orEmpty())
                val tier = when (obj.optString("authTier")) {
                    "OAUTH_OPTIONAL" -> AuthTier.OAUTH_OPTIONAL
                    "PROVIDER_API_KEY_OPTIONAL" -> AuthTier.PROVIDER_API_KEY_OPTIONAL
                    else -> AuthTier.NO_KEY
                }
                val recentArr = obj.optJSONArray("recentVideos") ?: JSONArray()
                val recent = buildList {
                    for (i in 0 until recentArr.length()) {
                        val v = recentArr.optJSONObject(i) ?: continue
                        val vid = v.optString("videoId").takeIf { it.isNotBlank() } ?: continue
                        add(
                            MediaTrack(
                                id = "yt:$vid",
                                title = RssAtomParser.decodeHtmlEntities(v.optString("title", "YouTube Video")),
                                artist = RssAtomParser.decodeHtmlEntities(v.optString("channelTitle", obj.optString("title", "YouTube"))),
                                artworkUrl = v.optString("thumbnailUrl").takeIf { it.isNotBlank() }
                                    ?: "https://i.ytimg.com/vi/$vid/hqdefault.jpg",
                                sourceKind = MediaSourceKind.YOUTUBE_VIDEO,
                                youtubeVideoId = vid,
                                channelId = channelId,
                                channelTitle = RssAtomParser.decodeHtmlEntities(v.optString("channelTitle")).takeIf { it.isNotBlank() },
                                publishedAt = v.optString("publishedAt").takeIf { it.isNotBlank() },
                                viewCount = v.optLong("viewCount", -1L).takeIf { it >= 0L },
                                licenseLabel = "YouTube Standard Embed",
                            ),
                        )
                    }
                }
                ChannelDetailModel(
                    channelId = obj.optString("channelId", channelId),
                    title = RssAtomParser.decodeHtmlEntities(obj.optString("title", channelId)),
                    handle = obj.optString("handle").takeIf { it.isNotBlank() },
                    description = RssAtomParser.decodeHtmlEntities(obj.optString("description", "")),
                    thumbnailUrl = obj.optString("thumbnailUrl").takeIf { it.isNotBlank() },
                    subscriberCount = obj.optLong("subscriberCount", -1L).takeIf { it >= 0L },
                    videoCount = obj.optLong("videoCount", -1L).takeIf { it >= 0L },
                    recentVideos = recent,
                    authTierUsed = tier,
                )
            }
        }
    }

    private fun parseSearchArray(items: JSONArray): List<MediaTrack> = buildList {
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val videoId = item.optJSONObject("id")?.optString("videoId")?.takeIf { it.isNotBlank() }
                ?: item.optString("id").takeIf { it.length == 11 }
                ?: continue
            val snippet = item.optJSONObject("snippet") ?: continue
            val details = item.optJSONObject("contentDetails")
            val stats = item.optJSONObject("statistics")
            val thumbs = snippet.optJSONObject("thumbnails")
            val thumb = thumbs?.optJSONObject("high")?.optString("url")?.takeIf { it.isNotBlank() }
                ?: thumbs?.optJSONObject("medium")?.optString("url")?.takeIf { it.isNotBlank() }
                ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
            val channelTitle = RssAtomParser.decodeHtmlEntities(snippet.optString("channelTitle", "YouTube"))
            add(
                MediaTrack(
                    id = "yt:$videoId",
                    title = RssAtomParser.decodeHtmlEntities(snippet.optString("title", "Video")),
                    artist = channelTitle,
                    durationMs = YouTubeDataApiProvider.parseIso8601DurationMs(details?.optString("duration")) ?: 0L,
                    artworkUrl = thumb,
                    sourceKind = MediaSourceKind.YOUTUBE_VIDEO,
                    youtubeVideoId = videoId,
                    channelId = snippet.optString("channelId").takeIf { it.isNotBlank() },
                    channelTitle = channelTitle,
                    publishedAt = snippet.optString("publishedAt").takeIf { it.isNotBlank() },
                    viewCount = stats?.optString("viewCount")?.toLongOrNull(),
                    description = RssAtomParser.decodeHtmlEntities(snippet.optString("description")).takeIf { it.isNotBlank() },
                    licenseLabel = "YouTube Data API v3",
                ),
            )
        }
    }

    companion object {
        const val DEFAULT_BACKEND_URL = "https://wavechord-backend.onrender.com"
    }
}

internal fun parseBackendHomeFeedPayload(obj: JSONObject): BackendHomeFeed {
    val rawSections = obj.optJSONArray("sections") ?: JSONArray()
    val sections = buildList {
        for (index in 0 until rawSections.length()) {
            val section = rawSections.optJSONObject(index) ?: continue
            val rawVideos = section.optJSONArray("videos") ?: JSONArray()
            val tracks = buildList {
                for (videoIndex in 0 until rawVideos.length()) {
                    val video = rawVideos.optJSONObject(videoIndex) ?: continue
                    val videoId = video.optString("videoId").takeIf { it.isNotBlank() } ?: continue
                    val thumbs = video.optJSONObject("thumbnails")
                    val thumb = thumbs?.optJSONObject("high")?.optString("url")?.takeIf { it.isNotBlank() }
                        ?: thumbs?.optJSONObject("medium")?.optString("url")?.takeIf { it.isNotBlank() }
                        ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
                    add(
                        MediaTrack(
                            id = "yt:$videoId",
                            title = RssAtomParser.decodeHtmlEntities(video.optString("title", "YouTube Video")),
                            artist = RssAtomParser.decodeHtmlEntities(video.optString("channelName", "YouTube Creator")),
                            durationMs = YouTubeDataApiProvider.parseIso8601DurationMs(video.optString("duration")) ?: 0L,
                            artworkUrl = thumb,
                            sourceKind = MediaSourceKind.YOUTUBE_VIDEO,
                            youtubeVideoId = videoId,
                            channelId = video.optString("channelId").takeIf { it.isNotBlank() },
                            channelTitle = video.optString("channelName").takeIf { it.isNotBlank() },
                            publishedAt = video.optString("publishedAt").takeIf { it.isNotBlank() },
                            viewCount = video.optLong("viewCount", -1L).takeIf { it >= 0L },
                            description = RssAtomParser.decodeHtmlEntities(video.optString("description")).takeIf { it.isNotBlank() },
                            licenseLabel = "YouTube Data API v3",
                        ),
                    )
                }
            }.distinctBy { it.youtubeVideoId ?: it.id }
            add(
                BackendHomeSection(
                    id = section.optString("id"),
                    title = section.optString("title"),
                    videos = tracks,
                ),
            )
        }
    }
    return BackendHomeFeed(
        region = obj.optString("region", "IN"),
        generatedAt = obj.optString("generatedAt").takeIf { it.isNotBlank() && it != "null" },
        lastSuccessfulRefreshAt = obj.optString("lastSuccessfulRefreshAt").takeIf { it.isNotBlank() && it != "null" },
        isStale = obj.optBoolean("isStale", false),
        refreshError = obj.optString("refreshError").takeIf { it.isNotBlank() && it != "null" },
        sections = sections,
        nextPageToken = obj.optString("nextPageToken").takeIf { it.isNotBlank() && it != "null" },
    )
}
