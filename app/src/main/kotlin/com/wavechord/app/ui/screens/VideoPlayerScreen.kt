package com.wavechord.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.ClosedCaptionOff
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wavechord.app.ui.VideoDetailUiState
import com.wavechord.app.ui.components.AuthTierPill
import com.wavechord.app.ui.components.TrackRowItem
import com.wavechord.app.ui.components.formatDurationMs
import com.wavechord.app.ui.theme.WaveChordPalette
import com.wavechord.core.model.ChannelDetailModel
import com.wavechord.core.model.MediaSourceKind
import com.wavechord.core.model.MediaTrack
import com.wavechord.player.youtube.YouTubePlayerController
import com.wavechord.player.youtube.YouTubePlayerHost
import com.wavechord.player.youtube.YouTubePlayerState

@Composable
fun VideoPlayerScreen(
    videoId: String,
    detailState: VideoDetailUiState,
    playerState: YouTubePlayerState,
    controller: YouTubePlayerController,
    isInPipMode: Boolean,
    isPipSupported: Boolean,
    isFavorite: Boolean,
    onBack: () -> Unit,
    onBeforePlaybackStart: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onEnterPip: () -> Unit,
    onOpenChannel: (String) -> Unit,
    onToggleFavorite: (MediaTrack) -> Unit,
    onAddToPlaylist: (MediaTrack) -> Unit,
) {
    val context = LocalContext.current
    var showRateMenu by remember { mutableStateOf(false) }
    var showCaptionMenu by remember { mutableStateOf(false) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }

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
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                Text(
                    text = "Official YouTube Embed",
                    style = MaterialTheme.typography.titleMedium,
                    color = WaveChordPalette.InkPrimary,
                )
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

        // Official YouTube IFrame Player Surface
        Box(
            modifier = if (detailState.isFullscreen || isInPipMode) {
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
            } else {
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
            },
        ) {
            YouTubePlayerHost(
                videoId = videoId,
                controller = controller,
                onBeforePlaybackStart = onBeforePlaybackStart,
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (isInPipMode) return@Column

        // Custom WaveChord Video Interface Controls (augmenting official YouTube embed)
        Surface(
            color = WaveChordPalette.SlateElevated,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                val duration = playerState.durationMs.coerceAtLeast(1L)
                val progress = if (isScrubbing) {
                    scrubFraction
                } else {
                    (playerState.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
                }

                Slider(
                    value = progress,
                    onValueChange = {
                        isScrubbing = true
                        scrubFraction = it
                    },
                    onValueChangeFinished = {
                        controller.seekTo((scrubFraction * duration).toLong())
                        isScrubbing = false
                    },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${formatDurationMs(playerState.positionMs)} / ${formatDurationMs(playerState.durationMs)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = WaveChordPalette.InkMuted,
                    )
                    Text(
                        text = "Quality: ${playerState.currentQuality.uppercase()} (Auto)",
                        style = MaterialTheme.typography.labelSmall,
                        color = WaveChordPalette.ResonanceCyan,
                    )
                }

                Spacer(Modifier.height(6.dp))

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
                                tint = WaveChordPalette.ResonanceCyan,
                                modifier = Modifier.size(30.dp),
                            )
                        }
                        IconButton(onClick = { controller.seekBy(10_000L) }) {
                            Icon(Icons.Rounded.Forward10, contentDescription = "Forward 10s")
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
                    }
                }
            }
        }

        if (!detailState.isFullscreen) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (playerState.errorMessage != null) {
                    Surface(
                        color = WaveChordPalette.CrimsonAlert.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, WaveChordPalette.CrimsonAlert.copy(alpha = 0.5f)),
                    ) {
                        Text(
                            text = playerState.errorMessage!!,
                            color = WaveChordPalette.CrimsonAlert,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }

                Text(
                    text = detail?.title ?: "Loading video metadata...",
                    style = MaterialTheme.typography.headlineSmall,
                    color = WaveChordPalette.InkPrimary,
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    detail?.let { AuthTierPill(it.authTierUsed) }
                    if (detail?.viewCount != null) {
                        Text(
                            text = "${detail.viewCount} views",
                            style = MaterialTheme.typography.labelMedium,
                            color = WaveChordPalette.InkMuted,
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilledTonalButton(onClick = { onToggleFavorite(currentTrack) }) {
                        Icon(
                            if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (isFavorite) "Favorited" else "Favorite")
                    }
                    FilledTonalButton(onClick = { onAddToPlaylist(currentTrack) }) {
                        Icon(Icons.Rounded.PlaylistAdd, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save to Playlist")
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = WaveChordPalette.SlateElevated,
                    border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = detail?.channelTitle ?: "YouTube Creator",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = if (!detail?.channelId.isNullOrBlank()) {
                                    "Channel ID: ${detail?.channelId}"
                                } else {
                                    "Channel metadata resolved via oEmbed"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = WaveChordPalette.InkMuted,
                            )
                        }
                        if (!detail?.channelId.isNullOrBlank()) {
                            TextButton(onClick = { onOpenChannel(detail!!.channelId!!) }) {
                                Text("Open Channel")
                            }
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = WaveChordPalette.SlateElevated,
                    border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "Playback & Quality Policy",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = "Playback runs inside the official YouTube IFrame Player API. YouTube manages adaptive bitrate automatically (manual quality override APIs were deprecated by YouTube). Picture-in-Picture keeps video visible while multitasking without stripping ads or extracting raw streams.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = WaveChordPalette.InkMuted,
                        )
                        if (!detail?.description.isNullOrBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = detail!!.description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = WaveChordPalette.InkPrimary,
                            )
                        }
                    }
                }
            }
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
            Text(
                text = "Loading channel RSS feed...",
                color = WaveChordPalette.InkMuted,
                modifier = Modifier.padding(16.dp),
            )
        } else if (detail == null) {
            Text(
                text = result.exceptionOrNull()?.message ?: "Failed to load channel",
                color = WaveChordPalette.CrimsonAlert,
                modifier = Modifier.padding(16.dp),
            )
        } else {
            androidx.compose.foundation.lazy.LazyColumn(
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    bottom = contentPadding.calculateBottomPadding() + 24.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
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
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(detail.title, style = MaterialTheme.typography.headlineSmall)
                                    detail.handle?.let { Text(it, color = WaveChordPalette.InkMuted) }
                                }
                                AuthTierPill(detail.authTierUsed)
                            }
                            if (detail.subscriberCount != null) {
                                Text(
                                    text = "${detail.subscriberCount} subscribers • ${detail.videoCount ?: 0} videos",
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
                                Text(if (isSubscribed) "Subscribed in RSS" else "Subscribe to Channel RSS")
                            }
                        }
                    }
                }
                item {
                    Text("Recent Uploads", style = MaterialTheme.typography.titleMedium)
                }
                items(detail.recentVideos.size) { index ->
                    val video = detail.recentVideos[index]
                    TrackRowItem(
                        track = video,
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
