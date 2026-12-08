package com.wavechord.app.ui

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.wavechord.app.ui.components.AddToPlaylistDialog
import com.wavechord.app.ui.components.FrostedMiniPlayerBar
import com.wavechord.app.ui.screens.AccountScreen
import com.wavechord.app.ui.screens.AlbumDetailScreen
import com.wavechord.app.ui.screens.ArtistDetailScreen
import com.wavechord.app.ui.screens.AuthAccountSheet
import com.wavechord.app.ui.screens.ChannelDetailScreen
import com.wavechord.app.ui.screens.DiscoverScreen
import com.wavechord.app.ui.screens.LibraryScreen
import com.wavechord.app.ui.screens.NowPlayingSheet
import com.wavechord.app.ui.screens.OfflineVideoPlayerScreen
import com.wavechord.app.ui.screens.WaveChordVideoStreamDialog
import com.wavechord.app.ui.screens.PlaylistDetailScreen
import com.wavechord.app.ui.screens.PlaylistsScreen
import com.wavechord.app.ui.screens.SearchScreen
import com.wavechord.app.ui.screens.SettingsScreen
import com.wavechord.app.ui.screens.ShortsScreen
import com.wavechord.app.ui.screens.VideoPlayerScreen
import com.wavechord.app.ui.theme.WaveChordPalette
import com.wavechord.app.ui.theme.WaveChordTheme
import com.wavechord.app.ui.theme.extractPaletteAccentColor
import com.wavechord.core.model.MediaTrack
import com.wavechord.player.youtube.PictureInPictureHelper
import java.net.URLDecoder
import java.net.URLEncoder

enum class TopTab(val route: String, val label: String, val icon: ImageVector) {
    HOME("home", "Home", Icons.Rounded.Home),
    SHORTS("shorts", "Shorts", Icons.Rounded.PlayCircle),
    SUBSCRIPTIONS("subscriptions", "Subscriptions", Icons.Rounded.Subscriptions),
    YOU("you", "You", Icons.Rounded.Person),
    LIBRARY("library", "Library", Icons.Rounded.LibraryMusic),
}

private const val ROUTE_SETTINGS = "settings"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WaveChordApp(
    viewModel: MainViewModel,
    hasAudioPermission: Boolean,
    isPipSupported: Boolean,
    isInPipMode: Boolean,
    pendingVideoIdFromIntent: String?,
    onConsumeIntentVideoId: () -> Unit,
    onRequestAudioPermission: () -> Unit,
    onPickSafFolder: () -> Unit,
    onLaunchYouTubeOAuth: () -> Unit,
    onEnterPip: () -> Unit,
    onFullscreenChanged: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? Activity

    val settings by viewModel.settings.collectAsState()
    val authVault by viewModel.authVault.collectAsState()
    val meteredConnection by viewModel.meteredConnection.collectAsState()
    val selectedCategory by viewModel.selectedCategory.collectAsState()
    val discovery by viewModel.discovery.collectAsState()
    val isDiscoveryLoading by viewModel.isDiscoveryLoading.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val searchSuggestions by viewModel.searchSuggestions.collectAsState()
    val isSearching by viewModel.isSearching.collectAsState()
    val isLoadingMoreSearch by viewModel.isLoadingMoreSearch.collectAsState()
    val searchResult by viewModel.searchResult.collectAsState()
    val subscribedFeeds by viewModel.subscribedFeeds.collectAsState()
    val localTracks by viewModel.localTracks.collectAsState()
    val playlists by viewModel.playlists.collectAsState()
    val favorites by viewModel.favorites.collectAsState()
    val favoriteIds by viewModel.favoriteIds.collectAsState()
    val history by viewModel.history.collectAsState()
    val downloads by viewModel.downloads.collectAsState()
    val offlineVideos by viewModel.offlineVideos.collectAsState()
    val waveChordVideo by viewModel.waveChordVideo.collectAsState()
    val isWaveChordMediaLoading by viewModel.isWaveChordMediaLoading.collectAsState()
    val waveChordStreamUrl by viewModel.waveChordStreamUrl.collectAsState()
    val waveChordStreamToken by viewModel.waveChordStreamToken.collectAsState()
    val musicState by viewModel.musicPlayerState.collectAsState()
    val ytState by viewModel.youTubePlayerState.collectAsState()
    val videoDetail by viewModel.videoDetail.collectAsState()
    val relatedVideos by viewModel.relatedVideos.collectAsState()
    val channelDetail by viewModel.channelDetail.collectAsState()
    val artistDetail by viewModel.artistDetail.collectAsState()
    val albumDetail by viewModel.albumDetail.collectAsState()
    val lyrics by viewModel.lyrics.collectAsState()
    val isLyricsLoading by viewModel.isLyricsLoading.collectAsState()
    val activeEngine by viewModel.activeEngine.collectAsState()
    val statusMessage by viewModel.statusMessage.collectAsState()
    val authBanner by viewModel.authBanner.collectAsState()
    val isAuthLoading by viewModel.isAuthLoading.collectAsState()
    val connectionDiagnostics by viewModel.connectionDiagnostics.collectAsState()
    val isTestingConnection by viewModel.isTestingConnection.collectAsState()
    val shortsTopic by viewModel.shortsTopic.collectAsState()
    val shortsVideos by viewModel.shortsVideos.collectAsState()
    val isShortsLoading by viewModel.isShortsLoading.collectAsState()

    var showNowPlaying by remember { mutableStateOf(false) }
    var showAuthSheet by remember { mutableStateOf(false) }
    var playlistTargetTrack by remember { mutableStateOf<MediaTrack?>(null) }
    var offlineVideoIsPlaying by remember { mutableStateOf(false) }
    var onlineWaveChordVideoIsPlaying by remember { mutableStateOf(false) }

    var dynamicAccent by remember { mutableStateOf<Color?>(null) }
    val artworkForPalette = musicState.currentTrack?.artworkUrl ?: videoDetail.detail?.thumbnailUrl
    LaunchedEffect(artworkForPalette, settings.useDynamicAlbumPalette) {
        dynamicAccent = if (settings.useDynamicAlbumPalette) {
            extractPaletteAccentColor(context, artworkForPalette)
        } else {
            null
        }
    }

    val navController = rememberNavController()
    val waveChordUploadPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val resolver = context.contentResolver
            val size = runCatching { resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L }.getOrDefault(-1L)
            val mime = resolver.getType(uri) ?: "video/mp4"
            val title = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "My video"
            if (size > 0L) viewModel.uploadWaveChordVideo(resolver, uri, title, mime, size, rightsAttested = true)
            else viewModel.clearStatusMessage()
        }
    }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route.orEmpty()
    val isVideoRoute = currentRoute.startsWith("video/") || currentRoute.startsWith("offlinevideo/")

    LaunchedEffect(pendingVideoIdFromIntent, backStackEntry) {
        if (!pendingVideoIdFromIntent.isNullOrBlank() && backStackEntry != null) {
            viewModel.openYouTubeVideoById(pendingVideoIdFromIntent)
            navController.navigate("video/$pendingVideoIdFromIntent")
            onConsumeIntentVideoId()
        }
    }

    LaunchedEffect(activeEngine, ytState.isPlaying, offlineVideoIsPlaying, onlineWaveChordVideoIsPlaying, waveChordStreamUrl, isVideoRoute, currentRoute) {
        activity?.let {
            val allowAutoPip = (isVideoRoute || currentRoute == TopTab.SHORTS.route || waveChordStreamUrl != null) &&
                (activeEngine == ActiveEngineKind.YOUTUBE_VIDEO || currentRoute.startsWith("offlinevideo/") || waveChordStreamUrl != null)
            PictureInPictureHelper.updateParams(
                it,
                isPlaying = ytState.isPlaying || offlineVideoIsPlaying || onlineWaveChordVideoIsPlaying,
                autoEnter = allowAutoPip && (ytState.isPlaying || offlineVideoIsPlaying || onlineWaveChordVideoIsPlaying),
            )
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(statusMessage) {
        val msg = statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }



    val navigateToVideo: (MediaTrack) -> Unit = { track ->
        val vid = track.youtubeVideoId
        if (!vid.isNullOrBlank()) {
            viewModel.openYouTubeVideo(track)
            if (currentRoute.startsWith("video/")) {
                navController.navigate("video/$vid") {
                    popUpTo("video/{videoId}") { inclusive = true }
                }
            } else {
                navController.navigate("video/$vid")
            }
        }
    }

    val navigateToVideoId: (String) -> Unit = { videoId ->
        viewModel.openYouTubeVideoById(videoId)
        navController.navigate("video/$videoId")
    }

    val navigateToChannel: (String) -> Unit = { channelId ->
        val enc = URLEncoder.encode(channelId, "UTF-8")
        viewModel.loadChannel(channelId)
        navController.navigate("channel/$enc")
    }

    val navigateToArtist: (String) -> Unit = { artistId ->
        val enc = URLEncoder.encode(artistId, "UTF-8")
        viewModel.loadArtist(artistId)
        navController.navigate("artist/$enc")
    }

    val navigateToAlbum: (String) -> Unit = { albumId ->
        val enc = URLEncoder.encode(albumId, "UTF-8")
        viewModel.loadAlbum(albumId)
        navController.navigate("album/$enc")
    }

    val navigateToTab: (TopTab) -> Unit = { tab ->
        navController.navigate(tab.route) {
            popUpTo(TopTab.HOME.route) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    val activeSession = authVault.sessions.firstOrNull { it.sessionId == authVault.activeSessionId }

    WaveChordTheme(dynamicAccent = dynamicAccent) {
        Scaffold(
            containerColor = WaveChordPalette.ObsidianCanvas,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!isInPipMode && !(isVideoRoute && videoDetail.isFullscreen)) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        if (!isVideoRoute && currentRoute != TopTab.SHORTS.route) {
                            FrostedMiniPlayerBar(
                                activeEngine = activeEngine,
                                musicTitle = musicState.currentTrack?.title,
                                musicArtist = musicState.currentTrack?.artist,
                                musicArtUrl = musicState.currentTrack?.artworkUrl,
                                isMusicPlaying = musicState.isPlaying,
                                videoTitle = videoDetail.detail?.title,
                                videoChannel = videoDetail.detail?.channelTitle,
                                videoArtUrl = videoDetail.detail?.thumbnailUrl,
                                isVideoPlaying = ytState.isPlaying,
                                onExpand = {
                                    if (activeEngine == ActiveEngineKind.YOUTUBE_VIDEO) {
                                        val vid = videoDetail.detail?.videoId ?: ytState.videoId
                                        if (!vid.isNullOrBlank()) {
                                            navController.navigate("video/$vid")
                                        }
                                    } else {
                                        showNowPlaying = true
                                    }
                                },
                                onTogglePlayPause = {
                                    if (activeEngine == ActiveEngineKind.YOUTUBE_VIDEO) {
                                        viewModel.youTubePlayerController.togglePlayPause()
                                    } else {
                                        viewModel.playbackController.togglePlayPause()
                                    }
                                },
                                onSkipNext = { viewModel.playbackController.skipNext() },
                            )
                        }

                        HorizontalDivider(thickness = 0.5.dp, color = WaveChordPalette.HairlineBorder)
                        NavigationBar(
                            containerColor = WaveChordPalette.ObsidianCanvas,
                        ) {
                            TopTab.entries.forEach { tab ->
                                val selected = currentRoute == tab.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateToTab(tab) },
                                    icon = { Icon(tab.icon, contentDescription = tab.label) },
                                    label = {
                                        Text(
                                            text = tab.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = WaveChordPalette.YouTubeRed,
                                        selectedTextColor = WaveChordPalette.YouTubeRed,
                                        indicatorColor = Color.Transparent,
                                        unselectedIconColor = WaveChordPalette.InkMuted,
                                        unselectedTextColor = WaveChordPalette.InkMuted,
                                    ),
                                )
                            }
                        }
                    }
                }
            },
        ) { innerPadding ->
             Box(modifier = Modifier.fillMaxSize()) {
                 NavHost(
                     navController = navController,
                     startDestination = TopTab.HOME.route,
                     modifier = Modifier.fillMaxSize(),
                 ) {
                     composable(TopTab.HOME.route) {
                         DiscoverScreen(
                             discovery = discovery,
                             selectedCategory = selectedCategory,
                             isLoading = isDiscoveryLoading,
                             meteredConnection = meteredConnection,
                             activeSession = activeSession,
                             favoriteIds = favoriteIds,
                             onSelectCategory = { viewModel.selectCategory(it) },
                             onRefresh = { viewModel.refreshDiscovery(force = true) },
                             onOpenSearch = { navigateToTab(TopTab.SUBSCRIPTIONS) },
                             onOpenPlaylists = { navController.navigate("playlists") },
                             onOpenAuth = { navigateToTab(TopTab.YOU) },
                             onOpenYouTubeTarget = navigateToVideoId,
                             onSubscribeFeed = { viewModel.subscribeYouTubeFeed(it) },
                             onOpenVideo = navigateToVideo,
                             onOpenChannel = navigateToChannel,
                             onPlayAudioList = { list, idx ->
                                 viewModel.playAudioTracks(list, idx)
                                 showNowPlaying = true
                             },
                             onToggleFavorite = { viewModel.toggleFavorite(it) },
                             onAddToPlaylist = { playlistTargetTrack = it },
                             onEnqueueNext = { viewModel.enqueueNext(it) },
                             onDownloadTrack = { viewModel.downloadAuthorizedTrack(it) },
                             contentPadding = innerPadding,
                         )
                     }

                     composable(TopTab.SHORTS.route) {
                         LaunchedEffect(Unit) {
                             viewModel.loadShorts()
                         }
                         ShortsScreen(
                             videos = shortsVideos,
                             selectedTopic = shortsTopic,
                             isLoading = isShortsLoading,
                             favoriteIds = favoriteIds,
                             isInPipMode = isInPipMode,
                             onSelectTopic = { viewModel.loadShorts(topic = it, forceRefresh = false) },
                             onRefresh = { viewModel.loadShorts(forceRefresh = true) },
                             onBeforePlaybackStart = { viewModel.pauseAudioFocusForYouTube() },
                             onOpenFullPlayer = navigateToVideo,
                             onOpenChannel = navigateToChannel,
                             onToggleFavorite = { viewModel.toggleFavorite(it) },
                             onAddToPlaylist = { playlistTargetTrack = it },
                             contentPadding = innerPadding,
                         )
                     }

                     composable(TopTab.SUBSCRIPTIONS.route) {
                         SearchScreen(
                             query = searchQuery,
                             suggestions = searchSuggestions,
                             isSearching = isSearching,
                             isLoadingMore = isLoadingMoreSearch,
                             result = searchResult,
                             favoriteIds = favoriteIds,
                             onQueryChange = { viewModel.updateSearchQuery(it) },
                             onSubmitSearch = { viewModel.submitSearch(it) },
                             onClearHistory = { viewModel.clearSearchHistory() },
                             onLoadMore = { viewModel.loadMoreSearchResults() },
                             onOpenSettingsForAuth = { navigateToTab(TopTab.YOU) },
                             onOpenVideo = navigateToVideo,
                             onPlayAudioList = { list, idx ->
                                 viewModel.playAudioTracks(list, idx)
                                 showNowPlaying = true
                             },
                             onOpenArtist = navigateToArtist,
                             onOpenAlbum = navigateToAlbum,
                             onToggleFavorite = { viewModel.toggleFavorite(it) },
                             onAddToPlaylist = { playlistTargetTrack = it },
                             onEnqueueNext = { viewModel.enqueueNext(it) },
                             onDownloadTrack = { viewModel.downloadAuthorizedTrack(it) },
                             contentPadding = innerPadding,
                         )
                     }

                     composable(TopTab.YOU.route) {
                         AccountScreen(
                             authVault = authVault,
                             authBanner = authBanner,
                             isAuthLoading = isAuthLoading,
                             vaultDiagnostics = viewModel.vaultDiagnostics,
                             onSignInWithGoogle = {
                                 activity?.let { viewModel.signInWithCredentialManager(it) }
                             },
                             onConnectYouTubeOAuth = onLaunchYouTubeOAuth,
                             onRefreshYouTubeProfile = { viewModel.refreshYouTubeChannelProfile() },
                             onSwitchAccount = { viewModel.switchAccount(it) },
                             onLogoutAccount = { viewModel.logoutAccount(it) },
                             onLogoutAll = { viewModel.logoutAllAccounts() },
                             onDismissBanner = { viewModel.clearAuthBanner() },
                             onOpenSettings = { navController.navigate(ROUTE_SETTINGS) },
                             contentPadding = innerPadding,
                             isGoogleSignInConfigured = viewModel.authManager.isGoogleSignInConfigured(),
                             isYouTubeOAuthConfigured = viewModel.authManager.isYouTubeOAuthConfigured(),
                         )
                     }

                     composable(TopTab.LIBRARY.route) {
                        LibraryScreen(
                            hasAudioPermission = hasAudioPermission,
                            localTracks = localTracks,
                            downloads = downloads,
                            offlineVideos = offlineVideos,
                            waveChordVideo = waveChordVideo,
                            isWaveChordMediaLoading = isWaveChordMediaLoading,
                            favorites = favorites,
                            history = history,
                            subscribedFeeds = subscribedFeeds,
                            favoriteIds = favoriteIds,
                            onRequestAudioPermission = onRequestAudioPermission,
                            onRescanLocal = { viewModel.scanLocalMusic() },
                            onPickSafFolder = onPickSafFolder,
                            onPlayAudioList = { list, idx ->
                                viewModel.playAudioTracks(list, idx)
                                showNowPlaying = true
                            },
                            onOpenVideo = navigateToVideo,
                            onOpenChannel = navigateToChannel,
                            onRemoveFeed = { viewModel.removeFeed(it) },
                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                            onAddToPlaylist = { playlistTargetTrack = it },
                            onEnqueueNext = { viewModel.enqueueNext(it) },
                            onDeleteDownload = { viewModel.cancelOrDeleteDownload(it) },
                            onRetryDownload = { viewModel.retryDownload(it) },
                            onPlayOfflineVideo = { mediaId, variantId -> navController.navigate("offlinevideo/$mediaId/$variantId") },
                            onPauseVideoDownload = { viewModel.pauseVideoDownload(it) },
                            onResumeVideoDownload = { viewModel.resumeVideoDownload(it) },
                            onRetryVideoDownload = { viewModel.retryVideoDownload(it) },
                            onCancelVideoDownload = { viewModel.cancelVideoDownload(it) },
                            onDeleteOfflineVideo = { mediaId, variantId -> viewModel.deleteOfflineVideo(mediaId, variantId) },
                            onLoadWaveChordVideo = { viewModel.loadWaveChordVideo(it) },
                            onPickWaveChordVideoUpload = { waveChordUploadPicker.launch(arrayOf("video/*")) },
                            onDownloadWaveChordVariant = { viewModel.downloadWaveChordVideoVariant(it) },
                            onStreamWaveChordVariant = { viewModel.streamWaveChordVideoVariant(it) },
                            contentPadding = innerPadding,
                         )
                     }

                     composable("playlists") {
                         PlaylistsScreen(
                             playlists = playlists,
                             hasYouTubeOAuth = activeSession?.hasYouTubeOAuth == true,
                             onCreatePlaylist = { viewModel.createPlaylist(it) },
                             onDeletePlaylist = { viewModel.deletePlaylist(it) },
                             onImportYouTubePlaylists = { viewModel.importYouTubePlaylists() },
                             onOpenPlaylist = { pid ->
                                 val enc = URLEncoder.encode(pid, "UTF-8")
                                 navController.navigate("playlist/$enc")
                             },
                             contentPadding = innerPadding,
                         )
                     }

                     composable(ROUTE_SETTINGS) {
                        LaunchedEffect(Unit) {
                            if (connectionDiagnostics == null && !isTestingConnection) {
                                viewModel.runConnectionTest()
                            }
                        }
                        SettingsScreen(
                            settings = settings,
                            authVault = authVault,
                            vaultDiagnostics = viewModel.vaultDiagnostics,
                            cacheUsageBytes = musicState.cacheUsageBytes,
                            onOpenAuthSheet = { showAuthSheet = true },
                            onSaveCustomOAuthClientId = { c -> viewModel.saveCustomOAuthClientId(c) },
                            onToggleProvider = { id, en -> viewModel.toggleProvider(id, en) },
                            onCrossfadeChanged = { viewModel.setCrossfadeSeconds(it) },
                            onOpenEqualizer = { showNowPlaying = true },
                            onClearCache = { viewModel.playbackController.clearAudioCache() },
                            onWifiOnlyChanged = { viewModel.setWifiOnlyDownloads(it) },
                            onFilterNonMusicChanged = { viewModel.setFilterNonMusic(it) },
                            onDynamicPaletteChanged = { viewModel.setDynamicPalette(it) },
                            contentPadding = innerPadding,
                            isGoogleSignInConfigured = viewModel.authManager.isGoogleSignInConfigured(),
                            isYouTubeOAuthConfigured = viewModel.authManager.isYouTubeOAuthConfigured(),
                            connectionDiagnostics = connectionDiagnostics,
                            isTestingConnection = isTestingConnection,
                            onTestConnection = { viewModel.runConnectionTest() },
                        )
                    }

                    composable(
                        route = "video/{videoId}",
                        arguments = listOf(navArgument("videoId") { type = NavType.StringType }),
                    ) { entry ->
                        val vid = entry.arguments?.getString("videoId").orEmpty()
                        val channelId = videoDetail.detail?.channelId
                        val isSubscribed = !channelId.isNullOrBlank() &&
                            subscribedFeeds.any { it.youtubeId == channelId }
                        VideoPlayerScreen(
                            videoId = vid,
                            detailState = videoDetail,
                            playerState = ytState,
                            relatedVideos = relatedVideos,
                            favoriteIds = favoriteIds,
                            isChannelSubscribed = isSubscribed,
                            controller = viewModel.youTubePlayerController,
                            isInPipMode = isInPipMode,
                            isPipSupported = isPipSupported,
                            isFavorite = "yt:$vid" in favoriteIds,
                            onBack = {
                                viewModel.setVideoFullscreen(false)
                                onFullscreenChanged(false)
                                navController.popBackStack()
                            },
                            onBeforePlaybackStart = { viewModel.pauseAudioFocusForYouTube() },
                            onToggleFullscreen = {
                                val nextFs = !videoDetail.isFullscreen
                                viewModel.setVideoFullscreen(nextFs)
                                onFullscreenChanged(nextFs)
                            },
                            onSetFullscreen = { fs ->
                                viewModel.setVideoFullscreen(fs)
                                onFullscreenChanged(fs)
                            },
                            onEnterPip = onEnterPip,
                            onOpenChannel = navigateToChannel,
                            onToggleChannelSubscribe = { cid ->
                                val existing = subscribedFeeds.firstOrNull { it.youtubeId == cid }
                                if (existing != null) viewModel.removeFeed(existing.id)
                                else viewModel.subscribeYouTubeFeed(cid)
                            },
                            onOpenRelatedVideo = navigateToVideo,
                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                            onAddToPlaylist = { playlistTargetTrack = it },
                        )
                    }

                    composable(
                        route = "channel/{channelId}",
                        arguments = listOf(navArgument("channelId") { type = NavType.StringType }),
                    ) { entry ->
                        val cid = URLDecoder.decode(entry.arguments?.getString("channelId").orEmpty(), "UTF-8")
                        ChannelDetailScreen(
                            channelId = cid,
                            result = channelDetail,
                            isSubscribed = subscribedFeeds.any { it.youtubeId == cid },
                            favoriteIds = favoriteIds,
                            onBack = { navController.popBackStack() },
                            onToggleSubscribe = { id ->
                                val existing = subscribedFeeds.firstOrNull { it.youtubeId == id }
                                if (existing != null) viewModel.removeFeed(existing.id)
                                else viewModel.subscribeYouTubeFeed(id)
                            },
                            onOpenVideo = navigateToVideo,
                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                            onAddToPlaylist = { playlistTargetTrack = it },
                            contentPadding = innerPadding,
                        )
                    }

                    composable(
                        route = "artist/{artistId}",
                        arguments = listOf(navArgument("artistId") { type = NavType.StringType }),
                    ) {
                        ArtistDetailScreen(
                            result = artistDetail,
                            favoriteIds = favoriteIds,
                            onBack = { navController.popBackStack() },
                            onOpenAlbum = navigateToAlbum,
                            onPlayTracks = { list, idx ->
                                viewModel.playAudioTracks(list, idx)
                                showNowPlaying = true
                            },
                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                            onAddToPlaylist = { playlistTargetTrack = it },
                            onEnqueueNext = { viewModel.enqueueNext(it) },
                            onDownloadTrack = { viewModel.downloadAuthorizedTrack(it) },
                            contentPadding = innerPadding,
                        )
                    }

                    composable(
                        route = "album/{albumId}",
                        arguments = listOf(navArgument("albumId") { type = NavType.StringType }),
                    ) {
                        AlbumDetailScreen(
                            result = albumDetail,
                            favoriteIds = favoriteIds,
                            onBack = { navController.popBackStack() },
                            onPlayTracks = { list, idx ->
                                viewModel.playAudioTracks(list, idx)
                                showNowPlaying = true
                            },
                            onToggleFavorite = { viewModel.toggleFavorite(it) },
                            onAddToPlaylist = { playlistTargetTrack = it },
                            onEnqueueNext = { viewModel.enqueueNext(it) },
                            contentPadding = innerPadding,
                        )
                    }

                    composable(
                        route = "playlist/{playlistId}",
                        arguments = listOf(navArgument("playlistId") { type = NavType.StringType }),
                    ) { entry ->
                        val pid = URLDecoder.decode(entry.arguments?.getString("playlistId").orEmpty(), "UTF-8")
                        val pl = playlists.firstOrNull { it.id == pid }
                        PlaylistDetailScreen(
                            playlist = pl,
                            onBack = { navController.popBackStack() },
                            onRenamePlaylist = { id, title -> viewModel.renamePlaylist(id, title) },
                            onPlayAudioTracks = { list, idx ->
                                viewModel.playAudioTracks(list, idx)
                                showNowPlaying = true
                            },
                            onOpenVideo = navigateToVideo,
                            onMoveItem = { id, from, to -> viewModel.movePlaylistTrack(id, from, to) },
                            onRemoveItem = { id, tid -> viewModel.removeTrackFromPlaylist(id, tid) },
                            contentPadding = innerPadding,
                        )
                    }

                    composable(
                        route = "offlinevideo/{mediaId}/{variantId}",
                        arguments = listOf(
                            navArgument("mediaId") { type = NavType.StringType },
                            navArgument("variantId") { type = NavType.StringType },
                        ),
                    ) { entry ->
                        OfflineVideoPlayerScreen(
                            repository = viewModel.videoDownloadRepository,
                            userId = viewModel.activeLocalUserId.orEmpty(),
                            mediaId = entry.arguments?.getString("mediaId").orEmpty(),
                            variantId = entry.arguments?.getString("variantId").orEmpty(),
                            onPlaybackChanged = { offlineVideoIsPlaying = it },
                            onBack = { navController.popBackStack() },
                        )
                    }
                }
            }
        }

        if (showNowPlaying) {
            ModalBottomSheet(
                onDismissRequest = { showNowPlaying = false },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = WaveChordPalette.ObsidianCanvas,
                dragHandle = null,
            ) {
                NowPlayingSheet(
                    state = musicState,
                    lyrics = lyrics,
                    isLyricsLoading = isLyricsLoading,
                    dynamicAccent = dynamicAccent,
                    favoriteIds = favoriteIds,
                    onClose = { showNowPlaying = false },
                    onTogglePlayPause = { viewModel.playbackController.togglePlayPause() },
                    onSeekTo = { viewModel.playbackController.seekTo(it) },
                    onSkipPrevious = { viewModel.playbackController.skipPrevious() },
                    onSkipNext = { viewModel.playbackController.skipNext() },
                    onToggleShuffle = { viewModel.playbackController.toggleShuffle() },
                    onCycleRepeat = { viewModel.playbackController.cycleRepeatMode() },
                    onToggleFavorite = { viewModel.toggleFavorite(it) },
                    onAddToPlaylist = { playlistTargetTrack = it },
                    onJumpQueueIndex = { viewModel.playbackController.jumpToQueueIndex(it) },
                    onMoveQueueItem = { f, t -> viewModel.playbackController.moveQueueItem(f, t) },
                    onRemoveQueueItem = { viewModel.playbackController.removeQueueItem(it) },
                    onCrossfadeChanged = { viewModel.setCrossfadeSeconds(it) },
                    onEqualizerEnabledChanged = { viewModel.updateEqualizerEnabled(it) },
                    onEqualizerPresetSelected = { viewModel.selectEqualizerPreset(it) },
                    onEqualizerBandChanged = { idx, db -> viewModel.updateEqualizerBand(idx, db) },
                )
            }
        }

        if (showAuthSheet) {
            ModalBottomSheet(
                onDismissRequest = { showAuthSheet = false },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = WaveChordPalette.ObsidianCanvas,
            ) {
                AuthAccountSheet(
                    authVault = authVault,
                    authBanner = authBanner,
                    vaultDiagnostics = viewModel.vaultDiagnostics,
                    onSignInWithGoogle = {
                        activity?.let { viewModel.signInWithCredentialManager(it) }
                    },
                    onConnectYouTubeOAuth = onLaunchYouTubeOAuth,
                    onSwitchAccount = { viewModel.switchAccount(it) },
                    onLogoutAccount = { viewModel.logoutAccount(it) },
                    onLogoutAll = { viewModel.logoutAllAccounts() },
                    onDismissBanner = { viewModel.clearAuthBanner() },
                    onClose = { showAuthSheet = false },
                )
            }
        }

        waveChordStreamUrl?.let { url ->
            WaveChordVideoStreamDialog(
                streamUrl = url,
                idToken = waveChordStreamToken,
                onPlaybackChanged = { onlineWaveChordVideoIsPlaying = it },
                onDismiss = { viewModel.closeWaveChordStream() },
            )
        }

        playlistTargetTrack?.let { target ->
            AddToPlaylistDialog(
                track = target,
                playlists = playlists,
                onDismiss = { playlistTargetTrack = null },
                onSelectPlaylist = { pid ->
                    viewModel.addTrackToPlaylist(pid, target)
                    playlistTargetTrack = null
                },
                onCreateAndAdd = { name ->
                    viewModel.createPlaylist(name, initialTrack = target)
                    playlistTargetTrack = null
                },
            )
        }
    }
}
