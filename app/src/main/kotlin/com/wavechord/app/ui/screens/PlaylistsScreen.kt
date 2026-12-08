package com.wavechord.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.ui.unit.dp
import com.wavechord.app.ui.components.SourceKindPill
import com.wavechord.app.ui.theme.WaveChordPalette
import com.wavechord.core.model.MediaTrack
import com.wavechord.core.model.PlaylistModel

@Composable
fun PlaylistsScreen(
    playlists: List<PlaylistModel>,
    hasYouTubeOAuth: Boolean,
    onCreatePlaylist: (String) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onImportYouTubePlaylists: () -> Unit,
    onOpenPlaylist: (String) -> Unit,
    contentPadding: PaddingValues,
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var playlistPendingDelete by remember { mutableStateOf<PlaylistModel?>(null) }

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
            Text("Your playlists", style = MaterialTheme.typography.headlineLarge)
            Text(
                "Keep the music you love close.",
                style = MaterialTheme.typography.bodyLarge,
                color = WaveChordPalette.InkMuted,
                modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { showCreateDialog = true }) {
                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("New Playlist")
                }
                if (hasYouTubeOAuth) {
                    FilledTonalButton(onClick = onImportYouTubePlaylists) {
                        Icon(Icons.Rounded.CloudSync, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Import YouTube")
                    }
                }
            }
        }

        if (playlists.isEmpty()) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = WaveChordPalette.SlateElevated,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Rounded.QueueMusic, null, tint = WaveChordPalette.ResonanceCyan, modifier = Modifier.size(30.dp))
                        Text("Start a collection", style = MaterialTheme.typography.titleLarge)
                        Text("Save songs and videos together so they’re easy to find later.", color = WaveChordPalette.InkMuted)
                        Button(onClick = { showCreateDialog = true }) {
                            Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Create a playlist")
                        }
                    }
                }
            }
        } else {
            items(playlists, key = { it.id }) { pl ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .clickable { onOpenPlaylist(pl.id) },
                    color = WaveChordPalette.SlateElevated,
                    border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.QueueMusic, null, tint = WaveChordPalette.ResonanceCyan)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(pl.title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "${pl.items.size} items" + if (pl.isYouTubeRemote) " • YouTube OAuth" else "",
                                style = MaterialTheme.typography.bodyMedium,
                                color = WaveChordPalette.InkMuted,
                            )
                        }
                        IconButton(onClick = { playlistPendingDelete = pl }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete playlist")
                        }
                    }
                }
            }
        }
    }

    playlistPendingDelete?.let { playlist ->
        AlertDialog(
            onDismissRequest = { playlistPendingDelete = null },
            title = { Text("Delete playlist?") },
            text = { Text("“${playlist.title}” will be removed from your library.") },
            confirmButton = {
                TextButton(onClick = {
                    onDeletePlaylist(playlist.id)
                    playlistPendingDelete = null
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { playlistPendingDelete = null }) { Text("Cancel") }
            },
        )
    }

    if (showCreateDialog) {
        var title by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("Create Playlist") },
            text = {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Playlist name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (title.isNotBlank()) {
                            onCreatePlaylist(title.trim())
                            showCreateDialog = false
                        }
                    },
                    enabled = title.isNotBlank(),
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
fun PlaylistDetailScreen(
    playlist: PlaylistModel?,
    onBack: () -> Unit,
    onRenamePlaylist: (String, String) -> Unit,
    onPlayAudioTracks: (List<MediaTrack>, Int) -> Unit,
    onOpenVideo: (MediaTrack) -> Unit,
    onMoveItem: (String, Int, Int) -> Unit,
    onRemoveItem: (String, String) -> Unit,
    contentPadding: PaddingValues,
) {
    var showRenameDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WaveChordPalette.ObsidianCanvas)
            .padding(top = contentPadding.calculateTopPadding()),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                Text(playlist?.title ?: "Playlist", style = MaterialTheme.typography.headlineSmall)
            }
            if (playlist != null) {
                IconButton(onClick = { showRenameDialog = true }) {
                    Icon(Icons.Rounded.Edit, contentDescription = "Rename playlist")
                }
            }
        }

        if (playlist == null) {
            Text("Playlist not found.", color = WaveChordPalette.InkMuted, modifier = Modifier.padding(16.dp))
            return@Column
        }

        val audioItems = playlist.items.filterNot { it.isYouTube }
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                bottom = contentPadding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (audioItems.isNotEmpty()) {
                item {
                    Button(onClick = { onPlayAudioTracks(audioItems, 0) }) {
                        Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Play Audio Tracks (${audioItems.size})")
                    }
                }
            }
            itemsIndexed(playlist.items, key = { idx, t -> "${t.id}_$idx" }) { idx, track ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            if (track.isYouTube) {
                                onOpenVideo(track)
                            } else {
                                val aIdx = audioItems.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                                onPlayAudioTracks(audioItems, aIdx)
                            }
                        },
                    color = WaveChordPalette.SlateElevated,
                    border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(track.title, style = MaterialTheme.typography.titleMedium)
                            Text(track.artist, style = MaterialTheme.typography.bodyMedium, color = WaveChordPalette.InkMuted)
                            Spacer(Modifier.height(4.dp))
                            SourceKindPill(track.sourceKind)
                        }
                        IconButton(
                            onClick = { if (idx > 0) onMoveItem(playlist.id, idx, idx - 1) },
                            enabled = idx > 0,
                        ) {
                            Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up")
                        }
                        IconButton(
                            onClick = { if (idx < playlist.items.lastIndex) onMoveItem(playlist.id, idx, idx + 1) },
                            enabled = idx < playlist.items.lastIndex,
                        ) {
                            Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down")
                        }
                        IconButton(onClick = { onRemoveItem(playlist.id, track.id) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove")
                        }
                    }
                }
            }
        }
    }

    if (showRenameDialog && playlist != null) {
        var newName by remember { mutableStateOf(playlist.title) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Rename Playlist") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newName.isNotBlank()) {
                            onRenamePlaylist(playlist.id, newName.trim())
                            showRenameDialog = false
                        }
                    },
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("Cancel") }
            },
        )
    }
}
