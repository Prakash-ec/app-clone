package com.wavechord.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Cache
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

object WaveChordHttp {
    const val USER_AGENT = "WaveChordAndroid/1.0 (https://wavechord.local; contact@wavechord.app)"

    fun createClient(context: Context? = null): OkHttpClient {
        val dispatcher = Dispatcher().apply {
            maxRequests = 32
            maxRequestsPerHost = 8
        }
        val builder = OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .addInterceptor { chain ->
                val req = chain.request().newBuilder()
                    .header("User-Agent", USER_AGENT)
                    .build()
                chain.proceed(req)
            }
        if (context != null) {
            runCatching {
                val cacheDir = File(context.applicationContext.cacheDir, "http_cache")
                builder.cache(Cache(cacheDir, 16L * 1024L * 1024L))
            }
        }
        return builder.build()
    }
}

suspend fun <T> executeWithRetry(
    client: OkHttpClient,
    request: Request,
    maxAttempts: Int = 2,
    initialBackoffMs: Long = 250L,
    transform: (Response) -> T,
): T {
    var attempt = 0
    var backoff = initialBackoffMs
    var lastError: Throwable? = null
    while (attempt < maxAttempts) {
        attempt++
        try {
            client.newCall(request).execute().use { resp ->
                if (resp.code in listOf(502, 503, 504) && attempt < maxAttempts) {
                    delay(backoff)
                    backoff *= 2
                    return@use
                }
                return transform(resp)
            }
        } catch (io: IOException) {
            lastError = io
            if (attempt >= maxAttempts) throw io
            delay(backoff)
            backoff *= 2
        }
    }
    throw (lastError ?: IOException("Request failed after $maxAttempts attempts"))
}

/**
 * Tracks network availability and metered status lock-free via ConnectivityManager callbacks.
 * meteredConnection == null means offline; true == metered/cellular; false == unmetered/Wi-Fi.
 */
class NetworkMonitor(context: Context) {
    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val _meteredConnection = MutableStateFlow<Boolean?>(false)
    val meteredConnection: StateFlow<Boolean?> = _meteredConnection.asStateFlow()

    val isOnline: Boolean get() = _meteredConnection.value != null
    val isUnmetered: Boolean get() = _meteredConnection.value == false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            _meteredConnection.value = currentMeteredState()
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            _meteredConnection.value = !networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        }

        override fun onLost(network: Network) {
            _meteredConnection.value = currentMeteredState()
        }
    }

    fun start() {
        runCatching {
            connectivityManager?.registerDefaultNetworkCallback(callback)
        }
        _meteredConnection.value = currentMeteredState()
    }

    fun stop() {
        runCatching {
            connectivityManager?.unregisterNetworkCallback(callback)
        }
    }

    private fun currentMeteredState(): Boolean? {
        val cm = connectivityManager ?: return false
        val active = cm.activeNetwork ?: return null
        val caps = cm.getNetworkCapabilities(active) ?: return null
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return null
        return !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }
}
