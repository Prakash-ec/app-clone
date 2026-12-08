package com.wavechord.core.library

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.StatFs
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.wavechord.core.database.DownloadDao
import com.wavechord.core.database.OfflineDownloadEntity
import com.wavechord.core.database.WaveChordDatabase
import com.wavechord.core.model.DownloadStatus
import com.wavechord.core.model.MediaSourceKind
import com.wavechord.core.model.MediaTrack
import com.wavechord.core.model.OfflineDownloadItem
import com.wavechord.core.network.WaveChordHttp
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Policy-compliant offline download manager.
 * Strictly permits ONLY explicitly authorized & creator-downloadable media (e.g., Internet Archive
 * CC/Public Domain and creator-downloadable Audius tracks). Rejects YouTube and preview-only streams.
 */
class AuthorizedDownloadManager(
    private val context: Context,
    private val downloadDao: DownloadDao,
) {
    fun observeDownloads(): Flow<List<OfflineDownloadItem>> =
        downloadDao.observeAll().map { list -> list.map { it.toModel() } }

    suspend fun enqueueDownload(
        track: MediaTrack,
        wifiOnly: Boolean = true,
    ): Result<Unit> {
        if (!track.canDownloadOffline) {
            return Result.failure(
                IllegalArgumentException(
                    "Offline downloads are disabled for ${track.sourceKind.displayLabel}. Only Creative Commons, Public Domain, or creator-permitted open tracks may be saved offline.",
                ),
            )
        }
        val url = track.streamUrl?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
            ?: return Result.failure(IllegalArgumentException("Missing stream URL for download."))

        val now = System.currentTimeMillis()
        downloadDao.upsert(
            OfflineDownloadEntity(
                trackId = track.id,
                title = track.title,
                artist = track.artist,
                sourceKind = track.sourceKind.name,
                licenseLabel = track.licenseLabel ?: "Authorized Media",
                streamUrl = url,
                mimeType = track.mimeType ?: "audio/mpeg",
                isDownloadable = track.isDownloadable,
                licenseUrl = track.licenseUrl,
                status = DownloadStatus.QUEUED.name,
                updatedAtMs = now,
            ),
        )

        val input = Data.Builder()
            .putString(KEY_TRACK_ID, track.id)
            .putString(KEY_TITLE, track.title)
            .putString(KEY_ARTIST, track.artist)
            .putString(KEY_SOURCE_KIND, track.sourceKind.name)
            .putString(KEY_LICENSE_LABEL, track.licenseLabel ?: "Authorized Media")
            .putString(KEY_STREAM_URL, url)
            .putString(KEY_MIME_TYPE, track.mimeType ?: "audio/mpeg")
            .build()

        val networkType = if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val request = OneTimeWorkRequestBuilder<AuthorizedDownloadWorker>()
            .setInputData(input)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(networkType).build())
            .addTag(workTag(track.id))
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            workTag(track.id),
            ExistingWorkPolicy.REPLACE,
            request,
        )
        return Result.success(Unit)
    }

    suspend fun cancelOrDelete(trackId: String) {
        WorkManager.getInstance(context).cancelUniqueWork(workTag(trackId))
        val existing = downloadDao.get(trackId)
        existing?.localFileUri?.let { uriStr ->
            runCatching {
                Uri.parse(uriStr).path?.let { File(it).delete() }
            }
        }
        downloadDao.delete(trackId)
    }

    /** Re-queues a previously failed download using the persisted stream metadata. */
    suspend fun retryDownload(trackId: String, wifiOnly: Boolean = true): Result<Unit> {
        val existing = downloadDao.get(trackId)
            ?: return Result.failure(IllegalArgumentException("This download is no longer in your library."))
        if (existing.status == DownloadStatus.COMPLETED.name) {
            return Result.failure(IllegalStateException("This download is already saved offline."))
        }
        val url = existing.streamUrl?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
            ?: return Result.failure(IllegalArgumentException("The original download link is no longer available. Find the track again to re-download it."))
        val sourceKind = runCatching { MediaSourceKind.valueOf(existing.sourceKind) }
            .getOrElse { return Result.failure(IllegalArgumentException("The download source is no longer supported.")) }
        val track = MediaTrack(
            id = existing.trackId,
            title = existing.title,
            artist = existing.artist,
            sourceKind = sourceKind,
            streamUrl = url,
            isDownloadable = existing.isDownloadable,
            licenseLabel = existing.licenseLabel,
            licenseUrl = existing.licenseUrl,
            mimeType = existing.mimeType,
        )
        return enqueueDownload(track, wifiOnly)
    }

    companion object {
        const val KEY_TRACK_ID = "track_id"
        const val KEY_TITLE = "title"
        const val KEY_ARTIST = "artist"
        const val KEY_SOURCE_KIND = "source_kind"
        const val KEY_LICENSE_LABEL = "license_label"
        const val KEY_STREAM_URL = "stream_url"
        const val KEY_MIME_TYPE = "mime_type"

        fun workTag(trackId: String): String = "wc_dl_${trackId.hashCode()}"

        fun OfflineDownloadEntity.toModel(): OfflineDownloadItem = OfflineDownloadItem(
            trackId = trackId,
            title = title,
            artist = artist,
            sourceKind = runCatching { MediaSourceKind.valueOf(sourceKind) }.getOrDefault(MediaSourceKind.AUDIUS_STREAM),
            licenseLabel = licenseLabel,
            localFileUri = localFileUri,
            bytesDownloaded = bytesDownloaded,
            totalBytes = totalBytes,
            status = runCatching { DownloadStatus.valueOf(status) }.getOrDefault(DownloadStatus.FAILED),
            errorMessage = errorMessage,
        )
    }
}

class AuthorizedDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val trackId = inputData.getString(AuthorizedDownloadManager.KEY_TRACK_ID) ?: return Result.failure()
        val title = inputData.getString(AuthorizedDownloadManager.KEY_TITLE) ?: "Audio"
        val artist = inputData.getString(AuthorizedDownloadManager.KEY_ARTIST) ?: "Artist"
        val sourceKind = inputData.getString(AuthorizedDownloadManager.KEY_SOURCE_KIND) ?: MediaSourceKind.AUDIUS_STREAM.name
        val licenseLabel = inputData.getString(AuthorizedDownloadManager.KEY_LICENSE_LABEL) ?: "Authorized"
        val streamUrl = inputData.getString(AuthorizedDownloadManager.KEY_STREAM_URL) ?: return Result.failure()
        val mimeType = inputData.getString(AuthorizedDownloadManager.KEY_MIME_TYPE) ?: "audio/mpeg"

        val db = dbOverride ?: WaveChordDatabase.getInstance(applicationContext)
        val dao = db.downloadDao()

        runCatching { setForeground(createForegroundInfo(title)) }

        return executeDownload(
            dir = File(applicationContext.filesDir, "authorized_offline").apply { mkdirs() },
            httpClient = clientOverride ?: WaveChordHttp.createClient(),
            dao = dao,
            trackId = trackId,
            title = title,
            artist = artist,
            sourceKind = sourceKind,
            licenseLabel = licenseLabel,
            streamUrl = streamUrl,
            mimeType = mimeType,
        )
    }

    private fun createForegroundInfo(title: String): ForegroundInfo {
        val channelId = "wavechord_downloads"
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(channelId) == null) {
            nm.createNotificationChannel(
                NotificationChannel(channelId, "Authorized Offline Downloads", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Saving authorized audio")
            .setContentText(title)
            .setOngoing(true)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val NOTIFICATION_ID = 4201
        private const val MIN_FREE_SPACE_BYTES = 25L * 1024 * 1024

        // Test hooks for deterministic WorkManager / Robolectric tests
        internal var dbOverride: WaveChordDatabase? = null
        internal var clientOverride: OkHttpClient? = null

        suspend fun executeDownload(
            dir: File,
            httpClient: OkHttpClient,
            dao: DownloadDao,
            trackId: String,
            title: String,
            artist: String,
            sourceKind: String,
            licenseLabel: String,
            streamUrl: String,
            mimeType: String,
        ): Result = withContext(Dispatchers.IO) {
            val safeBase = trackId.replace(Regex("[^A-Za-z0-9._-]"), "_").take(48)
            val ext = when {
                mimeType.contains("ogg") -> "ogg"
                mimeType.contains("mp4") || mimeType.contains("m4a") -> "m4a"
                else -> "mp3"
            }
            val partFile = File(dir, "$safeBase.$ext.part")
            val finalFile = File(dir, "$safeBase.$ext")
            val stored = dao.get(trackId)

            fun row(
                status: String,
                bytesDownloaded: Long = stored?.bytesDownloaded ?: 0L,
                totalBytes: Long = stored?.totalBytes ?: 0L,
                localFileUri: String? = stored?.localFileUri,
                errorMessage: String? = null,
                updatedAtMs: Long = System.currentTimeMillis(),
            ): OfflineDownloadEntity = (
                stored ?: OfflineDownloadEntity(
                    trackId = trackId,
                    title = title,
                    artist = artist,
                    sourceKind = sourceKind,
                    licenseLabel = licenseLabel,
                    streamUrl = streamUrl,
                    mimeType = mimeType,
                    status = status,
                    updatedAtMs = updatedAtMs,
                )
                ).copy(
                status = status,
                bytesDownloaded = bytesDownloaded,
                totalBytes = totalBytes,
                localFileUri = localFileUri,
                errorMessage = errorMessage,
                updatedAtMs = updatedAtMs,
            )

            try {
                val availableBytes = StatFs(dir.absolutePath).availableBytes
                if (availableBytes < MIN_FREE_SPACE_BYTES) {
                    dao.upsert(row(DownloadStatus.FAILED.name, errorMessage = "Insufficient free device storage."))
                    return@withContext Result.failure()
                }

                val req = Request.Builder().url(streamUrl).build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        error("HTTP ${resp.code}")
                    }
                    val body = resp.body ?: error("Empty response body")
                    val totalBytes = body.contentLength().coerceAtLeast(0L)
                    if (totalBytes > 0L && availableBytes - totalBytes < MIN_FREE_SPACE_BYTES) {
                        error("Not enough free storage for this file.")
                    }

                    var written = 0L
                    var lastProgressUpdate = 0L
                    val buf = ByteArray(64 * 1024)
                    body.byteStream().use { input ->
                        FileOutputStream(partFile).use { out ->
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val read = input.read(buf)
                                if (read <= 0) break
                                out.write(buf, 0, read)
                                written += read
                                val now = System.currentTimeMillis()
                                if (now - lastProgressUpdate > 250L) {
                                    lastProgressUpdate = now
                                    dao.upsert(
                                        row(
                                            DownloadStatus.DOWNLOADING.name,
                                            bytesDownloaded = written,
                                            totalBytes = totalBytes,
                                            localFileUri = null,
                                            updatedAtMs = now,
                                        ),
                                    )
                                }
                            }
                        }
                    }

                    if (finalFile.exists()) finalFile.delete()
                    check(partFile.renameTo(finalFile)) { "Failed to commit downloaded file" }

                    dao.upsert(
                        row(
                            DownloadStatus.COMPLETED.name,
                            bytesDownloaded = written,
                            totalBytes = if (totalBytes > 0L) totalBytes else written,
                            localFileUri = Uri.fromFile(finalFile).toString(),
                        ),
                    )
                }
                Result.success()
            } catch (cancelled: CancellationException) {
                partFile.delete()
                throw cancelled
            } catch (e: Exception) {
                partFile.delete()
                dao.upsert(row(DownloadStatus.FAILED.name, errorMessage = e.message ?: "Download failed"))
                Result.failure()
            }
        }
    }
}
