package com.wavechord.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.wavechord.app.data.DiscoverySnapshot
import com.wavechord.app.data.FeedCategory
import com.wavechord.app.ui.components.TrackRowItem
import com.wavechord.app.ui.components.VideoSkeletonCard
import com.wavechord.app.ui.components.YouTubeVideoFeedCard
import com.wavechord.app.ui.theme.WaveChordPalette
import com.wavechord.core.model.AccountSession
import com.wavechord.core.model.MediaTrack
import com.wavechord.core.model.ParsedYouTubeTarget
import com.wavechord.core.model.YouTubeUrlParser

@Composable
fun DiscoverScreen(
    discovery: DiscoverySnapshot,
    selectedCategory: FeedCategory,
    isLoading: Boolean,
    meteredConnection: Boolean?,
    activeSession: AccountSession?,
    favoriteIds: Set<String>,
    onSelectCategory: (FeedCategory) -> Unit,
    onRefresh: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenAuth: () -> Unit,
    onOpenYouTubeTarget: (String) -> Unit,
    onSubscribeFeed: (String) -> Unit,
    onOpenVideo: (MediaTrack) -> Unit,
    onOpenChannel: (String) -> Unit,
    onPlayAudioList: (List<MediaTrack>, Int) -> Unit,
    onToggleFavorite: (MediaTrack) -> Unit,
    onAddToPlaylist: (MediaTrack) -> Unit,
    onEnqueueNext: (MediaTrack) -> Unit,
    onDownloadTrack: (MediaTrack) -> Unit,
    contentPadding: PaddingValues,
) {
    val context = LocalContext.current
    var showYouTubeLinkDialog by remember { mutableStateOf(false) }

    val feedVideos = remember(discovery.homeFeedVideos, discovery.youTubeShelves) {
        if (discovery.homeFeedVideos.isNotEmpty()) {
            discovery.homeFeedVideos
        } else {
            discovery.youTubeShelves.flatMap { it.videos }.distinctBy { it.youtubeVideoId ?: it.id }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(WaveChordPalette.ObsidianCanvas),
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding() + 6.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp,
            start = 14.dp,
            end = 14.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // YouTube Mobile Top App Bar
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 34.dp, height = 24.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(WaveChordPalette.YouTubeRed),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Text(
                            text = "WaveChord",
                            style = MaterialTheme.typography.headlineLarge,
                            color = WaveChordPalette.InkPrimary,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { showYouTubeLinkDialog = true }) {
                            Icon(
                                imageVector = Icons.Rounded.AddLink,
                                contentDescription = "Open or subscribe YouTube URL",
                                tint = WaveChordPalette.InkPrimary,
                            )
                        }
                        IconButton(onClick = onOpenSearch) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = "Search",
                                tint = WaveChordPalette.InkPrimary,
                            )
                        }
                        IconButton(onClick = onRefresh) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh feed",
                                tint = WaveChordPalette.InkPrimary,
                            )
                        }
                        IconButton(onClick = onOpenAuth) {
                            val avatar = activeSession?.youtubeChannelAvatarUrl ?: activeSession?.avatarUrl
                            if (!avatar.isNullOrBlank()) {
                                AsyncImage(
                                    model = avatar,
                                    contentDescription = "Account",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape),
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.AccountCircle,
                                    contentDescription = "Sign in or Account",
                                    tint = if (activeSession != null) WaveChordPalette.ResonanceCyan else WaveChordPalette.InkPrimary,
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                        }
                    }
                }

                // Quick search pill bar (YouTube Mobile style)
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .clickable(onClick = onOpenSearch),
                    color = WaveChordPalette.GlassSurface,
                    shape = RoundedCornerShape(24.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = WaveChordPalette.InkMuted,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "Search or paste YouTube link",
                            style = MaterialTheme.typography.bodyMedium,
                            color = WaveChordPalette.InkMuted,
                        )
                    }
                }

                // Category Chips Row
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(FeedCategory.entries) { cat ->
                        val selected = cat == selectedCategory
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectCategory(cat) },
                            label = {
                                Text(
                                    text = cat.label,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                )
                            },
                            shape = RoundedCornerShape(10.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = WaveChordPalette.GlassSurface,
                                labelColor = WaveChordPalette.InkPrimary,
                                selectedContainerColor = WaveChordPalette.InkPrimary,
                                selectedLabelColor = WaveChordPalette.ObsidianCanvas,
                            ),
                            border = null,
                        )
                    }
                }

                if (discovery.lastUpdatedAtMs != null || !discovery.refreshError.isNullOrBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val updatedMinutes = discovery.lastUpdatedAtMs?.let {
                            ((System.currentTimeMillis() - it).coerceAtLeast(0L) / 60_000L).toInt()
                        }
                        Text(
                            text = when {
                                !discovery.refreshError.isNullOrBlank() -> "Showing cached videos • Refresh failed"
                                discovery.isStale -> "Showing older videos • Last updated ${updatedMinutes ?: 0} min ago"
                                else -> "Updated ${updatedMinutes ?: 0} min ago"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (discovery.isStale || !discovery.refreshError.isNullOrBlank()) WaveChordPalette.StudioAmber else WaveChordPalette.InkMuted,
                        )
                        if (!discovery.refreshError.isNullOrBlank()) {
                            TextButton(onClick = onRefresh) { Text("Retry") }
                        }
                    }
                }

                if (meteredConnection == null) {
                    Surface(
                        color = WaveChordPalette.SlateElevated,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
                    ) {
                        Text(
                            text = "Offline • Showing cached feeds",
                            style = MaterialTheme.typography.labelMedium,
                            color = WaveChordPalette.StudioAmber,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }

        // Loading skeletons while initial feed loads
        if (isLoading && feedVideos.isEmpty() && selectedCategory != FeedCategory.OPEN_AUDIO) {
            items(3) {
                VideoSkeletonCard()
            }
        }

        // YouTube-style 16:9 Home Video Feed
        if (selectedCategory != FeedCategory.OPEN_AUDIO) {
            if (!isLoading && feedVideos.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = WaveChordPalette.SlateElevated,
                        border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("No videos loaded for ${selectedCategory.label}", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Check your internet connection and tap Refresh, or paste any YouTube video URL using the link button above.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = WaveChordPalette.InkMuted,
                            )
                            TextButton(onClick = onRefresh) {
                                Text("Retry")
                            }
                        }
                    }
                }
            } else {
                items(feedVideos, key = { "feed_${it.id}" }) { video ->
                    YouTubeVideoFeedCard(
                        video = video,
                        isFavorite = video.id in favoriteIds,
                        onClick = { onOpenVideo(video) },
                        onOpenChannel = onOpenChannel,
                        onToggleFavorite = { onToggleFavorite(video) },
                        onAddToPlaylist = onAddToPlaylist,
                        onOpenInYouTube = {
                            video.youtubeVideoId?.let { vid ->
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$vid")),
                                    )
                                }
                            }
                        },
                    )
                }
            }
        }

        // Open Audio Shelves (Audius + Internet Archive) preserved on ALL and OPEN_AUDIO
        if (selectedCategory == FeedCategory.ALL || selectedCategory == FeedCategory.OPEN_AUDIO) {
            if (discovery.audiusTrending.isNotEmpty()) {
                item {
                    HorizontalDivider(color = WaveChordPalette.HairlineBorder)
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Open Music",
                            style = MaterialTheme.typography.headlineSmall,
                            color = WaveChordPalette.InkPrimary,
                        )
                        TextButton(onClick = { onPlayAudioList(discovery.audiusTrending, 0) }) {
                            Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                            Text("Play All")
                        }
                    }
                }
                items(discovery.audiusTrending.take(8), key = { it.id }) { track ->
                    TrackRowItem(
                        track = track,
                        isFavorite = track.id in favoriteIds,
                        onClick = {
                            val idx = discovery.audiusTrending.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                            onPlayAudioList(discovery.audiusTrending, idx)
                        },
                        onToggleFavorite = { onToggleFavorite(track) },
                        onAddToPlaylist = onAddToPlaylist,
                        onEnqueueNext = onEnqueueNext,
                        onDownload = onDownloadTrack,
                    )
                }
            }

            if (discovery.internetArchiveFeatured.isNotEmpty()) {
                item {
                    Column {
                        Text(
                            text = "Creative Commons & Public Domain",
                            style = MaterialTheme.typography.headlineSmall,
                            color = WaveChordPalette.InkPrimary,
                        )
                        Text(
                            text = "Internet Archive • Authorized streaming & offline saving",
                            style = MaterialTheme.typography.bodyMedium,
                            color = WaveChordPalette.InkMuted,
                        )
                    }
                }
                items(discovery.internetArchiveFeatured, key = { it.id }) { track ->
                    TrackRowItem(
                        track = track,
                        isFavorite = track.id in favoriteIds,
                        onClick = {
                            val idx = discovery.internetArchiveFeatured.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                            onPlayAudioList(discovery.internetArchiveFeatured, idx)
                        },
                        onToggleFavorite = { onToggleFavorite(track) },
                        onAddToPlaylist = onAddToPlaylist,
                        onEnqueueNext = onEnqueueNext,
                        onDownload = onDownloadTrack,
                    )
                }
            }
        }
    }

    if (showYouTubeLinkDialog) {
        YouTubeUrlActionDialog(
            onDismiss = { showYouTubeLinkDialog = false },
            onSubmit = { input ->
                showYouTubeLinkDialog = false
                when (val parsed = YouTubeUrlParser.parse(input)) {
                    is ParsedYouTubeTarget.Video -> onOpenYouTubeTarget(parsed.videoId)
                    is ParsedYouTubeTarget.Channel, is ParsedYouTubeTarget.Playlist -> onSubscribeFeed(input)
                    null -> onSubscribeFeed(input)
                }
            },
        )
    }
}

@Composable
private fun YouTubeUrlActionDialog(
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    var input by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Open or Subscribe YouTube URL") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Paste a YouTube video link/ID to play immediately via Official Embed, or a Channel ID (UC...) / Playlist ID (PL...) to subscribe via public RSS.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = WaveChordPalette.InkMuted,
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("YouTube URL or ID") },
                    placeholder = { Text("https://youtu.be/... or UC...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { if (input.isNotBlank()) onSubmit(input.trim()) },
                enabled = input.isNotBlank(),
            ) { Text("Open") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
