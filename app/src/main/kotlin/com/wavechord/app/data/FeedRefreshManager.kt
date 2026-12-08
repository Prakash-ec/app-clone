package com.wavechord.app.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.lastOrNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

class FeedRefreshManager(
    private val repo: WaveChordRepository,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    var autoRefreshIntervalMinutes: Long = 5L
        private set
    var minAutoRefreshIntervalMinutes: Long = 2L
        private set
    var staleThresholdMinutes: Long = 10L
        private set
    var isAutoRefreshEnabled: Boolean = true
        private set

    private val lastRefreshMsByCategory = ConcurrentHashMap<FeedCategory, Long>()
    private var refreshInFlight = false
    private val refreshRequestChannel = Channel<RefreshRequest>(Channel.CONFLATED)

    private val _refreshState = MutableStateFlow<RefreshState>(RefreshState.Idle)
    val refreshState: StateFlow<RefreshState> = _refreshState.asStateFlow()

    private val _isStale = MutableStateFlow<Boolean>(true)
    val isStale: StateFlow<Boolean> = _isStale.asStateFlow()

    val lastRefreshTimeMs: Long get() = lastRefreshMsByCategory.values.maxOrNull() ?: 0L

    data class RefreshRequest(
        val category: FeedCategory,
        val force: Boolean,
        val source: RefreshSource,
    )

    enum class RefreshSource {
        MANUAL, CATEGORY, AUTO, FOREGROUND, INIT,
    }

    sealed class RefreshState {
        object Idle : RefreshState()
        data class Refreshing(val source: RefreshSource, val category: FeedCategory) : RefreshState()
        data class Success(val category: FeedCategory, val videoCount: Int) : RefreshState()
        data class Error(val category: FeedCategory, val message: String) : RefreshState()
    }

    init {
        scope.launch { processRefreshRequests() }
        scope.launch { autoRefreshLoop() }
    }

    fun requestRefresh(category: FeedCategory, force: Boolean = false, source: RefreshSource = RefreshSource.MANUAL) {
        scope.launch { refreshRequestChannel.trySend(RefreshRequest(category, force, source)) }
    }

    fun onAppForegrounded(category: FeedCategory) {
        if (!isAutoRefreshEnabled) return
        val now = System.currentTimeMillis()
        val last = lastRefreshMsByCategory[category] ?: 0L
        val minutesSinceRefresh = (now - last) / (1000L * 60L)
        if (minutesSinceRefresh >= staleThresholdMinutes || last == 0L) {
            requestRefresh(category, force = true, source = RefreshSource.FOREGROUND)
        } else {
            _isStale.value = false
        }
    }

    fun onAppBackgrounded() {}

    fun setAutoRefreshEnabled(enabled: Boolean) { isAutoRefreshEnabled = enabled }

    fun configure(
        autoRefreshIntervalMinutes: Long = 5L,
        minAutoRefreshIntervalMinutes: Long = 2L,
        staleThresholdMinutes: Long = 10L,
    ) {
        this.autoRefreshIntervalMinutes = autoRefreshIntervalMinutes.coerceAtLeast(1L)
        this.minAutoRefreshIntervalMinutes = minAutoRefreshIntervalMinutes.coerceAtLeast(1L)
        this.staleThresholdMinutes = staleThresholdMinutes.coerceAtLeast(1L)
    }

    private fun recordRefreshSuccess(category: FeedCategory) {
        lastRefreshMsByCategory[category] = System.currentTimeMillis()
        _isStale.value = false
    }

    private fun processRefreshRequests() = scope.launch {
        for (request in refreshRequestChannel) {
            if (refreshInFlight) continue
            refreshInFlight = true
            _refreshState.value = RefreshState.Refreshing(request.source, request.category)
            try {
                repo.observeDiscoveryHome(category = request.category, forceRefresh = request.force)
                    .lastOrNull()
                    ?.let { snapshot ->
                        recordRefreshSuccess(request.category)
                        _refreshState.value = RefreshState.Success(
                            category = request.category,
                            videoCount = snapshot.homeFeedVideos.size,
                        )
                    } ?: run {
                        _refreshState.value = RefreshState.Error(
                            category = request.category,
                            message = "No data available",
                        )
                    }
            } catch (e: Exception) {
                _refreshState.value = RefreshState.Error(
                    category = request.category,
                    message = e.message ?: "Unknown refresh error",
                )
            } finally {
                refreshInFlight = false
            }
        }
    }

    private fun autoRefreshLoop() = scope.launch {
        val intervalMs = autoRefreshIntervalMinutes * 60_000L
        var lastAutoRefresh = 0L
        while (isActive) {
            withContext(Dispatchers.Default) { kotlinx.coroutines.delay(intervalMs) }
            if (!isAutoRefreshEnabled || !isForeground) continue
            val now = System.currentTimeMillis()
            if (now - lastAutoRefresh < minAutoRefreshIntervalMinutes * 60_000L) continue
            val currentCategory = _selectedCategory
            val lastRefresh = lastRefreshMsByCategory[currentCategory] ?: 0L
            val minutesSinceRefresh = (now - lastRefresh) / (1000L * 60L)
            if (minutesSinceRefresh >= autoRefreshIntervalMinutes || lastRefresh == 0L) {
                lastAutoRefresh = now
                requestRefresh(currentCategory, force = true, source = RefreshSource.AUTO)
            }
        }
    }

    private var _selectedCategory = FeedCategory.ALL
    val selectedCategory: FeedCategory get() = _selectedCategory
    fun setSelectedCategory(category: FeedCategory) { _selectedCategory = category }

    @get:Suppress("UNCHECKED_PROPERTY_DELEGATE")
    private var isForeground = false
    fun setForeground(foreground: Boolean) {
        isForeground = foreground
        if (foreground) onAppForegrounded(_selectedCategory)
    }

    suspend fun forceRefreshAll() {
        val categories = listOf(
            FeedCategory.ALL, FeedCategory.MUSIC, FeedCategory.TECH,
            FeedCategory.PODCASTS, FeedCategory.GAMING, FeedCategory.SCIENCE, FeedCategory.NEWS,
        )
        for (cat in categories) {
            if (!currentCoroutineContext().isActive) break
            requestRefresh(cat, force = true, source = RefreshSource.MANUAL)
            withContext(Dispatchers.Default) { kotlinx.coroutines.delay(1_000L) }
        }
    }

    fun shutdown() {
        scope.cancel()
    }
}