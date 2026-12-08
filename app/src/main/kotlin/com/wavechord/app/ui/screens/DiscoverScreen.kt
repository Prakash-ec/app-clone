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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.unit.sp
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
    onOpenPlaylists: () -> Unit,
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
    var showMoreActions by remember { mutableStateOf(false) }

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
            start = 0.dp,
            end = 0.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        // YouTube Mobile Top App Bar
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 32.dp, height = 22.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(WaveChordPalette.YouTubeRed),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Text(
                            text = "YouTube",
                            style = MaterialTheme.typography.titleLarge,
                            color = WaveChordPalette.TextPrimary,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(onClick = { showYouTubeLinkDialog = true }) {
                            Icon(
                                imageVector = Icons.Rounded.AddLink,
                                contentDescription = "Open or subscribe YouTube URL",
                                tint = WaveChordPalette.TextPrimary,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        Box {
                            IconButton(onClick = { showMoreActions = true }) {
                                Icon(
                                    Icons.Rounded.MoreVert,
                                    contentDescription = "More home actions",
                                    tint = WaveChordPalette.TextPrimary,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                            DropdownMenu(
                                expanded = showMoreActions,
                                onDismissRequest = { showMoreActions = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Playlists", style = MaterialTheme.typography.bodyMedium) },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, tint = WaveChordPalette.TextPrimary, modifier = Modifier.size(20.dp)) },
                                    onClick = {
                                        showMoreActions = false
                                        onOpenPlaylists()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Refresh feed", style = MaterialTheme.typography.bodyMedium) },
                                    leadingIcon = { Icon(Icons.Rounded.Refresh, null, tint = WaveChordPalette.TextPrimary, modifier = Modifier.size(20.dp)) },
                                    onClick = {
                                        showMoreActions = false
                                        onRefresh()
                                    },
                                )
                            }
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
                                    tint = if (activeSession != null) WaveChordPalette.AccentBlue else WaveChordPalette.TextPrimary,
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
                        .padding(horizontal = 12.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .clickable(onClick = onOpenSearch),
                    color = WaveChordPalette.Elevation1,
                    shape = RoundedCornerShape(24.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = WaveChordPalette.TextSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "Search",
                            style = MaterialTheme.typography.bodyMedium,
                            color = WaveChordPalette.TextSecondary,
                        )
                    }
                }

                // Offline indicator
                if (meteredConnection == null) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        color = WaveChordPalette.Surface,
                        shape = RoundedCornerShape(8.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, WaveChordPalette.Border),
                    ) {
                        Text(
                            text = "Offline • Showing cached feeds",
                            style = MaterialTheme.typography.labelMedium,
                            color = WaveChordPalette.WarningAmber,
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

        // YouTube-style Home Video Feed - mixed content shelves
        if (selectedCategory != FeedCategory.OPEN_AUDIO) {
            if (!isLoading && feedVideos.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = WaveChordPalette.Surface,
                        border = androidx.compose.foundation.BorderStroke(1.dp, WaveChordPalette.Border),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("No videos loaded", style = MaterialTheme.typography.titleMedium, color = WaveChordPalette.TextPrimary)
                            Text(
                                text = "Check your internet connection and tap Refresh, or paste any YouTube video URL using the link button above.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = WaveChordPalette.TextSecondary,
                            )
                            TextButton(onClick = onRefresh) {
                                Text("Retry", style = MaterialTheme.typography.labelLarge, color = WaveChordPalette.YouTubeRed)
                            }
                        }
                    }
                }
            } else {
                // Main video feed shelf
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Recommended",
                                style = MaterialTheme.typography.titleLarge,
                                color = WaveChordPalette.TextPrimary,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }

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
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
            }
        }

        // Open Audio Shelves (Audius + Internet Archive) - shown as separate shelves
        if (selectedCategory == FeedCategory.ALL || selectedCategory == FeedCategory.OPEN_AUDIO) {
            if (discovery.audiusTrending.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Open Music",
                                style = MaterialTheme.typography.titleLarge,
                                color = WaveChordPalette.TextPrimary,
                                fontWeight = FontWeight.Bold,
                            )
                            TextButton(onClick = { onPlayAudioList(discovery.audiusTrending, 0) }) {
                                Text("Play All", style = MaterialTheme.typography.labelLarge, color = WaveChordPalette.YouTubeRed)
                            }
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
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
            }

            if (discovery.internetArchiveFeatured.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Creative Commons & Public Domain",
                                style = MaterialTheme.typography.titleLarge,
                                color = WaveChordPalette.TextPrimary,
                                fontWeight = FontWeight.Bold,
                            )
                        }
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
                        modifier = Modifier.padding(horizontal = 12.dp),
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
        title = { Text("Open or Subscribe YouTube URL", color = WaveChordPalette.TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Paste a YouTube video link/ID to play immediately via Official Embed, or a Channel ID (UC...) / Playlist ID (PL...) to subscribe via public RSS.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = WaveChordPalette.TextSecondary,
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("YouTube URL or ID", color = WaveChordPalette.TextSecondary) },
                    placeholder = { Text("https://youtu.be/... or UC...", color = WaveChordPalette.TextDisabled) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = WaveChordPalette.YouTubeRed,
                        unfocusedBorderColor = WaveChordPalette.Border,
                        focusedLabelColor = WaveChordPalette.YouTubeRed,
                        unfocusedLabelColor = WaveChordPalette.TextSecondary,
                        cursorColor = WaveChordPalette.YouTubeRed,
                        focusedContainerColor = WaveChordPalette.Surface,
                        unfocusedContainerColor = WaveChordPalette.Surface,
                    ),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { if (input.isNotBlank()) onSubmit(input.trim()) },
                enabled = input.isNotBlank(),
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = WaveChordPalette.YouTubeRed,
                    contentColor = Color.White,
                ),
            ) { Text("Open") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = WaveChordPalette.YouTubeRed) }
        },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    )
}