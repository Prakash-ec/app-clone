package com.wavechord.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.wavechord.app.ui.ActiveEngineKind
import com.wavechord.app.ui.theme.WaveChordPalette
import com.wavechord.core.model.AuthTier
import com.wavechord.core.model.MediaSourceKind
import com.wavechord.core.model.MediaTrack
import com.wavechord.core.model.PlaylistModel
import java.util.Locale

fun formatDurationMs(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSec = ms / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%d:%02d", m, s)
    }
}

fun formatCompactCount(count: Long?): String {
    if (count == null || count < 0L) return ""
    return when {
        count >= 1_000_000_000L -> String.format(Locale.US, "%.1fB", count / 1_000_000_000.0)
        count >= 1_000_000L -> String.format(Locale.US, "%.1fM", count / 1_000_000.0)
        count >= 1_000L -> String.format(Locale.US, "%.1fK", count / 1_000.0)
        else -> count.toString()
    }
}

fun formatPublishedLabel(publishedAt: String?): String {
    if (publishedAt.isNullOrBlank()) return ""
    return publishedAt.take(10)
}

@Composable
fun AuthTierPill(tier: AuthTier, modifier: Modifier = Modifier) {
    val accent = when (tier) {
        AuthTier.NO_KEY -> WaveChordPalette.EmeraldOpen
        AuthTier.OAUTH_OPTIONAL -> WaveChordPalette.ResonanceCyan
        AuthTier.PROVIDER_API_KEY_OPTIONAL -> WaveChordPalette.StudioAmber
        AuthTier.AUTHORIZED_PLAYBACK_ONLY -> WaveChordPalette.ResonanceCyan
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = accent.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
    ) {
        Text(
            text = tier.badgeLabel,
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
fun SourceKindPill(kind: MediaSourceKind, modifier: Modifier = Modifier) {
    val accent = when (kind) {
        MediaSourceKind.LOCAL_FILE -> WaveChordPalette.EmeraldOpen
        MediaSourceKind.AUDIUS_STREAM -> WaveChordPalette.ResonanceCyan
        MediaSourceKind.INTERNET_ARCHIVE_CC -> WaveChordPalette.EmeraldOpen
        MediaSourceKind.ITUNES_PREVIEW -> WaveChordPalette.StudioAmber
        MediaSourceKind.YOUTUBE_VIDEO -> WaveChordPalette.YouTubeRed
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = accent.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.30f)),
    ) {
        Text(
            text = kind.displayLabel,
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
fun ChannelAvatarBadge(
    name: String,
    modifier: Modifier = Modifier,
) {
    val initial = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "Y"
    val bgPalette = listOf(
        Color(0xFFCC0000),
        Color(0xFF065FD4),
        Color(0xFF0F9D58),
        Color(0xFF8E24AA),
        Color(0xFFEF6C00),
    )
    val bg = bgPalette[(name.hashCode().let { if (it < 0) -it else it }) % bgPalette.size]
    Box(
        modifier = modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initial,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )
    }
}

@Composable
fun YouTubeVideoFeedCard(
    video: MediaTrack,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onOpenChannel: ((String) -> Unit)? = null,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: (MediaTrack) -> Unit,
    onOpenInYouTube: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(WaveChordPalette.Elevation1),
        ) {
            if (!video.artworkUrl.isNullOrBlank()) {
                AsyncImage(
                    model = video.artworkUrl,
                    contentDescription = video.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.SmartDisplay,
                        contentDescription = null,
                        tint = WaveChordPalette.YouTubeRed,
                        modifier = Modifier.size(44.dp),
                    )
                }
            }

            if (video.durationMs > 0L) {
                Surface(
                    color = Color.Black.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp),
                ) {
                    Text(
                        text = formatDurationMs(video.durationMs),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.Top,
        ) {
            ChannelAvatarBadge(
                name = video.channelTitle ?: video.artist,
                modifier = Modifier
                    .size(36.dp)
                    .clickable(enabled = !video.channelId.isNullOrBlank() && onOpenChannel != null) {
                        video.channelId?.let { cid -> onOpenChannel?.invoke(cid) }
                    },
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = video.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = WaveChordPalette.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                val metaParts = buildList {
                    add(video.channelTitle ?: video.artist)
                    val views = formatCompactCount(video.viewCount)
                    if (views.isNotEmpty()) add("$views views")
                    val date = formatPublishedLabel(video.publishedAt)
                    if (date.isNotEmpty()) add(date)
                }
                Text(
                    text = metaParts.joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = WaveChordPalette.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "More options",
                        tint = WaveChordPalette.TextSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(if (isFavorite) "Remove from Favorites" else "Save to Favorites", color = WaveChordPalette.TextPrimary) },
                        leadingIcon = {
                            Icon(
                                if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                null,
                                tint = if (isFavorite) WaveChordPalette.YouTubeRed else WaveChordPalette.TextSecondary
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onToggleFavorite()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Save to playlist", color = WaveChordPalette.TextPrimary) },
                        leadingIcon = { Icon(Icons.Rounded.PlaylistAdd, null, tint = WaveChordPalette.TextSecondary) },
                        onClick = {
                            menuExpanded = false
                            onAddToPlaylist(video)
                        },
                    )
                    if (!video.channelId.isNullOrBlank() && onOpenChannel != null) {
                        DropdownMenuItem(
                            text = { Text("Go to channel", color = WaveChordPalette.TextPrimary) },
                            onClick = {
                                menuExpanded = false
                                onOpenChannel(video.channelId!!)
                            },
                        )
                    }
                    if (onOpenInYouTube != null) {
                        DropdownMenuItem(
                            text = { Text("Open in YouTube", color = WaveChordPalette.TextPrimary) },
                            leadingIcon = { Icon(Icons.Rounded.OpenInNew, null, tint = WaveChordPalette.TextSecondary) },
                            onClick = {
                                menuExpanded = false
                                onOpenInYouTube()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun YouTubeVideoCompactRow(
    video: MediaTrack,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: (MediaTrack) -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(0.42f)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(WaveChordPalette.GlassSurface),
        ) {
            if (!video.artworkUrl.isNullOrBlank()) {
                AsyncImage(
                    model = video.artworkUrl,
                    contentDescription = video.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.SmartDisplay, null, tint = WaveChordPalette.YouTubeRed)
                }
            }
            if (video.durationMs > 0L) {
                Surface(
                    color = Color.Black.copy(alpha = 0.84f),
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp),
                ) {
                    Text(
                        text = formatDurationMs(video.durationMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = video.title,
                style = MaterialTheme.typography.titleMedium,
                color = WaveChordPalette.InkPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = video.channelTitle ?: video.artist,
                style = MaterialTheme.typography.bodyMedium,
                color = WaveChordPalette.InkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val stats = buildList {
                val views = formatCompactCount(video.viewCount)
                if (views.isNotEmpty()) add("$views views")
                val date = formatPublishedLabel(video.publishedAt)
                if (date.isNotEmpty()) add(date)
            }
            if (stats.isNotEmpty()) {
                Text(
                    text = stats.joinToString(" • "),
                    style = MaterialTheme.typography.labelSmall,
                    color = WaveChordPalette.InkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.size(30.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "More actions",
                    tint = WaveChordPalette.InkMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
            ) {
                DropdownMenuItem(
                    text = { Text(if (isFavorite) "Remove favorite" else "Favorite") },
                    leadingIcon = {
                        Icon(if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, null)
                    },
                    onClick = {
                        menuExpanded = false
                        onToggleFavorite()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Save to playlist") },
                    leadingIcon = { Icon(Icons.Rounded.PlaylistAdd, null) },
                    onClick = {
                        menuExpanded = false
                        onAddToPlaylist(video)
                    },
                )
            }
        }
    }
}

@Composable
fun VideoSkeletonCard(modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(WaveChordPalette.GlassSurface),
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(WaveChordPalette.GlassSurface),
            )
            Spacer(Modifier.width(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.85f)
                        .height(14.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(WaveChordPalette.GlassSurface),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.55f)
                        .height(12.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(WaveChordPalette.SlateElevated),
                )
            }
        }
    }
}

@Composable
fun TrackRowItem(
    track: MediaTrack,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onAddToPlaylist: (MediaTrack) -> Unit,
    onEnqueueNext: ((MediaTrack) -> Unit)? = null,
    onDownload: ((MediaTrack) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        color = WaveChordPalette.SlateElevated,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder.copy(alpha = 0.6f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(WaveChordPalette.GlassSurface),
                contentAlignment = Alignment.Center,
            ) {
                if (!track.artworkUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = track.artworkUrl,
                        contentDescription = track.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize(),
                    )
                } else {
                    Icon(
                        imageVector = if (track.isYouTube) Icons.Rounded.SmartDisplay else Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = if (track.isYouTube) WaveChordPalette.YouTubeRed else WaveChordPalette.ResonanceCyan,
                    )
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = WaveChordPalette.InkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = buildString {
                        append(track.artist)
                        if (track.durationMs > 0L) {
                            append(" • ")
                            append(formatDurationMs(track.durationMs))
                        }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = WaveChordPalette.InkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                SourceKindPill(track.sourceKind)
            }

            IconButton(onClick = onToggleFavorite) {
                Icon(
                    imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = "Favorite",
                    tint = if (isFavorite) WaveChordPalette.StudioAmber else WaveChordPalette.InkMuted,
                )
            }

            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "More actions",
                        tint = WaveChordPalette.InkMuted,
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("Add to playlist") },
                        leadingIcon = { Icon(Icons.Rounded.PlaylistAdd, null) },
                        onClick = {
                            menuExpanded = false
                            onAddToPlaylist(track)
                        },
                    )
                    if (!track.isYouTube && onEnqueueNext != null) {
                        DropdownMenuItem(
                            text = { Text("Play next") },
                            leadingIcon = { Icon(Icons.Rounded.QueueMusic, null) },
                            onClick = {
                                menuExpanded = false
                                onEnqueueNext(track)
                            },
                        )
                    }
                    if (track.canDownloadOffline && onDownload != null) {
                        DropdownMenuItem(
                            text = { Text("Save offline (${track.licenseLabel ?: "Open"})") },
                            leadingIcon = { Icon(Icons.Rounded.CloudDownload, null) },
                            onClick = {
                                menuExpanded = false
                                onDownload(track)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun FrostedMiniPlayerBar(
    activeEngine: ActiveEngineKind,
    musicTitle: String?,
    musicArtist: String?,
    musicArtUrl: String?,
    isMusicPlaying: Boolean,
    videoTitle: String?,
    videoChannel: String?,
    videoArtUrl: String?,
    isVideoPlaying: Boolean,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    if (activeEngine == ActiveEngineKind.NONE) return
    val isVideo = activeEngine == ActiveEngineKind.YOUTUBE_VIDEO
    val title = (if (isVideo) videoTitle else musicTitle) ?: return
    val subtitle = (if (isVideo) videoChannel else musicArtist) ?: ""
    val art = if (isVideo) videoArtUrl else musicArtUrl
    val playing = if (isVideo) isVideoPlaying else isMusicPlaying

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onExpand),
        color = WaveChordPalette.SlateElevated,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        border = BorderStroke(0.5.dp, WaveChordPalette.HairlineBorder),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(if (isVideo) 64.dp else 44.dp)
                    .height(40.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(WaveChordPalette.SlateElevated),
                contentAlignment = Alignment.Center,
            ) {
                if (!art.isNullOrBlank()) {
                    AsyncImage(
                        model = art,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize(),
                    )
                } else {
                    Icon(
                        imageVector = if (isVideo) Icons.Rounded.SmartDisplay else Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = if (isVideo) WaveChordPalette.YouTubeRed else WaveChordPalette.ResonanceCyan,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (isVideo) "$subtitle • YouTube" else subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = WaveChordPalette.InkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onTogglePlayPause) {
                Icon(
                    imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (playing) "Pause" else "Play",
                    tint = WaveChordPalette.InkPrimary,
                )
            }
            if (!isVideo && onSkipNext != null) {
                IconButton(onClick = onSkipNext) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Next track",
                        tint = WaveChordPalette.InkPrimary,
                    )
                }
            }
        }
    }
}

@Composable
fun AddToPlaylistDialog(
    track: MediaTrack,
    playlists: List<PlaylistModel>,
    onDismiss: () -> Unit,
    onSelectPlaylist: (String) -> Unit,
    onCreateAndAdd: (String) -> Unit,
) {
    var newName by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to playlist") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = WaveChordPalette.InkMuted,
                )
                playlists.forEach { pl ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelectPlaylist(pl.id) },
                        color = WaveChordPalette.GlassSurface,
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(pl.title, style = MaterialTheme.typography.bodyLarge)
                            Text("${pl.items.size} items", color = WaveChordPalette.InkMuted, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Or new playlist name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (newName.isNotBlank()) {
                        onCreateAndAdd(newName.trim())
                    }
                },
                enabled = newName.isNotBlank(),
            ) {
                Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Create & Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}
