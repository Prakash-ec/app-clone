package com.wavechord.core.model

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.serialization.Serializable

@Serializable
enum class EqualizerPreset(
    val displayName: String,
    val bandLevelsDb: List<Float>,
) {
    FLAT("Flat", listOf(0f, 0f, 0f, 0f, 0f)),
    BASS_BOOST("Bass Boost", listOf(6.0f, 3.5f, 0.0f, 0.5f, 1.5f)),
    VOCAL_CLARITY("Vocal Clarity", listOf(-2.0f, 0.0f, 3.5f, 4.5f, 2.0f)),
    ACOUSTIC("Acoustic", listOf(2.5f, 1.5f, 1.0f, 3.0f, 2.5f)),
    ELECTRONIC("Electronic", listOf(4.5f, 2.5f, -1.0f, 2.0f, 4.5f)),
    LATE_NIGHT("Late Night", listOf(3.0f, 1.5f, 1.0f, -1.5f, -2.5f)),
    CUSTOM("Custom", listOf(0f, 0f, 0f, 0f, 0f)),
}

@Serializable
data class EqualizerState(
    val enabled: Boolean = false,
    val preset: EqualizerPreset = EqualizerPreset.FLAT,
    val bandLevelsDb: List<Float> = EqualizerPreset.FLAT.bandLevelsDb,
    val preampDb: Float = 0f,
) {
    companion object {
        val CENTER_FREQUENCIES_HZ = listOf(60f, 230f, 910f, 3600f, 14000f)
        val BAND_LABELS = listOf("60Hz", "230Hz", "910Hz", "3.6kHz", "14kHz")
        const val MIN_DB = -12f
        const val MAX_DB = 12f
    }
}

/**
 * Constant-power (sin/cos) crossfade curve: outgoing^2 + incoming^2 == 1.0 across [0f, 1f],
 * preventing perceived loudness dips during overlap transitions.
 */
object CrossfadeMath {
    fun gains(progress: Float): Pair<Float, Float> {
        val p = progress.coerceIn(0f, 1f)
        val theta = p * (PI / 2.0)
        val outgoing = cos(theta).toFloat()
        val incoming = sin(theta).toFloat()
        return outgoing to incoming
    }

    fun dbToLinear(db: Float): Float = 10.0.pow((db / 20.0)).toFloat()
}

@Serializable
data class AppSettingsState(
    val crossfadeSeconds: Int = 4,
    val audioCacheLimitMb: Int = 256,
    val wifiOnlyDownloads: Boolean = true,
    val filterNonMusicAudio: Boolean = true,
    val enabledProviders: Set<ProviderId> = ProviderId.entries.toSet(),
    val hasCustomYouTubeApiKey: Boolean = false,
    val hasCustomOAuthClientId: Boolean = false,
    val useDynamicAlbumPalette: Boolean = true,
)
