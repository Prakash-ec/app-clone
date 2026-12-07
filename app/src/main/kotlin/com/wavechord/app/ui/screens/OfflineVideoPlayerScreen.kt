package com.wavechord.app.ui.screens

import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.media3.common.Player
import com.wavechord.player.video.VideoDownloadRepository
import com.wavechord.player.video.VideoDownloadEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
@Composable
fun OfflineVideoPlayerScreen(
    repository: VideoDownloadRepository,
    userId: String,
    mediaId: String,
    variantId: String,
    onPlaybackChanged: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var sourceUri by remember(mediaId, variantId) { mutableStateOf<String?>(null) }
    var isProgressive by remember(mediaId, variantId) { mutableStateOf(false) }
    var error by remember(mediaId, variantId) { mutableStateOf<String?>(null) }
    LaunchedEffect(mediaId, variantId) {
        val request = withContext(Dispatchers.IO) { repository.requestFor(userId, mediaId, variantId) }
        sourceUri = request?.uri?.toString()
        isProgressive = request?.mimeType?.startsWith("video/") == true
        if (request == null) error = "This video is not available offline."
        else error = null
    }
    val player = remember(sourceUri, isProgressive) {
        sourceUri?.let { uri ->
            ExoPlayer.Builder(context)
                .setMediaSourceFactory(DefaultMediaSourceFactory(VideoDownloadEngine.offlineCacheDataSourceFactory(context)))
                .build().apply {
                    val item = MediaItem.Builder().setUri(uri)
                    if (isProgressive) {
                        item.setCustomCacheKey(VideoDownloadEngine.cacheKey(userId, mediaId, variantId))
                    }
                    setMediaItem(item.build())
                    prepare()
                    playWhenReady = true
                }
        }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { onPlaybackChanged(isPlaying) }
        }
        player?.addListener(listener)
        onDispose {
            player?.removeListener(listener)
            onPlaybackChanged(false)
            player?.let { current ->
                val position = current.currentPosition
                coroutineScope.launch(Dispatchers.IO) {
                    repository.savePlaybackPosition(userId, mediaId, position)
                }
                current.release()
            }
        }
    }
    LaunchedEffect(player, userId, mediaId) {
        val current = player ?: return@LaunchedEffect
        val savedPosition = withContext(Dispatchers.IO) { repository.get(userId, mediaId)?.lastPlaybackPositionMs ?: 0L }
        if (savedPosition > 0L) current.seekTo(savedPosition)
        while (isActive) {
            delay(5_000)
            withContext(Dispatchers.IO) { repository.savePlaybackPosition(userId, mediaId, current.currentPosition) }
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when {
            error != null -> Text(error ?: "Unable to open offline video", color = MaterialTheme.colorScheme.error)
            player == null -> CircularProgressIndicator()
            else -> AndroidView(
                factory = { viewContext ->
                    PlayerView(viewContext).apply {
                        this.player = player
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        useController = true
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
