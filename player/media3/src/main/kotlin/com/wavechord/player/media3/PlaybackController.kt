package com.wavechord.player.media3

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.wavechord.core.model.EqualizerState
import com.wavechord.core.model.MediaSourceKind
import com.wavechord.core.model.MediaTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class MusicPlaybackUiState(
    val currentTrack: MediaTrack? = null,
    val queue: List<MediaTrack> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val crossfadeSeconds: Int = 4,
    val equalizer: EqualizerState = EqualizerState(),
    val cacheUsageBytes: Long = 0L,
    val policyNotice: String? = null,
    val playbackError: String? = null,
)

class PlaybackController(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    private val _state = MutableStateFlow(MusicPlaybackUiState())
    val state: StateFlow<MusicPlaybackUiState> = _state.asStateFlow()

    private var browserFuture: ListenableFuture<MediaBrowser>? = null
    private var browser: MediaBrowser? = null
    private var positionTicker: Job? = null
    private var currentQueueTracks: List<MediaTrack> = emptyList()

    suspend fun ensureConnected(): MediaBrowser? {
        browser?.let { return it }
        return runCatching {
            val token = SessionToken(
                context,
                ComponentName(context, WaveChordPlaybackService::class.java),
            )
            val future = MediaBrowser.Builder(context, token).buildAsync()
            browserFuture = future
            val connected = future.await()
            browser = connected
            attachListener(connected)
            sendEqualizerCommand(_state.value.equalizer)
            sendCrossfadeCommand(_state.value.crossfadeSeconds)
            refreshCacheUsage()
            connected
        }.onFailure { err ->
            _state.update { it.copy(playbackError = "Playback service unavailable: ${err.message}") }
        }.getOrNull()
    }

    suspend fun playTracks(tracks: List<MediaTrack>, startIndex: Int = 0): Boolean {
        val playable = tracks.filter { !it.isYouTube && !(it.localUri ?: it.streamUrl).isNullOrBlank() }
        if (playable.isEmpty()) {
            _state.update {
                it.copy(policyNotice = "No playable audio stream URL available for selection.")
            }
            return false
        }
        val clickedTrack = tracks.getOrNull(startIndex)
        val resolvedStart = if (clickedTrack != null) {
            playable.indexOfFirst { it.id == clickedTrack.id }.coerceAtLeast(0)
        } else {
            0
        }
        val startTrack = playable[resolvedStart]
        val notice = if (!startTrack.canBackgroundPlay) {
            "Playing ${startTrack.sourceKind.displayLabel} (foreground preview only — pauses if backgrounded)."
        } else {
            null
        }

        val conn = ensureConnected() ?: return false
        currentQueueTracks = playable
        val mediaItems = playable.map { it.toMedia3Item() }
        conn.setMediaItems(mediaItems, resolvedStart, 0L)
        conn.prepare()
        conn.play()

        _state.update {
            it.copy(
                queue = playable,
                currentIndex = resolvedStart,
                currentTrack = startTrack,
                policyNotice = notice,
                playbackError = null,
            )
        }
        startPositionTicker()
        return true
    }

    suspend fun enqueueNext(track: MediaTrack) {
        if (track.isYouTube || (track.localUri ?: track.streamUrl).isNullOrBlank()) return
        val conn = ensureConnected() ?: return
        if (currentQueueTracks.isEmpty()) {
            playTracks(listOf(track), 0)
            return
        }
        val insertIndex = (conn.currentMediaItemIndex + 1).coerceAtMost(currentQueueTracks.size)
        val mutable = currentQueueTracks.toMutableList()
        mutable.add(insertIndex, track)
        currentQueueTracks = mutable
        conn.addMediaItem(insertIndex, track.toMedia3Item())
        _state.update { it.copy(queue = mutable) }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val conn = browser ?: return
        if (fromIndex !in currentQueueTracks.indices || toIndex !in currentQueueTracks.indices) return
        val mutable = currentQueueTracks.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        currentQueueTracks = mutable
        conn.moveMediaItem(fromIndex, toIndex)
        _state.update { it.copy(queue = mutable, currentIndex = conn.currentMediaItemIndex) }
    }

    fun removeQueueItem(index: Int) {
        val conn = browser ?: return
        if (index !in currentQueueTracks.indices) return
        val mutable = currentQueueTracks.toMutableList()
        mutable.removeAt(index)
        currentQueueTracks = mutable
        conn.removeMediaItem(index)
        _state.update {
            it.copy(
                queue = mutable,
                currentIndex = conn.currentMediaItemIndex,
                currentTrack = mutable.getOrNull(conn.currentMediaItemIndex),
            )
        }
    }

    fun jumpToQueueIndex(index: Int) {
        val conn = browser ?: return
        if (index !in currentQueueTracks.indices) return
        conn.seekToDefaultPosition(index)
        conn.play()
    }

    fun togglePlayPause() {
        val conn = browser ?: return
        if (conn.isPlaying) conn.pause() else conn.play()
    }

    fun pauseIfActive() {
        browser?.let { if (it.isPlaying) it.pause() }
    }

    fun pauseIfPreviewOnlyOnBackground() {
        val current = _state.value.currentTrack ?: return
        if (!current.canBackgroundPlay) {
            pauseIfActive()
        }
    }

    fun seekTo(positionMs: Long) {
        browser?.seekTo(positionMs.coerceAtLeast(0L))
        _state.update { it.copy(positionMs = positionMs.coerceAtLeast(0L)) }
    }

    fun skipNext() {
        browser?.seekToNextMediaItem()
    }

    fun skipPrevious() {
        browser?.seekToPreviousMediaItem()
    }

    fun toggleShuffle() {
        val conn = browser ?: return
        val next = !conn.shuffleModeEnabled
        conn.shuffleModeEnabled = next
        _state.update { it.copy(shuffleEnabled = next) }
    }

    fun cycleRepeatMode() {
        val conn = browser ?: return
        val next = when (conn.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        conn.repeatMode = next
        _state.update { it.copy(repeatMode = next) }
    }

    fun setCrossfadeSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(0, 12)
        _state.update { it.copy(crossfadeSeconds = clamped) }
        sendCrossfadeCommand(clamped)
    }

    fun updateEqualizer(eq: EqualizerState) {
        _state.update { it.copy(equalizer = eq) }
        sendEqualizerCommand(eq)
    }

    fun clearAudioCache() {
        val conn = browser ?: return
        conn.sendCustomCommand(
            SessionCommand(WaveChordPlaybackService.CMD_CLEAR_CACHE, Bundle.EMPTY),
            Bundle.EMPTY,
        )
        _state.update { it.copy(cacheUsageBytes = 0L) }
    }

    fun refreshCacheUsage() {
        val conn = browser ?: return
        scope.launch {
            runCatching {
                val res = conn.sendCustomCommand(
                    SessionCommand(WaveChordPlaybackService.CMD_GET_CACHE_BYTES, Bundle.EMPTY),
                    Bundle.EMPTY,
                ).await()
                val bytes = res.extras.getLong(WaveChordPlaybackService.EXTRA_CACHE_BYTES, 0L)
                _state.update { it.copy(cacheUsageBytes = bytes) }
            }
        }
    }

    fun clearPolicyNotice() {
        _state.update { it.copy(policyNotice = null) }
    }

    private fun sendCrossfadeCommand(seconds: Int) {
        val conn = browser ?: return
        val args = Bundle().apply {
            putInt(WaveChordPlaybackService.EXTRA_CROSSFADE_SECONDS, seconds)
        }
        conn.sendCustomCommand(
            SessionCommand(WaveChordPlaybackService.CMD_SET_CROSSFADE, Bundle.EMPTY),
            args,
        )
    }

    private fun sendEqualizerCommand(eq: EqualizerState) {
        val conn = browser ?: return
        val args = Bundle().apply {
            putString(WaveChordPlaybackService.EXTRA_EQ_JSON, json.encodeToString(eq))
        }
        conn.sendCustomCommand(
            SessionCommand(WaveChordPlaybackService.CMD_SET_EQUALIZER, Bundle.EMPTY),
            args,
        )
    }

    private fun attachListener(player: MediaBrowser) {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                syncFromPlayer(player)
                if (isPlaying) startPositionTicker()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                syncFromPlayer(player)
                refreshCacheUsage()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                syncFromPlayer(player)
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                _state.update { it.copy(playbackError = error.message ?: "Media3 playback error") }
            }
        })
    }

    private fun syncFromPlayer(player: MediaBrowser) {
        val idx = player.currentMediaItemIndex
        val track = currentQueueTracks.getOrNull(idx)
        _state.update {
            it.copy(
                currentIndex = idx,
                currentTrack = track,
                isPlaying = player.isPlaying,
                positionMs = player.currentPosition.coerceAtLeast(0L),
                durationMs = player.duration.takeIf { d -> d > 0L } ?: (track?.durationMs ?: 0L),
                shuffleEnabled = player.shuffleModeEnabled,
                repeatMode = player.repeatMode,
            )
        }
    }

    private fun startPositionTicker() {
        if (positionTicker?.isActive == true) return
        positionTicker = scope.launch {
            while (isActive) {
                val p = browser
                if (p != null && p.isPlaying) {
                    _state.update {
                        it.copy(
                            positionMs = p.currentPosition.coerceAtLeast(0L),
                            durationMs = p.duration.takeIf { d -> d > 0L } ?: it.durationMs,
                        )
                    }
                }
                delay(250L)
            }
        }
    }

    fun release() {
        positionTicker?.cancel()
        browserFuture?.let { MediaBrowser.releaseFuture(it) }
        browser = null
    }
}
