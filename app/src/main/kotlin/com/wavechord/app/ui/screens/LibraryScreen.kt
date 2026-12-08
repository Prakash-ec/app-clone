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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wavechord.app.ui.components.TrackRowItem
import com.wavechord.app.ui.theme.WaveChordPalette
import com.wavechord.core.model.DownloadStatus
import com.wavechord.core.model.MediaSourceKind
import com.wavechord.core.model.MediaTrack
import com.wavechord.core.model.OfflineDownloadItem
import com.wavechord.core.model.YouTubeFeedSource
import com.wavechord.core.model.YouTubeFeedType
import com.wavechord.core.database.OfflineVideoEntity
import com.wavechord.core.model.WaveChordVideo
import com.wavechord.core.model.VideoStreamType
import com.wavechord.core.model.VideoVariant

private enum class LibraryTab(val label: String) {
    LOCAL("Local Songs"),
    ALBUMS("Albums"),
    ARTISTS("Artists"),
    DOWNLOADS("Offline"),
    VIDEOS("Videos"),
    FAVORITES("Favorites"),
    HISTORY("History"),
    CHANNELS("RSS Channels"),
}

@Composable
fun LibraryScreen(
    hasAudioPermission: Boolean,
    localTracks: List<MediaTrack>,
    downloads: List<OfflineDownloadItem>,
    offlineVideos: List<OfflineVideoEntity>,
    waveChordVideo: WaveChordVideo?,
    isWaveChordMediaLoading: Boolean,
    favorites: List<MediaTrack>,
    history: List<MediaTrack>,
    subscribedFeeds: List<YouTubeFeedSource>,
    favoriteIds: Set<String>,
    onRequestAudioPermission: () -> Unit,
    onRescanLocal: () -> Unit,
    onPickSafFolder: () -> Unit,
    onPlayAudioList: (List<MediaTrack>, Int) -> Unit,
    onOpenVideo: (MediaTrack) -> Unit,
    onOpenChannel: (String) -> Unit,
    onRemoveFeed: (String) -> Unit,
    onToggleFavorite: (MediaTrack) -> Unit,
    onAddToPlaylist: (MediaTrack) -> Unit,
    onEnqueueNext: (MediaTrack) -> Unit,
    onDeleteDownload: (String) -> Unit,
    onRetryDownload: (String) -> Unit,
    onPlayOfflineVideo: (String, String) -> Unit,
    onPauseVideoDownload: (String) -> Unit,
    onResumeVideoDownload: (String) -> Unit,
    onRetryVideoDownload: (String) -> Unit,
    onCancelVideoDownload: (String) -> Unit,
    onDeleteOfflineVideo: (String, String) -> Unit,
    onLoadWaveChordVideo: (String) -> Unit,
    onPickWaveChordVideoUpload: () -> Unit,
    onDownloadWaveChordVariant: (VideoVariant) -> Unit,
    onStreamWaveChordVariant: (VideoVariant) -> Unit,
    contentPadding: PaddingValues,
) {
    var selectedTab by remember { mutableStateOf(LibraryTab.LOCAL) }
    var mediaIdInput by rememberSaveable { mutableStateOf("") }
    var hasRightsAttestation by rememberSaveable { mutableStateOf(false) }

    val localAlbums = remember(localTracks) {
        localTracks.groupBy { it.album ?: "Singles & Loose Files" }
    }
    val localArtists = remember(localTracks) {
        localTracks.groupBy { it.artist }
    }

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
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Library", style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(LibraryTab.entries) { tab ->
                    FilterChip(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        label = { Text(tab.label) },
                    )
                }
            }
        }

        when (selectedTab) {
            LibraryTab.LOCAL -> {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (!hasAudioPermission) {
                            Button(onClick = onRequestAudioPermission) {
                                Text("Grant Audio Permission")
                            }
                        } else {
                            FilledTonalButton(onClick = onRescanLocal) {
                                Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Scan Device")
                            }
                        }
                        FilledTonalButton(onClick = onPickSafFolder) {
                            Icon(Icons.Rounded.FolderOpen, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Import Folder")
                        }
                    }
                }
                if (localTracks.isEmpty()) {
                    item {
                        Text(
                            text = if (hasAudioPermission) {
                                "No local audio files discovered yet. Tap Scan Device or Import Folder."
                            } else {
                                "Audio permission is required to index device MediaStore music, or tap Import Folder for SAF access."
                            },
                            color = WaveChordPalette.InkMuted,
                        )
                    }
                } else {
                    items(localTracks, key = { it.id }) { track ->
                        TrackRowItem(
                            track = track,
                            isFavorite = track.id in favoriteIds,
                            onClick = {
                                val idx = localTracks.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                                onPlayAudioList(localTracks, idx)
                            },
                            onToggleFavorite = { onToggleFavorite(track) },
                            onAddToPlaylist = onAddToPlaylist,
                            onEnqueueNext = onEnqueueNext,
                        )
                    }
                }
            }

            LibraryTab.ALBUMS -> {
                if (localAlbums.isEmpty()) {
                    item { Text("Scan local music to view albums.", color = WaveChordPalette.InkMuted) }
                } else {
                    items(localAlbums.entries.toList(), key = { it.key }) { (albumTitle, tracks) ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onPlayAudioList(tracks, 0) },
                            color = WaveChordPalette.SlateElevated,
                            border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.Album, null, tint = WaveChordPalette.StudioAmber)
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(albumTitle, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${tracks.first().artist} • ${tracks.size} tracks", style = MaterialTheme.typography.bodyMedium, color = WaveChordPalette.InkMuted)
                                }
                            }
                        }
                    }
                }
            }

            LibraryTab.ARTISTS -> {
                if (localArtists.isEmpty()) {
                    item { Text("Scan local music to view artists.", color = WaveChordPalette.InkMuted) }
                } else {
                    items(localArtists.entries.toList(), key = { it.key }) { (artistName, tracks) ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onPlayAudioList(tracks, 0) },
                            color = WaveChordPalette.SlateElevated,
                            border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.Person, null, tint = WaveChordPalette.ResonanceCyan)
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(artistName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${tracks.size} local tracks", style = MaterialTheme.typography.bodyMedium, color = WaveChordPalette.InkMuted)
                                }
                            }
                        }
                    }
                }
            }

            LibraryTab.DOWNLOADS -> {
                item {
                    Text(
                        text = "Authorized Offline Media (Creative Commons / Public Domain / Creator-Permitted Only)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = WaveChordPalette.InkMuted,
                    )
                }
                if (downloads.isEmpty()) {
                    item {
                        Text("No offline downloads saved yet.", color = WaveChordPalette.InkMuted)
                    }
                } else {
                    items(downloads, key = { it.trackId }) { item ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(enabled = item.status == DownloadStatus.COMPLETED && !item.localFileUri.isNullOrBlank()) {
                                    val offlineTrack = MediaTrack(
                                        id = item.trackId,
                                        title = item.title,
                                        artist = item.artist,
                                        sourceKind = MediaSourceKind.LOCAL_FILE,
                                        streamUrl = item.localFileUri,
                                        localUri = item.localFileUri,
                                        licenseLabel = item.licenseLabel,
                                    )
                                    onPlayAudioList(listOf(offlineTrack), 0)
                                },
                            color = WaveChordPalette.SlateElevated,
                            border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(item.title, style = MaterialTheme.typography.titleMedium)
                                        Text("${item.artist} • ${item.licenseLabel} • ${item.status.name}", style = MaterialTheme.typography.bodyMedium, color = WaveChordPalette.InkMuted)
                                    }
                                    IconButton(onClick = { onDeleteDownload(item.trackId) }) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove download")
                                    }
                                    if (item.status == DownloadStatus.FAILED) {
                                        IconButton(onClick = { onRetryDownload(item.trackId) }) {
                                            Icon(Icons.Rounded.Refresh, contentDescription = "Retry download")
                                        }
                                    }
                                }
                                if (item.status == DownloadStatus.DOWNLOADING && item.totalBytes > 0L) {
                                    LinearProgressIndicator(
                                        progress = { (item.bytesDownloaded.toFloat() / item.totalBytes.toFloat()).coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                item.errorMessage?.takeIf(String::isNotBlank)?.let { message ->
                                    Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }

            LibraryTab.VIDEOS -> {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("WaveChord video library", style = MaterialTheme.typography.titleLarge)
                        Text("Upload media you own or may distribute. Available download qualities come from the processed source.", color = WaveChordPalette.InkMuted)
                        val storedBytes = offlineVideos.filter { it.status == "COMPLETED" }.sumOf { it.bytesDownloaded }
                        Text("Offline video files: ${storedBytes / (1024 * 1024)} MB · app-specific internal storage", color = WaveChordPalette.InkMuted)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = hasRightsAttestation, onCheckedChange = { hasRightsAttestation = it })
                            Text("I own this video or have permission to distribute it.", style = MaterialTheme.typography.bodySmall)
                        }
                        FilledTonalButton(onClick = onPickWaveChordVideoUpload, enabled = hasRightsAttestation && !isWaveChordMediaLoading) {
                            Text("Choose a video to upload")
                        }
                        androidx.compose.material3.OutlinedTextField(
                            value = mediaIdInput,
                            onValueChange = { mediaIdInput = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("WaveChord media ID") },
                            singleLine = true,
                        )
                        Button(onClick = { onLoadWaveChordVideo(mediaIdInput) }, enabled = mediaIdInput.isNotBlank() && !isWaveChordMediaLoading) {
                            Text(if (isWaveChordMediaLoading) "Loading…" else "Open video")
                        }
                    }
                }
                waveChordVideo?.let { media ->
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(media.title, style = MaterialTheme.typography.titleMedium)
                            Text("${media.authorization.name} · ${if (media.authorizationVerified) "verified by WaveChord" else "awaiting processing / authorization"}", color = WaveChordPalette.InkMuted)
                            val labels = media.variants.filter { it.width > 0 && it.height > 0 }.map { it.qualityLabel }.distinct()
                            if (labels.isNotEmpty()) Text("Available: ${labels.joinToString()}", color = WaveChordPalette.InkMuted)
                            media.variants.filter { it.height > 0 && it.width > 0 }.forEach { variant ->
                                val existingRow = offlineVideos.firstOrNull {
                                    it.mediaId == media.mediaId && it.selectedVariantId == variant.id
                                }
                                val inProgress = existingRow != null && existingRow.status in setOf(
                                    "QUEUED", "DOWNLOADING", "PAUSED", "REMOVING",
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilledTonalButton(
                                        onClick = { onStreamWaveChordVariant(variant) },
                                        enabled = media.authorizationVerified && variant.supportsWaveChordPlayback(),
                                    ) { Text("Stream ${variant.qualityLabel}") }
                                    Button(
                                        onClick = { onDownloadWaveChordVariant(variant) },
                                        enabled = media.authorizationVerified && media.authorization.canDownload(true) &&
                                            variant.supportsWaveChordPlayback() && !inProgress &&
                                            existingRow?.status != "COMPLETED",
                                    ) {
                                        Text(
                                            when {
                                                existingRow?.status == "COMPLETED" -> "Downloaded"
                                                inProgress -> "In progress"
                                                else -> "Download"
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (offlineVideos.isEmpty()) {
                    item { Text("No WaveChord video downloads yet.", color = WaveChordPalette.InkMuted) }
                } else {
                    items(offlineVideos, key = { "${it.mediaId}:${it.ownerUserId}" }) { item ->
                        Surface(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)),
                            color = WaveChordPalette.SlateElevated,
                            border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                val total = item.totalBytes.takeIf { it > 0L }
                                val progress = if (total != null) (item.bytesDownloaded.toFloat() / total).coerceIn(0f, 1f) else 0f
                                Text(
                                    "${item.selectedVariantId} · ${item.status.lowercase()} · ${item.bytesDownloaded / (1024 * 1024)} MB" +
                                        (total?.let { " / ${it / (1024 * 1024)} MB" } ?: "") +
                                        (if (item.downloadSpeedBytesPerSec > 0) " · ${item.downloadSpeedBytesPerSec / 1024} KB/s" else "") +
                                        (item.estimatedRemainingMs?.let { " · ${it / 60_000} min left" } ?: ""),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = WaveChordPalette.InkMuted,
                                )
                                if (item.status == "DOWNLOADING" || item.status == "QUEUED") {
                                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                                }
                                item.errorMessage?.takeIf(String::isNotBlank)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    when (item.status) {
                                        "DOWNLOADING" -> IconButton(onClick = { onPauseVideoDownload(item.downloadRequestId) }) {
                                            Icon(Icons.Rounded.Pause, contentDescription = "Pause")
                                        }
                                        "QUEUED" -> IconButton(onClick = { onCancelVideoDownload(item.downloadRequestId) }) {
                                            Icon(Icons.Rounded.Close, contentDescription = "Cancel")
                                        }
                                        "PAUSED" -> IconButton(onClick = { onResumeVideoDownload(item.downloadRequestId) }) {
                                            Icon(Icons.Rounded.PlayArrow, contentDescription = "Resume")
                                        }
                                        "FAILED" -> IconButton(onClick = { onRetryVideoDownload(item.downloadRequestId) }) {
                                            Icon(Icons.Rounded.PlayArrow, contentDescription = "Retry")
                                        }
                                    }
                                    if (item.status == "COMPLETED") {
                                        FilledTonalButton(onClick = { onPlayOfflineVideo(item.mediaId, item.selectedVariantId) }) {
                                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                            Text("Play offline")
                                        }
                                    }
                                    IconButton(onClick = { onDeleteOfflineVideo(item.mediaId, item.selectedVariantId) }) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete video")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            LibraryTab.FAVORITES -> {
                if (favorites.isEmpty()) {
                    item { Text("No favorites saved yet.", color = WaveChordPalette.InkMuted) }
                } else {
                    items(favorites, key = { it.id }) { track ->
                        TrackRowItem(
                            track = track,
                            isFavorite = true,
                            onClick = {
                                if (track.isYouTube) onOpenVideo(track)
                                else {
                                    val audioOnly = favorites.filterNot { it.isYouTube }
                                    val idx = audioOnly.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                                    onPlayAudioList(audioOnly, idx)
                                }
                            },
                            onToggleFavorite = { onToggleFavorite(track) },
                            onAddToPlaylist = onAddToPlaylist,
                            onEnqueueNext = onEnqueueNext,
                        )
                    }
                }
            }

            LibraryTab.HISTORY -> {
                if (history.isEmpty()) {
                    item { Text("Playback history is empty.", color = WaveChordPalette.InkMuted) }
                } else {
                    items(history, key = { it.id }) { track ->
                        TrackRowItem(
                            track = track,
                            isFavorite = track.id in favoriteIds,
                            onClick = {
                                if (track.isYouTube) onOpenVideo(track)
                                else onPlayAudioList(listOf(track), 0)
                            },
                            onToggleFavorite = { onToggleFavorite(track) },
                            onAddToPlaylist = onAddToPlaylist,
                            onEnqueueNext = onEnqueueNext,
                        )
                    }
                }
            }

            LibraryTab.CHANNELS -> {
                items(subscribedFeeds, key = { it.id }) { feed ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(enabled = feed.feedType == YouTubeFeedType.CHANNEL) {
                                onOpenChannel(feed.youtubeId)
                            },
                        color = WaveChordPalette.SlateElevated,
                        border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.RssFeed, null, tint = WaveChordPalette.StudioAmber)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(feed.title, style = MaterialTheme.typography.titleMedium)
                                Text(feed.feedUrl, style = MaterialTheme.typography.labelSmall, color = WaveChordPalette.InkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { onRemoveFeed(feed.id) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Unsubscribe")
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun VideoVariant.supportsWaveChordPlayback(): Boolean {
    val mime = mimeType.substringBefore(';').trim().lowercase()
    return mime.startsWith("video/") ||
        streamType == VideoStreamType.HLS ||
        streamType == VideoStreamType.DASH ||
        mime == "application/vnd.apple.mpegurl" ||
        mime == "application/x-mpegurl" ||
        mime == "application/dash+xml"
}
