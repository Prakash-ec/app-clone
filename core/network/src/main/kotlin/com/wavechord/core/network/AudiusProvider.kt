package com.wavechord.core.network

import com.wavechord.core.model.ArtistDetailModel
import com.wavechord.core.model.MediaSourceKind
import com.wavechord.core.model.MediaTrack
import com.wavechord.core.model.ProviderId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

class AudiusProvider(
    private val httpClient: OkHttpClient,
    private val baseApiUrl: String = "https://api.audius.co/v1",
) : OpenMusicProvider {

    override val providerId: ProviderId = ProviderId.AUDIUS

    override suspend fun trending(limit: Int): Result<List<MediaTrack>> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "$baseApiUrl/tracks/trending?limit=${limit.coerceIn(1, 50)}"
            fetchTrackList(url)
        }
    }

    override suspend fun searchTracks(query: String, limit: Int): Result<List<MediaTrack>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "$baseApiUrl/tracks/search?query=${urlEncode(query)}&limit=${limit.coerceIn(1, 50)}"
                fetchTrackList(url)
            }
        }

    suspend fun searchArtists(query: String, limit: Int = 10): Result<List<ArtistDetailModel>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "$baseApiUrl/users/search?query=${urlEncode(query)}&limit=${limit.coerceIn(1, 30)}"
                val obj = getJson(url)
                val data = obj.optJSONArray("data") ?: return@runCatching emptyList()
                buildList {
                    for (i in 0 until data.length()) {
                        val user = data.optJSONObject(i) ?: continue
                        val uid = user.optString("id").takeIf { it.isNotBlank() } ?: continue
                        add(
                            ArtistDetailModel(
                                id = "audius:$uid",
                                name = user.optString("name", "Artist"),
                                sourceLabel = "Audius Open Music",
                                disambiguation = user.optString("bio").takeIf { it.isNotBlank() },
                                artworkUrl = user.optJSONObject("profile_picture")?.optString("480x480")
                                    ?.takeIf { it.isNotBlank() },
                            ),
                        )
                    }
                }
            }
        }

    suspend fun fetchArtistDetail(userId: String): Result<ArtistDetailModel> = withContext(Dispatchers.IO) {
        runCatching {
            val rawId = userId.removePrefix("audius:")
            val userObj = getJson("$baseApiUrl/users/$rawId").optJSONObject("data")
                ?: error("Audius artist not found")
            val tracks = fetchTrackList("$baseApiUrl/users/$rawId/tracks?limit=25")
            ArtistDetailModel(
                id = "audius:$rawId",
                name = userObj.optString("name", "Artist"),
                sourceLabel = "Audius Open Music",
                disambiguation = userObj.optString("bio").takeIf { it.isNotBlank() },
                artworkUrl = userObj.optJSONObject("profile_picture")?.optString("480x480")
                    ?.takeIf { it.isNotBlank() },
                topTracks = tracks,
            )
        }
    }

    private fun fetchTrackList(url: String): List<MediaTrack> {
        val obj = getJson(url)
        val arr = obj.optJSONArray("data") ?: JSONArray()
        return buildList {
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                parseTrack(item)?.let(::add)
            }
        }
    }

    private fun parseTrack(item: JSONObject): MediaTrack? {
        val id = item.optString("id").takeIf { it.isNotBlank() } ?: return null
        val available = item.optBoolean("is_available", true)
        val streamable = item.optBoolean("is_streamable", true)
        val streamGated = item.optBoolean("is_stream_gated", false)
        val accessStream = item.optJSONObject("access")?.optBoolean("stream", true) ?: true
        if (!available || !streamable || streamGated || !accessStream) return null

        val streamUrl = item.optJSONObject("stream")?.optString("url")?.takeIf { it.isNotBlank() }
            ?: "$baseApiUrl/tracks/$id/stream"
        val userObj = item.optJSONObject("user")
        val artist = userObj?.optString("name")?.takeIf { it.isNotBlank() } ?: "Audius Creator"
        val artwork = item.optJSONObject("artwork")?.let { art ->
            art.optString("480x480").takeIf { it.isNotBlank() }
                ?: art.optString("150x150").takeIf { it.isNotBlank() }
        }
        val downloadable = item.optBoolean("is_downloadable", false) &&
            !item.optBoolean("is_download_gated", false) &&
            (item.optJSONObject("access")?.optBoolean("download", false) ?: false)
        val durationSec = item.optLong("duration", 0L)
        val genre = item.optString("genre").takeIf { it.isNotBlank() }
        val license = item.optString("license").takeIf { it.isNotBlank() }
            ?: "Audius Open API Stream"

        return MediaTrack(
            id = "audius:$id",
            title = item.optString("title", "Untitled Track"),
            artist = artist,
            album = genre,
            durationMs = durationSec * 1000L,
            artworkUrl = artwork,
            sourceKind = MediaSourceKind.AUDIUS_STREAM,
            streamUrl = streamUrl,
            channelId = userObj?.optString("id")?.takeIf { it.isNotBlank() }?.let { "audius:$it" },
            channelTitle = artist,
            isDownloadable = downloadable,
            licenseLabel = license,
            publishedAt = item.optString("release_date").takeIf { it.isNotBlank() },
            viewCount = item.optLong("play_count", 0L).takeIf { it > 0L },
            description = item.optString("description").takeIf { it.isNotBlank() },
        )
    }

    private fun getJson(url: String): JSONObject {
        val req = Request.Builder().url(url).build()
        httpClient.newCall(req).execute().use { resp ->
            check(resp.isSuccessful) { "Audius HTTP ${resp.code}" }
            return JSONObject(resp.body?.string().orEmpty())
        }
    }
}
