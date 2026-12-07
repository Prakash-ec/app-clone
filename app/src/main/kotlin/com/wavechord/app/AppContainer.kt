package com.wavechord.app

import android.content.Context
import com.wavechord.app.data.WaveChordRepository
import com.wavechord.core.auth.EncryptedSessionStore
import com.wavechord.core.auth.GoogleAuthManager
import com.wavechord.core.database.WaveChordDatabase
import com.wavechord.core.library.AuthorizedDownloadManager
import com.wavechord.core.library.LocalMediaScanner
import com.wavechord.core.network.AudiusProvider
import com.wavechord.core.network.ITunesCatalogProvider
import com.wavechord.core.network.InternetArchiveProvider
import com.wavechord.core.network.LrcLibProvider
import com.wavechord.core.network.MusicBrainzProvider
import com.wavechord.core.network.NetworkMonitor
import com.wavechord.core.network.WaveChordBackendClient
import com.wavechord.core.network.WaveChordMediaClient
import com.wavechord.core.network.WaveChordHttp
import com.wavechord.core.network.YouTubeDataApiProvider
import com.wavechord.core.network.YouTubeOEmbedProvider
import com.wavechord.core.network.YouTubeRssFeedProvider
import com.wavechord.player.media3.PlaybackController
import com.wavechord.player.video.VideoDownloadRepository
import com.wavechord.player.video.VideoDownloadEngine
import com.wavechord.player.youtube.YouTubePlayerController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val httpClient = WaveChordHttp.createClient(appContext)
    val networkMonitor = NetworkMonitor(appContext)
    val database = WaveChordDatabase.buildPersistent(appContext)

    val sessionStore = EncryptedSessionStore(appContext, deferLoad = true)
    val authManager = GoogleAuthManager(
        context = appContext,
        sessionStore = sessionStore,
        httpClient = httpClient,
        defaultServerClientId = BuildConfig.GOOGLE_SERVER_CLIENT_ID,
        defaultOAuthAndroidClientId = BuildConfig.GOOGLE_OAUTH_ANDROID_CLIENT_ID,
    )

    val youTubeRssProvider = YouTubeRssFeedProvider(httpClient)
    val youTubeOEmbedProvider = YouTubeOEmbedProvider(httpClient)
    val youTubeDataApiProvider = YouTubeDataApiProvider(httpClient)
    val backendClient = WaveChordBackendClient(httpClient, BuildConfig.BACKEND_BASE_URL)
    val mediaClient = WaveChordMediaClient(httpClient, BuildConfig.BACKEND_BASE_URL)
    val audiusProvider = AudiusProvider(httpClient)
    val musicBrainzProvider = MusicBrainzProvider(httpClient)
    val iTunesProvider = ITunesCatalogProvider(httpClient)
    val internetArchiveProvider = InternetArchiveProvider(httpClient)
    val lrcLibProvider = LrcLibProvider(httpClient)

    val localMediaScanner = LocalMediaScanner(appContext, database.localTrackDao())
    val downloadManager = AuthorizedDownloadManager(appContext, database.downloadDao())

    val youTubePlayerController = YouTubePlayerController()
    val playbackController = PlaybackController(appContext)
    val videoDownloadRepository = VideoDownloadRepository(appContext, database.offlineVideoDao())

    val repository = WaveChordRepository(
        database = database,
        sessionStore = sessionStore,
        authManager = authManager,
        youTubeRss = youTubeRssProvider,
        youTubeOEmbed = youTubeOEmbedProvider,
        youTubeDataApi = youTubeDataApiProvider,
        backendClient = backendClient,
        audius = audiusProvider,
        musicBrainz = musicBrainzProvider,
        iTunes = iTunesProvider,
        internetArchive = internetArchiveProvider,
        lrcLib = lrcLibProvider,
        localMediaScanner = localMediaScanner,
        downloadManager = downloadManager,
    )

    fun onAppCreated() {
        scope.launch {
            networkMonitor.start()
            sessionStore.ensureLoadedFromDisk()
            sessionStore.recoverPendingTransitionOnStartup()
            VideoDownloadEngine.configureAuthorization(BuildConfig.BACKEND_BASE_URL, sessionStore.activeSession()?.idToken)
        }
    }
}
