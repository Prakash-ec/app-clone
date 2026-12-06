package com.wavechord.core.network

import com.wavechord.core.model.AlbumDetailModel
import com.wavechord.core.model.AlbumSummary
import com.wavechord.core.model.ArtistDetailModel
import com.wavechord.core.model.MediaSourceKind
import com.wavechord.core.model.MediaTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * MusicBrainz + Cover Art Archive API-key-free encyclopedia provider.
 * Enforces MusicBrainz's 1 request/second rate limit via a shared mutex.
 */
class MusicBrainzProvider(
    private val httpClient: OkHttpClient,
    private val mbBaseUrl: String = "https://musicbrainz.org/ws/2",
    private val coverArtBaseUrl: String = "https://coverartarchive.org",
    private val minRequestIntervalMs: Long = 1_100L,
) : MusicEncyclopediaProvider {

    private val rateMutex = Mutex()
    private var lastRequestAtMs = 0L

    override suspend fun searchArtists(query: String, limit: Int): Result<List<ArtistDetailModel>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "$mbBaseUrl/artist/?query=${urlEncode(query)}&fmt=json&limit=${limit.coerceIn(1, 20)}"
                val obj = getThrottledJson(url)
                val artists = obj.optJSONArray("artists") ?: return@runCatching emptyList()
                buildList {
                    for (i in 0 until artists.length()) {
                        val a = artists.optJSONObject(i) ?: continue
                        val id = a.optString("id").takeIf { it.isNotBlank() } ?: continue
                        add(
                            ArtistDetailModel(
                                id = "mb-artist:$id",
                                name = a.optString("name", "Artist"),
                                sourceLabel = "MusicBrainz",
                                disambiguation = a.optString("disambiguation").takeIf { it.isNotBlank() },
                                country = a.optString("country").takeIf { it.isNotBlank() },
                                genres = extractTags(a.optJSONArray("tags")),
                            ),
                        )
                    }
                }
            }
        }

    override suspend fun searchAlbums(query: String, limit: Int): Result<List<AlbumSummary>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "$mbBaseUrl/release-group/?query=${urlEncode(query)}&fmt=json&limit=${limit.coerceIn(1, 20)}"
                val obj = getThrottledJson(url)
                val groups = obj.optJSONArray("release-groups") ?: return@runCatching emptyList()
                buildList {
                    for (i in 0 until groups.length()) {
                        val rg = groups.optJSONObject(i) ?: continue
                        val id = rg.optString("id").takeIf { it.isNotBlank() } ?: continue
                        val artistCredit = rg.optJSONArray("artist-credit")
                        val artistName = artistCredit?.optJSONObject(0)?.optString("name")
                            ?.takeIf { it.isNotBlank() }
                            ?: "Various Artists"
                        val artistId = artistCredit?.optJSONObject(0)
                            ?.optJSONObject("artist")
                            ?.optString("id")
                            ?.takeIf { it.isNotBlank() }
                            ?.let { "mb-artist:$it" }
                        add(
                            AlbumSummary(
                                id = "mb-rg:$id",
                                title = rg.optString("title", "Album"),
                                artistName = artistName,
                                releaseYear = rg.optString("first-release-date").take(4).takeIf { it.isNotBlank() },
                                artworkUrl = "$coverArtBaseUrl/release-group/$id/front-250",
                                sourceKind = MediaSourceKind.LOCAL_FILE,
                                artistId = artistId,
                            ),
                        )
                    }
                }
            }
        }

    override suspend fun fetchArtistDetail(artistId: String): Result<ArtistDetailModel> =
        withContext(Dispatchers.IO) {
            runCatching {
                val mbid = artistId.removePrefix("mb-artist:")
                val obj = getThrottledJson("$mbBaseUrl/artist/$mbid?inc=release-groups+tags&fmt=json")
                val name = obj.optString("name", "Artist")
                val rgs = obj.optJSONArray("release-groups") ?: JSONArray()
                val albums = buildList {
                    for (i in 0 until rgs.length()) {
                        val rg = rgs.optJSONObject(i) ?: continue
                        val rgId = rg.optString("id").takeIf { it.isNotBlank() } ?: continue
                        add(
                            AlbumSummary(
                                id = "mb-rg:$rgId",
                                title = rg.optString("title", "Release"),
                                artistName = name,
                                releaseYear = rg.optString("first-release-date").take(4).takeIf { it.isNotBlank() },
                                artworkUrl = "$coverArtBaseUrl/release-group/$rgId/front-250",
                                sourceKind = MediaSourceKind.LOCAL_FILE,
                                artistId = "mb-artist:$mbid",
                            ),
                        )
                    }
                }
                ArtistDetailModel(
                    id = "mb-artist:$mbid",
                    name = name,
                    sourceLabel = "MusicBrainz",
                    disambiguation = obj.optString("disambiguation").takeIf { it.isNotBlank() },
                    country = obj.optString("country").takeIf { it.isNotBlank() },
                    genres = extractTags(obj.optJSONArray("tags")),
                    albums = albums.sortedByDescending { it.releaseYear.orEmpty() },
                )
            }
        }

    override suspend fun fetchAlbumDetail(albumId: String): Result<AlbumDetailModel> =
        withContext(Dispatchers.IO) {
            runCatching {
                val rgId = albumId.removePrefix("mb-rg:")
                val rgObj = getThrottledJson("$mbBaseUrl/release-group/$rgId?inc=releases+artists&fmt=json")
                val title = rgObj.optString("title", "Album")
                val artistName = rgObj.optJSONArray("artist-credit")
                    ?.optJSONObject(0)
                    ?.optString("name")
                    ?.takeIf { it.isNotBlank() }
                    ?: "Artist"
                val firstReleaseId = rgObj.optJSONArray("releases")
                    ?.optJSONObject(0)
                    ?.optString("id")
                    ?.takeIf { it.isNotBlank() }

                val artwork = "$coverArtBaseUrl/release-group/$rgId/front-500"
                val tracks = if (firstReleaseId != null) {
                    val relObj = getThrottledJson("$mbBaseUrl/release/$firstReleaseId?inc=recordings&fmt=json")
                    val mediaArr = relObj.optJSONArray("media") ?: JSONArray()
                    buildList {
                        for (m in 0 until mediaArr.length()) {
                            val tArr = mediaArr.optJSONObject(m)?.optJSONArray("tracks") ?: continue
                            for (t in 0 until tArr.length()) {
                                val tr = tArr.optJSONObject(t) ?: continue
                                val recId = tr.optJSONObject("recording")?.optString("id") ?: "$rgId-$m-$t"
                                add(
                                    MediaTrack(
                                        id = "mb-rec:$recId",
                                        title = tr.optString("title", "Track"),
                                        artist = artistName,
                                        album = title,
                                        durationMs = tr.optLong("length", 0L),
                                        artworkUrl = artwork,
                                        sourceKind = MediaSourceKind.LOCAL_FILE,
                                        licenseLabel = "MusicBrainz Metadata",
                                    ),
                                )
                            }
                        }
                    }
                } else {
                    emptyList()
                }

                AlbumDetailModel(
                    summary = AlbumSummary(
                        id = "mb-rg:$rgId",
                        title = title,
                        artistName = artistName,
                        releaseYear = rgObj.optString("first-release-date").take(4).takeIf { it.isNotBlank() },
                        artworkUrl = artwork,
                        sourceKind = MediaSourceKind.LOCAL_FILE,
                        trackCount = tracks.size,
                    ),
                    tracks = tracks,
                )
            }
        }

    private suspend fun getThrottledJson(url: String): JSONObject = rateMutex.withLock {
        val elapsed = System.currentTimeMillis() - lastRequestAtMs
        if (lastRequestAtMs > 0L && elapsed < minRequestIntervalMs) {
            delay(minRequestIntervalMs - elapsed)
        }
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .build()
        try {
            httpClient.newCall(req).execute().use { resp ->
                check(resp.isSuccessful) { "MusicBrainz HTTP ${resp.code}" }
                return JSONObject(resp.body?.string().orEmpty())
            }
        } finally {
            lastRequestAtMs = System.currentTimeMillis()
        }
    }

    private fun extractTags(tags: JSONArray?): List<String> {
        if (tags == null) return emptyList()
        return buildList {
            for (i in 0 until minOf(tags.length(), 6)) {
                val name = tags.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() } ?: continue
                add(name)
            }
        }
    }
}
