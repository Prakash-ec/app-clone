package com.wavechord.player.video

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Scheduler
import com.wavechord.core.database.OfflineVideoEntity
import com.wavechord.core.database.WaveChordDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

@UnstableApi
class WaveChordVideoDownloadService : DownloadService(
    NOTIFICATION_ID,
    DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL,
    CHANNEL_ID,
    com.wavechord.player.video.R.string.wavechord_video_download_channel,
    com.wavechord.player.video.R.string.wavechord_video_download_channel,
) {
    private lateinit var appDatabase: WaveChordDatabase
    private var progressListener: RoomProgressListener? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun getDownloadManager(): DownloadManager = VideoDownloadEngine.manager(this).also { manager ->
        if (progressListener == null) {
            appDatabase = WaveChordDatabase.buildPersistent(applicationContext)
            progressListener = RoomProgressListener(appDatabase, scope)
            manager.addListener(progressListener!!)
        }
    }

    override fun getScheduler(): Scheduler? = null

    override fun getForegroundNotification(downloads: MutableList<Download>, notMetRequirements: Int): Notification {
        val active = downloads.count { it.state == Download.STATE_DOWNLOADING }
        val title = if (active == 0) "WaveChord video downloads" else "Downloading $active video${if (active == 1) "" else "s"}"
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText("${downloads.count { it.state == Download.STATE_QUEUED }} queued")
            .setOngoing(active > 0)
            .setOnlyAlertOnce(true)
            .setContentIntent(PendingIntent.getActivity(this, 0, packageManager.getLaunchIntentForPackage(packageName), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .build()
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(android.app.NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(android.app.NotificationChannel(CHANNEL_ID, getString(com.wavechord.player.video.R.string.wavechord_video_download_channel), android.app.NotificationManager.IMPORTANCE_LOW))
            }
        }
        return notification
    }

    override fun onDestroy() {
        progressListener?.let { VideoDownloadEngine.manager(this).removeListener(it) }
        progressListener = null
        if (::appDatabase.isInitialized) appDatabase.close()
        scope.cancel()
        super.onDestroy()
    }

    private class RoomProgressListener(
        private val database: WaveChordDatabase,
        private val scope: CoroutineScope,
    ) : DownloadManager.Listener {
        private val samples = mutableMapOf<String, Pair<Long, Long>>()

        override fun onDownloadChanged(downloadManager: DownloadManager, download: Download, finalException: Exception?) {
            scope.launch {
                val dao = database.offlineVideoDao()
                val rows = dao.getByDownloadRequestId(download.request.id)
                rows.forEach { row ->
                    val now = System.currentTimeMillis()
                    val bytes = download.bytesDownloaded.coerceAtLeast(0L)
                    val previous = samples[download.request.id]
                    val elapsedMs = previous?.let { (now - it.second).coerceAtLeast(1L) } ?: 0L
                    val speed = if (elapsedMs > 0L) ((bytes - (previous?.first ?: bytes)).coerceAtLeast(0L) * 1000L / elapsedMs) else 0L
                    samples[download.request.id] = bytes to now
                    val total = download.contentLength.takeIf { it > 0L } ?: row.totalBytes
                    val state = when {
                        finalException != null || download.state == Download.STATE_FAILED -> VideoDownloadStatus.FAILED
                        download.state == Download.STATE_COMPLETED -> VideoDownloadStatus.COMPLETED
                        download.state == Download.STATE_REMOVING -> VideoDownloadStatus.REMOVING
                        download.state == Download.STATE_DOWNLOADING -> VideoDownloadStatus.DOWNLOADING
                        download.state == Download.STATE_STOPPED -> VideoDownloadStatus.PAUSED
                        else -> VideoDownloadStatus.QUEUED
                    }
                    dao.upsert(
                        row.copy(
                            bytesDownloaded = bytes,
                            totalBytes = total,
                            downloadSpeedBytesPerSec = speed,
                            estimatedRemainingMs = DownloadProgress.estimatedRemainingMs(bytes, total, speed),
                            localFilePath = if (state == VideoDownloadStatus.COMPLETED) "media3-cache:${download.request.id}" else row.localFilePath,
                            status = state.name,
                            errorMessage = finalException?.javaClass?.simpleName,
                            updatedAtMs = now,
                        ),
                    )
                }
            }
        }
    }

    companion object {
        private const val NOTIFICATION_ID = 4221
        private const val CHANNEL_ID = "wavechord_video_downloads"

        fun add(context: Context, request: androidx.media3.exoplayer.offline.DownloadRequest) {
            sendAddDownload(context, WaveChordVideoDownloadService::class.java, request, true)
        }

        fun pause(context: Context, id: String) {
            sendSetStopReason(context, WaveChordVideoDownloadService::class.java, id, 1, true)
        }

        fun resume(context: Context, id: String) {
            sendSetStopReason(context, WaveChordVideoDownloadService::class.java, id, 0, true)
        }

        fun remove(context: Context, id: String) {
            sendRemoveDownload(context, WaveChordVideoDownloadService::class.java, id, true)
        }

        @OptIn(UnstableApi::class)
        fun retry(context: Context, request: androidx.media3.exoplayer.offline.DownloadRequest) {
            val manager = VideoDownloadEngine.manager(context)
            manager.downloadIndex.getDownload(request.id) ?: return
            manager.removeDownload(request.id)
            manager.addDownload(request, 0)
        }
    }
}
