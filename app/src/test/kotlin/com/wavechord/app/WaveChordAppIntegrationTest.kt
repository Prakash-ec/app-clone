package com.wavechord.app

import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.wavechord.app.data.DiscoverySnapshot
import com.wavechord.app.data.FeedShelf
import com.wavechord.app.data.WaveChordRepository
import com.wavechord.app.data.YouTubeSearchCapabilityStatus
import com.wavechord.app.ui.screens.DiscoverScreen
import com.wavechord.app.ui.screens.SettingsScreen
import com.wavechord.app.ui.theme.WaveChordTheme
import com.wavechord.core.auth.EncryptedSessionStore
import com.wavechord.core.auth.GoogleAuthManager
import com.wavechord.core.auth.SoftwareAesGcmCipher
import com.wavechord.core.auth.VaultSecurityDiagnostics
import com.wavechord.core.database.WaveChordDatabase
import com.wavechord.core.library.AuthorizedDownloadManager
import com.wavechord.core.library.LocalMediaScanner
import com.wavechord.core.model.AppSettingsState
import com.wavechord.core.model.MediaSourceKind
import com.wavechord.core.model.MediaTrack
import com.wavechord.core.model.YouTubeFeedSource
import com.wavechord.core.model.YouTubeFeedType
import com.wavechord.core.network.AudiusProvider
import com.wavechord.core.network.ITunesCatalogProvider
import com.wavechord.core.network.InternetArchiveProvider
import com.wavechord.core.network.LrcLibProvider
import com.wavechord.core.network.MusicBrainzProvider
import com.wavechord.core.network.YouTubeDataApiProvider
import com.wavechord.core.network.YouTubeOEmbedProvider
import com.wavechord.core.network.YouTubeRssFeedProvider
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
        val home = repo.loadDiscoveryHome(forceRefresh = true)
        assertTrue(home.youTubeShelves.isNotEmpty())
        assertTrue(home.audiusTrending.isNotEmpty())

        val search = repo.searchUnified("Tiny Desk")
        assertEquals(YouTubeSearchCapabilityStatus.RequiresOptionalKeyOrOAuth, search.youTubeStatus)
        assertTrue(search.youTubeFeedMatches.isNotEmpty())
        assertTrue(search.audiusTracks.isNotEmpty())

        val pl = repo.createPlaylist("Fave Mix", initialTrack = search.audiusTracks.first())
        assertEquals("Fave Mix", pl.title)
    }

    @Test
    fun `DiscoverScreen and SettingsScreen render API-key-free badges and providers`() {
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
                    discovery = DiscoverySnapshot(youTubeShelves = listOf(shelf)),
                    isLoading = false,
                    meteredConnection = false,
                    activeSession = null,
                    favoriteIds = emptySet(),
                    onRefresh = {},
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
        composeRule.onNodeWithText("No API Key").assertIsDisplayed()
        composeRule.onNodeWithText("Acoustic Session").assertIsDisplayed()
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
                    onSaveCredentials = { _, _ -> },
                    onToggleProvider = { _, _ -> },
                    onCrossfadeChanged = {},
                    onOpenEqualizer = {},
                    onClearCache = {},
                    onWifiOnlyChanged = {},
                    onFilterNonMusicChanged = {},
                    onDynamicPaletteChanged = {},
                    contentPadding = PaddingValues(0.dp),
                )
            }
        }
        composeRule.onNodeWithText("Settings").assertIsDisplayed()
        composeRule.onNodeWithText("Android Keystore Hardware AES-256-GCM", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Optional Provider Credentials").assertIsDisplayed()
    }
}
