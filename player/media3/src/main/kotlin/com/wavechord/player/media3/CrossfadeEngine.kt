package com.wavechord.player.media3

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.wavechord.core.model.CrossfadeMath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Dual-ExoPlayer equal-power crossfade controller.
 * Keeps one deck active via [SessionPlayerFacade] and pre-arms the standby deck on the
 * incoming track so both tracks overlap cleanly using cos/sin equal-power curves.
 */
@OptIn(UnstableApi::class)
internal class CrossfadeEngine(
    private val playerA: ExoPlayer,
    private val playerB: ExoPlayer,
    private val facade: SessionPlayerFacade,
    private val scope: CoroutineScope,
) {
    @Volatile
    var crossfadeDurationMs: Long = 4_000L
        set(value) {
            field = value.coerceIn(0L, 12_000L)
        }

    private var monitorJob: Job? = null
    private var fadeJob: Job? = null
    private var isTransitioning = false

    fun startMonitoring() {
        if (monitorJob?.isActive == true) return
        monitorJob = scope.launch {
            while (isActive) {
                delay(150L)
                maybeStartTransition()
            }
        }
    }

    fun cancelTransition() {
        fadeJob?.cancel()
        fadeJob = null
        if (isTransitioning) {
            isTransitioning = false
            val active = facade.activeDelegate() as? ExoPlayer ?: playerA
            val standby = otherDeck(active)
            active.volume = 1f
            standby.pause()
            standby.stop()
            standby.clearMediaItems()
            standby.volume = 1f
        }
    }

    fun release() {
        monitorJob?.cancel()
        fadeJob?.cancel()
    }

    private fun maybeStartTransition() {
        val fadeMs = crossfadeDurationMs
        if (fadeMs <= 0L || isTransitioning) return

        val active = facade.activeDelegate() as? ExoPlayer ?: return
        if (!active.isPlaying || active.repeatMode == Player.REPEAT_MODE_ONE) return

        val duration = active.duration
        val pos = active.currentPosition
        if (duration == C.TIME_UNSET || duration <= fadeMs + 2_000L) return

        val remaining = duration - pos
        if (remaining !in 400L..fadeMs) return

        val nextIdx = active.nextMediaItemIndex
        if (nextIdx == C.INDEX_UNSET || nextIdx >= active.mediaItemCount) return

        val queue = buildList {
            for (i in 0 until active.mediaItemCount) {
                add(active.getMediaItemAt(i))
            }
        }
        val repeatMode = active.repeatMode
        val shuffleEnabled = active.shuffleModeEnabled
        val playbackParams = active.playbackParameters
        val standby = otherDeck(active)

        isTransitioning = true
        standby.repeatMode = repeatMode
        standby.shuffleModeEnabled = shuffleEnabled
        standby.playbackParameters = playbackParams
        standby.volume = 0f
        standby.setMediaItems(queue, nextIdx, 0L)
        standby.prepare()
        standby.play()

        fadeJob = scope.launch {
            val actualFadeMs = remaining.coerceIn(400L, fadeMs)
            val startTime = SystemClock.elapsedRealtime()
            var handedOff = false
            try {
                while (isActive) {
                    val elapsed = SystemClock.elapsedRealtime() - startTime
                    val progress = (elapsed.toFloat() / actualFadeMs.toFloat()).coerceIn(0f, 1f)
                    val (outGain, inGain) = CrossfadeMath.gains(progress)
                    active.volume = outGain
                    standby.volume = inGain

                    if (!handedOff && progress >= 0.5f) {
                        handedOff = true
                        facade.switchTo(standby)
                    }

                    if (progress >= 1f) break
                    delay(40L)
                }
            } finally {
                if (!handedOff) {
                    facade.switchTo(standby)
                }
                standby.volume = 1f
                active.volume = 1f
                active.pause()
                active.stop()
                active.clearMediaItems()
                isTransitioning = false
            }
        }
    }

    private fun otherDeck(active: ExoPlayer): ExoPlayer =
        if (active === playerA) playerB else playerA
}
