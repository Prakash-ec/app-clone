package com.wavechord.player.video

object DownloadProgress {
    fun fraction(downloadedBytes: Long, totalBytes: Long): Float =
        if (totalBytes <= 0L) 0f else (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)

    fun estimatedRemainingMs(downloadedBytes: Long, totalBytes: Long, bytesPerSecond: Long): Long? {
        if (bytesPerSecond <= 0L || totalBytes <= downloadedBytes) return null
        return (totalBytes - downloadedBytes) * 1000L / bytesPerSecond
    }
}
