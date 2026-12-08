package com.wavechord.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.ClosedCaptionOff
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wavechord.app.ui.VideoDetailUiState
import com.wavechord.app.ui.components.ChannelAvatarBadge
import com.wavechord.app.ui.components.TrackRowItem
import com.wavechord.app.ui.components.YouTubeVideoCompactRow
import com.wavechord.app.ui.components.formatCompactCount
import com.wavechord.app.ui.components.formatDurationMs
import com.wavechord.app.ui.components.formatPublishedLabel
import com.wavechord.app.ui.theme.WaveChordPalette
import com.wavechord.core.model.ChannelDetailModel
import com.wavechord.core.model.MediaSourceKind
import com.wavechord.core.model.MediaTrack
import com.wavechord.player.youtube.YouTubePlayerController
import com.wavechord.player.youtube.YouTubePlayerHost
import com.wavechord.player.youtube.YouTubePlayerState

enum class VideoContentScale {
    Fit,
    Fill
}

@Composable
fun VideoPlayerScreen(
    videoId: String,
    detailState: VideoDetailUiState,
    playerState: YouTubePlayerState,
    relatedVideos: List<MediaTrack>,
    favoriteIds: Set<String>,
    isChannelSubscribed: Boolean,
    controller: YouTubePlayerController,
    isInPipMode: Boolean,
    isPipSupported: Boolean,
    isFavorite: Boolean,
    onBack: () -> Unit,
    onBeforePlaybackStart: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onSetFullscreen: (Boolean) -> Unit,
    onEnterPip: () -> Unit,
    onOpenChannel: (String) -> Unit,
    onToggleChannelSubscribe: (String) -> Unit,
    onOpenRelatedVideo: (MediaTrack) -> Unit,
    onToggleFavorite: (MediaTrack) -> Unit,
    onAddToPlaylist: (MediaTrack) -> Unit,
) {
    val context = LocalContext.current
    var showRateMenu by remember { mutableStateOf(false) }
    var showCaptionMenu by remember { mutableStateOf(false) }
    var showVolumeSlider by remember { mutableStateOf(false) }
    var showDescription by remember { mutableStateOf(false) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }
    var showSlowLoadingActions by remember(videoId) { mutableStateOf(false) }
    var videoContentScale by remember { mutableStateOf(VideoContentScale.Fit) }
    var showContentScaleMenu by remember { mutableStateOf(false) }

    LaunchedEffect(videoId, playerState.status, playerState.errorMessage) {
        if (playerState.isBufferingOrLoading && playerState.errorMessage == null) {
            delay(12_000L)
            showSlowLoadingActions = true
        } else {
            showSlowLoadingActions = false
        }
    }

    val detail = detailState.detail
    val currentTrack = MediaTrack(
        id = "yt:$videoId",
        title = detail?.title ?: "YouTube Video",
        artist = detail?.channelTitle ?: "YouTube",
        artworkUrl = detail?.thumbnailUrl ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
        sourceKind = MediaSourceKind.YOUTUBE_VIDEO,
        youtubeVideoId = videoId,
        channelId = detail?.channelId,
        channelTitle = detail?.channelTitle,
        durationMs = playerState.durationMs,
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WaveChordPalette.ObsidianCanvas),
    ) {
        if (!detailState.isFullscreen && !isInPipMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                    Text(
                        text = detail?.channelTitle ?: "YouTube Player",
                        style = MaterialTheme.typography.titleMedium,
                        color = WaveChordPalette.InkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$videoId")),
                            )
                        }
                    },
                ) {
                    Icon(Icons.Rounded.OpenInNew, contentDescription = "Open in YouTube")
                }
            }
        }

        // Official YouTube IFrame Player Surface (centered, 16:9 responsive, or full screen)
        val isFullscreen = detailState.isFullscreen || isInPipMode
        Box(
            modifier = when {
                isFullscreen && videoContentScale == VideoContentScale.Fill -> Modifier.fillMaxSize()
                else -> Modifier.fillMaxWidth().aspectRatio(16f / 9f)
            }.background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            YouTubePlayerHost(
                videoId = videoId,
                controller = controller,
                onBeforePlaybackStart = onBeforePlaybackStart,
                isInPipMode = isInPipMode,
                onFullscreenRequested = onSetFullscreen,
                contentScaleMode = if (videoContentScale == VideoContentScale.Fill) "fill" else "fit",
                modifier = Modifier.fillMaxSize(),
            )

            if (playerState.isBufferingOrLoading && playerState.errorMessage == null) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        color = WaveChordPalette.YouTubeRed,
                        modifier = Modifier.size(36.dp),
                    )
                    if (showSlowLoadingActions) {
                        Surface(
                            color = WaveChordPalette.ObsidianCanvas.copy(alpha = 0.88f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 18.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "Still buffering?",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = WaveChordPalette.InkPrimary,
                                )
                                TextButton(
                                    onClick = {
                                        showSlowLoadingActions = false
                                        controller.retry()
                                    },
                                ) {
                                    Text("Retry")
                                }
                                TextButton(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$videoId")),
                                            )
                                        }
                                    },
                                ) {
                                    Text("YouTube")
                                }
                            }
                        }
                    }
                }
            }

            if (!isInPipMode) {
                val duration = playerState.durationMs.coerceAtLeast(1L)
                val progress = if (isScrubbing) {
                    scrubFraction
                } else {
                    (playerState.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
                }
                YouTubeOverlayTimelineBar(
                    progress = progress,
                    isScrubbing = isScrubbing,
                    onScrubStartOrChange = { frac ->
                        isScrubbing = true
                        scrubFraction = frac
                    },
                    onScrubFinish = {
                        controller.seekTo((scrubFraction * duration).toLong())
                        isScrubbing = false
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth(),
                )
            }
        }

        if (isInPipMode) return@Column

        // Compact YouTube-style Playback & Audio Controls Bar (hidden in fullscreen)
        if (!isFullscreen) {
            Surface(
                color = WaveChordPalette.SlateElevated,
                modifier = Modifier.fillMaxWidth(),
            ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val displayedPosMs = if (isScrubbing) {
                        (scrubFraction * playerState.durationMs.coerceAtLeast(1L)).toLong()
                    } else {
                        playerState.positionMs
                    }
                    Text(
                        text = "${formatDurationMs(displayedPosMs)} / ${formatDurationMs(playerState.durationMs)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = WaveChordPalette.InkMuted,
                    )
                    Text(
                        text = "${playerState.playbackRate}x • ${playerState.currentQuality.uppercase()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = WaveChordPalette.ResonanceCyan,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { controller.seekBy(-10_000L) }) {
                            Icon(Icons.Rounded.Replay10, contentDescription = "Rewind 10s")
                        }
                        IconButton(onClick = { controller.togglePlayPause() }) {
                            Icon(
                                imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (playerState.isPlaying) "Pause" else "Play",
                                tint = WaveChordPalette.InkPrimary,
                                modifier = Modifier.size(30.dp),
                            )
                        }
                        IconButton(onClick = { controller.seekBy(10_000L) }) {
                            Icon(Icons.Rounded.Forward10, contentDescription = "Forward 10s")
                        }
                        IconButton(onClick = { showVolumeSlider = !showVolumeSlider }) {
                            Icon(
                                imageVector = if (playerState.isMuted || playerState.volume == 0) {
                                    Icons.AutoMirrored.Rounded.VolumeOff
                                } else {
                                    Icons.AutoMirrored.Rounded.VolumeUp
                                },
                                contentDescription = "Volume",
                                tint = if (playerState.isMuted) WaveChordPalette.StudioAmber else WaveChordPalette.InkPrimary,
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box {
                            IconButton(onClick = { showRateMenu = true }) {
                                Icon(Icons.Rounded.Speed, contentDescription = "Playback speed")
                            }
                            DropdownMenu(expanded = showRateMenu, onDismissRequest = { showRateMenu = false }) {
                                listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { rate ->
                                    DropdownMenuItem(
                                        text = { Text("${rate}x") },
                                        onClick = {
                                            showRateMenu = false
                                            controller.setPlaybackRate(rate)
                                        },
                                    )
                                }
                            }
                        }

                        Box {
                            IconButton(onClick = { showCaptionMenu = true }) {
                                Icon(
                                    imageVector = if (playerState.captionsEnabled) Icons.Rounded.ClosedCaption else Icons.Rounded.ClosedCaptionOff,
                                    contentDescription = "Captions",
                                    tint = if (playerState.captionsEnabled) WaveChordPalette.StudioAmber else WaveChordPalette.InkPrimary,
                                )
                            }
                            DropdownMenu(expanded = showCaptionMenu, onDismissRequest = { showCaptionMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text(if (playerState.captionsEnabled) "Disable captions" else "Enable captions") },
                                    onClick = {
                                        showCaptionMenu = false
                                        controller.setCaptionsEnabled(!playerState.captionsEnabled)
                                    },
                                )
                                listOf(-1 to "Small", 0 to "Normal", 1 to "Large", 2 to "XL").forEach { (sz, label) ->
                                    DropdownMenuItem(
                                        text = { Text("Caption size: $label") },
                                        onClick = {
                                            showCaptionMenu = false
                                            controller.setCaptionFontSize(sz)
                                        },
                                    )
                                }
                            }
                        }

                        if (isPipSupported) {
                            IconButton(onClick = onEnterPip) {
                                Icon(Icons.Rounded.PictureInPictureAlt, contentDescription = "Picture in Picture")
                            }
                        }

                        IconButton(onClick = onToggleFullscreen) {
                            Icon(
                                imageVector = if (detailState.isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                contentDescription = "Toggle fullscreen",
                            )
                        }

                        Box {
                            IconButton(onClick = { showContentScaleMenu = true }) {
                                Icon(
                                    Icons.Rounded.AspectRatio,
                                    contentDescription = "Zoom / fit to screen",
                                    tint = if (videoContentScale == VideoContentScale.Fill) WaveChordPalette.StudioAmber else WaveChordPalette.InkPrimary,
                                )
                            }
                            DropdownMenu(
                                expanded = showContentScaleMenu,
                                onDismissRequest = { showContentScaleMenu = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Fit to screen") },
                                    onClick = {
                                        showContentScaleMenu = false
                                        videoContentScale = VideoContentScale.Fit
                                    },
                                    leadingIcon = { Icon(Icons.Rounded.AspectRatio, contentDescription = null) },
                                )
                                DropdownMenuItem(
                                    text = { Text("Zoom to fill") },
                                    onClick = {
                                        showContentScaleMenu = false
                                        videoContentScale = VideoContentScale.Fill
                                    },
                                    leadingIcon = { Icon(Icons.Rounded.ZoomIn, contentDescription = null) },
                                )
                            }
                        }
                    }
                }

                if (showVolumeSlider) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TextButton(onClick = { controller.toggleMute() }) {
                            Text(if (playerState.isMuted) "Unmute" else "Mute")
                        }
                        Slider(
                            value = (if (playerState.isMuted) 0 else playerState.volume) / 100f,
                            onValueChange = { controller.setVolume((it * 100).toInt()) },
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${if (playerState.isMuted) 0 else playerState.volume}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = WaveChordPalette.InkMuted,
                        )
                    }
                }
            }
        } // closes Surface
    } // closes if (!isFullscreen)

        if (!detailState.isFullscreen) {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (playerState.errorMessage != null) {
                    item {
                        Surface(
                            color = WaveChordPalette.CrimsonAlert.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, WaveChordPalette.CrimsonAlert.copy(alpha = 0.5f)),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = playerState.errorMessage!!,
                                    color = WaveChordPalette.CrimsonAlert,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { controller.retry() }) {
                                        Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Retry")
                                    }
                                    Button(
                                        onClick = {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$videoId")),
                                                )
                                            }
                                        },
                                    ) {
                                        Icon(Icons.Rounded.OpenInNew, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Open in YouTube")
                                    }
                                }
                            }
                        }
                    }
                }

                // Title, Views, Expandable Description (YouTube Mobile style)
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { showDescription = !showDescription },
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = detail?.title ?: "Loading video details...",
                            style = MaterialTheme.typography.headlineSmall,
                            color = WaveChordPalette.InkPrimary,
                            fontWeight = FontWeight.Bold,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val subline = buildList {
                                val views = formatCompactCount(detail?.viewCount)
                                if (views.isNotEmpty()) add("$views views")
                                val likes = formatCompactCount(detail?.likeCount)
                                if (likes.isNotEmpty()) add("$likes likes")
                                val date = formatPublishedLabel(detail?.publishedAt)
                                if (date.isNotEmpty()) add(date)
                            }.joinToString(" • ")
                            if (subline.isNotEmpty()) {
                                Text(
                                    text = subline,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = WaveChordPalette.InkMuted,
                                )
                            }
                            Icon(
                                imageVector = if (showDescription) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = "Toggle description",
                                tint = WaveChordPalette.InkMuted,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                if (showDescription && !detail?.description.isNullOrBlank()) {
                    val desc = detail.description
                    item {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = WaveChordPalette.GlassSurface,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = desc,
                                style = MaterialTheme.typography.bodyMedium,
                                color = WaveChordPalette.InkPrimary,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }

                // Action Pills Row
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilledTonalButton(onClick = { onToggleFavorite(currentTrack) }) {
                                Icon(
                                    if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(if (isFavorite) "Favorited" else "Favorite")
                            }
                        }
                        item {
                            FilledTonalButton(onClick = { onAddToPlaylist(currentTrack) }) {
                                Icon(Icons.Rounded.PlaylistAdd, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Save")
                            }
                        }
                        item {
                            FilledTonalButton(
                                onClick = {
                                    runCatching {
                                        val share = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, "https://www.youtube.com/watch?v=$videoId")
                                        }
                                        context.startActivity(Intent.createChooser(share, "Share video"))
                                    }
                                },
                            ) {
                                Icon(Icons.Rounded.Share, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Share")
                            }
                        }
                        item {
                            FilledTonalButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$videoId")),
                                        )
                                    }
                                },
                            ) {
                                Icon(Icons.Rounded.OpenInNew, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("YouTube")
                            }
                        }
                    }
                }

                // Channel Card with Open Channel & Subscribe
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = WaveChordPalette.SlateElevated,
                        border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !detail?.channelId.isNullOrBlank()) {
                                detail?.channelId?.let(onOpenChannel)
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ChannelAvatarBadge(name = detail?.channelTitle ?: "YouTube")
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = detail?.channelTitle ?: "YouTube Creator",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = detail?.subscriberCount?.let { "${formatCompactCount(it)} subscribers" }
                                        ?: "YouTube",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = WaveChordPalette.InkMuted,
                                )
                            }
                            val subChannelId = detail?.channelId
                            if (!subChannelId.isNullOrBlank()) {
                                Button(
                                    onClick = { onToggleChannelSubscribe(subChannelId) },
                                    shape = RoundedCornerShape(20.dp),
                                ) {
                                    Text(if (isChannelSubscribed) "Subscribed" else "Subscribe")
                                }
                            }
                        }
                    }
                }

                // Up Next / Related Videos
                if (relatedVideos.isNotEmpty()) {
                    item {
                        HorizontalDivider(color = WaveChordPalette.HairlineBorder)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Up Next",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = WaveChordPalette.InkPrimary,
                        )
                    }
                    items(relatedVideos, key = { "rel_${it.id}" }) { related ->
                        YouTubeVideoCompactRow(
                            video = related,
                            isFavorite = related.id in favoriteIds,
                            onClick = { onOpenRelatedVideo(related) },
                            onToggleFavorite = { onToggleFavorite(related) },
                            onAddToPlaylist = onAddToPlaylist,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun YouTubeOverlayTimelineBar(
    progress: Float,
    isScrubbing: Boolean,
    onScrubStartOrChange: (Float) -> Unit,
    onScrubFinish: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val clamped = progress.coerceIn(0f, 1f)
    Box(
        modifier = modifier
            .height(16.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val widthPx = size.width.toFloat().coerceAtLeast(1f)
                    onScrubStartOrChange((offset.x / widthPx).coerceIn(0f, 1f))
                    onScrubFinish()
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val widthPx = size.width.toFloat().coerceAtLeast(1f)
                        onScrubStartOrChange((offset.x / widthPx).coerceIn(0f, 1f))
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val widthPx = size.width.toFloat().coerceAtLeast(1f)
                        onScrubStartOrChange((change.position.x / widthPx).coerceIn(0f, 1f))
                    },
                    onDragEnd = { onScrubFinish() },
                    onDragCancel = { onScrubFinish() },
                )
            },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp),
        ) {
            val strokePx = if (isScrubbing) 4.dp.toPx() else 2.5.dp.toPx()
            val y = size.height - strokePx / 2f
            val activeX = (size.width * clamped).coerceIn(0f, size.width)
            drawLine(
                color = Color.White.copy(alpha = 0.34f),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = strokePx,
                cap = StrokeCap.Butt,
            )
            if (activeX > 0f) {
                drawLine(
                    color = WaveChordPalette.YouTubeRed,
                    start = Offset(0f, y),
                    end = Offset(activeX, y),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Butt,
                )
            }
            val thumbRadius = if (isScrubbing) 6.5.dp.toPx() else 4.5.dp.toPx()
            drawCircle(
                color = WaveChordPalette.YouTubeRed,
                radius = thumbRadius,
                center = Offset(activeX, y),
            )
        }
    }
}

@Composable
fun ChannelDetailScreen(
    channelId: String,
    result: Result<ChannelDetailModel>?,
    isSubscribed: Boolean,
    favoriteIds: Set<String>,
    onBack: () -> Unit,
    onToggleSubscribe: (String) -> Unit,
    onOpenVideo: (MediaTrack) -> Unit,
    onToggleFavorite: (MediaTrack) -> Unit,
    onAddToPlaylist: (MediaTrack) -> Unit,
    contentPadding: PaddingValues,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WaveChordPalette.ObsidianCanvas)
            .padding(top = contentPadding.calculateTopPadding()),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Text("Channel", style = MaterialTheme.typography.headlineSmall)
        }

        val detail = result?.getOrNull()
        if (result == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = WaveChordPalette.YouTubeRed)
            }
        } else if (detail == null) {
            Text(
                text = result.exceptionOrNull()?.message ?: "Failed to load channel",
                color = WaveChordPalette.CrimsonAlert,
                modifier = Modifier.padding(16.dp),
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(
                    start = 14.dp,
                    end = 14.dp,
                    bottom = contentPadding.calculateBottomPadding() + 24.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = WaveChordPalette.SlateElevated,
                        border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    ChannelAvatarBadge(name = detail.title)
                                    Column {
                                        Text(detail.title, style = MaterialTheme.typography.headlineSmall)
                                        detail.handle?.let { Text(it, color = WaveChordPalette.InkMuted) }
                                    }
                                }
                            }
                            if (detail.subscriberCount != null) {
                                Text(
                                    text = "${formatCompactCount(detail.subscriberCount)} subscribers • ${detail.videoCount ?: 0} videos",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = WaveChordPalette.ResonanceCyan,
                                )
                            }
                            Text(
                                text = detail.description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = WaveChordPalette.InkMuted,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Button(onClick = { onToggleSubscribe(channelId) }) {
                                Icon(Icons.Rounded.RssFeed, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (isSubscribed) "Subscribed" else "Subscribe")
                            }
                        }
                    }
                }
                item {
                    Text("Recent Uploads", style = MaterialTheme.typography.titleMedium)
                }
                items(detail.recentVideos, key = { it.id }) { video ->
                    YouTubeVideoCompactRow(
                        video = video,
                        isFavorite = video.id in favoriteIds,
                        onClick = { onOpenVideo(video) },
                        onToggleFavorite = { onToggleFavorite(video) },
                        onAddToPlaylist = onAddToPlaylist,
                    )
                }
            }
        }
    }
}
