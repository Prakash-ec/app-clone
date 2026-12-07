package com.wavechord.player.video

import com.wavechord.core.model.VideoAuthorizationState
import com.wavechord.core.model.VideoStreamType
import com.wavechord.core.model.VideoVariant
import java.net.URI

object VideoDownloadPolicy {
    fun canQueue(
        authorization: VideoAuthorizationState,
        backendVerified: Boolean,
        availableVariants: List<VideoVariant>,
        selected: VideoVariant,
        resolvedUrl: String,
    ): Boolean {
        if (!authorization.canDownload(backendVerified)) return false
        if (availableVariants.none { it.id == selected.id && it.url == selected.url }) return false
        val uri = runCatching { URI(resolvedUrl) }.getOrNull() ?: return false
        if (uri.scheme != "https" || uri.host.isNullOrBlank()) return false
        val mime = selected.mimeType.substringBefore(';').trim().lowercase()
        return when (selected.streamType) {
            VideoStreamType.PROGRESSIVE -> mime.startsWith("video/")
            VideoStreamType.HLS -> mime == "application/vnd.apple.mpegurl" || mime == "application/x-mpegurl"
            VideoStreamType.DASH -> mime == "application/dash+xml"
        }
    }
}
