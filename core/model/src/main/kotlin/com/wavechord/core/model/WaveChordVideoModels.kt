package com.wavechord.core.model

import kotlinx.serialization.Serializable

/** Authorization is granted by the WaveChord backend; clients cannot promote these states. */
@Serializable
enum class VideoAuthorizationState {
    OWNED,
    LICENSED,
    PUBLIC_DOMAIN,
    DOWNLOAD_ALLOWED,
    STREAM_ONLY,
    YOUTUBE_EMBEDDED;

    fun canDownload(backendVerified: Boolean): Boolean = backendVerified && when (this) {
        OWNED, LICENSED, PUBLIC_DOMAIN, DOWNLOAD_ALLOWED -> true
        STREAM_ONLY, YOUTUBE_EMBEDDED -> false
    }
}

@Serializable
enum class VideoStreamType {
    PROGRESSIVE,
    HLS,
    DASH,
}

@Serializable
data class VideoVariant(
    val id: String,
    val width: Int,
    val height: Int,
    val mimeType: String,
    val url: String,
    val sizeBytes: Long? = null,
    val streamType: VideoStreamType = VideoStreamType.PROGRESSIVE,
    val bitrate: Long? = null,
) {
    val qualityLabel: String get() = "${height}p"
}

fun List<VideoVariant>.availableQualityLabels(): List<String> =
    asSequence()
        .filter { it.width > 0 && it.height > 0 && it.url.startsWith("https://") }
        .map(VideoVariant::qualityLabel)
        .distinct()
        .sortedBy { it.removeSuffix("p").toIntOrNull() ?: 0 }
        .toList()

@Serializable
data class WaveChordVideo(
    val mediaId: String,
    val ownerUserId: String,
    val title: String,
    val description: String = "",
    val thumbnailUrl: String? = null,
    val durationMs: Long = 0L,
    val authorization: VideoAuthorizationState,
    val authorizationVerified: Boolean = false,
    val authorizationEvidence: String? = null,
    val variants: List<VideoVariant> = emptyList(),
    val lastPlaybackPositionMs: Long = 0L,
)
