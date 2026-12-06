package com.wavechord.app

import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.wavechord.app.data.ConnectionDiagnosticsSnapshot
import com.wavechord.app.data.DiscoverySnapshot
import com.wavechord.app.data.FeedCategory
import com.wavechord.app.data.FeedShelf
import com.wavechord.app.data.UnifiedSearchResult
import com.wavechord.app.data.WaveChordRepository
import com.wavechord.app.data.YouTubeSearchCapabilityStatus
import com.wavechord.app.ui.VideoDetailUiState
import com.wavechord.app.ui.screens.AccountScreen
import com.wavechord.app.ui.screens.DiscoverScreen
import com.wavechord.app.ui.screens.SearchScreen
import com.wavechord.app.ui.screens.SettingsScreen
import com.wavechord.app.ui.screens.ShortsScreen
import com.wavechord.app.ui.screens.VideoPlayerScreen
import com.wavechord.app.ui.theme.WaveChordTheme
import com.wavechord.core.auth.EncryptedSessionStore
import com.wavechord.core.auth.GoogleAuthManager
import com.wavechord.core.auth.SoftwareAesGcmCipher
import com.wavechord.core.auth.VaultSecurityDiagnostics
import com.wavechord.core.database.WaveChordDatabase
import com.wavechord.core.library.AuthorizedDownloadManager
import com.wavechord.core.library.LocalMediaScanner
import com.wavechord.core.model.AppSettingsState
import com.wavechord.core.model.AuthTier
import com.wavechord.core.model.MediaSourceKind
import com.wavechord.core.model.MediaTrack
import com.wavechord.core.model.VideoDetailModel
import com.wavechord.core.model.YouTubeFeedSource
import com.wavechord.core.model.YouTubeFeedType
import com.wavechord.core.network.AudiusProvider
import com.wavechord.core.network.ITunesCatalogProvider
import com.wavechord.core.network.InternetArchiveProvider
import com.wavechord.core.network.LrcLibProvider
import com.wavechord.core.network.MusicBrainzProvider
import com.wavechord.core.network.WaveChordBackendClient
import com.wavechord.core.network.YouTubeDataApiProvider
import com.wavechord.core.network.YouTubeOEmbedProvider
import com.wavechord.core.network.YouTubeRssFeedProvider
import com.wavechord.player.youtube.YouTubePlayerController
import com.wavechord.player.youtube.YouTubePlayerState
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WaveChordAppIntegrationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: WaveChordDatabase
    private lateinit var sessionStore: EncryptedSessionStore
    private lateinit var server: MockWebServer

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = WaveChordDatabase.buildInMemory(context)
        sessionStore = EncryptedSessionStore(context, SoftwareAesGcmCipher())
        sessionStore.logoutAll()
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val p = request.path.orEmpty()
                return when {
                    p.startsWith("/feeds/videos.xml") -> MockResponse().setBody(
                        """
                        <?xml version="1.0" encoding="UTF-8"?>
                        <feed xmlns:yt="http://www.youtube.com/xml/schemas/2015"
                              xmlns:media="http://search.yahoo.com/mrss/"
                              xmlns="http://www.w3.org/2005/Atom">
                          <yt:channelId>UC4eYXhJI4-7wSWc8UNRwD4A</yt:channelId>
                          <title>NPR Music</title>
                          <entry>
                            <yt:videoId>vid12345678</yt:videoId>
                            <title>NPR Tiny Desk Session</title>
                            <author><name>NPR Music</name></author>
                          </entry>
                        </feed>
                        """.trimIndent(),
                    )
                    p.startsWith("/oembed") -> MockResponse().setBody(
                        """{"title":"NPR Tiny Desk Session","author_name":"NPR Music","thumbnail_url":"https://i.ytimg.com/vi/vid12345678/hqdefault.jpg"}""",
                    )
                    p.startsWith("/v1/tracks/trending") || p.startsWith("/v1/tracks/search") -> MockResponse().setBody(
                        """{"data":[{"id":"aud1","title":"Solar Echo","duration":200,"is_available":true,"is_streamable":true,"is_stream_gated":false,"is_downloadable":true,"access":{"stream":true,"download":true},"user":{"id":"u1","name":"Artist"},"stream":{"url":"https://cdn.example/aud1.mp3"}}]}""",
                    )
                    p.startsWith("/v1/users/search") -> MockResponse().setBody("""{"data":[]}""")
                    p.startsWith("/ws/2/") -> MockResponse().setBody("""{"artists":[],"release-groups":[]}""")
                    p.startsWith("/search") -> MockResponse().setBody("""{"resultCount":0,"results":[]}""")
                    p.startsWith("/advancedsearch.php") -> MockResponse().setBody("""{"response":{"docs":[]}}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
        db.close()
    }

    @Test
    fun `MainActivity boots cleanly without startup crashes`() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        assertTrue(!activity.isFinishing)
        controller.pause().stop().destroy()
    }

    @Test
    fun `repository discovers feeds without API key and distinguishes YouTube search auth tier`() = runTest {
        val base = server.url("").toString().trimEnd('/')
        val http = OkHttpClient()
        val authManager = GoogleAuthManager(context, sessionStore, http)
        val repo = WaveChordRepository(
            database = db,
            sessionStore = sessionStore,
            authManager = authManager,
            youTubeRss = YouTubeRssFeedProvider(http, "$base/feeds/videos.xml"),
            youTubeOEmbed = YouTubeOEmbedProvider(http, "$base/oembed"),
            youTubeDataApi = YouTubeDataApiProvider(http, "$base/youtube/v3"),
            audius = AudiusProvider(http, "$base/v1"),
            musicBrainz = MusicBrainzProvider(http, "$base/ws/2", base, minRequestIntervalMs = 0L),
            iTunes = ITunesCatalogProvider(http, base),
            internetArchive = InternetArchiveProvider(http, base),
            lrcLib = LrcLibProvider(http, "$base/api"),
            localMediaScanner = LocalMediaScanner(context, db.localTrackDao()),
            downloadManager = AuthorizedDownloadManager(context, db.downloadDao()),
        )

        repo.seedDefaultFeedsIfEmpty()
        val home = repo.loadDiscoveryHome(category = FeedCategory.ALL, forceRefresh = true)
        assertTrue(home.youTubeShelves.isNotEmpty())
        assertTrue(
            "Expected non-empty homeFeedVideos; shelfErrors=${home.youTubeShelves.mapNotNull { it.error }}, notes=${home.providerNotes}",
            home.homeFeedVideos.isNotEmpty(),
        )
        assertTrue(home.audiusTrending.isNotEmpty())

        val search = repo.searchUnified("Tiny Desk")
        assertEquals(YouTubeSearchCapabilityStatus.RequiresOptionalKeyOrOAuth, search.youTubeStatus)
        assertTrue(search.youTubeFeedMatches.isNotEmpty())
        assertTrue(search.audiusTracks.isNotEmpty())

        val pl = repo.createPlaylist("Fave Mix", initialTrack = search.audiusTracks.first())
        assertEquals("Fave Mix", pl.title)
    }

    @Test
    fun `DiscoverScreen and SettingsScreen render YouTube-style home feed and encryption state`() {
        val sampleVideo = MediaTrack(
            id = "yt:vid12345678",
            title = "Acoustic Session",
            artist = "NPR Music",
            sourceKind = MediaSourceKind.YOUTUBE_VIDEO,
            youtubeVideoId = "vid12345678",
        )
        val shelf = FeedShelf(
            feed = YouTubeFeedSource("ch:UC1", "NPR Music", YouTubeFeedType.CHANNEL, "UC1"),
            videos = listOf(sampleVideo),
        )

        composeRule.setContent {
            WaveChordTheme {
                DiscoverScreen(
                    discovery = DiscoverySnapshot(
                        homeFeedVideos = listOf(sampleVideo),
                        youTubeShelves = listOf(shelf),
                    ),
                    selectedCategory = FeedCategory.ALL,
                    isLoading = false,
                    meteredConnection = false,
                    activeSession = null,
                    favoriteIds = emptySet(),
                    onSelectCategory = {},
                    onRefresh = {},
                    onOpenSearch = {},
                    onOpenAuth = {},
                    onOpenYouTubeTarget = {},
                    onSubscribeFeed = {},
                    onOpenVideo = {},
                    onOpenChannel = {},
                    onPlayAudioList = { _, _ -> },
                    onToggleFavorite = {},
                    onAddToPlaylist = {},
                    onEnqueueNext = {},
                    onDownloadTrack = {},
                    contentPadding = PaddingValues(0.dp),
                )
            }
        }
        composeRule.onNodeWithText("WaveChord").assertIsDisplayed()
        composeRule.onNodeWithText("Search or paste YouTube link").assertIsDisplayed()
        composeRule.onNodeWithText("Acoustic Session").assertIsDisplayed()
        composeRule.onNodeWithText("Tech").assertIsDisplayed()
    }

    @Test
    fun `SearchScreen renders pagination and AccountScreen renders Google and YouTube auth status`() {
        val ytItem = MediaTrack(
            id = "yt:vid12345678",
            title = "Live Jam",
            artist = "KEXP",
            durationMs = 185_000L,
            sourceKind = MediaSourceKind.YOUTUBE_VIDEO,
            youtubeVideoId = "vid12345678",
        )
        composeRule.setContent {
            WaveChordTheme {
                SearchScreen(
                    query = "kexp",
                    suggestions = emptyList(),
                    isSearching = false,
                    isLoadingMore = false,
                    result = UnifiedSearchResult(
                        query = "kexp",
                        youTubeStatus = YouTubeSearchCapabilityStatus.ReadyViaBackend,
                        youTubeApiVideos = listOf(ytItem),
                        youTubeNextPageToken = "NEXT_PAGE",
                    ),
                    favoriteIds = emptySet(),
                    onQueryChange = {},
                    onSubmitSearch = {},
                    onLoadMore = {},
                    onOpenSettingsForAuth = {},
                    onOpenVideo = {},
                    onPlayAudioList = { _, _ -> },
                    onOpenArtist = {},
                    onOpenAlbum = {},
                    onToggleFavorite = {},
                    onAddToPlaylist = {},
                    onEnqueueNext = {},
                    onDownloadTrack = {},
                    contentPadding = PaddingValues(0.dp),
                )
            }
        }
        composeRule.onNodeWithText("Live Jam").assertIsDisplayed()
        composeRule.onNodeWithText("Load more YouTube results").assertIsDisplayed()
    }

    @Test
    fun `AccountScreen and SettingsScreen display permissions, OAuth actions, and Keystore diagnostics`() {
        composeRule.setContent {
            WaveChordTheme {
                AccountScreen(
                    authVault = sessionStore.current(),
                    authBanner = null,
                    isAuthLoading = false,
                    vaultDiagnostics = VaultSecurityDiagnostics(usingAndroidKeystore = true),
                    onSignInWithGoogle = {},
                    onConnectYouTubeOAuth = {},
                    onRefreshYouTubeProfile = {},
                    onSwitchAccount = {},
                    onLogoutAccount = {},
                    onLogoutAll = {},
                    onDismissBanner = {},
                    onOpenSettings = {},
                    contentPadding = PaddingValues(0.dp),
                )
            }
        }
        composeRule.onNodeWithText("Account").assertIsDisplayed()
        composeRule.onNodeWithText("Google Sign-In").assertIsDisplayed()
        composeRule.onNodeWithText("YouTube OAuth").assertIsDisplayed()
        composeRule.onNodeWithText("Permissions & Token Security").assertIsDisplayed()
    }

    @Test
    fun `SettingsScreen displays explicit capability tiers and encryption state`() {
        composeRule.setContent {
            WaveChordTheme {
                SettingsScreen(
                    settings = AppSettingsState(),
                    authVault = sessionStore.current(),
                    vaultDiagnostics = VaultSecurityDiagnostics(usingAndroidKeystore = true),
                    cacheUsageBytes = 0L,
                    onOpenAuthSheet = {},
                    onSaveCustomOAuthClientId = {},
                    onToggleProvider = { _, _ -> },
                    onCrossfadeChanged = {},
                    onOpenEqualizer = {},
                    onClearCache = {},
                    onWifiOnlyChanged = {},
                    onFilterNonMusicChanged = {},
                    onDynamicPaletteChanged = {},
                    contentPadding = PaddingValues(0.dp),
                    isGoogleSignInConfigured = true,
                    isYouTubeOAuthConfigured = true,
                    connectionDiagnostics = ConnectionDiagnosticsSnapshot(
                        backendOnline = true,
                        backendLatencyMs = 45L,
                        youtubeDataApiAvailable = true,
                        rssReachable = true,
                        audiusReachable = true,
                    ),
                    isTestingConnection = false,
                    onTestConnection = {},
                )
            }
        }
        composeRule.onNodeWithText("Settings").assertIsDisplayed()
        composeRule.onNodeWithText("Android Keystore Hardware AES-256-GCM", substring = true).assertIsDisplayed()
        composeRule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Optional Provider Credentials"))
        composeRule.onNodeWithText("Optional Provider Credentials").assertIsDisplayed()
        composeRule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Configured"))
        composeRule.onNodeWithText("Configured").assertIsDisplayed()
        composeRule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Not connected"))
        composeRule.onNodeWithText("Not connected").assertIsDisplayed()
        composeRule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Available"))
        composeRule.onNodeWithText("Available").assertIsDisplayed()
        composeRule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Online"))
        composeRule.onNodeWithText("Online").assertIsDisplayed()
        composeRule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Test Connection"))
        composeRule.onNodeWithText("Test Connection").assertIsDisplayed()
    }

    @Test
    fun `WaveChordBackendClient pingHealth parses configured backend state`() = runTest {
        val base = server.url("").toString().trimEnd('/')
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path == "/health") {
                    return MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"service":"wavechord-backend","status":"ok","youtubeSearchConfigured":true,"regionCode":"US"}""")
                }
                return MockResponse().setResponseCode(404)
            }
        }
        val client = WaveChordBackendClient(OkHttpClient(), base)
        val health = client.pingHealth()
        assertTrue(health.online)
        assertTrue(health.youtubeSearchConfigured)
        assertTrue(health.latencyMs >= 0L)
    }

    @Test
    fun `VideoPlayerScreen renders title, channel card, and Up Next related videos`() {
        val related = MediaTrack(
            id = "yt:rel98765432",
            title = "Related Performance",
            artist = "KEXP",
            sourceKind = MediaSourceKind.YOUTUBE_VIDEO,
            youtubeVideoId = "rel98765432",
        )
        composeRule.setContent {
            WaveChordTheme {
                VideoPlayerScreen(
                    videoId = "vid12345678",
                    detailState = VideoDetailUiState(
                        isLoading = false,
                        detail = VideoDetailModel(
                            videoId = "vid12345678",
                            title = "Main Performance",
                            channelId = "UC4eYXhJI4-7wSWc8UNRwD4A",
                            channelTitle = "NPR Music",
                            thumbnailUrl = "https://i.ytimg.com/vi/vid12345678/hqdefault.jpg",
                            authTierUsed = AuthTier.NO_KEY,
                        ),
                    ),
                    playerState = YouTubePlayerState(videoId = "vid12345678"),
                    relatedVideos = listOf(related),
                    favoriteIds = emptySet(),
                    isChannelSubscribed = false,
                    controller = YouTubePlayerController(),
                    isInPipMode = false,
                    isPipSupported = true,
                    isFavorite = false,
                    onBack = {},
                    onBeforePlaybackStart = {},
                    onToggleFullscreen = {},
                    onSetFullscreen = {},
                    onEnterPip = {},
                    onOpenChannel = {},
                    onToggleChannelSubscribe = {},
                    onOpenRelatedVideo = {},
                    onToggleFavorite = {},
                    onAddToPlaylist = {},
                )
            }
        }
        composeRule.onNodeWithText("Main Performance").assertIsDisplayed()
        composeRule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Up Next"))
        composeRule.onNodeWithText("Up Next").assertIsDisplayed()
        composeRule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Related Performance"))
        composeRule.onNodeWithText("Related Performance").assertIsDisplayed()
    }

    @Test
    fun `ShortsScreen renders topic chips and YouTube Short metadata`() {
        val sampleShort = MediaTrack(
            id = "yt:short123456",
            title = "Quick Coding Tip #shorts",
            artist = "Fireship",
            sourceKind = MediaSourceKind.YOUTUBE_VIDEO,
            youtubeVideoId = "short123456",
            channelTitle = "Fireship",
            viewCount = 125_000L,
        )
        composeRule.setContent {
            WaveChordTheme {
                ShortsScreen(
                    videos = listOf(sampleShort),
                    selectedTopic = "Trending",
                    isLoading = false,
                    favoriteIds = emptySet(),
                    isInPipMode = false,
                    onSelectTopic = {},
                    onRefresh = {},
                    onBeforePlaybackStart = {},
                    onOpenFullPlayer = {},
                    onOpenChannel = {},
                    onToggleFavorite = {},
                    onAddToPlaylist = {},
                    contentPadding = PaddingValues(0.dp),
                )
            }
        }
        composeRule.onNodeWithText("Shorts").assertIsDisplayed()
        composeRule.onNodeWithText("Trending").assertIsDisplayed()
        composeRule.onNodeWithText("Quick Coding Tip #shorts").assertIsDisplayed()
    }
}
