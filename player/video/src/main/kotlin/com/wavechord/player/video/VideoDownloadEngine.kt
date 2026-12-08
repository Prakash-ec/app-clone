package com.wavechord.player.video

import android.content.Context
import android.net.Uri
import android.os.StatFs
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.scheduler.Requirements
import com.wavechord.core.database.OfflineVideoDao
import com.wavechord.core.database.OfflineVideoEntity
import com.wavechord.core.model.VideoAuthorizationState
import com.wavechord.core.model.VideoVariant
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class VideoDownloadStatus { QUEUED, DOWNLOADING, PAUSED, COMPLETED, FAILED, REMOVING }

/** Single source of truth for mapping Media3 download state to WaveChord UI status. */
@UnstableApi
fun videoDownloadStatusOf(state: Int, hasFailure: Boolean = false): VideoDownloadStatus = when {
    hasFailure || state == Download.STATE_FAILED -> VideoDownloadStatus.FAILED
    state == Download.STATE_COMPLETED -> VideoDownloadStatus.COMPLETED
    state == Download.STATE_REMOVING -> VideoDownloadStatus.REMOVING
    state == Download.STATE_DOWNLOADING -> VideoDownloadStatus.DOWNLOADING
    state == Download.STATE_STOPPED -> VideoDownloadStatus.PAUSED
    else -> VideoDownloadStatus.QUEUED
}

@UnstableApi
object VideoDownloadEngine {
    private val lock = Any()
    @Volatile private var cache: SimpleCache? = null
    @Volatile private var manager: DownloadManager? = null
    @Volatile private var mediaApiBase: String = ""
    @Volatile private var authorizationToken: String? = null

    fun configureAuthorization(baseUrl: String, idToken: String?) = synchronized(lock) {
        mediaApiBase = baseUrl.trimEnd('/')
        authorizationToken = idToken?.takeIf(String::isNotBlank)
    }

    private fun upstreamFactory(): androidx.media3.datasource.DataSource.Factory {
        val upstream = DefaultHttpDataSource.Factory().setUserAgent("WaveChord/1.0")
        return ResolvingDataSource.Factory(upstream, ResolvingDataSource.Resolver { dataSpec ->
            val apiBase = mediaApiBase
            val token = authorizationToken
            if (token.isNullOrBlank() || apiBase.isBlank() || !dataSpec.uri.toString().startsWith("$apiBase/api/media/")) {
                dataSpec
            } else {
                dataSpec.buildUpon().setHttpRequestHeaders(mapOf("Authorization" to "Bearer $token")).build()
            }
        })
    }

    fun cache(context: Context): SimpleCache = synchronized(lock) {
        cache ?: SimpleCache(
            File(context.applicationContext.filesDir, "wavechord/downloads/Videos"),
            NoOpCacheEvictor(),
            StandaloneDatabaseProvider(context.applicationContext),
        ).also { cache = it }
    }

    fun manager(context: Context): DownloadManager = synchronized(lock) {
        manager ?: DownloadManager(
            context.applicationContext,
            StandaloneDatabaseProvider(context.applicationContext),
            cache(context),
            upstreamFactory(),
            Executors.newFixedThreadPool(2),
        ).also {
            it.maxParallelDownloads = 2
            it.requirements = Requirements(Requirements.NETWORK)
            manager = it
        }
    }

    fun setWifiOnly(context: Context, wifiOnly: Boolean) {
        manager(context).requirements = Requirements(
            if (wifiOnly) Requirements.NETWORK_UNMETERED else Requirements.NETWORK,
        )
    }

    /** Restarts the download service if any non-completed, non-user-paused download survived process death. */
    fun resumeUnfinishedDownloads(context: Context) {
        val hasUnfinished = runCatching {
            manager(context).downloadIndex.getDownloads().use { cursor ->
                var found = false
                while (cursor.moveToNext()) {
                    val download = cursor.download
                    if (download.state != Download.STATE_COMPLETED && download.stopReason == Download.STOP_REASON_NONE) {
                        found = true
                        break
                    }
                }
                found
            }
        }.getOrDefault(false)
        if (hasUnfinished) WaveChordVideoDownloadService.resumeDownloads(context)
    }

    fun cacheDataSourceFactory(context: Context): CacheDataSource.Factory =
        CacheDataSource.Factory()
            .setCache(cache(context))
            .setUpstreamDataSourceFactory(upstreamFactory())
            .setFlags(CacheDataSource.FLAG_BLOCK_ON_CACHE)

    fun offlineCacheDataSourceFactory(context: Context): CacheDataSource.Factory =
        CacheDataSource.Factory()
            .setCache(cache(context))
            .setUpstreamDataSourceFactory(null)
            .setFlags(CacheDataSource.FLAG_BLOCK_ON_CACHE)

    fun storageUsedBytes(context: Context): Long =
        File(context.applicationContext.filesDir, "wavechord/downloads/Videos")
            .walkTopDown().filter(File::isFile).sumOf(File::length)

    fun availableBytes(context: Context): Long = StatFs(context.applicationContext.filesDir.path).availableBytes

    fun request(
        userId: String,
        mediaId: String,
        variant: VideoVariant,
        url: String,
        requestId: String = downloadRequestId(userId, mediaId, variant.id),
    ): DownloadRequest {
        val builder = DownloadRequest.Builder(requestId, Uri.parse(url)).setMimeType(variant.mimeType)
        if (variant.streamType == com.wavechord.core.model.VideoStreamType.PROGRESSIVE) {
            builder.setCustomCacheKey(cacheKey(userId, mediaId, variant.id))
        }
        return builder.build()
    }

    fun cacheKey(userId: String, mediaId: String, variantId: String): String =
        "wavechord:${accountHash(userId)}:$mediaId:$variantId"

    fun downloadRequestId(userId: String, mediaId: String, variantId: String): String {
        return "${accountHash(userId)}:$mediaId:$variantId"
    }

    private fun accountHash(userId: String): String = MessageDigest.getInstance("SHA-256")
        .digest(userId.toByteArray())
        .take(8)
        .joinToString("") { "%02x".format(it) }
}

/** Room is the account-scoped UI record; Media3's DownloadIndex is the durable byte-level queue. */
class VideoDownloadRepository(
    private val context: Context,
    private val dao: OfflineVideoDao,
) {
    @OptIn(UnstableApi::class)
    val manager: DownloadManager get() = VideoDownloadEngine.manager(context)

    fun observe(userId: String): Flow<List<OfflineVideoEntity>> = dao.observeForUser(userId)

    @OptIn(UnstableApi::class)
    suspend fun enqueue(
        userId: String,
        mediaId: String,
        title: String,
        thumbnailUrl: String?,
        durationMs: Long,
        authorization: VideoAuthorizationState,
        authorizationVerified: Boolean,
        evidence: String?,
        variants: List<VideoVariant>,
        variant: VideoVariant,
        resolvedUrl: String,
        wifiOnly: Boolean,
    ): Result<Unit> = runCatching {
        require(VideoDownloadPolicy.canQueue(authorization, authorizationVerified, variants, variant, resolvedUrl)) {
            "The backend has not authorized this video and quality for offline download."
        }
        val existing = dao.getForUser(mediaId, userId)
        if (existing != null) {
            val existingDownload = manager.downloadIndex.getDownload(existing.downloadRequestId)
            if (existing.status == VideoDownloadStatus.COMPLETED.name &&
                existingDownload?.state == Download.STATE_COMPLETED
            ) {
                error("This video is already in your offline library.")
            }
            if (existingDownload != null) manager.removeDownload(existing.downloadRequestId)
            dao.deleteForUser(mediaId, userId)
        }
        val requiredBytes = variant.sizeBytes ?: 0L
        require(requiredBytes == 0L || VideoDownloadEngine.availableBytes(context) > requiredBytes + 100L * 1024 * 1024) {
            "There is not enough internal storage for this download."
        }
        val now = System.currentTimeMillis()
        val downloadRequestId = VideoDownloadEngine.downloadRequestId(userId, mediaId, variant.id)
        manager.downloadIndex.getDownload(downloadRequestId)?.let { manager.removeDownload(downloadRequestId) }
        dao.upsert(
            OfflineVideoEntity(
                mediaId = mediaId,
                ownerUserId = userId,
                title = title,
                thumbnailUrl = thumbnailUrl,
                selectedVariantId = variant.id,
                downloadRequestId = downloadRequestId,
                variantsJson = Json.encodeToString(variants),
                totalBytes = requiredBytes,
                durationMs = durationMs,
                authorizationState = authorization.name,
                authorizationEvidence = evidence,
                status = VideoDownloadStatus.QUEUED.name,
                createdAtMs = now,
                updatedAtMs = now,
            ),
        )
        try {
            VideoDownloadEngine.setWifiOnly(context, wifiOnly)
            WaveChordVideoDownloadService.add(context, VideoDownloadEngine.request(userId, mediaId, variant, resolvedUrl, downloadRequestId))
        } catch (failure: Throwable) {
            dao.deleteForUser(mediaId, userId)
            throw failure
        }
    }

    fun setWifiOnly(wifiOnly: Boolean) = VideoDownloadEngine.setWifiOnly(context, wifiOnly)

    /**
     * Repairs account records after process death: unfinished rows whose Media3 download vanished are
     * surfaced as FAILED so the UI can offer Retry, and any surviving queue is resumed.
     */
    @OptIn(UnstableApi::class)
    suspend fun reconcile(userId: String) {
        val rows = dao.getAllForUser(userId)
        if (rows.isNotEmpty()) {
            val indexed = manager.downloadIndex.getDownloads().use { cursor ->
                buildSet {
                    while (cursor.moveToNext()) add(cursor.download.request.id)
                }
            }
            val now = System.currentTimeMillis()
            rows.forEach { row ->
                if (row.downloadRequestId.isNotBlank() && row.downloadRequestId in indexed) return@forEach
                when (row.status) {
                    VideoDownloadStatus.COMPLETED.name -> dao.upsert(
                        row.copy(
                            status = VideoDownloadStatus.FAILED.name,
                            errorMessage = "Offline file is missing. Tap retry.",
                            updatedAtMs = now,
                        ),
                    )
                    VideoDownloadStatus.QUEUED.name,
                    VideoDownloadStatus.DOWNLOADING.name,
                    VideoDownloadStatus.PAUSED.name,
                    VideoDownloadStatus.REMOVING.name,
                    -> dao.upsert(
                        row.copy(
                            status = VideoDownloadStatus.FAILED.name,
                            errorMessage = "Download was interrupted. Tap retry.",
                            updatedAtMs = now,
                        ),
                    )
                }
            }
        }
        VideoDownloadEngine.resumeUnfinishedDownloads(context)
    }

    suspend fun pause(userId: String, downloadId: String) {
        if (ownsDownload(userId, downloadId)) WaveChordVideoDownloadService.pause(context, downloadId)
    }
    suspend fun resume(userId: String, downloadId: String) {
        if (ownsDownload(userId, downloadId)) WaveChordVideoDownloadService.resume(context, downloadId)
    }
    suspend fun cancel(userId: String, downloadId: String) {
        val row = dao.getByDownloadRequestId(downloadId).firstOrNull { it.ownerUserId == userId } ?: return
        WaveChordVideoDownloadService.remove(context, downloadId)
        dao.deleteForUser(row.mediaId, userId)
    }
    suspend fun retry(userId: String, downloadId: String, refreshedUrl: String): Result<Unit> = runCatching {
        val row = dao.getByDownloadRequestId(downloadId).firstOrNull { it.ownerUserId == userId }
            ?: error("This download is not available in the active account.")
        val variant = Json.decodeFromString<List<VideoVariant>>(row.variantsJson)
            .firstOrNull { it.id == row.selectedVariantId }
            ?: error("The selected video quality is no longer available.")
        require(runCatching { java.net.URI(refreshedUrl).scheme == "https" }.getOrDefault(false)) {
            "The refreshed download link is invalid."
        }
        dao.upsert(
            row.copy(
                status = VideoDownloadStatus.QUEUED.name,
                errorMessage = null,
                bytesDownloaded = 0L,
                downloadSpeedBytesPerSec = 0L,
                estimatedRemainingMs = null,
                updatedAtMs = System.currentTimeMillis(),
            ),
        )
        val request = VideoDownloadEngine.request(userId, row.mediaId, variant, refreshedUrl, downloadId)
        WaveChordVideoDownloadService.retry(context, request)
    }

    @OptIn(UnstableApi::class)
    suspend fun delete(userId: String, mediaId: String, variantId: String) {
        dao.getForUser(mediaId, userId)
            ?.takeIf { it.selectedVariantId == variantId }
            ?.let {
                WaveChordVideoDownloadService.remove(context, it.downloadRequestId)
                dao.deleteForUser(mediaId, userId)
            }
    }

    suspend fun get(userId: String, mediaId: String): OfflineVideoEntity? = dao.getForUser(mediaId, userId)

    suspend fun getByDownloadRequestId(userId: String, downloadId: String): OfflineVideoEntity? =
        dao.getByDownloadRequestId(downloadId).firstOrNull { it.ownerUserId == userId }

    suspend fun savePlaybackPosition(userId: String, mediaId: String, positionMs: Long) {
        dao.getForUser(mediaId, userId)?.let { row ->
            dao.upsert(row.copy(lastPlaybackPositionMs = positionMs.coerceAtLeast(0L), updatedAtMs = System.currentTimeMillis()))
        }
    }

    @OptIn(UnstableApi::class)
    suspend fun currentDownloads(userId: String): List<Download> = manager.downloadIndex.getDownloads().use { cursor ->
        val prefix = "${VideoDownloadEngine.downloadRequestId(userId, "", "").substringBefore(':')}:"
        buildList {
            while (cursor.moveToNext()) {
                val download = cursor.download
                if (download.request.id.startsWith(prefix)) add(download)
            }
        }
    }

    @OptIn(UnstableApi::class)
    suspend fun requestFor(userId: String, mediaId: String, variantId: String): DownloadRequest? {
        val record = dao.getForUser(mediaId, userId) ?: return null
        if (record.status != VideoDownloadStatus.COMPLETED.name || record.selectedVariantId != variantId) return null
        return manager.downloadIndex.getDownload(VideoDownloadEngine.downloadRequestId(userId, mediaId, variantId))?.request
    }

    private suspend fun ownsDownload(userId: String, downloadId: String): Boolean =
        getByDownloadRequestId(userId, downloadId) != null
}
