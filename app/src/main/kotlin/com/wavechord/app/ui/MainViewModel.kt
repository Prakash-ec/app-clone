package com.wavechord.app.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.content.ContentResolver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.wavechord.app.AppContainer
import com.wavechord.app.BuildConfig
import com.wavechord.app.data.ConnectionDiagnosticsSnapshot
import com.wavechord.app.data.DiscoverySnapshot
import com.wavechord.app.data.FeedCategory
import com.wavechord.app.data.FeedRefreshManager
import com.wavechord.app.data.UnifiedSearchResult
import com.wavechord.core.auth.AuthVaultSnapshot
import com.wavechord.core.auth.VaultSecurityDiagnostics
import com.wavechord.core.model.AlbumDetailModel
import com.wavechord.core.model.AppSettingsState
import com.wavechord.core.model.ArtistDetailModel
import com.wavechord.core.model.AuthResult
import com.wavechord.core.model.ChannelDetailModel
import com.wavechord.core.model.EqualizerPreset
import com.wavechord.core.model.EqualizerState
import com.wavechord.core.model.LyricsDocument
import com.wavechord.core.model.MediaTrack
import com.wavechord.core.model.OfflineDownloadItem
import com.wavechord.core.model.ParsedYouTubeTarget
import com.wavechord.core.model.PlaylistModel
import com.wavechord.core.model.ProviderId
import com.wavechord.core.model.VideoDetailModel
import com.wavechord.core.model.VideoVariant
import com.wavechord.core.model.WaveChordVideo
import com.wavechord.core.database.OfflineVideoEntity
import com.wavechord.core.model.YouTubeFeedSource
import com.wavechord.core.model.YouTubeUrlParser
import com.wavechord.player.media3.MusicPlaybackUiState
import com.wavechord.player.youtube.YouTubePlayerState
import com.wavechord.player.video.VideoDownloadEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ActiveEngineKind {
    NONE,
    MEDIA3_MUSIC,
    YOUTUBE_VIDEO,
}

data class VideoDetailUiState(
    val isLoading: Boolean = false,
    val detail: VideoDetailModel? = null,
    val error: String? = null,
    val isFullscreen: Boolean = false,
)

class MainViewModel(
    private val container: AppContainer,
) : ViewModel() {

    private val repo = container.repository
    val authManager = container.authManager
    val sessionStore = container.sessionStore
    val youTubePlayerController = container.youTubePlayerController
    val playbackController = container.playbackController
    val videoDownloadRepository = container.videoDownloadRepository

    // Feed refresh manager
    private val feedRefreshManager = FeedRefreshManager(repo)
    val feedRefreshState: StateFlow<FeedRefreshManager.RefreshState> = feedRefreshManager.refreshState
    val feedIsStale: StateFlow<Boolean> = feedRefreshManager.isStale
    val feedLastRefreshTimeMs: Long get() = feedRefreshManager.lastRefreshTimeMs

    val activeLocalUserId: String? get() = sessionStore.activeSession()?.sessionId
    private val _waveChordVideo = MutableStateFlow<WaveChordVideo?>(null)
    val waveChordVideo: StateFlow<WaveChordVideo?> = _waveChordVideo.asStateFlow()
    private val _waveChordStreamUrl = MutableStateFlow<String?>(null)
    val waveChordStreamUrl: StateFlow<String?> = _waveChordStreamUrl.asStateFlow()
    private val _waveChordStreamToken = MutableStateFlow<String?>(null)
    val waveChordStreamToken: StateFlow<String?> = _waveChordStreamToken.asStateFlow()
    private val _isWaveChordMediaLoading = MutableStateFlow(false)
    val isWaveChordMediaLoading: StateFlow<Boolean> = _isWaveChordMediaLoading.asStateFlow()

    fun loadWaveChordVideo(mediaId: String) {
        val token = sessionStore.activeSession()?.idToken
        if (token.isNullOrBlank()) {
            _statusMessage.value = "Sign in with Google to open WaveChord media."
            return
        }
        viewModelScope.launch {
            _isWaveChordMediaLoading.value = true
            _waveChordVideo.value = withContext(Dispatchers.IO) {
                container.mediaClient.loadVideo(mediaId.trim(), token).getOrElse {
                    _statusMessage.value = it.message ?: "Could not load WaveChord video."
                    null
                }
            }
            _isWaveChordMediaLoading.value = false
        }
    }

    fun uploadWaveChordVideo(
        contentResolver: ContentResolver,
        uri: Uri,
        title: String,
        mimeType: String,
        sizeBytes: Long,
        rightsAttested: Boolean,
    ) {
        val token = sessionStore.activeSession()?.idToken
        if (token.isNullOrBlank()) {
            _statusMessage.value = "Sign in with Google before uploading a WaveChord video."
            return
        }
        viewModelScope.launch {
            _isWaveChordMediaLoading.value = true
            val result = withContext(Dispatchers.IO) {
                container.mediaClient.uploadOwnedVideo(
                    contentResolver, uri, title, "", mimeType, sizeBytes, token, rightsAttested,
                )
            }
            _isWaveChordMediaLoading.value = false
            result.onSuccess { mediaId ->
                _statusMessage.value = "Upload accepted for processing: $mediaId"
                loadWaveChordVideo(mediaId)
            }.onFailure { _statusMessage.value = it.message ?: "Video upload failed." }
        }
    }

    fun downloadWaveChordVideoVariant(variant: VideoVariant) {
        val video = _waveChordVideo.value ?: return
        val session = sessionStore.activeSession()
        val userId = session?.sessionId
        val token = session?.idToken
        if (userId.isNullOrBlank() || token.isNullOrBlank()) {
            _statusMessage.value = "Sign in with Google to download authorized WaveChord media."
            return
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                container.mediaClient.downloadLink(video.mediaId, variant.id, token).mapCatching { url ->
                    container.videoDownloadRepository.enqueue(
                        userId = userId,
                        mediaId = video.mediaId,
                        title = video.title,
                        thumbnailUrl = video.thumbnailUrl,
                        durationMs = video.durationMs,
                        authorization = video.authorization,
                        authorizationVerified = video.authorizationVerified,
                        evidence = video.authorizationEvidence,
                        variants = video.variants,
                        variant = variant,
                        resolvedUrl = url,
                        wifiOnly = settings.value.wifiOnlyDownloads,
                    ).getOrThrow()
                }
            }
            result.onSuccess { _statusMessage.value = "Video download queued." }
                .onFailure { _statusMessage.value = it.message ?: "Video download could not be queued." }
        }
    }

    fun streamWaveChordVideoVariant(variant: VideoVariant) {
        val video = _waveChordVideo.value ?: return
        val token = sessionStore.activeSession()?.idToken
        if (token.isNullOrBlank()) {
            _statusMessage.value = "Sign in with Google to stream WaveChord media."
            return
        }
        viewModelScope.launch {
            _isWaveChordMediaLoading.value = true
            val url = withContext(Dispatchers.IO) {
                container.mediaClient.streamLink(video.mediaId, variant.id, token).getOrNull()
            }
            _isWaveChordMediaLoading.value = false
            if (url == null) _statusMessage.value = "The selected video quality is not available for streaming."
            else {
                _waveChordStreamToken.value = token
                _waveChordStreamUrl.value = url
            }
        }
    }

    fun closeWaveChordStream() {
        _waveChordStreamUrl.value = null
        _waveChordStreamToken.value = null
    }

    val meteredConnection: StateFlow<Boolean?> = container.networkMonitor.meteredConnection
    val settings: StateFlow<AppSettingsState> = repo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettingsState())
    val authVault: StateFlow<AuthVaultSnapshot> = sessionStore.state
    val vaultDiagnostics: VaultSecurityDiagnostics get() = sessionStore.diagnostics

    val subscribedFeeds: StateFlow<List<YouTubeFeedSource>> = repo.subscribedFeedsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val localTracks: StateFlow<List<MediaTrack>> = repo.localTracksFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val playlists: StateFlow<List<PlaylistModel>> = repo.playlistsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val favorites: StateFlow<List<MediaTrack>> = repo.favoritesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val favoriteIds: StateFlow<Set<String>> = repo.favoriteIdsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())
    val history: StateFlow<List<MediaTrack>> = repo.historyFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val downloads: StateFlow<List<OfflineDownloadItem>> = repo.downloadsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val offlineVideos: StateFlow<List<OfflineVideoEntity>> = sessionStore.state
        .flatMapLatest { vault ->
            val userId = vault.sessions.firstOrNull { it.sessionId == vault.activeSessionId }?.sessionId
            if (userId == null) flowOf(emptyList()) else container.videoDownloadRepository.observe(userId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun pauseVideoDownload(id: String) {
        val userId = sessionStore.activeSession()?.sessionId ?: return
        viewModelScope.launch { container.videoDownloadRepository.pause(userId, id) }
    }
    fun resumeVideoDownload(id: String) {
        val userId = sessionStore.activeSession()?.sessionId ?: return
        viewModelScope.launch { container.videoDownloadRepository.resume(userId, id) }
    }
    fun retryVideoDownload(id: String) {
        val session = sessionStore.activeSession()
        val userId = session?.sessionId
        val token = session?.idToken
        if (userId.isNullOrBlank() || token.isNullOrBlank()) return
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val row = container.videoDownloadRepository.getByDownloadRequestId(userId, id)
                        ?: error("This download is not available in the active account.")
                    val refreshedUrl = container.mediaClient.downloadLink(row.mediaId, row.selectedVariantId, token).getOrThrow()
                    container.videoDownloadRepository.retry(userId, id, refreshedUrl).getOrThrow()
                }
            }
            result.onSuccess { _statusMessage.value = "A fresh download attempt was queued." }
                .onFailure { _statusMessage.value = it.message ?: "Video download retry failed." }
        }
    }
    fun cancelVideoDownload(id: String) {
        val userId = sessionStore.activeSession()?.sessionId ?: return
        viewModelScope.launch { container.videoDownloadRepository.cancel(userId, id) }
    }
    fun deleteOfflineVideo(mediaId: String, variantId: String) {
        val userId = sessionStore.activeSession()?.sessionId ?: return
        viewModelScope.launch { container.videoDownloadRepository.delete(userId, mediaId, variantId) }
    }

    val musicPlayerState: StateFlow<MusicPlaybackUiState> = playbackController.state
    val youTubePlayerState: StateFlow<YouTubePlayerState> = youTubePlayerController.state

    private val _activeEngine = MutableStateFlow(ActiveEngineKind.NONE)
    val activeEngine: StateFlow<ActiveEngineKind> = _activeEngine.asStateFlow()

    private val _selectedCategory = MutableStateFlow(FeedCategory.ALL)
    val selectedCategory: StateFlow<FeedCategory> = _selectedCategory.asStateFlow()

    private val _discovery = MutableStateFlow(DiscoverySnapshot())
    val discovery: StateFlow<DiscoverySnapshot> = _discovery.asStateFlow()

    private val _isDiscoveryLoading = MutableStateFlow(false)
    val isDiscoveryLoading: StateFlow<Boolean> = _isDiscoveryLoading.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchSuggestions = MutableStateFlow<List<String>>(emptyList())
    val searchSuggestions: StateFlow<List<String>> = _searchSuggestions.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private val _isLoadingMoreSearch = MutableStateFlow(false)
    val isLoadingMoreSearch: StateFlow<Boolean> = _isLoadingMoreSearch.asStateFlow()

    private val _searchResult = MutableStateFlow<UnifiedSearchResult?>(null)
    val searchResult: StateFlow<UnifiedSearchResult?> = _searchResult.asStateFlow()

    private val _videoDetail = MutableStateFlow(VideoDetailUiState())
    val videoDetail: StateFlow<VideoDetailUiState> = _videoDetail.asStateFlow()

    private val _relatedVideos = MutableStateFlow<List<MediaTrack>>(emptyList())
    val relatedVideos: StateFlow<List<MediaTrack>> = _relatedVideos.asStateFlow()

    private val _channelDetail = MutableStateFlow<Result<ChannelDetailModel>?>(null)
    val channelDetail: StateFlow<Result<ChannelDetailModel>?> = _channelDetail.asStateFlow()

    private val _artistDetail = MutableStateFlow<Result<ArtistDetailModel>?>(null)
    val artistDetail: StateFlow<Result<ArtistDetailModel>?> = _artistDetail.asStateFlow()

    private val _albumDetail = MutableStateFlow<Result<AlbumDetailModel>?>(null)
    val albumDetail: StateFlow<Result<AlbumDetailModel>?> = _albumDetail.asStateFlow()

    private val _lyrics = MutableStateFlow<LyricsDocument?>(null)
    val lyrics: StateFlow<LyricsDocument?> = _lyrics.asStateFlow()

    private val _isLyricsLoading = MutableStateFlow(false)
    val isLyricsLoading: StateFlow<Boolean> = _isLyricsLoading.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _authBanner = MutableStateFlow<String?>(null)
    val authBanner: StateFlow<String?> = _authBanner.asStateFlow()

    private val _isAuthLoading = MutableStateFlow(false)
    val isAuthLoading: StateFlow<Boolean> = _isAuthLoading.asStateFlow()

    private val _connectionDiagnostics = MutableStateFlow<ConnectionDiagnosticsSnapshot?>(null)
    val connectionDiagnostics: StateFlow<ConnectionDiagnosticsSnapshot?> = _connectionDiagnostics.asStateFlow()

    private val _isTestingConnection = MutableStateFlow(false)
    val isTestingConnection: StateFlow<Boolean> = _isTestingConnection.asStateFlow()

    private val _shortsTopic = MutableStateFlow("Trending")
    val shortsTopic: StateFlow<String> = _shortsTopic.asStateFlow()

    private val _shortsVideos = MutableStateFlow<List<MediaTrack>>(emptyList())
    val shortsVideos: StateFlow<List<MediaTrack>> = _shortsVideos.asStateFlow()

    private val _isShortsLoading = MutableStateFlow(false)
    val isShortsLoading: StateFlow<Boolean> = _isShortsLoading.asStateFlow()

    private var discoveryJob: Job? = null
    private var shortsJob: Job? = null
    private var searchJob: Job? = null
    private var searchDebounceJob: Job? = null
    private var lastLyricsTrackId: String? = null
    private var lastReconciledUserId: String? = null

    init {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                sessionStore.ensureLoadedFromDisk()
                sessionStore.recoverPendingTransitionOnStartup()
            }
            VideoDownloadEngine.configureAuthorization(BuildConfig.BACKEND_BASE_URL, sessionStore.activeSession()?.idToken)
            sessionStore.activeSession()?.sessionId?.takeIf(String::isNotBlank)?.let { userId ->
                lastReconciledUserId = userId
                withContext(Dispatchers.IO) {
                    runCatching { container.videoDownloadRepository.reconcile(userId) }
                }
            }
            repo.seedDefaultFeedsIfEmpty()
            refreshDiscovery(force = true)
            loadShorts(forceRefresh = true)
            runConnectionTest(silent = true)
            if (container.localMediaScanner.hasAudioPermission()) {
                repo.scanLocalMusic()
            }
        }
        viewModelScope.launch {
            authVault.collect { vault ->
                val token = vault.sessions.firstOrNull { it.sessionId == vault.activeSessionId }?.idToken
                VideoDownloadEngine.configureAuthorization(BuildConfig.BACKEND_BASE_URL, token)
                val userId = vault.sessions.firstOrNull { it.sessionId == vault.activeSessionId }?.sessionId
                if (!userId.isNullOrBlank() && userId != lastReconciledUserId) {
                    lastReconciledUserId = userId
                    withContext(Dispatchers.IO) {
                        runCatching { container.videoDownloadRepository.reconcile(userId) }
                    }
                }
            }
        }
        // Automatically load lyrics when active Media3 track changes
        viewModelScope.launch {
            playbackController.state.collect { state ->
                val track = state.currentTrack
                if (track != null && track.id != lastLyricsTrackId) {
                    lastLyricsTrackId = track.id
                    loadLyricsFor(track)
                }
            }
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun clearAuthBanner() {
        _authBanner.value = null
    }

    fun loadShorts(topic: String = _shortsTopic.value, forceRefresh: Boolean = false) {
        val target = topic.trim().ifBlank { "Trending" }
        val previous = _shortsTopic.value
        if (!forceRefresh && _shortsVideos.value.isNotEmpty() && target == previous) {
            return
        }
        _shortsTopic.value = target
        shortsJob?.cancel()
        shortsJob = viewModelScope.launch {
            _isShortsLoading.value = true
            _shortsVideos.value = repo.loadShortsFeed(target, forceRefresh = forceRefresh)
            _isShortsLoading.value = false
        }
    }

    fun selectCategory(category: FeedCategory) {
        feedRefreshManager.setSelectedCategory(category)
        if (_selectedCategory.value == category && _discovery.value.homeFeedVideos.isNotEmpty()) return
        _selectedCategory.value = category
        refreshDiscovery(force = true)
    }

    fun refreshDiscovery(force: Boolean = true) {
        val cat = _selectedCategory.value
        feedRefreshManager.requestRefresh(category = cat, force = force, source = FeedRefreshManager.RefreshSource.MANUAL)
        discoveryJob?.cancel()
        discoveryJob = viewModelScope.launch {
            _isDiscoveryLoading.value = true
            try {
                repo.observeDiscoveryHome(category = cat, forceRefresh = force).collect { snapshot ->
                    _discovery.value = snapshot
                    if (snapshot.homeFeedVideos.isNotEmpty() || snapshot.audiusTrending.isNotEmpty()) {
                        _isDiscoveryLoading.value = false
                    }
                }
            } finally {
                _isDiscoveryLoading.value = false
            }
        }
    }

    fun subscribeYouTubeFeed(rawInput: String) {
        viewModelScope.launch {
            val res = repo.subscribeYouTubeFeedInput(rawInput)
            res.fold(
                onSuccess = { feed ->
                    _statusMessage.value = "Subscribed to ${feed.title} via public RSS (No API key)"
                    refreshDiscovery(force = true)
                },
                onFailure = { err ->
                    _statusMessage.value = err.message ?: "Unable to subscribe to feed"
                },
            )
        }
    }

    fun removeFeed(feedId: String) {
        viewModelScope.launch {
            repo.removeFeed(feedId)
            refreshDiscovery(force = false)
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
        searchDebounceJob?.cancel()
        searchDebounceJob = viewModelScope.launch {
            delay(250L)
            _searchSuggestions.value = repo.searchSuggestions(query)
        }
    }

    fun clearSearchHistory() {
        viewModelScope.launch {
            repo.clearSearchHistory()
            _searchSuggestions.value = emptyList()
            _statusMessage.value = "Search history cleared"
        }
    }

    fun submitSearch(query: String = _searchQuery.value) {
        val q = query.trim()
        if (q.isEmpty()) return
        searchDebounceJob?.cancel()
        searchJob?.cancel()
        _searchQuery.value = q
        searchJob = viewModelScope.launch {
            _isSearching.value = true
            _searchSuggestions.value = emptyList()
            try {
                repo.searchProgressive(q).collect { partial ->
                    _searchResult.value = partial
                    val hasAnyYt = partial.youTubeDirectTarget != null ||
                        partial.youTubeApiVideos.isNotEmpty() ||
                        partial.youTubeFeedMatches.isNotEmpty()
                    if (hasAnyYt) {
                        _isSearching.value = false
                    }
                }
            } finally {
                _isSearching.value = false
            }
        }
    }

    fun loadMoreSearchResults() {
        val cur = _searchResult.value ?: return
        val token = cur.youTubeNextPageToken ?: return
        if (_isLoadingMoreSearch.value) return
        viewModelScope.launch {
            _isLoadingMoreSearch.value = true
            val res = repo.loadMoreYouTubeSearch(cur.query, token)
            res.fold(
                onSuccess = { page ->
                    _searchResult.update { existing ->
                        if (existing == null) null
                        else existing.copy(
                            youTubeApiVideos = (existing.youTubeApiVideos + page.items).distinctBy { it.youtubeVideoId ?: it.id },
                            youTubeNextPageToken = page.nextPageToken,
                        )
                    }
                },
                onFailure = { err ->
                    _statusMessage.value = err.message ?: "Unable to load more results"
                },
            )
            _isLoadingMoreSearch.value = false
        }
    }

    fun openYouTubeVideo(track: MediaTrack) {
        val vid = track.youtubeVideoId ?: return
        openYouTubeVideoById(
            videoId = vid,
            initialTitle = track.title,
            initialChannel = track.channelTitle ?: track.artist,
            initialChannelId = track.channelId,
        )
        viewModelScope.launch {
            repo.recordPlayed(track)
        }
    }

    fun openYouTubeVideoById(
        videoId: String,
        initialTitle: String? = null,
        initialChannel: String? = null,
        initialChannelId: String? = null,
    ) {
        // Policy guard: stop Media3 music engine cleanly before starting YouTube IFrame player
        playbackController.pauseIfActive()
        _activeEngine.value = ActiveEngineKind.YOUTUBE_VIDEO
        _videoDetail.value = VideoDetailUiState(
            isLoading = true,
            detail = if (initialTitle != null) {
                VideoDetailModel(
                    videoId = videoId,
                    title = initialTitle,
                    channelId = initialChannelId,
                    channelTitle = initialChannel ?: "YouTube",
                    thumbnailUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                    authTierUsed = com.wavechord.core.model.AuthTier.NO_KEY,
                )
            } else {
                null
            },
        )
        viewModelScope.launch {
            _relatedVideos.value = repo.relatedVideosFor(
                videoId = videoId,
                channelId = initialChannelId,
                discoveryVideos = _discovery.value.homeFeedVideos,
            )
        }
        viewModelScope.launch {
            val res = repo.resolveVideoDetail(videoId)
            res.fold(
                onSuccess = { detail ->
                    _videoDetail.update { it.copy(isLoading = false, detail = detail, error = null) }
                    _relatedVideos.value = repo.relatedVideosFor(
                        videoId = videoId,
                        channelId = detail.channelId,
                        discoveryVideos = _discovery.value.homeFeedVideos,
                    )
                    repo.recordPlayed(
                        MediaTrack(
                            id = "yt:$videoId",
                            title = detail.title,
                            artist = detail.channelTitle,
                            artworkUrl = detail.thumbnailUrl,
                            sourceKind = com.wavechord.core.model.MediaSourceKind.YOUTUBE_VIDEO,
                            youtubeVideoId = videoId,
                            channelId = detail.channelId,
                            channelTitle = detail.channelTitle,
                            viewCount = detail.viewCount,
                            description = detail.description,
                        ),
                    )
                },
                onFailure = { err ->
                    _videoDetail.update { it.copy(isLoading = false, error = err.message) }
                },
            )
        }
    }

    fun setVideoFullscreen(fullscreen: Boolean) {
        _videoDetail.update { it.copy(isFullscreen = fullscreen) }
    }

    fun pauseAudioFocusForYouTube() {
        playbackController.pauseIfActive()
        _activeEngine.value = ActiveEngineKind.YOUTUBE_VIDEO
    }

    fun loadChannel(channelId: String) {
        _channelDetail.value = null
        viewModelScope.launch {
            _channelDetail.value = repo.resolveChannelDetail(channelId)
        }
    }

    fun loadArtist(artistId: String) {
        _artistDetail.value = null
        viewModelScope.launch {
            _artistDetail.value = repo.loadArtistDetail(artistId)
        }
    }

    fun loadAlbum(albumId: String) {
        _albumDetail.value = null
        viewModelScope.launch {
            _albumDetail.value = repo.loadAlbumDetail(albumId)
        }
    }

    fun playAudioTracks(tracks: List<MediaTrack>, startIndex: Int = 0) {
        val clicked = tracks.getOrNull(startIndex)
        if (clicked?.isYouTube == true) {
            openYouTubeVideo(clicked)
            return
        }
        // Pause YouTube IFrame WebView cleanly when switching to Media3 audio
        youTubePlayerController.pause()
        viewModelScope.launch {
            val started = playbackController.playTracks(tracks, startIndex)
            if (started) {
                _activeEngine.value = ActiveEngineKind.MEDIA3_MUSIC
                val playedTrack = playbackController.state.value.currentTrack ?: clicked
                if (playedTrack != null) {
                    repo.recordPlayed(playedTrack)
                }
            } else {
                _statusMessage.value = playbackController.state.value.policyNotice
                    ?: "No stream URL available for this track."
            }
        }
    }

    fun enqueueNext(track: MediaTrack) {
        if (track.isYouTube) {
            _statusMessage.value = "YouTube videos play via the official embedded Video Player. Add to a Playlist to queue it there."
            return
        }
        viewModelScope.launch {
            playbackController.enqueueNext(track)
            _statusMessage.value = "Added \"${track.title}\" to Up Next"
        }
    }

    fun loadLyricsFor(track: MediaTrack) {
        viewModelScope.launch {
            _isLyricsLoading.value = true
            _lyrics.value = repo.loadLyricsForTrack(track)
            _isLyricsLoading.value = false
        }
    }

    fun toggleFavorite(track: MediaTrack) {
        viewModelScope.launch {
            val nowFav = repo.toggleFavorite(track)
            _statusMessage.value = if (nowFav) "Saved to Favorites" else "Removed from Favorites"
        }
    }

    fun scanLocalMusic() {
        viewModelScope.launch {
            val res = repo.scanLocalMusic()
            res.fold(
                onSuccess = { list ->
                    _statusMessage.value = "Scanned ${list.size} local audio tracks"
                },
                onFailure = { err ->
                    _statusMessage.value = "Local scan error: ${err.message}"
                },
            )
        }
    }

    fun scanSafFolder(treeUri: Uri) {
        viewModelScope.launch {
            val res = repo.scanSafFolder(treeUri)
            res.fold(
                onSuccess = { list ->
                    _statusMessage.value = "Imported ${list.size} tracks from folder"
                },
                onFailure = { err ->
                    _statusMessage.value = "Folder import failed: ${err.message}"
                },
            )
        }
    }

    fun downloadAuthorizedTrack(track: MediaTrack) {
        viewModelScope.launch {
            val res = repo.enqueueDownload(track)
            res.fold(
                onSuccess = { _statusMessage.value = "Queued authorized offline download: ${track.title}" },
                onFailure = { err -> _statusMessage.value = err.message ?: "Download not permitted" },
            )
        }
    }

    fun cancelOrDeleteDownload(trackId: String) {
        viewModelScope.launch {
            repo.cancelOrDeleteDownload(trackId)
        }
    }

    fun retryDownload(trackId: String) {
        viewModelScope.launch {
            repo.retryDownload(trackId).fold(
                onSuccess = { _statusMessage.value = "Download re-queued." },
                onFailure = { err -> _statusMessage.value = err.message ?: "Download retry failed" },
            )
        }
    }

    // Playlists
    fun createPlaylist(title: String, initialTrack: MediaTrack? = null) {
        viewModelScope.launch {
            val created = repo.createPlaylist(title, initialTrack = initialTrack)
            _statusMessage.value = "Created playlist \"${created.title}\""
        }
    }

    fun renamePlaylist(playlistId: String, newTitle: String) {
        viewModelScope.launch { repo.renamePlaylist(playlistId, newTitle) }
    }

    fun deletePlaylist(playlistId: String) {
        viewModelScope.launch { repo.deletePlaylist(playlistId) }
    }

    fun addTrackToPlaylist(playlistId: String, track: MediaTrack) {
        viewModelScope.launch {
            repo.addTrackToPlaylist(playlistId, track)
            _statusMessage.value = "Added to playlist"
        }
    }

    fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
        viewModelScope.launch { repo.removeTrackFromPlaylist(playlistId, trackId) }
    }

    fun movePlaylistTrack(playlistId: String, fromIndex: Int, toIndex: Int) {
        viewModelScope.launch { repo.movePlaylistTrack(playlistId, fromIndex, toIndex) }
    }

    fun importYouTubePlaylists() {
        viewModelScope.launch {
            val res = repo.importYouTubeOAuthPlaylists()
            res.fold(
                onSuccess = { list -> _statusMessage.value = "Imported ${list.size} YouTube playlists" },
                onFailure = { err -> _statusMessage.value = err.message },
            )
        }
    }

    // Settings & DSP
    fun setCrossfadeSeconds(seconds: Int) {
        playbackController.setCrossfadeSeconds(seconds)
        viewModelScope.launch {
            repo.updateSettings { it.copy(crossfadeSeconds = seconds.coerceIn(0, 12)) }
        }
    }

    fun selectEqualizerPreset(preset: EqualizerPreset) {
        val current = playbackController.state.value.equalizer
        val next = current.copy(
            enabled = preset != EqualizerPreset.FLAT || current.enabled,
            preset = preset,
            bandLevelsDb = preset.bandLevelsDb,
        )
        playbackController.updateEqualizer(next)
    }

    fun updateEqualizerEnabled(enabled: Boolean) {
        val current = playbackController.state.value.equalizer
        playbackController.updateEqualizer(current.copy(enabled = enabled))
    }

    fun updateEqualizerBand(bandIndex: Int, levelDb: Float) {
        val current = playbackController.state.value.equalizer
        val updatedBands = current.bandLevelsDb.toMutableList()
        if (bandIndex in updatedBands.indices) {
            updatedBands[bandIndex] = levelDb.coerceIn(EqualizerState.MIN_DB, EqualizerState.MAX_DB)
        }
        playbackController.updateEqualizer(
            current.copy(
                enabled = true,
                preset = EqualizerPreset.CUSTOM,
                bandLevelsDb = updatedBands,
            ),
        )
    }

    fun toggleProvider(providerId: ProviderId, enabled: Boolean) {
        viewModelScope.launch {
            repo.updateSettings { cur ->
                val nextSet = if (enabled) cur.enabledProviders + providerId else cur.enabledProviders - providerId
                cur.copy(enabledProviders = nextSet)
            }
        }
    }

    fun setWifiOnlyDownloads(wifiOnly: Boolean) {
        container.videoDownloadRepository.setWifiOnly(wifiOnly)
        viewModelScope.launch { repo.updateSettings { it.copy(wifiOnlyDownloads = wifiOnly) } }
    }

    fun setFilterNonMusic(filter: Boolean) {
        viewModelScope.launch {
            repo.updateSettings { it.copy(filterNonMusicAudio = filter) }
            if (container.localMediaScanner.hasAudioPermission()) {
                repo.scanLocalMusic()
            }
        }
    }

    fun setDynamicPalette(enabled: Boolean) {
        viewModelScope.launch { repo.updateSettings { it.copy(useDynamicAlbumPalette = enabled) } }
    }

    fun saveCustomOAuthClientId(oauthClientId: String?) {
        sessionStore.setCustomYouTubeApiKey(null)
        sessionStore.setCustomOAuthClientId(oauthClientId)
        _statusMessage.value = if (oauthClientId.isNullOrBlank()) {
            "Cleared custom OAuth override; using build configuration."
        } else {
            "Custom OAuth Client ID saved to encrypted Keystore vault."
        }
    }

    fun runConnectionTest(silent: Boolean = false) {
        if (_isTestingConnection.value) return
        viewModelScope.launch {
            _isTestingConnection.value = true
            val result = repo.testConnections()
            _connectionDiagnostics.value = result
            _isTestingConnection.value = false
            if (!silent) {
                _statusMessage.value = if (result.backendOnline) {
                    "Backend Online (${result.backendLatencyMs} ms) • Data API: ${if (result.youtubeDataApiAvailable) "Available" else "Unavailable"}"
                } else {
                    "Backend Offline: ${result.backendMessage}"
                }
            }
        }
    }

    fun reportAuthMessage(message: String) {
        _authBanner.value = message
    }

    // Auth flows
    fun signInWithCredentialManager(activity: Activity) {
        viewModelScope.launch {
            _isAuthLoading.value = true
            when (val res = authManager.signInWithCredentialManager(activity)) {
                is AuthResult.Success -> {
                    _authBanner.value = "Signed in as ${res.session.displayName} (${res.session.email})"
                    refreshDiscovery(force = true)
                    loadShorts(forceRefresh = true)
                }
                is AuthResult.NeedsConfiguration -> _authBanner.value = res.message
                is AuthResult.Cancelled -> _authBanner.value = "Google Sign-In cancelled."
                is AuthResult.Failure -> _authBanner.value = res.userMessage
            }
            _isAuthLoading.value = false
        }
    }

    fun handleYouTubeOAuthResult(data: Intent?) {
        viewModelScope.launch {
            _isAuthLoading.value = true
            when (val res = authManager.handleOAuthActivityResult(data)) {
                is AuthResult.Success -> {
                    _authBanner.value = "YouTube OAuth connected for ${res.session.email}"
                    refreshDiscovery(force = true)
                    loadShorts(forceRefresh = true)
                }
                is AuthResult.NeedsConfiguration -> _authBanner.value = res.message
                is AuthResult.Cancelled -> _authBanner.value = "YouTube OAuth cancelled."
                is AuthResult.Failure -> _authBanner.value = res.userMessage
            }
            _isAuthLoading.value = false
        }
    }

    fun refreshYouTubeChannelProfile() {
        viewModelScope.launch {
            _isAuthLoading.value = true
            when (val res = authManager.refreshAuthorizedYouTubeProfile()) {
                is AuthResult.Success -> {
                    _authBanner.value = res.session.youtubeChannelTitle?.let {
                        "Verified YouTube channel: $it"
                    } ?: "YouTube authorization verified."
                }
                is AuthResult.NeedsConfiguration -> _authBanner.value = res.message
                is AuthResult.Cancelled -> Unit
                is AuthResult.Failure -> _authBanner.value = res.userMessage
            }
            _isAuthLoading.value = false
        }
    }

    fun switchAccount(sessionId: String) {
        if (authManager.switchAccount(sessionId)) {
            _authBanner.value = "Switched active account safely."
            refreshDiscovery(force = true)
            loadShorts(forceRefresh = true)
        }
    }

    fun logoutAccount(sessionId: String) {
        viewModelScope.launch {
            authManager.logoutAccount(sessionId)
            _authBanner.value = "Account signed out and tokens cleared."
            refreshDiscovery(force = true)
            loadShorts(forceRefresh = true)
        }
    }

    fun logoutAllAccounts() {
        viewModelScope.launch {
            authManager.logoutAll()
            _authBanner.value = "All accounts signed out."
            refreshDiscovery(force = true)
            loadShorts(forceRefresh = true)
        }
    }

    fun handleIncomingSharedText(text: String?): String? {
        if (text.isNullOrBlank()) return null
        return when (val target = YouTubeUrlParser.parse(text)) {
            is ParsedYouTubeTarget.Video -> {
                openYouTubeVideoById(target.videoId)
                target.videoId
            }
            is ParsedYouTubeTarget.Channel -> {
                subscribeYouTubeFeed(target.channelId)
                null
            }
            is ParsedYouTubeTarget.Playlist -> {
                subscribeYouTubeFeed(target.playlistId)
                null
            }
            null -> null
        }
    }

    fun onAppForegrounded() {
        feedRefreshManager.setForeground(true)
        feedRefreshManager.onAppForegrounded(_selectedCategory.value)
    }

    fun onAppBackgrounded() {
        playbackController.pauseIfPreviewOnlyOnBackground()
        feedRefreshManager.setForeground(false)
        feedRefreshManager.onAppBackgrounded()
    }

    override fun onCleared() {
        super.onCleared()
        feedRefreshManager.shutdown()
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = MainViewModel(container) as T
    }
}
