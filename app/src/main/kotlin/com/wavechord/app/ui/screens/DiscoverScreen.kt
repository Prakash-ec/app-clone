package com.wavechord.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.wavechord.app.data.DiscoverySnapshot
import com.wavechord.app.data.FeedShelf
import com.wavechord.app.ui.components.AuthTierPill
import com.wavechord.app.ui.components.SourceKindPill
import com.wavechord.app.ui.components.TrackRowItem
import com.wavechord.app.ui.theme.WaveChordPalette
import com.wavechord.core.model.AccountSession
import com.wavechord.core.model.AuthTier
import com.wavechord.core.model.MediaTrack
import com.wavechord.core.model.ParsedYouTubeTarget
import com.wavechord.core.model.YouTubeUrlParser

@Composable
fun DiscoverScreen(
    discovery: DiscoverySnapshot,
    isLoading: Boolean,
    meteredConnection: Boolean?,
    activeSession: AccountSession?,
    favoriteIds: Set<String>,
    onRefresh: () -> Unit,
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
    var showYouTubeLinkDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(WaveChordPalette.ObsidianCanvas),
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding() + 12.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp,
            start = 16.dp,
            end = 16.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "WaveChord",
                        style = MaterialTheme.typography.headlineLarge,
                        color = WaveChordPalette.InkPrimary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AuthTierPill(AuthTier.NO_KEY)
                        Text(
                            text = when (meteredConnection) {
                                null -> "Offline"
                                true -> "Metered"
                                false -> "Wi-Fi"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = WaveChordPalette.InkMuted,
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onRefresh) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh discovery",
                            tint = WaveChordPalette.InkPrimary,
                        )
                    }
                    IconButton(onClick = onOpenAuth) {
                        Icon(
                            imageVector = Icons.Rounded.AccountCircle,
                            contentDescription = "Account",
                            tint = if (activeSession != null) WaveChordPalette.ResonanceCyan else WaveChordPalette.InkMuted,
                        )
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = WaveChordPalette.SlateElevated,
                border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "API-Key-Free Discovery & Playback",
                        style = MaterialTheme.typography.titleMedium,
                        color = WaveChordPalette.InkPrimary,
                    )
                    Text(
                        text = "Browse curated YouTube RSS video feeds, paste any YouTube video/channel/playlist link for oEmbed playback, or stream open Creative Commons & Audius music with background Media3.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = WaveChordPalette.InkMuted,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilledTonalButton(onClick = { showYouTubeLinkDialog = true }) {
                            Icon(Icons.Rounded.AddLink, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Open / Subscribe URL")
                        }
                    }
                }
            }
        }

        if (isLoading && discovery.youTubeShelves.isEmpty() && discovery.audiusTrending.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = WaveChordPalette.ResonanceCyan)
                }
            }
        }

        items(discovery.youTubeShelves, key = { it.feed.id }) { shelf ->
            YouTubeFeedShelfSection(
                shelf = shelf,
                onOpenVideo = onOpenVideo,
                onOpenChannel = onOpenChannel,
            )
        }

        if (discovery.audiusTrending.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = "Trending Open Music",
                            style = MaterialTheme.typography.headlineSmall,
                            color = WaveChordPalette.InkPrimary,
                        )
                        Text(
                            text = "Audius API • Full background playback",
                            style = MaterialTheme.typography.bodyMedium,
                            color = WaveChordPalette.InkMuted,
                        )
                    }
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
private fun YouTubeFeedShelfSection(
    shelf: FeedShelf,
    onOpenVideo: (MediaTrack) -> Unit,
    onOpenChannel: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clickable(enabled = shelf.feed.feedType.name == "CHANNEL") {
                        onOpenChannel(shelf.feed.youtubeId)
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.RssFeed,
                    contentDescription = null,
                    tint = WaveChordPalette.StudioAmber,
                    modifier = Modifier.size(18.dp),
                )
                Column {
                    Text(
                        text = shelf.feed.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = WaveChordPalette.InkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "YouTube Public Atom RSS • No API Key",
                        style = MaterialTheme.typography.labelSmall,
                        color = WaveChordPalette.InkMuted,
                    )
                }
            }
        }

        if (shelf.videos.isEmpty()) {
            Text(
                text = shelf.error ?: "No feed items loaded yet. Tap refresh when online.",
                style = MaterialTheme.typography.bodyMedium,
                color = WaveChordPalette.InkMuted,
            )
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(shelf.videos, key = { it.id }) { video ->
                    Surface(
                        modifier = Modifier
                            .width(220.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onOpenVideo(video) },
                        color = WaveChordPalette.SlateElevated,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
                    ) {
                        Column {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                                    .background(WaveChordPalette.GlassSurface),
                            ) {
                                if (!video.artworkUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = video.artworkUrl,
                                        contentDescription = video.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.matchParentSize(),
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(6.dp)
                                        .clip(CircleShape)
                                        .background(WaveChordPalette.ObsidianCanvas.copy(alpha = 0.78f))
                                        .padding(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.SmartDisplay,
                                        contentDescription = null,
                                        tint = WaveChordPalette.ResonanceCyan,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = video.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = WaveChordPalette.InkPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = video.artist,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = WaveChordPalette.InkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                SourceKindPill(video.sourceKind)
                            }
                        }
                    }
                }
            }
        }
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
                    text = "Paste a YouTube video link/ID to play via oEmbed + Official Embed, or a Channel ID (UC...) / Playlist ID (PL...) to subscribe via public RSS.",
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
