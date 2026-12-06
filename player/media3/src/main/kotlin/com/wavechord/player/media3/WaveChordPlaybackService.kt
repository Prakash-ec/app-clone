package com.wavechord.player.media3

import android.content.Context
import android.media.AudioManager
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.wavechord.core.database.WaveChordDatabase
import com.wavechord.core.model.EqualizerState
import com.wavechord.core.model.MediaSourceKind
import com.wavechord.core.model.MediaTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

@OptIn(UnstableApi::class)
class WaveChordPlaybackService : MediaLibraryService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var database: WaveChordDatabase
    private lateinit var audioCacheManager: AudioCacheManager
    private lateinit var equalizerProcessorA: WaveChordEqualizerProcessor
    private lateinit var equalizerProcessorB: WaveChordEqualizerProcessor
    private lateinit var playerA: ExoPlayer
    private lateinit var playerB: ExoPlayer
    private lateinit var facade: SessionPlayerFacade
    private lateinit var crossfadeEngine: CrossfadeEngine
    private var mediaLibrarySession: MediaLibrarySession? = null

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override fun onCreate() {
        super.onCreate()
        database = WaveChordDatabase.buildPersistent(this)
        audioCacheManager = AudioCacheManager(this)
        equalizerProcessorA = WaveChordEqualizerProcessor()
        equalizerProcessorB = WaveChordEqualizerProcessor()

        val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val sharedSessionId = audioManager?.generateAudioSessionId() ?: C.AUDIO_SESSION_ID_UNSET

        playerA = buildDeck(equalizerProcessorA, sharedSessionId)
        playerB = buildDeck(equalizerProcessorB, sharedSessionId)

        facade = SessionPlayerFacade(playerA)
        crossfadeEngine = CrossfadeEngine(playerA, playerB, facade, serviceScope).apply {
            startMonitoring()
        }

        // Cancel crossfade gracefully if the user manually triggers skip/pause/seek
        facade.addListener(object : Player.Listener {
            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK ||
                    reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT
                ) {
                    crossfadeEngine.cancelTransition()
                }
            }
        })

        mediaLibrarySession = MediaLibrarySession.Builder(this, facade, LibraryCallback())
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        mediaLibrarySession

    override fun onDestroy() {
        crossfadeEngine.release()
        mediaLibrarySession?.release()
        mediaLibrarySession = null
        facade.release()
        playerA.release()
        playerB.release()
        audioCacheManager.release()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun buildDeck(eq: WaveChordEqualizerProcessor, sessionId: Int): ExoPlayer {
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf<AudioProcessor>(eq))
                    .setEnableFloatOutput(false)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
            }
        }
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        return ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(audioCacheManager.playbackDataSourceFactory()))
            .setAudioAttributes(attrs, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .apply {
                if (sessionId != C.AUDIO_SESSION_ID_UNSET) {
                    audioSessionId = sessionId
                }
            }
    }

    private inner class LibraryCallback : MediaLibrarySession.Callback {

        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val isOwnOrTrusted = controller.packageName == packageName ||
                controller.isTrusted ||
                session.isAutomotiveController(controller) ||
                session.isAutoCompanionController(controller)
            if (!isOwnOrTrusted) {
                return MediaSession.ConnectionResult.reject()
            }
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
                .buildUpon()
                .add(SessionCommand(CMD_SET_CROSSFADE, Bundle.EMPTY))
                .add(SessionCommand(CMD_SET_EQUALIZER, Bundle.EMPTY))
                .add(SessionCommand(CMD_CLEAR_CACHE, Bundle.EMPTY))
                .add(SessionCommand(CMD_GET_CACHE_BYTES, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(commands)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            return when (customCommand.customAction) {
                CMD_SET_CROSSFADE -> {
                    val sec = args.getInt(EXTRA_CROSSFADE_SECONDS, 4)
                    crossfadeEngine.crossfadeDurationMs = sec * 1000L
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                CMD_SET_EQUALIZER -> {
                    val eqJson = args.getString(EXTRA_EQ_JSON)
                    if (!eqJson.isNullOrBlank()) {
                        runCatching { json.decodeFromString<EqualizerState>(eqJson) }.getOrNull()?.let { eq ->
                            equalizerProcessorA.updateState(eq)
                            equalizerProcessorB.updateState(eq)
                        }
                    }
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                CMD_CLEAR_CACHE -> {
                    serviceScope.launch(Dispatchers.IO) {
                        audioCacheManager.clearCache()
                    }
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                CMD_GET_CACHE_BYTES -> {
                    val out = Bundle().apply {
                        putLong(EXTRA_CACHE_BYTES, audioCacheManager.cacheUsageBytes())
                    }
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS, out))
                }
                else -> super.onCustomCommand(session, controller, customCommand, args)
            }
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val root = MediaItem.Builder()
                .setMediaId(ROOT_ID)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle("WaveChord Library")
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                        .build(),
                )
                .build()
            return Futures.immediateFuture(LibraryResult.ofItem(root, params))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
            serviceScope.future(Dispatchers.IO) {
                val items = when (parentId) {
                    ROOT_ID -> listOf(
                        browsableNode(NODE_LOCAL, "Local Music"),
                        browsableNode(NODE_FAVORITES, "Favorites"),
                        browsableNode(NODE_DOWNLOADS, "Authorized Offline"),
                    )
                    NODE_LOCAL -> database.localTrackDao().search("").take(50).map { entity ->
                        MediaTrack(
                            id = entity.id,
                            title = entity.title,
                            artist = entity.artist,
                            album = entity.album,
                            durationMs = entity.durationMs,
                            artworkUrl = entity.artworkUri,
                            sourceKind = MediaSourceKind.LOCAL_FILE,
                            streamUrl = entity.localUri,
                            localUri = entity.localUri,
                        ).toMedia3Item()
                    }
                    NODE_FAVORITES -> emptyList()
                    NODE_DOWNLOADS -> emptyList()
                    else -> emptyList()
                }
                LibraryResult.ofItemList(ImmutableList.copyOf(items), params)
            }
    }

    private fun browsableNode(id: String, title: String): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .build(),
            )
            .build()

    companion object {
        const val ROOT_ID = "wc_root"
        const val NODE_LOCAL = "wc_local"
        const val NODE_FAVORITES = "wc_favorites"
        const val NODE_DOWNLOADS = "wc_downloads"

        const val CMD_SET_CROSSFADE = "com.wavechord.CMD_SET_CROSSFADE"
        const val CMD_SET_EQUALIZER = "com.wavechord.CMD_SET_EQUALIZER"
        const val CMD_CLEAR_CACHE = "com.wavechord.CMD_CLEAR_CACHE"
        const val CMD_GET_CACHE_BYTES = "com.wavechord.CMD_GET_CACHE_BYTES"

        const val EXTRA_CROSSFADE_SECONDS = "crossfade_seconds"
        const val EXTRA_EQ_JSON = "eq_json"
        const val EXTRA_CACHE_BYTES = "cache_bytes"
    }
}

fun MediaTrack.toMedia3Item(): MediaItem {
    val uriStr = localUri ?: streamUrl ?: ""
    val extras = Bundle().apply {
        putString("sourceKind", sourceKind.name)
        putBoolean("isPreviewOnly", isPreviewOnly)
        putString("licenseLabel", licenseLabel)
    }
    return MediaItem.Builder()
        .setMediaId(id)
        .setUri(uriStr)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album)
                .setArtworkUri(artworkUrl?.let { android.net.Uri.parse(it) })
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .setExtras(extras)
                .build(),
        )
        .build()
}
