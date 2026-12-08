package com.wavechord.app.data

import android.net.Uri
import com.wavechord.core.auth.EncryptedSessionStore
import com.wavechord.core.auth.GoogleAuthManager
import com.wavechord.core.database.AppSettingsEntity
import com.wavechord.core.database.DiscoveryCacheEntity
import com.wavechord.core.database.FavoriteEntity
import com.wavechord.core.database.LyricsCacheEntity
import com.wavechord.core.database.PlaybackHistoryEntity
import com.wavechord.core.database.PlaylistEntity
import com.wavechord.core.database.PlaylistEntryEntity
import com.wavechord.core.database.SubscribedFeedEntity
import com.wavechord.core.database.WaveChordDatabase
import com.wavechord.core.library.AuthorizedDownloadManager
import com.wavechord.core.library.LocalMediaScanner
import com.wavechord.core.model.AlbumDetailModel
import com.wavechord.core.model.AlbumSummary
import com.wavechord.core.model.AppSettingsState
import com.wavechord.core.model.ArtistDetailModel
import com.wavechord.core.model.AuthTier
import com.wavechord.core.model.ChannelDetailModel
import com.wavechord.core.model.LyricLine
import com.wavechord.core.model.LyricsDocument
import com.wavechord.core.model.MediaSourceKind
import com.wavechord.core.model.MediaTrack
import com.wavechord.core.model.OfflineDownloadItem
import com.wavechord.core.model.ParsedYouTubeTarget
import com.wavechord.core.model.PlaylistModel
import com.wavechord.core.model.ProviderId
import com.wavechord.core.model.VideoDetailModel
import com.wavechord.core.model.YouTubeFeedSource
import com.wavechord.core.model.YouTubeFeedType
import com.wavechord.core.model.YouTubeUrlParser
import com.wavechord.core.network.AudiusProvider
import com.wavechord.core.network.BackendSearchOutcome
import com.wavechord.core.network.ITunesCatalogProvider
import com.wavechord.core.network.InternetArchiveProvider
import com.wavechord.core.network.LrcLibProvider
import com.wavechord.core.network.MusicBrainzProvider
import com.wavechord.core.network.WaveChordBackendClient
import com.wavechord.core.network.YouTubeDataApiProvider
import com.wavechord.core.network.YouTubeOEmbedProvider
import com.wavechord.core.network.YouTubeRssFeedProvider
import com.wavechord.core.network.YouTubeSearchPage
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class ConnectionDiagnosticsSnapshot(
    val backendOnline: Boolean,
    val backendLatencyMs: Long = 0L,
    val youtubeDataApiAvailable: Boolean = false,
    val backendMessage: String = "",
    val rssReachable: Boolean = false,
    val audiusReachable: Boolean = false,
    val testedAtMs: Long = System.currentTimeMillis(),
)

enum class FeedCategory(val label: String, val youTubeCategoryId: String? = null) {
    ALL("All"),
    MUSIC("Music", "10"),
    TECH("Tech", "28"),
    PODCASTS("Podcasts"),
    GAMING("Gaming", "20"),
    SCIENCE("Science", "28"),
    NEWS("News", "25"),
    OPEN_AUDIO("Open Audio"),
}

data class FeedShelf(
    val feed: YouTubeFeedSource,
    val videos: List<MediaTrack>,
    val error: String? = null,
    val category: FeedCategory = FeedCategory.MUSIC,
)

data class DiscoverySnapshot(
    val selectedCategory: FeedCategory = FeedCategory.ALL,
    val homeFeedVideos: List<MediaTrack> = emptyList(),
    val youTubeShelves: List<FeedShelf> = emptyList(),
    val audiusTrending: List<MediaTrack> = emptyList(),
    val internetArchiveFeatured: List<MediaTrack> = emptyList(),
    val providerNotes: List<String> = emptyList(),
    val backendApiReady: Boolean = false,
    val lastUpdatedAtMs: Long? = null,
    val isStale: Boolean = false,
    val refreshError: String? = null,
)

sealed interface YouTubeSearchCapabilityStatus {
    data object ReadyWithApiKey : YouTubeSearchCapabilityStatus
    data object ReadyWithOAuth : YouTubeSearchCapabilityStatus
    data object ReadyViaBackend : YouTubeSearchCapabilityStatus
    data object RequiresOptionalKeyOrOAuth : YouTubeSearchCapabilityStatus
}

data class UnifiedSearchResult(
    val query: String,
    val youTubeStatus: YouTubeSearchCapabilityStatus,
    val youTubeApiVideos: List<MediaTrack> = emptyList(),
    val youTubeNextPageToken: String? = null,
    val youTubeSetupMessage: String? = null,
    val youTubeFeedMatches: List<MediaTrack> = emptyList(),
    val youTubeDirectTarget: MediaTrack? = null,
    val audiusTracks: List<MediaTrack> = emptyList(),
    val iTunesPreviews: List<MediaTrack> = emptyList(),
    val internetArchiveTracks: List<MediaTrack> = emptyList(),
    val localTracks: List<MediaTrack> = emptyList(),
    val artists: List<ArtistDetailModel> = emptyList(),
    val albums: List<AlbumSummary> = emptyList(),
    val errors: List<String> = emptyList(),
)

class WaveChordRepository(
    private val database: WaveChordDatabase,
    private val sessionStore: EncryptedSessionStore,
    private val authManager: GoogleAuthManager,
    private val youTubeRss: YouTubeRssFeedProvider,
    private val youTubeOEmbed: YouTubeOEmbedProvider,
    private val youTubeDataApi: YouTubeDataApiProvider,
    private val backendClient: WaveChordBackendClient? = null,
    private val audius: AudiusProvider,
    private val musicBrainz: MusicBrainzProvider,
    private val iTunes: ITunesCatalogProvider,
    private val internetArchive: InternetArchiveProvider,
    private val lrcLib: LrcLibProvider,
    private val localMediaScanner: LocalMediaScanner,
    private val downloadManager: AuthorizedDownloadManager,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val seedMutex = Mutex()
    private var seeded = false
    private var cachedBackendCapabilities: Pair<Boolean, Long>? = null

    val settingsFlow: Flow<AppSettingsState> = combine(
        database.settingsDao().observe(),
        sessionStore.state,
    ) { row, vault ->
        val base = row?.settingsJson?.let {
            runCatching { json.decodeFromString<AppSettingsState>(it) }.getOrNull()
        } ?: AppSettingsState()
        base.copy(
            hasCustomYouTubeApiKey = false,
            hasCustomOAuthClientId = !vault.customOAuthClientId.isNullOrBlank() || authManager.isYouTubeOAuthConfigured(),
        )
    }

    val subscribedFeedsFlow: Flow<List<YouTubeFeedSource>> =
        combine(database.feedDao().observeAll(), sessionStore.state) { rows, vault ->
            val visibleRows = rows.filter { row ->
                !row.isAccountSubscription || row.accountSessionId == vault.activeSessionId
            }
            visibleRows.map {
                YouTubeFeedSource(
                    id = it.id,
                    title = it.title,
                    feedType = runCatching { YouTubeFeedType.valueOf(it.feedType) }.getOrDefault(YouTubeFeedType.CHANNEL),
                    youtubeId = it.youtubeId,
                    authorName = it.authorName,
                    isPinnedDefault = it.isPinnedDefault,
                    isAccountSubscription = it.isAccountSubscription,
                )
            }
        }

    val localTracksFlow: Flow<List<MediaTrack>> = localMediaScanner.observeLocalTracks()

    val favoritesFlow: Flow<List<MediaTrack>> = database.favoriteDao().observeAll().map { list ->
        list.mapNotNull { row -> runCatching { json.decodeFromString<MediaTrack>(row.trackJson) }.getOrNull() }
    }

    val favoriteIdsFlow: Flow<Set<String>> = database.favoriteDao().observeAll().map { list ->
        list.map { it.trackId }.toSet()
    }

    val historyFlow: Flow<List<MediaTrack>> = database.historyDao().observeRecent().map { list ->
        list.mapNotNull { row -> runCatching { json.decodeFromString<MediaTrack>(row.trackJson) }.getOrNull() }
            .distinctBy { it.id }
    }

    val downloadsFlow: Flow<List<OfflineDownloadItem>> = downloadManager.observeDownloads()

    val playlistsFlow: Flow<List<PlaylistModel>> = database.playlistDao().observePlaylists().map { list ->
        list.map { pl ->
            val entries = database.playlistDao().getEntries(pl.id)
            val tracks = entries.mapNotNull { e ->
                runCatching { json.decodeFromString<MediaTrack>(e.trackJson) }.getOrNull()
            }
            PlaylistModel(
                id = pl.id,
                title = pl.title,
                description = pl.description,
                isYouTubeRemote = pl.isYouTubeRemote,
                remotePlaylistId = pl.remotePlaylistId,
                items = tracks,
                createdAtMs = pl.createdAtMs,
                updatedAtMs = pl.updatedAtMs,
            )
        }
    }

    suspend fun currentSettings(): AppSettingsState {
        val row = database.settingsDao().get()
        val base = row?.settingsJson?.let {
            runCatching { json.decodeFromString<AppSettingsState>(it) }.getOrNull()
        } ?: AppSettingsState()
        val vault = sessionStore.current()
        return base.copy(
            hasCustomYouTubeApiKey = false,
            hasCustomOAuthClientId = !vault.customOAuthClientId.isNullOrBlank() || authManager.isYouTubeOAuthConfigured(),
        )
    }

    suspend fun updateSettings(transform: (AppSettingsState) -> AppSettingsState) {
        val next = transform(currentSettings())
        database.settingsDao().upsert(AppSettingsEntity(settingsJson = json.encodeToString(next)))
    }

    private suspend fun isBackendYouTubeApiConfigured(forceCheck: Boolean = false): Boolean {
        val cached = cachedBackendCapabilities
        val now = System.currentTimeMillis()
        if (!forceCheck && cached != null && (now - cached.second) < 120_000L) {
            return cached.first
        }
        val bc = backendClient ?: return false
        val configured = bc.fetchCapabilities().getOrNull()?.youtubeSearchConfigured ?: false
        cachedBackendCapabilities = configured to now
        return configured
    }

    suspend fun testConnections(): ConnectionDiagnosticsSnapshot = coroutineScope {
        val bcDeferred = async { backendClient?.pingHealth() }
        val rssDeferred = async {
            youTubeRss.fetchFeed(
                YouTubeFeedSource("ch:UC4eYXhJI4-7wSWc8UNRwD4A", "NPR Music", YouTubeFeedType.CHANNEL, "UC4eYXhJI4-7wSWc8UNRwD4A"),
            ).isSuccess
        }
        val audiusDeferred = async {
            audius.trending(1).isSuccess
        }
        val health = bcDeferred.await()
        val backendApiReady = health?.youtubeSearchConfigured == true
        if (health != null) {
            cachedBackendCapabilities = backendApiReady to System.currentTimeMillis()
        }
        val hasOAuth = authManager.ensureValidYouTubeAccessToken() != null
        ConnectionDiagnosticsSnapshot(
            backendOnline = health?.online == true,
            backendLatencyMs = health?.latencyMs ?: 0L,
            youtubeDataApiAvailable = backendApiReady || hasOAuth,
            backendMessage = health?.message ?: "Backend client unavailable",
            rssReachable = rssDeferred.await(),
            audiusReachable = audiusDeferred.await(),
        )
    }

    private val recentQueries = ArrayDeque<String>()
    private var historyLoaded = false

    private suspend fun ensureSearchHistoryLoaded() {
        if (historyLoaded) return
        historyLoaded = true
        val saved = readStaleCache<List<String>>(CACHE_KEY_SEARCH_HISTORY).orEmpty()
        if (recentQueries.isEmpty() && saved.isNotEmpty()) {
            recentQueries.addAll(saved.take(15))
        }
    }

    suspend fun clearSearchHistory() {
        recentQueries.clear()
        historyLoaded = true
        writeCache(CACHE_KEY_SEARCH_HISTORY, "LOCAL", emptyList<String>(), TTL_LONG_MS)
    }

    suspend fun seedDefaultFeedsIfEmpty() = seedMutex.withLock {
        if (seeded) return@withLock
        val existing = database.feedDao().getAll()
        if (existing.isNotEmpty()) {
            seeded = true
            return@withLock
        }
        val defaults = listOf(
            SubscribedFeedEntity(
                id = "pl:PL4fGSI1pDJn6puJdseH2Rt9sMvt9E2M4i",
                title = "YouTube Music Global Top Songs",
                feedType = YouTubeFeedType.PLAYLIST.name,
                youtubeId = "PL4fGSI1pDJn6puJdseH2Rt9sMvt9E2M4i",
                authorName = "YouTube Charts",
                isPinnedDefault = true,
            ),
            SubscribedFeedEntity(
                id = "ch:UC4eYXhJI4-7wSWc8UNRwD4A",
                title = "NPR Music",
                feedType = YouTubeFeedType.CHANNEL.name,
                youtubeId = "UC4eYXhJI4-7wSWc8UNRwD4A",
                authorName = "NPR Music",
                isPinnedDefault = true,
            ),
            SubscribedFeedEntity(
                id = "ch:UCBJycsmduvYEL83R_U4JriQ",
                title = "Marques Brownlee",
                feedType = YouTubeFeedType.CHANNEL.name,
                youtubeId = "UCBJycsmduvYEL83R_U4JriQ",
                authorName = "MKBHD",
                isPinnedDefault = true,
            ),
            SubscribedFeedEntity(
                id = "ch:UCsBjURrPoezykLs9EqgamOA",
                title = "Fireship",
                feedType = YouTubeFeedType.CHANNEL.name,
                youtubeId = "UCsBjURrPoezykLs9EqgamOA",
                authorName = "Fireship",
                isPinnedDefault = true,
            ),
            SubscribedFeedEntity(
                id = "ch:UCAuUUnT6oDeKwE6v1NGQxug",
                title = "TED",
                feedType = YouTubeFeedType.CHANNEL.name,
                youtubeId = "UCAuUUnT6oDeKwE6v1NGQxug",
                authorName = "TED",
                isPinnedDefault = false,
            ),
            SubscribedFeedEntity(
                id = "ch:UCHnyfMqiRRG1u-2MsSQLbXA",
                title = "Veritasium",
                feedType = YouTubeFeedType.CHANNEL.name,
                youtubeId = "UCHnyfMqiRRG1u-2MsSQLbXA",
                authorName = "Veritasium",
                isPinnedDefault = false,
            ),
            SubscribedFeedEntity(
                id = "ch:UC16niRr50-MSBwiO3YDb3RA",
                title = "BBC News",
                feedType = YouTubeFeedType.CHANNEL.name,
                youtubeId = "UC16niRr50-MSBwiO3YDb3RA",
                authorName = "BBC News",
                isPinnedDefault = false,
            ),
            SubscribedFeedEntity(
                id = "ch:UCSJ4gkVC6NrvII8umztf0Ow",
                title = "Lofi Girl",
                feedType = YouTubeFeedType.CHANNEL.name,
                youtubeId = "UCSJ4gkVC6NrvII8umztf0Ow",
                authorName = "Lofi Girl",
                isPinnedDefault = false,
            ),
        )
        database.feedDao().insertAllIgnore(defaults)
        seeded = true
    }

    private data class PersonalFeedSignals(
        val syncedFeeds: List<YouTubeFeedSource> = emptyList(),
        val likedVideos: List<MediaTrack> = emptyList(),
        val interestKeywords: List<String> = emptyList(),
    )

    private suspend fun collectPersonalFeedSignals(oauthToken: String?): PersonalFeedSignals = coroutineScope {
        ensureSearchHistoryLoaded()
        val subsDeferred = async {
            if (oauthToken.isNullOrBlank()) emptyList()
            else youTubeDataApi.fetchUserSubscriptions(oauthToken, maxResults = 20).getOrNull().orEmpty()
        }
        val likedDeferred = async {
            if (oauthToken.isNullOrBlank()) emptyList()
            else youTubeDataApi.fetchUserLikedVideos(oauthToken, maxResults = 12).getOrNull().orEmpty()
        }
        val recentHistory = runCatching {
            database.historyDao().observeRecent().first()
                .mapNotNull { row -> runCatching { json.decodeFromString<MediaTrack>(row.trackJson) }.getOrNull() }
                .take(10)
        }.getOrDefault(emptyList())
        val favTracks = runCatching {
            database.favoriteDao().observeAll().first()
                .mapNotNull { row -> runCatching { json.decodeFromString<MediaTrack>(row.trackJson) }.getOrNull() }
                .take(10)
        }.getOrDefault(emptyList())

        val subs = subsDeferred.await()
        if (!oauthToken.isNullOrBlank()) {
            database.feedDao().deleteAccountSubscriptions()
            val accountSessionId = sessionStore.current().activeSessionId
            subs.forEach { f ->
                database.feedDao().upsert(
                    SubscribedFeedEntity(
                        id = f.id,
                        title = f.title,
                        feedType = f.feedType.name,
                        youtubeId = f.youtubeId,
                        authorName = f.authorName,
                        isPinnedDefault = false,
                        isAccountSubscription = true,
                        accountSessionId = accountSessionId,
                    ),
                )
            }
        }

        val keywords = buildList {
            addAll(recentQueries.take(3))
            addAll((favTracks + recentHistory).mapNotNull { t ->
                (t.channelTitle ?: t.artist).takeIf { a ->
                    a.isNotBlank() && !a.equals("YouTube", ignoreCase = true) && !a.equals("YouTube Creator", ignoreCase = true)
                }
            })
            addAll(subs.map { it.title })
        }.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(4)

        PersonalFeedSignals(
            syncedFeeds = subs,
            likedVideos = likedDeferred.await(),
            interestKeywords = keywords,
        )
    }

    suspend fun loadDiscoveryHome(
        category: FeedCategory = FeedCategory.ALL,
        forceRefresh: Boolean = false,
    ): DiscoverySnapshot = observeDiscoveryHome(category, forceRefresh).last()

    fun observeDiscoveryHome(
        category: FeedCategory = FeedCategory.ALL,
        forceRefresh: Boolean = false,
    ): Flow<DiscoverySnapshot> = flow {
        val settings = currentSettings()
        val enabled = settings.enabledProviders
        val existingDbFeeds = database.feedDao().getAll().map {
            YouTubeFeedSource(
                id = it.id,
                title = it.title,
                feedType = runCatching { YouTubeFeedType.valueOf(it.feedType) }.getOrDefault(YouTubeFeedType.CHANNEL),
                youtubeId = it.youtubeId,
                authorName = it.authorName,
                isPinnedDefault = it.isPinnedDefault,
                isAccountSubscription = it.isAccountSubscription,
            )
        }
        val curatedForCat = curatedFeedsForCategory(category)
        val initialFeeds = when (category) {
            FeedCategory.ALL -> (existingDbFeeds.filterNot { it.isAccountSubscription } + curatedForCat)
                .distinctBy { it.id }
                .take(10)
            FeedCategory.OPEN_AUDIO -> emptyList()
            else -> curatedForCat.ifEmpty { existingDbFeeds }
        }

        // Phase 0: Immediate Stale-While-Revalidate cache emission (< 50ms)
        val cachedShelves = if (ProviderId.YOUTUBE_RSS in enabled) {
            initialFeeds.mapNotNull { feed ->
                val list = readStaleCache<List<MediaTrack>>("rss:${feed.id}").orEmpty()
                if (list.isEmpty()) null else FeedShelf(feed, list, category = feedCategoryMap[feed.id] ?: FeedCategory.MUSIC)
            }
        } else {
            emptyList()
        }
        val accountScope = sessionStore.current().activeSessionId ?: "anonymous"
        val personalCacheKey = "home:personal:$accountScope:${category.name}"
        val backendHomeCacheKey = "home:backend:IN:${category.name}"
        val cachedPersonal = readStaleCache<List<MediaTrack>>(personalCacheKey).orEmpty()
        val cachedBackendVideos = readStaleCache<List<MediaTrack>>(backendHomeCacheKey).orEmpty()
        val cachedBackendRow = database.discoveryCacheDao().get(backendHomeCacheKey)
        val cachedAudius = if (ProviderId.AUDIUS in enabled) readStaleCache<List<MediaTrack>>("audius:trending").orEmpty() else emptyList()
        val cachedIa = if (ProviderId.INTERNET_ARCHIVE in enabled) readStaleCache<List<MediaTrack>>("ia:featured").orEmpty() else emptyList()
        val cachedRssVideos = interleaveFeedVideos(cachedShelves.map { it.videos })
        val cachedHome = (cachedBackendVideos + cachedPersonal + cachedRssVideos)
            .distinctBy { it.youtubeVideoId ?: it.id }
        if (cachedHome.isNotEmpty() || cachedAudius.isNotEmpty() || cachedIa.isNotEmpty()) {
            emit(
                DiscoverySnapshot(
                    selectedCategory = category,
                    homeFeedVideos = cachedHome,
                    youTubeShelves = cachedShelves,
                    audiusTrending = cachedAudius,
                    internetArchiveFeatured = cachedIa,
                    backendApiReady = cachedBackendCapabilities?.first == true,
                    lastUpdatedAtMs = cachedBackendRow?.fetchedAtMs,
                    isStale = cachedBackendRow?.let { System.currentTimeMillis() - it.fetchedAtMs > it.ttlMs } ?: true,
                ),
            )
        }

        val notes = mutableListOf<String>()

        // Phase 1: Sync account OAuth subscriptions/likes & local history, then fetch personalized Home + RSS
        val oauth = authManager.ensureValidYouTubeAccessToken()
        val backendApiConfigured = if (oauth.isNullOrBlank()) isBackendYouTubeApiConfigured(forceCheck = forceRefresh) else true
        val personal = collectPersonalFeedSignals(oauth)

        val refreshedDbFeeds = database.feedDao().getAll().filterNot { it.isAccountSubscription }.map {
            YouTubeFeedSource(
                id = it.id,
                title = it.title,
                feedType = runCatching { YouTubeFeedType.valueOf(it.feedType) }.getOrDefault(YouTubeFeedType.CHANNEL),
                youtubeId = it.youtubeId,
                authorName = it.authorName,
                isPinnedDefault = it.isPinnedDefault,
            )
        }
        val userCustomFeeds = (refreshedDbFeeds.filterNot { it.isPinnedDefault } + personal.syncedFeeds)
            .distinctBy { it.id }
        val feeds = when (category) {
            FeedCategory.ALL -> {
                if (userCustomFeeds.isNotEmpty()) {
                    (userCustomFeeds + curatedForCat).distinctBy { it.id }.take(12)
                } else {
                    (refreshedDbFeeds + curatedForCat).distinctBy { it.id }.take(10)
                }
            }
            FeedCategory.OPEN_AUDIO -> emptyList()
            else -> curatedForCat.ifEmpty { refreshedDbFeeds }
        }

        val (freshShelves, personalSearchVideos, discoveryVideos) = coroutineScope {
            val shelvesDeferred = if (ProviderId.YOUTUBE_RSS in enabled && feeds.isNotEmpty()) {
                feeds.map { feed ->
                    async {
                        val cacheKey = "rss:${feed.id}"
                        val cached = if (!forceRefresh) readFreshCache<List<MediaTrack>>(cacheKey) else null
                        val cat = feedCategoryMap[feed.id] ?: FeedCategory.MUSIC
                        if (cached != null) {
                            FeedShelf(feed, cached, category = cat)
                        } else {
                            val res = youTubeRss.fetchFeed(feed)
                            res.fold(
                                onSuccess = { parsed ->
                                    val list = parsed.entries.take(12)
                                    writeCache(cacheKey, ProviderId.YOUTUBE_RSS.name, list, TTL_SHORT_MS)
                                    FeedShelf(feed.copy(title = parsed.feedTitle), list, category = cat)
                                },
                                onFailure = { err ->
                                    val stale = readStaleCache<List<MediaTrack>>(cacheKey).orEmpty()
                                    FeedShelf(feed, stale, if (stale.isEmpty()) err.message else null, category = cat)
                                },
                            )
                        }
                    }
                }
            } else {
                emptyList()
            }

            val personalSearchDeferred = async {
                if (ProviderId.YOUTUBE_DATA_API_V3 !in enabled ||
                    category != FeedCategory.ALL ||
                    !backendApiConfigured ||
                    personal.interestKeywords.isEmpty()
                ) {
                    return@async emptyList()
                }
                val personalQ = personal.interestKeywords.take(2).joinToString(" ")
                if (!oauth.isNullOrBlank()) {
                    youTubeDataApi.searchVideosPage(personalQ, oauth, apiKey = null, maxResults = 12)
                        .getOrNull()?.items.orEmpty()
                } else if (backendClient != null) {
                    when (val out = backendClient.searchYouTube(personalQ, maxResults = 12)) {
                        is BackendSearchOutcome.Success -> out.page.items
                        else -> emptyList()
                    }
                } else {
                    emptyList()
                }
            }

            val trendingDeferred = async {
                if (ProviderId.YOUTUBE_DATA_API_V3 !in enabled || category == FeedCategory.OPEN_AUDIO || !backendApiConfigured) {
                    return@async emptyList()
                }
                if (!oauth.isNullOrBlank()) {
                    return@async youTubeDataApi.fetchTrendingVideos(
                        oauthAccessToken = oauth,
                        apiKey = null,
                        videoCategoryId = category.youTubeCategoryId,
                        maxResults = 15,
                    ).getOrNull()?.items.orEmpty()
                }
                emptyList()
            }

            val homeFeedDeferred = async {
                if (ProviderId.YOUTUBE_DATA_API_V3 !in enabled || category == FeedCategory.OPEN_AUDIO || !backendApiConfigured) {
                    return@async null
                }
                backendClient?.fetchHomeFeed(
                    region = "IN",
                    category = category.youTubeCategoryId,
                    feedType = when (category) {
                        FeedCategory.ALL -> "personalized"
                        FeedCategory.MUSIC -> "music"
                        FeedCategory.GAMING -> "gaming"
                        FeedCategory.TECH, FeedCategory.SCIENCE -> "technology"
                        FeedCategory.NEWS -> "latest"
                        else -> "latest"
                    },
                    forceRefresh = forceRefresh,
                )
            }

            val homeResult = homeFeedDeferred.await()
            val remoteHome = homeResult?.getOrNull()
            val legacyTrending = if (remoteHome == null) trendingDeferred.await() else emptyList()
            Triple(shelvesDeferred.awaitAll(), personalSearchDeferred.await(), Triple(remoteHome, legacyTrending, homeResult?.exceptionOrNull()?.message))
        }

        val backendHomeFeed = discoveryVideos.first
        val trendingVideos = discoveryVideos.second
        val homeApiError = discoveryVideos.third

        val personalShelves = if (userCustomFeeds.isNotEmpty() && category == FeedCategory.ALL) {
            val customIds = userCustomFeeds.map { it.id }.toSet()
            freshShelves.filter { it.feed.id in customIds } + freshShelves.filterNot { it.feed.id in customIds }
        } else {
            freshShelves
        }
        val rssFeedVideos = interleaveFeedVideos(personalShelves.map { it.videos })
        val accountLiked = if (category == FeedCategory.ALL) personal.likedVideos else emptyList()
        val backendHomeVideos = backendHomeFeed?.sections.orEmpty().flatMap { it.videos }
            .distinctBy { it.youtubeVideoId ?: it.id }
        if (backendHomeVideos.isNotEmpty()) {
            writeCache(backendHomeCacheKey, ProviderId.YOUTUBE_DATA_API_V3.name, backendHomeVideos, 60 * 60_000L)
        }
        val backendRefreshError = backendHomeFeed?.refreshError
        if (!backendRefreshError.isNullOrBlank()) notes.add("Home feed is stale: $backendRefreshError")
        if (!homeApiError.isNullOrBlank()) notes.add("Discovery refresh failed: $homeApiError")
        if (personalSearchVideos.isNotEmpty() || accountLiked.isNotEmpty()) {
            writeCache(
                personalCacheKey,
                ProviderId.YOUTUBE_DATA_API_V3.name,
                (accountLiked + personalSearchVideos).distinctBy { it.youtubeVideoId ?: it.id }.take(20),
                TTL_SHORT_MS,
            )
        }
        val combinedFeed = (personalSearchVideos + accountLiked + backendHomeVideos + trendingVideos + rssFeedVideos)
            .distinctBy { it.youtubeVideoId ?: it.id }

        val needsAudioRefresh = category == FeedCategory.ALL || category == FeedCategory.OPEN_AUDIO
        val intermediateSnapshot = DiscoverySnapshot(
            selectedCategory = category,
            homeFeedVideos = combinedFeed,
            youTubeShelves = personalShelves,
            audiusTrending = cachedAudius,
            internetArchiveFeatured = cachedIa,
            providerNotes = notes,
            backendApiReady = backendApiConfigured,
            lastUpdatedAtMs = backendHomeFeed?.lastSuccessfulRefreshAt?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() }
                ?: cachedBackendRow?.fetchedAtMs,
            isStale = backendHomeFeed?.isStale ?: (homeApiError != null || (backendHomeVideos.isEmpty() && cachedBackendVideos.isNotEmpty())),
            refreshError = backendRefreshError ?: homeApiError,
        )
        emit(intermediateSnapshot)

        if (!needsAudioRefresh) return@flow

        // Phase 2: Refresh Open Audio (Audius + parallel Internet Archive) in background
        val (freshAudius, freshIa) = coroutineScope {
            val audiusDeferred = async {
                if (ProviderId.AUDIUS !in enabled) return@async emptyList()
                val cacheKey = "audius:trending"
                if (!forceRefresh) readFreshCache<List<MediaTrack>>(cacheKey)?.let { return@async it }
                audius.trending(16)
                    .fold(
                        onSuccess = { list ->
                            writeCache(cacheKey, ProviderId.AUDIUS.name, list, TTL_SHORT_MS)
                            list
                        },
                        onFailure = { err ->
                            notes.add("Audius trending unavailable: ${err.message}")
                            readStaleCache<List<MediaTrack>>(cacheKey).orEmpty()
                        },
                    )
            }

            val iaDeferred = async {
                if (ProviderId.INTERNET_ARCHIVE !in enabled) return@async emptyList()
                val cacheKey = "ia:featured"
                if (!forceRefresh) readFreshCache<List<MediaTrack>>(cacheKey)?.let { return@async it }
                internetArchive.trending(8)
                    .fold(
                        onSuccess = { list ->
                            writeCache(cacheKey, ProviderId.INTERNET_ARCHIVE.name, list, TTL_LONG_MS)
                            list
                        },
                        onFailure = { err ->
                            notes.add("Internet Archive unavailable: ${err.message}")
                            readStaleCache<List<MediaTrack>>(cacheKey).orEmpty()
                        },
                    )
            }
            audiusDeferred.await() to iaDeferred.await()
        }

        emit(
            intermediateSnapshot.copy(
                audiusTrending = freshAudius,
                internetArchiveFeatured = freshIa,
                providerNotes = notes,
            ),
        )
    }

    suspend fun loadShortsFeed(
        topic: String = "Trending",
        forceRefresh: Boolean = false,
    ): List<MediaTrack> = withContext(Dispatchers.IO) {
        val cleanTopic = topic.trim().ifBlank { "Trending" }
        val cacheKey = "shorts:${cleanTopic.lowercase()}"
        if (!forceRefresh) {
            readFreshCache<List<MediaTrack>>(cacheKey)?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
        }

        val oauth = authManager.ensureValidYouTubeAccessToken()
        val personal = if (cleanTopic.equals("Trending", ignoreCase = true)) {
            collectPersonalFeedSignals(oauth)
        } else {
            PersonalFeedSignals()
        }
        val query = if (cleanTopic.equals("Trending", ignoreCase = true)) {
            if (personal.interestKeywords.isNotEmpty()) {
                "#shorts ${personal.interestKeywords.first()}"
            } else {
                "#shorts trending"
            }
        } else {
            "#shorts $cleanTopic"
        }
        val apiItems: List<MediaTrack> = when {
            !oauth.isNullOrBlank() ->
                youTubeDataApi.searchVideosPage(query, oauth, apiKey = null, maxResults = 20)
                    .getOrNull()?.items.orEmpty()
            backendClient != null ->
                when (val out = backendClient.searchYouTube(query, maxResults = 20)) {
                    is BackendSearchOutcome.Success -> out.page.items
                    else -> emptyList()
                }
            else -> emptyList()
        }

        val sortedApi = apiItems
            .distinctBy { it.youtubeVideoId ?: it.id }
            .sortedBy { track ->
                val dur = track.durationMs
                when {
                    dur in 1_000L..90_000L -> 0
                    track.title.contains("#short", ignoreCase = true) -> 1
                    else -> 2
                }
            }
        if (sortedApi.isNotEmpty()) {
            writeCache(cacheKey, ProviderId.YOUTUBE_DATA_API_V3.name, sortedApi, TTL_SHORT_MS)
            return@withContext sortedApi
        }

        readStaleCache<List<MediaTrack>>(cacheKey)?.takeIf { it.isNotEmpty() }?.let { return@withContext it }

        // Fallback to cached YouTube RSS channel videos when offline or backend API key is unavailable
        val rssFallback = allCuratedFeeds.flatMap { f ->
            readStaleCache<List<MediaTrack>>("rss:${f.id}").orEmpty()
        }.ifEmpty {
            youTubeRss.fetchFeed(
                YouTubeFeedSource("ch:UCsBjURrPoezykLs9EqgamOA", "Fireship", YouTubeFeedType.CHANNEL, "UCsBjURrPoezykLs9EqgamOA"),
            ).getOrNull()?.entries.orEmpty()
        }.distinctBy { it.youtubeVideoId ?: it.id }.take(15)
        rssFallback
    }

    suspend fun searchSuggestions(prefix: String): List<String> = withContext(Dispatchers.IO) {
        ensureSearchHistoryLoaded()
        val p = prefix.trim()
        val historyMatches = recentQueries.filter {
            p.isEmpty() || it.contains(p, ignoreCase = true)
        }
        val feedTitles = database.feedDao().getAll().flatMap { f ->
            readStaleCache<List<MediaTrack>>("rss:${f.id}").orEmpty()
        }.flatMap { track ->
            listOfNotNull(
                track.title.takeIf { p.isNotEmpty() && it.contains(p, ignoreCase = true) },
                track.artist.takeIf { p.isNotEmpty() && it.contains(p, ignoreCase = true) },
            )
        }
        (historyMatches + feedTitles)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
            .take(8)
    }

    suspend fun searchUnified(query: String): UnifiedSearchResult =
        searchProgressive(query).last()

    fun searchProgressive(query: String): Flow<UnifiedSearchResult> = flow {
        val q = query.trim()
        ensureSearchHistoryLoaded()
        if (q.isNotEmpty()) {
            recentQueries.removeAll { it.equals(q, ignoreCase = true) }
            recentQueries.addFirst(q)
            while (recentQueries.size > 15) recentQueries.removeLast()
            writeCache(CACHE_KEY_SEARCH_HISTORY, "LOCAL", recentQueries.toList(), TTL_LONG_MS)
        }

        val settings = currentSettings()
        val enabled = settings.enabledProviders
        val oauthToken = authManager.ensureValidYouTubeAccessToken()
        val initialStatus = if (!oauthToken.isNullOrBlank()) {
            YouTubeSearchCapabilityStatus.ReadyWithOAuth
        } else {
            YouTubeSearchCapabilityStatus.RequiresOptionalKeyOrOAuth
        }

        // Phase 0: Immediate local RSS + Local MediaStore matches (< 50ms)
        val cachedRssMatches = if (q.isNotBlank()) {
            val allFeedIds = (database.feedDao().getAll().map { it.id } + allCuratedFeeds.map { it.id }).distinct()
            allFeedIds.flatMap { id ->
                readStaleCache<List<MediaTrack>>("rss:$id").orEmpty()
            }.filter {
                it.title.contains(q, ignoreCase = true) ||
                    it.artist.contains(q, ignoreCase = true)
            }.distinctBy { it.youtubeVideoId ?: it.id }
        } else {
            emptyList()
        }

        val localTracks = if (q.isNotBlank()) {
            database.localTrackDao().search(q).map { entity ->
                with(localMediaScanner) {
                    LocalMediaScanner.run { entity.toMediaTrack() }
                }
            }
        } else {
            emptyList()
        }

        var current = UnifiedSearchResult(
            query = q,
            youTubeStatus = initialStatus,
            youTubeFeedMatches = cachedRssMatches,
            localTracks = localTracks,
        )
        emit(current)

        val parsedTarget = YouTubeUrlParser.parse(q)

        // Phase 1: Fast YouTube Search (Backend / OAuth) + direct URL oEmbed concurrently
        val errors = mutableListOf<String>()
        var resolvedYtStatus = initialStatus
        var nextPageToken: String? = null
        var ytSetupMsg: String? = null

        val (directTarget, ytVideos) = coroutineScope {
            val directDeferred = async {
                if (parsedTarget is ParsedYouTubeTarget.Video && ProviderId.YOUTUBE_OEMBED in enabled) {
                    youTubeOEmbed.fetchVideoOEmbed(parsedTarget.videoId).getOrNull()?.let { d ->
                        MediaTrack(
                            id = "yt:${d.videoId}",
                            title = d.title,
                            artist = d.channelTitle,
                            artworkUrl = d.thumbnailUrl,
                            sourceKind = MediaSourceKind.YOUTUBE_VIDEO,
                            youtubeVideoId = d.videoId,
                            channelTitle = d.channelTitle,
                            licenseLabel = "YouTube oEmbed (No API Key)",
                        )
                    }
                } else {
                    null
                }
            }

            val ytApiDeferred = async {
                if (ProviderId.YOUTUBE_DATA_API_V3 !in enabled || q.isBlank()) {
                    return@async emptyList()
                }
                if (!oauthToken.isNullOrBlank()) {
                    val res = youTubeDataApi.searchVideosPage(q, oauthToken, apiKey = null, maxResults = 15)
                    res.fold(
                        onSuccess = { page ->
                            nextPageToken = page.nextPageToken
                            page.items
                        },
                        onFailure = { err ->
                            errors.add("YouTube Data API: ${err.message}")
                            emptyList()
                        },
                    )
                } else if (backendClient != null) {
                    when (val out = backendClient.searchYouTube(q, maxResults = 15)) {
                        is BackendSearchOutcome.Success -> {
                            resolvedYtStatus = YouTubeSearchCapabilityStatus.ReadyViaBackend
                            nextPageToken = out.page.nextPageToken
                            cachedBackendCapabilities = true to System.currentTimeMillis()
                            out.page.items
                        }
                        is BackendSearchOutcome.NotConfigured -> {
                            resolvedYtStatus = YouTubeSearchCapabilityStatus.RequiresOptionalKeyOrOAuth
                            cachedBackendCapabilities = false to System.currentTimeMillis()
                            ytSetupMsg = out.message
                            emptyList()
                        }
                        is BackendSearchOutcome.Failure -> {
                            errors.add("Backend YouTube search: ${out.message}")
                            ytSetupMsg = out.message
                            emptyList()
                        }
                    }
                } else {
                    emptyList()
                }
            }
            directDeferred.await() to ytApiDeferred.await()
        }

        val dedupedRss = if (ytVideos.isNotEmpty()) {
            val apiIds = ytVideos.mapNotNull { it.youtubeVideoId }.toSet()
            cachedRssMatches.filterNot { it.youtubeVideoId in apiIds }
        } else {
            cachedRssMatches
        }

        current = current.copy(
            youTubeStatus = resolvedYtStatus,
            youTubeApiVideos = ytVideos,
            youTubeNextPageToken = nextPageToken,
            youTubeSetupMessage = ytSetupMsg,
            youTubeFeedMatches = dedupedRss,
            youTubeDirectTarget = directTarget,
            errors = errors.toList(),
        )
        emit(current)

        if (q.isBlank()) return@flow

        // Phase 2: Open Music & Encyclopedia providers concurrently
        coroutineScope {
            val audiusTracksDeferred = async {
                if (ProviderId.AUDIUS in enabled) audius.searchTracks(q, 15) else null
            }
            val audiusArtistsDeferred = async {
                if (ProviderId.AUDIUS in enabled) audius.searchArtists(q, 6) else null
            }
            val iTunesDeferred = async {
                if (ProviderId.ITUNES_PREVIEWS in enabled) iTunes.searchSongs(q, 12) else null
            }
            val iTunesAlbumsDeferred = async {
                if (ProviderId.ITUNES_PREVIEWS in enabled) iTunes.searchAlbums(q, 8) else null
            }
            val mbArtistsDeferred = async {
                if (ProviderId.MUSICBRAINZ in enabled) musicBrainz.searchArtists(q, 5) else null
            }
            val mbAlbumsDeferred = async {
                if (ProviderId.MUSICBRAINZ in enabled) musicBrainz.searchAlbums(q, 6) else null
            }
            val iaDeferred = async {
                if (ProviderId.INTERNET_ARCHIVE in enabled) internetArchive.searchTracks(q, 4) else null
            }

            val audRes = audiusTracksDeferred.await()?.onFailure { errors.add("Audius: ${it.message}") }?.getOrNull().orEmpty()
            val audArtists = audiusArtistsDeferred.await()?.getOrNull().orEmpty()
            val itunesRes = iTunesDeferred.await()?.onFailure { errors.add("iTunes: ${it.message}") }?.getOrNull().orEmpty()
            val itunesAlbums = iTunesAlbumsDeferred.await()?.getOrNull().orEmpty()
            val mbArtists = mbArtistsDeferred.await()?.getOrNull().orEmpty()
            val mbAlbums = mbAlbumsDeferred.await()?.getOrNull().orEmpty()
            val iaRes = iaDeferred.await()?.onFailure { errors.add("Internet Archive: ${it.message}") }?.getOrNull().orEmpty()

            emit(
                current.copy(
                    audiusTracks = audRes,
                    iTunesPreviews = itunesRes,
                    internetArchiveTracks = iaRes,
                    artists = (audArtists + mbArtists).distinctBy { it.id },
                    albums = (itunesAlbums + mbAlbums).distinctBy { it.id },
                    errors = errors.toList(),
                ),
            )
        }
    }

    suspend fun loadMoreYouTubeSearch(query: String, pageToken: String): Result<YouTubeSearchPage> {
        val oauth = authManager.ensureValidYouTubeAccessToken()
        if (!oauth.isNullOrBlank()) {
            return youTubeDataApi.searchVideosPage(
                query = query,
                oauthAccessToken = oauth,
                apiKey = null,
                maxResults = 15,
                pageToken = pageToken,
            )
        }
        val bc = backendClient ?: return Result.failure(IllegalStateException("Backend client unavailable"))
        return when (val out = bc.searchYouTube(query, maxResults = 15, pageToken = pageToken)) {
            is BackendSearchOutcome.Success -> Result.success(out.page)
            is BackendSearchOutcome.NotConfigured -> Result.failure(IllegalStateException(out.message))
            is BackendSearchOutcome.Failure -> Result.failure(IllegalStateException(out.message))
        }
    }

    suspend fun resolveVideoDetail(videoId: String): Result<VideoDetailModel> {
        val oauth = authManager.ensureValidYouTubeAccessToken()
        if (!oauth.isNullOrBlank()) {
            val apiRes = youTubeDataApi.fetchVideoDetails(videoId, oauth, apiKey = null)
            if (apiRes.isSuccess) return apiRes
        }
        // Prefer fast direct oEmbed if backend key isn't known to be configured; try backend if configured
        val useBackendFirst = isBackendYouTubeApiConfigured(forceCheck = false)
        if (useBackendFirst && backendClient != null) {
            val backendRes = backendClient.fetchVideoDetail(videoId, oauth)
            if (backendRes.isSuccess) return backendRes
        }
        val directOEmbed = youTubeOEmbed.fetchVideoOEmbed(videoId)
        if (directOEmbed.isSuccess) return directOEmbed
        return backendClient?.fetchVideoDetail(videoId, oauth)
            ?: Result.failure(IllegalStateException("Unable to load video details"))
    }

    suspend fun resolveChannelDetail(channelId: String): Result<ChannelDetailModel> = coroutineScope {
        val feed = YouTubeFeedSource(
            id = "ch:$channelId",
            title = channelId,
            feedType = YouTubeFeedType.CHANNEL,
            youtubeId = channelId,
        )
        val rssDeferred = async { youTubeRss.fetchFeed(feed) }
        val oauth = authManager.ensureValidYouTubeAccessToken()
        val apiDeferred = async {
            if (!oauth.isNullOrBlank()) {
                youTubeDataApi.fetchChannelDetails(channelId, oauth, apiKey = null)
            } else if (isBackendYouTubeApiConfigured(forceCheck = false)) {
                backendClient?.fetchChannelDetail(channelId, oauth)
            } else {
                null
            }
        }

        val rss = rssDeferred.await()
        val api = apiDeferred.await()?.getOrNull()
        val recentVideos = rss.getOrNull()?.entries.orEmpty().ifEmpty { api?.recentVideos.orEmpty() }
        if (api != null) {
            Result.success(api.copy(recentVideos = recentVideos))
        } else {
            rss.map { parsed ->
                ChannelDetailModel(
                    channelId = channelId,
                    title = parsed.authorName ?: parsed.feedTitle,
                    description = "Channel video feed loaded via official public YouTube Atom RSS (No API key required). Connect OAuth or set backend YOUTUBE_DATA_API_KEY for subscriber counts.",
                    thumbnailUrl = recentVideos.firstOrNull()?.artworkUrl,
                    recentVideos = recentVideos,
                    authTierUsed = AuthTier.NO_KEY,
                )
            }
        }
    }

    suspend fun relatedVideosFor(
        videoId: String,
        channelId: String?,
        discoveryVideos: List<MediaTrack>,
    ): List<MediaTrack> = withContext(Dispatchers.IO) {
        val channelFeedVideos = if (!channelId.isNullOrBlank()) {
            readStaleCache<List<MediaTrack>>("rss:ch:$channelId").orEmpty()
        } else {
            emptyList()
        }
        (channelFeedVideos + discoveryVideos)
            .filter { it.isYouTube && it.youtubeVideoId != videoId }
            .distinctBy { it.youtubeVideoId }
            .take(15)
    }

    private fun interleaveFeedVideos(lists: List<List<MediaTrack>>): List<MediaTrack> {
        val max = lists.maxOfOrNull { it.size } ?: 0
        if (max == 0) return emptyList()
        return buildList {
            for (idx in 0 until max) {
                for (list in lists) {
                    if (idx < list.size) add(list[idx])
                }
            }
        }.distinctBy { it.youtubeVideoId ?: it.id }
    }

    private fun curatedFeedsForCategory(category: FeedCategory): List<YouTubeFeedSource> = when (category) {
        FeedCategory.ALL -> allCuratedFeeds
        else -> curatedByCategory[category].orEmpty()
    }

    private val curatedByCategory: Map<FeedCategory, List<YouTubeFeedSource>> = mapOf(
        FeedCategory.MUSIC to listOf(
            YouTubeFeedSource("pl:PL4fGSI1pDJn6puJdseH2Rt9sMvt9E2M4i", "YouTube Music Global Top Songs", YouTubeFeedType.PLAYLIST, "PL4fGSI1pDJn6puJdseH2Rt9sMvt9E2M4i", "YouTube Charts", true),
            YouTubeFeedSource("ch:UC4eYXhJI4-7wSWc8UNRwD4A", "NPR Music", YouTubeFeedType.CHANNEL, "UC4eYXhJI4-7wSWc8UNRwD4A", "NPR Music", true),
            YouTubeFeedSource("ch:UC3I2GFN_F8WudD_2jUZbojA", "KEXP Live Sessions", YouTubeFeedType.CHANNEL, "UC3I2GFN_F8WudD_2jUZbojA", "KEXP", true),
            YouTubeFeedSource("ch:UC2Qw1dzXDBAZPwS7zm37g8g", "COLORS Studio", YouTubeFeedType.CHANNEL, "UC2Qw1dzXDBAZPwS7zm37g8g", "COLORS", true),
            YouTubeFeedSource("ch:UCSJ4gkVC6NrvII8umztf0Ow", "Lofi Girl", YouTubeFeedType.CHANNEL, "UCSJ4gkVC6NrvII8umztf0Ow", "Lofi Girl"),
        ),
        FeedCategory.TECH to listOf(
            YouTubeFeedSource("ch:UCBJycsmduvYEL83R_U4JriQ", "Marques Brownlee", YouTubeFeedType.CHANNEL, "UCBJycsmduvYEL83R_U4JriQ", "MKBHD"),
            YouTubeFeedSource("ch:UCsBjURrPoezykLs9EqgamOA", "Fireship", YouTubeFeedType.CHANNEL, "UCsBjURrPoezykLs9EqgamOA", "Fireship"),
            YouTubeFeedSource("ch:UCVHFbqXqoYvEWM1Ddxl0QDg", "Android Developers", YouTubeFeedType.CHANNEL, "UCVHFbqXqoYvEWM1Ddxl0QDg", "Android Developers"),
        ),
        FeedCategory.PODCASTS to listOf(
            YouTubeFeedSource("ch:UCAuUUnT6oDeKwE6v1NGQxug", "TED", YouTubeFeedType.CHANNEL, "UCAuUUnT6oDeKwE6v1NGQxug", "TED"),
            YouTubeFeedSource("ch:UCSHZKyawb77ixDdsGog4iWA", "Lex Fridman", YouTubeFeedType.CHANNEL, "UCSHZKyawb77ixDdsGog4iWA", "Lex Fridman"),
        ),
        FeedCategory.GAMING to listOf(
            YouTubeFeedSource("ch:UCKy1dAqELo0zrOtPkf0eTMw", "IGN", YouTubeFeedType.CHANNEL, "UCKy1dAqELo0zrOtPkf0eTMw", "IGN"),
            YouTubeFeedSource("ch:UCGIY_O-8vW4rfX98KlMkvRg", "Nintendo of America", YouTubeFeedType.CHANNEL, "UCGIY_O-8vW4rfX98KlMkvRg", "Nintendo"),
        ),
        FeedCategory.SCIENCE to listOf(
            YouTubeFeedSource("ch:UCHnyfMqiRRG1u-2MsSQLbXA", "Veritasium", YouTubeFeedType.CHANNEL, "UCHnyfMqiRRG1u-2MsSQLbXA", "Veritasium"),
            YouTubeFeedSource("ch:UCsXVk37bltHxD1rDPwtNM8Q", "Kurzgesagt", YouTubeFeedType.CHANNEL, "UCsXVk37bltHxD1rDPwtNM8Q", "Kurzgesagt"),
        ),
        FeedCategory.NEWS to listOf(
            YouTubeFeedSource("ch:UC16niRr50-MSBwiO3YDb3RA", "BBC News", YouTubeFeedType.CHANNEL, "UC16niRr50-MSBwiO3YDb3RA", "BBC News"),
            YouTubeFeedSource("ch:UCLA_DiR1FfKNvjuUpBHmylQ", "NASA", YouTubeFeedType.CHANNEL, "UCLA_DiR1FfKNvjuUpBHmylQ", "NASA"),
        ),
    )

    private val feedCategoryMap: Map<String, FeedCategory> =
        curatedByCategory.entries.flatMap { (cat, feeds) -> feeds.map { it.id to cat } }.toMap()

    private val allCuratedFeeds: List<YouTubeFeedSource> =
        curatedByCategory.values.flatten().distinctBy { it.id }

    suspend fun subscribeYouTubeFeedInput(rawInput: String): Result<YouTubeFeedSource> {
        val target = YouTubeUrlParser.parse(rawInput)
            ?: return Result.failure(
                IllegalArgumentException("Enter a valid YouTube channel ID (UC...), playlist ID (PL...), or channel/playlist URL."),
            )
        val feed = when (target) {
            is ParsedYouTubeTarget.Channel -> YouTubeFeedSource(
                id = "ch:${target.channelId}",
                title = target.channelId,
                feedType = YouTubeFeedType.CHANNEL,
                youtubeId = target.channelId,
            )
            is ParsedYouTubeTarget.Playlist -> YouTubeFeedSource(
                id = "pl:${target.playlistId}",
                title = target.playlistId,
                feedType = YouTubeFeedType.PLAYLIST,
                youtubeId = target.playlistId,
            )
            is ParsedYouTubeTarget.Video -> return Result.failure(
                IllegalArgumentException("That is a video ID/URL — open it in Video Player or enter a Channel/Playlist URL to subscribe."),
            )
        }
        val parsed = youTubeRss.fetchFeed(feed).getOrElse { return Result.failure(it) }
        val namedFeed = feed.copy(title = parsed.feedTitle, authorName = parsed.authorName)
        database.feedDao().upsert(
            SubscribedFeedEntity(
                id = namedFeed.id,
                title = namedFeed.title,
                feedType = namedFeed.feedType.name,
                youtubeId = namedFeed.youtubeId,
                authorName = namedFeed.authorName,
                isPinnedDefault = false,
            ),
        )
        writeCache("rss:${namedFeed.id}", ProviderId.YOUTUBE_RSS.name, parsed.entries.take(12), TTL_SHORT_MS)
        return Result.success(namedFeed)
    }

    suspend fun removeFeed(feedId: String) {
        database.feedDao().deleteById(feedId)
    }

    suspend fun loadArtistDetail(artistId: String): Result<ArtistDetailModel> = when {
        artistId.startsWith("audius:") -> audius.fetchArtistDetail(artistId)
        artistId.startsWith("itunes-artist:") -> iTunes.lookupArtist(artistId)
        artistId.startsWith("mb-artist:") -> musicBrainz.fetchArtistDetail(artistId)
        else -> Result.failure(IllegalArgumentException("Unsupported artist identifier"))
    }

    suspend fun loadAlbumDetail(albumId: String): Result<AlbumDetailModel> = when {
        albumId.startsWith("itunes-album:") -> iTunes.lookupAlbum(albumId)
        albumId.startsWith("mb-rg:") -> musicBrainz.fetchAlbumDetail(albumId)
        else -> Result.failure(IllegalArgumentException("Unsupported album identifier"))
    }

    suspend fun loadLyricsForTrack(track: MediaTrack): LyricsDocument? {
        localMediaScanner.readSidecarLyrics(track)?.let { return it }
        database.lyricsCacheDao().get(track.id)?.let { cached ->
            val lines = runCatching { json.decodeFromString<List<LyricLine>>(cached.syncedLinesJson) }
                .getOrDefault(emptyList())
            return LyricsDocument(
                trackKey = track.id,
                providerName = cached.providerName,
                syncedLines = lines,
                plainLyrics = cached.plainLyrics,
            )
        }
        val settings = currentSettings()
        if (ProviderId.LRCLIB !in settings.enabledProviders) return null
        val durationSec = (track.durationMs / 1000L).toInt().takeIf { it > 0 }
        val doc = lrcLib.findLyrics(
            trackKey = track.id,
            title = track.title,
            artist = track.artist,
            album = track.album,
            durationSeconds = durationSec,
        ).getOrNull() ?: return null

        database.lyricsCacheDao().upsert(
            LyricsCacheEntity(
                trackKey = track.id,
                providerName = doc.providerName,
                syncedLinesJson = json.encodeToString(doc.syncedLines),
                plainLyrics = doc.plainLyrics,
                fetchedAtMs = System.currentTimeMillis(),
            ),
        )
        return doc
    }

    suspend fun scanLocalMusic(): Result<List<MediaTrack>> {
        val settings = currentSettings()
        return localMediaScanner.scanMediaStore(settings.filterNonMusicAudio)
    }

    suspend fun scanSafFolder(treeUri: Uri): Result<List<MediaTrack>> =
        localMediaScanner.scanSafFolder(treeUri)

    suspend fun toggleFavorite(track: MediaTrack): Boolean {
        val currentlyFav = database.favoriteDao().isFavorite(track.id)
        if (currentlyFav) {
            database.favoriteDao().delete(track.id)
            return false
        } else {
            database.favoriteDao().upsert(
                FavoriteEntity(
                    trackId = track.id,
                    trackJson = json.encodeToString(track),
                    likedAtMs = System.currentTimeMillis(),
                ),
            )
            return true
        }
    }

    suspend fun recordPlayed(track: MediaTrack) {
        database.historyDao().deleteByTrackId(track.id)
        database.historyDao().insert(
            PlaybackHistoryEntity(
                trackId = track.id,
                trackJson = json.encodeToString(track),
                playedAtMs = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun createPlaylist(title: String, description: String = "", initialTrack: MediaTrack? = null): PlaylistModel {
        val id = "pl_${UUID.randomUUID().toString().take(8)}"
        val now = System.currentTimeMillis()
        val entity = PlaylistEntity(
            id = id,
            title = title.trim().ifBlank { "Untitled Playlist" },
            description = description.trim(),
            createdAtMs = now,
            updatedAtMs = now,
        )
        database.playlistDao().upsertPlaylist(entity)
        if (initialTrack != null) {
            addTrackToPlaylist(id, initialTrack)
        }
        return PlaylistModel(id = id, title = entity.title, description = entity.description, createdAtMs = now, updatedAtMs = now)
    }

    suspend fun renamePlaylist(playlistId: String, newTitle: String) {
        val existing = database.playlistDao().getPlaylist(playlistId) ?: return
        database.playlistDao().upsertPlaylist(
            existing.copy(
                title = newTitle.trim().ifBlank { existing.title },
                updatedAtMs = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun deletePlaylist(playlistId: String) {
        database.playlistDao().deletePlaylist(playlistId)
    }

    suspend fun addTrackToPlaylist(playlistId: String, track: MediaTrack) {
        val existing = database.playlistDao().getEntries(playlistId)
        if (existing.any { it.trackId == track.id }) return
        database.playlistDao().insertEntry(
            PlaylistEntryEntity(
                playlistId = playlistId,
                position = existing.size,
                trackId = track.id,
                trackJson = json.encodeToString(track),
            ),
        )
        database.playlistDao().getPlaylist(playlistId)?.let { pl ->
            database.playlistDao().upsertPlaylist(pl.copy(updatedAtMs = System.currentTimeMillis()))
        }
    }

    suspend fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
        val remaining = database.playlistDao().getEntries(playlistId).filterNot { it.trackId == trackId }
        database.playlistDao().replaceEntries(playlistId, remaining)
    }

    suspend fun movePlaylistTrack(playlistId: String, fromIndex: Int, toIndex: Int) {
        val mutable = database.playlistDao().getEntries(playlistId).toMutableList()
        if (fromIndex !in mutable.indices || toIndex !in mutable.indices) return
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        database.playlistDao().replaceEntries(playlistId, mutable)
    }

    suspend fun importYouTubeOAuthPlaylists(): Result<List<PlaylistModel>> {
        val token = authManager.ensureValidYouTubeAccessToken()
            ?: return Result.failure(IllegalStateException("Connect YouTube OAuth first to import your YouTube playlists."))
        val remote = youTubeDataApi.fetchUserPlaylists(token).getOrElse { return Result.failure(it) }
        val now = System.currentTimeMillis()
        remote.forEach { pl ->
            database.playlistDao().upsertPlaylist(
                PlaylistEntity(
                    id = pl.id,
                    title = pl.title,
                    description = pl.description,
                    isYouTubeRemote = true,
                    remotePlaylistId = pl.remotePlaylistId,
                    createdAtMs = now,
                    updatedAtMs = now,
                ),
            )
        }
        return Result.success(remote)
    }

    suspend fun enqueueDownload(track: MediaTrack): Result<Unit> {
        val settings = currentSettings()
        return downloadManager.enqueueDownload(track, wifiOnly = settings.wifiOnlyDownloads)
    }

    suspend fun retryDownload(trackId: String): Result<Unit> {
        val settings = currentSettings()
        return downloadManager.retryDownload(trackId, wifiOnly = settings.wifiOnlyDownloads)
    }

    suspend fun cancelOrDeleteDownload(trackId: String) {
        downloadManager.cancelOrDelete(trackId)
    }

    private suspend inline fun <reified T> readFreshCache(key: String): T? = withContext(Dispatchers.IO) {
        val row = database.discoveryCacheDao().get(key) ?: return@withContext null
        if (System.currentTimeMillis() - row.fetchedAtMs > row.ttlMs) return@withContext null
        runCatching { json.decodeFromString<T>(row.payloadJson) }.getOrNull()
    }

    private suspend inline fun <reified T> readStaleCache(key: String): T? = withContext(Dispatchers.IO) {
        val row = database.discoveryCacheDao().get(key) ?: return@withContext null
        runCatching { json.decodeFromString<T>(row.payloadJson) }.getOrNull()
    }

    private suspend inline fun <reified T> writeCache(key: String, providerId: String, value: T, ttlMs: Long) {
        withContext(Dispatchers.IO) {
            database.discoveryCacheDao().upsert(
                DiscoveryCacheEntity(
                    cacheKey = key,
                    providerId = providerId,
                    payloadJson = json.encodeToString(value),
                    fetchedAtMs = System.currentTimeMillis(),
                    ttlMs = ttlMs,
                ),
            )
        }
    }

    companion object {
        private const val TTL_SHORT_MS = 15 * 60_000L
        private const val TTL_LONG_MS = 60 * 60_000L
        private const val CACHE_KEY_SEARCH_HISTORY = "local:search_history"
    }
}
