package com.wavechord.player.media3

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.wavechord.core.network.WaveChordHttp
import java.io.File
import okhttp3.OkHttpClient

/**
 * Policy-compliant audio cache for authorized remote streams (Audius Open Music &
 * Internet Archive Creative Commons). Local file:// / content:// URIs and transient
 * iTunes 30s previews bypass disk caching completely.
 */
@OptIn(UnstableApi::class)
class AudioCacheManager(
    context: Context,
    httpClient: OkHttpClient = WaveChordHttp.createClient(),
    initialMaxBytes: Long = 256L * 1024 * 1024,
) {
    private val cacheDir = File(context.cacheDir, "authorized_audio_cache").apply { mkdirs() }
    private val databaseProvider = StandaloneDatabaseProvider(context.applicationContext)
    private val evictor = LeastRecentlyUsedCacheEvictor(initialMaxBytes.coerceAtLeast(16L * 1024 * 1024))
    private val cache = SimpleCache(cacheDir, evictor, databaseProvider)

    private val upstreamFactory = DefaultDataSource.Factory(
        context.applicationContext,
        OkHttpDataSource.Factory(httpClient),
    )

    private val cacheFactory = CacheDataSource.Factory()
        .setCache(cache)
        .setUpstreamDataSourceFactory(upstreamFactory)
        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    /**
     * Routes local URIs and iTunes preview streams straight to DefaultDataSource (no cache write),
     * while caching authorized open streams via SimpleCache.
     */
    fun playbackDataSourceFactory(): DataSource.Factory = DataSource.Factory {
        val defaultSource = upstreamFactory.createDataSource()
        val cachedSource = cacheFactory.createDataSource()
        RoutingAudioDataSource(defaultSource, cachedSource)
    }

    fun cacheUsageBytes(): Long = cache.cacheSpace

    fun clearCache() {
        runCatching {
            cache.keys.toList().forEach { key ->
                cache.removeResource(key)
            }
        }
    }

    fun release() {
        runCatching { cache.release() }
    }

    private class RoutingAudioDataSource(
        private val direct: DataSource,
        private val cached: DataSource,
    ) : DataSource {
        private var active: DataSource? = null

        override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {
            direct.addTransferListener(transferListener)
            cached.addTransferListener(transferListener)
        }

        override fun open(dataSpec: androidx.media3.datasource.DataSpec): Long {
            val uri = dataSpec.uri
            val scheme = uri.scheme?.lowercase().orEmpty()
            val host = uri.host?.lowercase().orEmpty()
            val bypassCache = scheme == "file" ||
                scheme == "content" ||
                host.contains("itunes.apple.com") ||
                host.contains("mzstatic.com")
            val chosen = if (bypassCache) direct else cached
            active = chosen
            return chosen.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            active?.read(buffer, offset, length) ?: androidx.media3.common.C.RESULT_END_OF_INPUT

        override fun getUri(): android.net.Uri? = active?.uri

        override fun close() {
            try {
                active?.close()
            } finally {
                active = null
            }
        }
    }
}
