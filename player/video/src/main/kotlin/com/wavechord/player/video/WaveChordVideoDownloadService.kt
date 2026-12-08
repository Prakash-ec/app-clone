package com.wavechord.player.video

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.PlatformScheduler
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
            appDatabase = WaveChordDatabase.getInstance(applicationContext)
            progressListener = RoomProgressListener(appDatabase, scope)
            manager.addListener(progressListener!!)
        }
    }

    override fun getScheduler(): Scheduler = PlatformScheduler(this, JOB_ID)

    override fun getForegroundNotification(downloads: MutableList<Download>, notMetRequirements: Int): Notification {
        val active = downloads.count { it.state == Download.STATE_DOWNLOADING }
        val queued = downloads.count { it.state == Download.STATE_QUEUED || it.state == Download.STATE_STOPPED }
        val title = if (active == 0) "WaveChord video downloads" else "Downloading $active video${if (active == 1) "" else "s"}"
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText("$queued queued")
            .setOngoing(active > 0)
            .setOnlyAlertOnce(true)
        packageManager.getLaunchIntentForPackage(packageName)?.let { launchIntent ->
            builder.setContentIntent(
                PendingIntent.getActivity(
                    this,
                    0,
                    launchIntent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
        }
        val notification = builder.build()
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
                    val state = videoDownloadStatusOf(download.state, finalException != null)
                    val failureMessage = when {
                        finalException != null -> finalException.message ?: finalException.javaClass.simpleName
                        state == VideoDownloadStatus.FAILED -> "Download failed (reason ${download.failureReason}). Tap retry."
                        else -> null
                    }
                    dao.upsert(
                        row.copy(
                            bytesDownloaded = bytes,
                            totalBytes = total,
                            downloadSpeedBytesPerSec = if (state == VideoDownloadStatus.DOWNLOADING) speed else 0L,
                            estimatedRemainingMs = DownloadProgress.estimatedRemainingMs(bytes, total, speed),
                            localFilePath = if (state == VideoDownloadStatus.COMPLETED) "media3-cache:${download.request.id}" else row.localFilePath,
                            status = state.name,
                            errorMessage = failureMessage,
                            updatedAtMs = now,
                        ),
                    )
                }
            }
        }
    }

    companion object {
        private const val NOTIFICATION_ID = 4221
        private const val JOB_ID = 4222
        private const val CHANNEL_ID = "wavechord_video_downloads"

        private fun exists(context: Context, id: String): Boolean = runCatching {
            VideoDownloadEngine.manager(context).downloadIndex.getDownload(id) != null
        }.getOrDefault(false)

        fun add(context: Context, request: DownloadRequest) {
            sendAddDownload(context, WaveChordVideoDownloadService::class.java, request, true)
        }

        fun pause(context: Context, id: String) {
            if (exists(context, id)) sendSetStopReason(context, WaveChordVideoDownloadService::class.java, id, 1, true)
        }

        fun resume(context: Context, id: String) {
            if (exists(context, id)) sendSetStopReason(context, WaveChordVideoDownloadService::class.java, id, 0, true)
        }

        fun remove(context: Context, id: String) {
            if (exists(context, id)) sendRemoveDownload(context, WaveChordVideoDownloadService::class.java, id, true)
        }

        fun resumeDownloads(context: Context) {
            sendResumeDownloads(context, WaveChordVideoDownloadService::class.java, true)
        }

        /** Removes any stale index entry and re-adds the request so retry works even after an interrupted process. */
        fun retry(context: Context, request: DownloadRequest) {
            val manager = VideoDownloadEngine.manager(context)
            if (manager.downloadIndex.getDownload(request.id) != null) manager.removeDownload(request.id)
            sendAddDownload(context, WaveChordVideoDownloadService::class.java, request, true)
        }
    }
}
