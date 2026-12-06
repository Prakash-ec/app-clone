package com.wavechord.core.network

import com.wavechord.core.model.AlbumDetailModel
import com.wavechord.core.model.AlbumSummary
import com.wavechord.core.model.ArtistDetailModel
import com.wavechord.core.model.LyricsDocument
import com.wavechord.core.model.LrcParser
import com.wavechord.core.model.MediaSourceKind
import com.wavechord.core.model.MediaTrack
import com.wavechord.core.model.ProviderId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

class ITunesCatalogProvider(
    private val httpClient: OkHttpClient,
    private val baseUrl: String = "https://itunes.apple.com",
) {
    suspend fun searchSongs(query: String, limit: Int = 20): Result<List<MediaTrack>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "$baseUrl/search?term=${urlEncode(query)}&entity=song&limit=${limit.coerceIn(1, 50)}"
                val obj = getJson(url)
                val arr = obj.optJSONArray("results") ?: JSONArray()
                buildList {
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        parseSong(item)?.let(::add)
                    }
                }
            }
        }

    suspend fun searchAlbums(query: String, limit: Int = 12): Result<List<AlbumSummary>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "$baseUrl/search?term=${urlEncode(query)}&entity=album&limit=${limit.coerceIn(1, 30)}"
                val obj = getJson(url)
                val arr = obj.optJSONArray("results") ?: JSONArray()
                buildList {
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val cid = item.optLong("collectionId", 0L).takeIf { it > 0L } ?: continue
                        add(
                            AlbumSummary(
                                id = "itunes-album:$cid",
                                title = item.optString("collectionName", "Album"),
                                artistName = item.optString("artistName", "Artist"),
                                releaseYear = item.optString("releaseDate").take(4).takeIf { it.isNotBlank() },
                                artworkUrl = upgradeArtwork(item.optString("artworkUrl100")),
                                sourceKind = MediaSourceKind.ITUNES_PREVIEW,
                                trackCount = item.optInt("trackCount", 0),
                                artistId = item.optLong("artistId", 0L).takeIf { it > 0L }?.let { "itunes-artist:$it" },
                            ),
                        )
                    }
                }
            }
        }

    suspend fun lookupAlbum(albumId: String): Result<AlbumDetailModel> = withContext(Dispatchers.IO) {
        runCatching {
            val cid = albumId.removePrefix("itunes-album:")
            val arr = getJson("$baseUrl/lookup?id=$cid&entity=song").optJSONArray("results") ?: JSONArray()
            var summary: AlbumSummary? = null
            val tracks = mutableListOf<MediaTrack>()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                when (item.optString("wrapperType")) {
                    "collection" -> {
                        summary = AlbumSummary(
                            id = "itunes-album:$cid",
                            title = item.optString("collectionName", "Album"),
                            artistName = item.optString("artistName", "Artist"),
                            releaseYear = item.optString("releaseDate").take(4).takeIf { it.isNotBlank() },
                            artworkUrl = upgradeArtwork(item.optString("artworkUrl100")),
                            sourceKind = MediaSourceKind.ITUNES_PREVIEW,
                            trackCount = item.optInt("trackCount", 0),
                            artistId = item.optLong("artistId", 0L).takeIf { it > 0L }?.let { "itunes-artist:$it" },
                        )
                    }
                    "track" -> parseSong(item)?.let(tracks::add)
                }
            }
            val finalSummary = summary ?: AlbumSummary(
                id = "itunes-album:$cid",
                title = tracks.firstOrNull()?.album ?: "Album",
                artistName = tracks.firstOrNull()?.artist ?: "Artist",
                artworkUrl = tracks.firstOrNull()?.artworkUrl,
                sourceKind = MediaSourceKind.ITUNES_PREVIEW,
                trackCount = tracks.size,
            )
            AlbumDetailModel(summary = finalSummary, tracks = tracks)
        }
    }

    suspend fun lookupArtist(artistId: String): Result<ArtistDetailModel> = withContext(Dispatchers.IO) {
        runCatching {
            val aid = artistId.removePrefix("itunes-artist:")
            val arr = getJson("$baseUrl/lookup?id=$aid&entity=album,song&limit=25").optJSONArray("results")
                ?: JSONArray()
            var name = "Artist"
            var genre: String? = null
            val albums = mutableListOf<AlbumSummary>()
            val songs = mutableListOf<MediaTrack>()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                when (item.optString("wrapperType")) {
                    "artist" -> {
                        name = item.optString("artistName", name)
                        genre = item.optString("primaryGenreName").takeIf { it.isNotBlank() }
                    }
                    "collection" -> {
                        val cid = item.optLong("collectionId", 0L).takeIf { it > 0L } ?: continue
                        albums.add(
                            AlbumSummary(
                                id = "itunes-album:$cid",
                                title = item.optString("collectionName", "Album"),
                                artistName = item.optString("artistName", name),
                                releaseYear = item.optString("releaseDate").take(4).takeIf { it.isNotBlank() },
                                artworkUrl = upgradeArtwork(item.optString("artworkUrl100")),
                                sourceKind = MediaSourceKind.ITUNES_PREVIEW,
                                trackCount = item.optInt("trackCount", 0),
                                artistId = "itunes-artist:$aid",
                            ),
                        )
                    }
                    "track" -> parseSong(item)?.let(songs::add)
                }
            }
            ArtistDetailModel(
                id = "itunes-artist:$aid",
                name = name,
                sourceLabel = "iTunes Catalog",
                genres = listOfNotNull(genre),
                artworkUrl = albums.firstOrNull()?.artworkUrl ?: songs.firstOrNull()?.artworkUrl,
                topTracks = songs,
                albums = albums,
            )
        }
    }

    private fun parseSong(item: JSONObject): MediaTrack? {
        val trackId = item.optLong("trackId", 0L).takeIf { it > 0L } ?: return null
        val preview = item.optString("previewUrl").takeIf { it.isNotBlank() } ?: return null
        return MediaTrack(
            id = "itunes:$trackId",
            title = item.optString("trackName", "Track"),
            artist = item.optString("artistName", "Artist"),
            album = item.optString("collectionName").takeIf { it.isNotBlank() },
            durationMs = 30_000L, // Official iTunes preview clips are 30 seconds
            artworkUrl = upgradeArtwork(item.optString("artworkUrl100")),
            sourceKind = MediaSourceKind.ITUNES_PREVIEW,
            streamUrl = preview,
            channelId = item.optLong("artistId", 0L).takeIf { it > 0L }?.let { "itunes-artist:$it" },
            channelTitle = item.optString("artistName").takeIf { it.isNotBlank() },
            isPreviewOnly = true,
            isDownloadable = false,
            licenseLabel = "iTunes 30s Official Preview",
        )
    }

    private fun upgradeArtwork(url100: String?): String? =
        url100?.takeIf { it.isNotBlank() }?.replace("100x100bb", "600x600bb")

    private fun getJson(url: String): JSONObject {
        val req = Request.Builder().url(url).build()
        httpClient.newCall(req).execute().use { resp ->
            check(resp.isSuccessful) { "iTunes HTTP ${resp.code}" }
            return JSONObject(resp.body?.string().orEmpty())
        }
    }
}

class InternetArchiveProvider(
    private val httpClient: OkHttpClient,
    private val baseUrl: String = "https://archive.org",
) : OpenMusicProvider {

    override val providerId: ProviderId = ProviderId.INTERNET_ARCHIVE

    override suspend fun trending(limit: Int): Result<List<MediaTrack>> =
        searchInternal(
            luceneQuery = "mediatype:(audio) AND (licenseurl:(*creativecommons*) OR licenseurl:(*publicdomain*))",
            limit = limit,
        )

    override suspend fun searchTracks(query: String, limit: Int): Result<List<MediaTrack>> =
        searchInternal(
            luceneQuery = "mediatype:(audio) AND ($query) AND (licenseurl:(*creativecommons*) OR licenseurl:(*publicdomain*))",
            limit = limit,
        )

    private suspend fun searchInternal(luceneQuery: String, limit: Int): Result<List<MediaTrack>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "$baseUrl/advancedsearch.php?q=${urlEncode(luceneQuery)}" +
                    "&fl[]=identifier&fl[]=title&fl[]=creator&fl[]=licenseurl&fl[]=downloads" +
                    "&sort[]=downloads+desc&rows=${limit.coerceIn(1, 25)}&output=json"
                val obj = getJson(url)
                val docs = obj.optJSONObject("response")?.optJSONArray("docs") ?: JSONArray()
                val count = minOf(docs.length(), limit.coerceAtMost(4))
                coroutineScope {
                    (0 until count).mapNotNull { i ->
                        val doc = docs.optJSONObject(i) ?: return@mapNotNull null
                        val identifier = doc.optString("identifier").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                        val title = doc.optString("title").takeIf { it.isNotBlank() } ?: identifier
                        val creator = doc.optString("creator").takeIf { it.isNotBlank() } ?: "Archive Contributor"
                        val licenseUrl = doc.optString("licenseurl").takeIf { it.isNotBlank() }
                        val downloads = doc.optLong("downloads", 0L).takeIf { it > 0L }
                        async {
                            resolveItemStream(identifier, title, creator, licenseUrl, downloads)
                        }
                    }.awaitAll().filterNotNull()
                }
            }
        }

    private fun resolveItemStream(
        identifier: String,
        fallbackTitle: String,
        fallbackCreator: String,
        fallbackLicenseUrl: String?,
        downloads: Long?,
    ): MediaTrack? {
        val meta = runCatching { getJson("$baseUrl/metadata/$identifier") }.getOrNull() ?: return null
        val server = meta.optString("server").takeIf { it.isNotBlank() } ?: return null
        val dir = meta.optString("dir").takeIf { it.isNotBlank() } ?: "/download/$identifier"
        val metadataObj = meta.optJSONObject("metadata")
        val licenseUrl = metadataObj?.optString("licenseurl")?.takeIf { it.isNotBlank() }
            ?: fallbackLicenseUrl
            ?: return null

        val files = meta.optJSONArray("files") ?: return null
        var bestName: String? = null
        var bestDurationMs = 0L
        var bestMime: String? = null
        for (i in 0 until files.length()) {
            val f = files.optJSONObject(i) ?: continue
            val name = f.optString("name").takeIf { it.isNotBlank() } ?: continue
            val lower = name.lowercase()
            val isSupported = lower.endsWith(".mp3") || lower.endsWith(".m4a") || lower.endsWith(".ogg")
            if (!isSupported) continue
            bestName = name
            bestDurationMs = (f.optString("length").toDoubleOrNull()?.times(1000.0))?.toLong() ?: 0L
            bestMime = when {
                lower.endsWith(".mp3") -> "audio/mpeg"
                lower.endsWith(".m4a") -> "audio/mp4"
                else -> "audio/ogg"
            }
            if (lower.endsWith(".mp3")) break
        }
        val fileName = bestName ?: return null
        val encodedFile = urlEncode(fileName).replace("+", "%20")
        val baseHost = if (baseUrl.startsWith("http://127.0.0.1") || baseUrl.startsWith("http://localhost")) {
            baseUrl
        } else {
            "https://$server"
        }
        val streamUrl = "$baseHost$dir/$encodedFile".replace("/download//", "/download/")
        val normalizedStream = if (dir.startsWith("/")) "$baseHost$dir/$encodedFile" else "$baseHost/download/$identifier/$encodedFile"

        return MediaTrack(
            id = "ia:$identifier/$fileName",
            title = metadataObj?.optString("title")?.takeIf { it.isNotBlank() } ?: fallbackTitle,
            artist = metadataObj?.optString("creator")?.takeIf { it.isNotBlank() } ?: fallbackCreator,
            artworkUrl = "$baseUrl/services/img/$identifier",
            sourceKind = MediaSourceKind.INTERNET_ARCHIVE_CC,
            streamUrl = if (streamUrl.contains("/download/")) streamUrl else normalizedStream,
            isDownloadable = true,
            licenseLabel = if (licenseUrl.contains("publicdomain", ignoreCase = true)) {
                "Public Domain"
            } else {
                "Creative Commons"
            },
            licenseUrl = licenseUrl,
            durationMs = bestDurationMs,
            viewCount = downloads,
            mimeType = bestMime,
        )
    }

    private fun getJson(url: String): JSONObject {
        val req = Request.Builder().url(url).build()
        httpClient.newCall(req).execute().use { resp ->
            check(resp.isSuccessful) { "Internet Archive HTTP ${resp.code}" }
            return JSONObject(resp.body?.string().orEmpty())
        }
    }
}

class LrcLibProvider(
    private val httpClient: OkHttpClient,
    private val baseUrl: String = "https://lrclib.net/api",
) : LyricsSearchProvider {

    override suspend fun findLyrics(
        trackKey: String,
        title: String,
        artist: String,
        album: String?,
        durationSeconds: Int?,
    ): Result<LyricsDocument?> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanTitle = title.trim()
            val cleanArtist = artist.trim()
            if (cleanTitle.isEmpty()) return@runCatching null

            // Attempt exact match first when artist & duration are available
            if (cleanArtist.isNotEmpty() && durationSeconds != null && durationSeconds > 0) {
                val exactUrl = buildString {
                    append("$baseUrl/get?track_name=${urlEncode(cleanTitle)}")
                    append("&artist_name=${urlEncode(cleanArtist)}")
                    if (!album.isNullOrBlank()) append("&album_name=${urlEncode(album)}")
                    append("&duration=$durationSeconds")
                }
                val exactReq = Request.Builder().url(exactUrl).build()
                httpClient.newCall(exactReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        parseLrcLibEntry(JSONObject(resp.body?.string().orEmpty()), trackKey)?.let {
                            return@runCatching it
                        }
                    }
                }
            }

            val query = listOf(cleanArtist, cleanTitle).filter { it.isNotBlank() }.joinToString(" ")
            val searchReq = Request.Builder()
                .url("$baseUrl/search?q=${urlEncode(query)}")
                .build()
            httpClient.newCall(searchReq).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val arr = JSONArray(resp.body?.string() ?: "[]")
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val doc = parseLrcLibEntry(obj, trackKey)
                    if (doc != null && doc.isSynced) return@runCatching doc
                }
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    parseLrcLibEntry(obj, trackKey)?.let { return@runCatching it }
                }
                null
            }
        }
    }

    private fun parseLrcLibEntry(obj: JSONObject, trackKey: String): LyricsDocument? {
        val synced = obj.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
        val plain = obj.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
        if (synced == null && plain == null) return null
        return if (synced != null) {
            val parsed = LrcParser.parse(synced, trackKey = trackKey, providerName = "LRCLIB")
            parsed.copy(plainLyrics = plain ?: parsed.plainLyrics)
        } else {
            LyricsDocument(
                trackKey = trackKey,
                providerName = "LRCLIB",
                syncedLines = emptyList(),
                plainLyrics = plain,
            )
        }
    }
}
