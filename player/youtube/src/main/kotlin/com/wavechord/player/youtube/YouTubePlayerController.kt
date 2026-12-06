package com.wavechord.player.youtube

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

enum class YouTubePlaybackStatus {
    IDLE,
    UNSTARTED,
    ENDED,
    PLAYING,
    PAUSED,
    BUFFERING,
    CUED,
    ERROR,
}

data class YouTubePlayerState(
    val videoId: String? = null,
    val isApiReady: Boolean = false,
    val status: YouTubePlaybackStatus = YouTubePlaybackStatus.IDLE,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackRate: Float = 1.0f,
    val volume: Int = 100,
    val isMuted: Boolean = false,
    val currentQuality: String = "auto",
    val availableQualities: List<String> = emptyList(),
    val captionsAvailable: Boolean = false,
    val captionsEnabled: Boolean = false,
    val captionFontSize: Int = 0,
    val errorCode: Int? = null,
    val errorMessage: String? = null,
) {
    val isPlaying: Boolean get() = status == YouTubePlaybackStatus.PLAYING
    val isBufferingOrLoading: Boolean
        get() = status == YouTubePlaybackStatus.IDLE ||
            status == YouTubePlaybackStatus.UNSTARTED ||
            status == YouTubePlaybackStatus.BUFFERING
}

interface YouTubeCommandSink {
    fun evaluateJs(script: String)
}

class YouTubePlayerController {

    private val _state = MutableStateFlow(YouTubePlayerState())
    val state: StateFlow<YouTubePlayerState> = _state.asStateFlow()

    private var sink: YouTubeCommandSink? = null
    private var pendingVideoId: String? = null
    private var pendingStartSec: Double = 0.0

    fun attachSink(commandSink: YouTubeCommandSink, initialVideoId: String? = null) {
        sink = commandSink
        val cleanInitial = initialVideoId
            ?.replace(Regex("[^A-Za-z0-9_-]"), "")
            ?.takeIf { it.isNotEmpty() }
        if (cleanInitial != null) {
            markInitialVideoLoading(cleanInitial)
            return
        }
        val vid = pendingVideoId
        if (!vid.isNullOrBlank()) {
            loadVideo(vid, (pendingStartSec * 1000).toLong())
        }
    }

    fun detachSink(commandSink: YouTubeCommandSink) {
        if (sink === commandSink) {
            sink = null
        }
    }

    fun markInitialVideoLoading(videoId: String) {
        val safeId = videoId.replace(Regex("[^A-Za-z0-9_-]"), "")
        if (safeId.isEmpty()) return
        pendingVideoId = safeId
        pendingStartSec = 0.0
        _state.update {
            it.copy(
                videoId = safeId,
                errorCode = null,
                errorMessage = null,
                positionMs = 0L,
                status = YouTubePlaybackStatus.BUFFERING,
            )
        }
    }

    fun loadVideo(videoId: String, startMs: Long = 0L) {
        val safeId = videoId.replace(Regex("[^A-Za-z0-9_-]"), "")
        if (safeId.isEmpty()) return
        val startSec = (startMs / 1000.0).coerceAtLeast(0.0)
        pendingVideoId = safeId
        pendingStartSec = startSec
        _state.update {
            it.copy(
                videoId = safeId,
                errorCode = null,
                errorMessage = null,
                positionMs = startMs,
                status = YouTubePlaybackStatus.BUFFERING,
            )
        }
        sink?.evaluateJs("window.wavechordPlayer && window.wavechordPlayer.loadVideo('$safeId', $startSec);")
    }

    fun play() {
        sink?.evaluateJs("window.wavechordPlayer && window.wavechordPlayer.play();")
    }

    fun pause() {
        sink?.evaluateJs("window.wavechordPlayer && window.wavechordPlayer.pause();")
    }

    fun togglePlayPause() {
        if (_state.value.isPlaying) pause() else play()
    }

    fun seekTo(positionMs: Long) {
        val sec = (positionMs.coerceAtLeast(0L) / 1000.0)
        _state.update { it.copy(positionMs = positionMs.coerceAtLeast(0L)) }
        sink?.evaluateJs("window.wavechordPlayer && window.wavechordPlayer.seekTo($sec);")
    }

    fun seekBy(deltaMs: Long) {
        val cur = _state.value.positionMs
        val dur = _state.value.durationMs
        val next = (cur + deltaMs).let { if (dur > 0L) it.coerceIn(0L, dur) else it.coerceAtLeast(0L) }
        seekTo(next)
    }

    fun setPlaybackRate(rate: Float) {
        val clamped = rate.coerceIn(0.25f, 2.0f)
        _state.update { it.copy(playbackRate = clamped) }
        sink?.evaluateJs("window.wavechordPlayer && window.wavechordPlayer.setPlaybackRate($clamped);")
    }

    fun setVolume(volumePercent: Int) {
        val clamped = volumePercent.coerceIn(0, 100)
        _state.update { it.copy(volume = clamped, isMuted = clamped == 0) }
        sink?.evaluateJs("window.wavechordPlayer && window.wavechordPlayer.setVolume($clamped);")
    }

    fun toggleMute() {
        val nextMuted = !_state.value.isMuted
        _state.update { it.copy(isMuted = nextMuted) }
        sink?.evaluateJs("window.wavechordPlayer && window.wavechordPlayer.setMuted($nextMuted);")
    }

    fun retry() {
        val vid = _state.value.videoId ?: pendingVideoId ?: return
        loadVideo(vid, _state.value.positionMs)
    }

    fun setCaptionsEnabled(enabled: Boolean, languageCode: String? = null) {
        _state.update { it.copy(captionsEnabled = enabled) }
        val langArg = if (!languageCode.isNullOrBlank()) {
            "'${languageCode.replace("'", "")}'"
        } else {
            "null"
        }
        sink?.evaluateJs("window.wavechordPlayer && window.wavechordPlayer.setCaptionsEnabled($enabled, $langArg);")
    }

    fun setCaptionFontSize(size: Int) {
        val clamped = size.coerceIn(-1, 3)
        _state.update { it.copy(captionFontSize = clamped, captionsEnabled = true) }
        sink?.evaluateJs("window.wavechordPlayer && window.wavechordPlayer.setCaptionFontSize($clamped);")
    }

    fun onBridgeEvent(event: String, rawJson: String) {
        val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: return
        when (event) {
            "ready" -> {
                _state.update { it.copy(isApiReady = true) }
                val readyVideoId = obj.optString("videoId").takeIf { it.isNotBlank() }
                pendingVideoId?.let { vid ->
                    if (readyVideoId != vid) {
                        loadVideo(vid, (pendingStartSec * 1000.0).toLong())
                    }
                }
            }
            "state", "tick" -> {
                val ytState = obj.optInt("state", -99)
                val status = mapYtState(ytState, _state.value.status)
                val posMs = (obj.optDouble("currentTime", 0.0) * 1000.0).toLong().coerceAtLeast(0L)
                val durMs = (obj.optDouble("duration", 0.0) * 1000.0).toLong().coerceAtLeast(0L)
                val rate = obj.optDouble("playbackRate", _state.value.playbackRate.toDouble()).toFloat()
                val quality = obj.optString("currentQuality").takeIf { it.isNotBlank() }
                    ?: _state.value.currentQuality
                val vol = if (obj.has("volume")) obj.optInt("volume", _state.value.volume).coerceIn(0, 100) else _state.value.volume
                val muted = if (obj.has("isMuted")) obj.optBoolean("isMuted", _state.value.isMuted) else _state.value.isMuted
                _state.update {
                    it.copy(
                        status = status,
                        positionMs = posMs,
                        durationMs = if (durMs > 0L) durMs else it.durationMs,
                        playbackRate = rate,
                        volume = vol,
                        isMuted = muted,
                        currentQuality = quality,
                        errorCode = if (status == YouTubePlaybackStatus.PLAYING) null else it.errorCode,
                        errorMessage = if (status == YouTubePlaybackStatus.PLAYING) null else it.errorMessage,
                    )
                }
            }
            "rate" -> {
                val rate = obj.optDouble("playbackRate", 1.0).toFloat()
                _state.update { it.copy(playbackRate = rate) }
            }
            "quality" -> {
                val q = obj.optString("quality").takeIf { it.isNotBlank() } ?: "auto"
                _state.update { it.copy(currentQuality = q) }
            }
            "meta" -> {
                val modulesArr = obj.optJSONArray("modules")
                var hasCaptions = false
                if (modulesArr != null) {
                    for (i in 0 until modulesArr.length()) {
                        if (modulesArr.optString(i) == "captions") hasCaptions = true
                    }
                }
                val qArr = obj.optJSONArray("availableQualities")
                val levels = buildList {
                    if (qArr != null) {
                        for (i in 0 until qArr.length()) {
                            qArr.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                        }
                    }
                }
                val currentQ = obj.optString("currentQuality").takeIf { it.isNotBlank() }
                    ?: _state.value.currentQuality
                _state.update {
                    it.copy(
                        captionsAvailable = hasCaptions,
                        availableQualities = levels,
                        currentQuality = currentQ,
                    )
                }
            }
            "error" -> {
                val code = obj.optInt("code", -1)
                _state.update {
                    it.copy(
                        status = YouTubePlaybackStatus.ERROR,
                        errorCode = code,
                        errorMessage = explainErrorCode(code),
                    )
                }
            }
        }
    }

    companion object {
        fun mapYtState(code: Int, fallback: YouTubePlaybackStatus): YouTubePlaybackStatus = when (code) {
            -1 -> YouTubePlaybackStatus.UNSTARTED
            0 -> YouTubePlaybackStatus.ENDED
            1 -> YouTubePlaybackStatus.PLAYING
            2 -> YouTubePlaybackStatus.PAUSED
            3 -> YouTubePlaybackStatus.BUFFERING
            5 -> YouTubePlaybackStatus.CUED
            else -> fallback
        }

        fun explainErrorCode(code: Int): String = when (code) {
            2 -> "Invalid YouTube video ID or embed parameter."
            5 -> "HTML5 player playback error inside WebView."
            100 -> "This video is private or has been removed by YouTube."
            101, 150 -> "The video owner has disabled embedded playback in external apps. Open in YouTube to watch."
            153 -> "Embedded player configuration error (Origin/Referrer mismatch)."
            else -> "YouTube embedded player error (code $code)."
        }
    }
}
