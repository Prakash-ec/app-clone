package com.wavechord.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.wavechord.app.ui.components.ChannelAvatarBadge
import com.wavechord.app.ui.components.formatCompactCount
import com.wavechord.app.ui.theme.WaveChordPalette
import com.wavechord.core.model.MediaTrack
import com.wavechord.player.youtube.YouTubePlayerController
import com.wavechord.player.youtube.YouTubePlayerHost

private val SHORTS_TOPICS = listOf("Trending", "Music", "Tech", "Comedy", "Gaming")

@Composable
fun ShortsScreen(
    videos: List<MediaTrack>,
    selectedTopic: String,
    isLoading: Boolean,
    favoriteIds: Set<String>,
    isInPipMode: Boolean,
    onSelectTopic: (String) -> Unit,
    onRefresh: () -> Unit,
    onBeforePlaybackStart: () -> Unit,
    onOpenFullPlayer: (MediaTrack) -> Unit,
    onOpenChannel: (String) -> Unit,
    onToggleFavorite: (MediaTrack) -> Unit,
    onAddToPlaylist: (MediaTrack) -> Unit,
    contentPadding: PaddingValues,
) {
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(bottom = contentPadding.calculateBottomPadding()),
    ) {
        // Compact Topic Header Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(WaveChordPalette.ObsidianCanvas)
                .padding(
                    top = contentPadding.calculateTopPadding() + 6.dp,
                    bottom = 6.dp,
                    start = 12.dp,
                    end = 8.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Shorts",
                style = MaterialTheme.typography.titleLarge,
                color = WaveChordPalette.InkPrimary,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.width(10.dp))
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(SHORTS_TOPICS) { topic ->
                    val selected = topic.equals(selectedTopic, ignoreCase = true)
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectTopic(topic) },
                        label = { Text(topic, maxLines = 1, softWrap = false) },
                        shape = RoundedCornerShape(10.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = WaveChordPalette.GlassSurface,
                            labelColor = WaveChordPalette.InkPrimary,
                            selectedContainerColor = WaveChordPalette.ResonanceCyan,
                            selectedLabelColor = WaveChordPalette.ObsidianCanvas,
                        ),
                        border = null,
                    )
                }
            }
            IconButton(onClick = onRefresh) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Refresh Shorts",
                    tint = WaveChordPalette.InkPrimary,
                )
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            when {
                isLoading && videos.isEmpty() -> {
                    CircularProgressIndicator(color = WaveChordPalette.YouTubeRed)
                }
                videos.isEmpty() -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(24.dp),
                    ) {
                        Text(
                            text = "No Shorts available right now",
                            style = MaterialTheme.typography.titleMedium,
                            color = WaveChordPalette.InkPrimary,
                        )
                        Button(onClick = onRefresh) {
                            Text("Retry")
                        }
                    }
                }
                else -> {
                    val pagerState = rememberPagerState(pageCount = { videos.size })
                    VerticalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize(),
                        key = { idx -> videos[idx].id },
                    ) { page ->
                        val track = videos[page]
                        val videoId = track.youtubeVideoId.orEmpty()
                        val isSettled = pagerState.settledPage == page
                        val isFav = track.id in favoriteIds

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black),
                        ) {
                            if (isSettled && videoId.isNotBlank()) {
                                val shortsController = remember(videoId) { YouTubePlayerController() }
                                val playerState by shortsController.state.collectAsState()

                                YouTubePlayerHost(
                                    videoId = videoId,
                                    controller = shortsController,
                                    onBeforePlaybackStart = onBeforePlaybackStart,
                                    isInPipMode = isInPipMode,
                                    modifier = Modifier.fillMaxSize(),
                                )

                                if (playerState.isBufferingOrLoading && playerState.errorMessage == null) {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        CircularProgressIndicator(
                                            color = WaveChordPalette.YouTubeRed,
                                            modifier = Modifier.size(34.dp),
                                        )
                                    }
                                }

                                if (playerState.errorMessage != null) {
                                    Surface(
                                        color = WaveChordPalette.ObsidianCanvas.copy(alpha = 0.88f),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .align(Alignment.Center)
                                            .padding(16.dp),
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(14.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Text(
                                                text = playerState.errorMessage!!,
                                                color = WaveChordPalette.InkPrimary,
                                                style = MaterialTheme.typography.bodyMedium,
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                TextButton(onClick = { shortsController.retry() }) {
                                                    Text("Retry")
                                                }
                                                TextButton(
                                                    onClick = {
                                                        runCatching {
                                                            context.startActivity(
                                                                Intent(
                                                                    Intent.ACTION_VIEW,
                                                                    Uri.parse("https://www.youtube.com/shorts/$videoId"),
                                                                ),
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

                                // Quick Play/Pause pill in top-right corner
                                IconButton(
                                    onClick = { shortsController.togglePlayPause() },
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(12.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.55f)),
                                ) {
                                    Icon(
                                        imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = if (playerState.isPlaying) "Pause Short" else "Play Short",
                                        tint = Color.White,
                                    )
                                }
                            } else {
                                AsyncImage(
                                    model = track.artworkUrl ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                                    contentDescription = track.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }

                            // Subtle bottom gradient for readable title over Short
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .height(170.dp)
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f)),
                                        ),
                                    ),
                            )

                            // Bottom-start caption
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 76.dp, bottom = 18.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.clickable(enabled = !track.channelId.isNullOrBlank()) {
                                        track.channelId?.let(onOpenChannel)
                                    },
                                ) {
                                    ChannelAvatarBadge(
                                        name = track.channelTitle ?: track.artist,
                                    )
                                    Text(
                                        text = track.channelTitle ?: track.artist,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = Color.White,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val views = formatCompactCount(track.viewCount)
                                    if (views.isNotEmpty()) {
                                        Text(
                                            text = "• $views",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White.copy(alpha = 0.8f),
                                        )
                                    }
                                }
                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = Color.White,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            // Right-side Shorts action rail
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(end = 10.dp, bottom = 18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                ShortsRailButton(
                                    icon = if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = "Favorite",
                                    tint = if (isFav) WaveChordPalette.YouTubeRed else Color.White,
                                    onClick = { onToggleFavorite(track) },
                                )
                                ShortsRailButton(
                                    icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                    contentDescription = "Save to playlist",
                                    onClick = { onAddToPlaylist(track) },
                                )
                                ShortsRailButton(
                                    icon = Icons.Rounded.Share,
                                    contentDescription = "Share Short",
                                    onClick = {
                                        runCatching {
                                            val share = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_TEXT, "https://www.youtube.com/shorts/$videoId")
                                            }
                                            context.startActivity(Intent.createChooser(share, "Share Short"))
                                        }
                                    },
                                )
                                ShortsRailButton(
                                    icon = Icons.Rounded.Fullscreen,
                                    contentDescription = "Open full player",
                                    onClick = { onOpenFullPlayer(track) },
                                )
                                ShortsRailButton(
                                    icon = Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = "Open in YouTube",
                                    onClick = {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/shorts/$videoId")),
                                            )
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShortsRailButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color = Color.White,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.55f)),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
        )
    }
}
