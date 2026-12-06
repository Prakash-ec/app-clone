package com.wavechord.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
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
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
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
        MediaSourceKind.YOUTUBE_VIDEO -> Color(0xFFFF4E45)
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
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        color = WaveChordPalette.SlateElevated,
        shape = RoundedCornerShape(14.dp),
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
                        tint = WaveChordPalette.ResonanceCyan,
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
    hazeState: HazeState,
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
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(18.dp))
            .hazeEffect(
                state = hazeState,
                style = HazeStyle(
                    backgroundColor = WaveChordPalette.GlassSurface.copy(alpha = 0.85f),
                    tint = HazeTint(WaveChordPalette.GlassSurface.copy(alpha = 0.65f)),
                    blurRadius = 20.dp,
                ),
            )
            .clickable(onClick = onExpand),
        color = Color.Transparent,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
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
                        tint = WaveChordPalette.ResonanceCyan,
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
                    text = if (isVideo) "$subtitle • YouTube Embed" else subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = WaveChordPalette.InkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = onTogglePlayPause,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(WaveChordPalette.ResonanceCyan.copy(alpha = 0.16f)),
            ) {
                Icon(
                    imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (playing) "Pause" else "Play",
                    tint = WaveChordPalette.ResonanceCyan,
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
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
