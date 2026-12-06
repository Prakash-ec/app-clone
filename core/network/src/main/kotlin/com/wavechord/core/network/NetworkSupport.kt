package com.wavechord.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

object WaveChordHttp {
    const val USER_AGENT = "WaveChordAndroid/1.0 (https://wavechord.local; contact@wavechord.app)"

    fun createClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .addInterceptor { chain ->
            val req = chain.request().newBuilder()
                .header("User-Agent", USER_AGENT)
                .build()
            chain.proceed(req)
        }
        .build()
}

/**
 * Tracks network availability and metered status lock-free via ConnectivityManager callbacks.
 * meteredConnection == null means offline; true == metered/cellular; false == unmetered/Wi-Fi.
 */
class NetworkMonitor(context: Context) {
    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val _meteredConnection = MutableStateFlow<Boolean?>(currentMeteredState())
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
