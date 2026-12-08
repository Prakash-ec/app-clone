package com.wavechord.app.ui.screens

import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.wavechord.player.video.VideoDownloadEngine
import com.wavechord.player.video.VideoDownloadRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    var downloadRequest by remember(mediaId, variantId) { mutableStateOf<DownloadRequest?>(null) }
    var error by remember(mediaId, variantId) { mutableStateOf<String?>(null) }
    var playbackError by remember(mediaId, variantId) { mutableStateOf<String?>(null) }
    var isFillMode by remember { mutableStateOf(false) }

    LaunchedEffect(mediaId, variantId) {
        val request = withContext(Dispatchers.IO) { repository.requestFor(userId, mediaId, variantId) }
        downloadRequest = request
        error = if (request == null) {
            "This video is not available offline anymore. Re-download it from your library."
        } else {
            null
        }
    }

    val player = remember(downloadRequest) {
        downloadRequest?.let { request ->
            val mediaItem = MediaItem.Builder()
                .setUri(request.uri)
                .apply {
                    request.mimeType?.takeIf(String::isNotBlank)?.let(::setMimeType)
                    request.customCacheKey?.takeIf(String::isNotBlank)?.let(::setCustomCacheKey)
                }
                .build()
            ExoPlayer.Builder(context)
                .setMediaSourceFactory(DefaultMediaSourceFactory(VideoDownloadEngine.offlineCacheDataSourceFactory(context)))
                .build().apply {
                    setMediaItem(mediaItem)
                    prepare()
                    playWhenReady = true
                }
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                onPlaybackChanged(isPlaying)
            }

            override fun onPlayerError(playerError: PlaybackException) {
                playbackError = "Offline playback failed (${playerError.errorCodeName}). The download may be incomplete - delete and re-download it."
            }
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

    BackHandler(onBack = onBack)

    Box(
        modifier = Modifier.fillMaxSize().background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        when {
            error != null -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.padding(24.dp),
                ) {
                    Text(
                        text = error.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                    )
                    Button(onClick = onBack) { Text("Back to library") }
                }
            }
            player == null -> CircularProgressIndicator(color = Color.White)
            else -> AndroidView(
                factory = { viewContext ->
                    PlayerView(viewContext).apply {
                        this.player = player
                        useController = true
                        keepScreenOn = true
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                    }
                },
                modifier = if (isFillMode) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                },
            )
        }
        if (player != null) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
            ) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            IconButton(
                onClick = { isFillMode = !isFillMode },
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
            ) {
                Icon(
                    if (isFillMode) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                    contentDescription = if (isFillMode) "Fit to screen" else "Fill screen",
                    tint = Color.White,
                )
            }
        }
        playbackError?.let { message ->
            Text(
                text = message,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp)
                    .background(Color(0xCC000000))
                    .padding(12.dp),
                textAlign = TextAlign.Center,
            )
        }
    }
}
