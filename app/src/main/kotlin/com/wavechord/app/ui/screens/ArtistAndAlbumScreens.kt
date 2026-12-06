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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.wavechord.app.ui.components.TrackRowItem
import com.wavechord.app.ui.theme.WaveChordPalette
import com.wavechord.core.model.AlbumDetailModel
import com.wavechord.core.model.ArtistDetailModel
import com.wavechord.core.model.MediaTrack

@Composable
fun ArtistDetailScreen(
    result: Result<ArtistDetailModel>?,
    favoriteIds: Set<String>,
    onBack: () -> Unit,
    onOpenAlbum: (String) -> Unit,
    onPlayTracks: (List<MediaTrack>, Int) -> Unit,
    onToggleFavorite: (MediaTrack) -> Unit,
    onAddToPlaylist: (MediaTrack) -> Unit,
    onEnqueueNext: (MediaTrack) -> Unit,
    onDownloadTrack: (MediaTrack) -> Unit,
    contentPadding: PaddingValues,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WaveChordPalette.ObsidianCanvas)
            .padding(top = contentPadding.calculateTopPadding()),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Text("Artist", style = MaterialTheme.typography.headlineSmall)
        }

        val detail = result?.getOrNull()
        if (result == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = WaveChordPalette.ResonanceCyan)
            }
        } else if (detail == null) {
            Text(
                text = result.exceptionOrNull()?.message ?: "Failed to load artist details",
                color = WaveChordPalette.CrimsonAlert,
                modifier = Modifier.padding(16.dp),
            )
        } else {
            LazyColumn(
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
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(36.dp))
                                    .background(WaveChordPalette.GlassSurface),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (!detail.artworkUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = detail.artworkUrl,
                                        contentDescription = detail.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Icon(Icons.Rounded.Person, null, tint = WaveChordPalette.ResonanceCyan)
                                }
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(detail.name, style = MaterialTheme.typography.headlineSmall)
                                Text(
                                    text = listOfNotNull(detail.sourceLabel, detail.country).joinToString(" • "),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = WaveChordPalette.InkMuted,
                                )
                                if (detail.genres.isNotEmpty()) {
                                    Text(
                                        text = detail.genres.joinToString(", "),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = WaveChordPalette.StudioAmber,
                                    )
                                }
                            }
                        }
                    }
                }

                if (detail.albums.isNotEmpty()) {
                    item { Text("Albums & Releases", style = MaterialTheme.typography.titleMedium) }
                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(detail.albums, key = { it.id }) { album ->
                                Surface(
                                    modifier = Modifier
                                        .width(150.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable { onOpenAlbum(album.id) },
                                    color = WaveChordPalette.SlateElevated,
                                    border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(100.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(WaveChordPalette.GlassSurface),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (!album.artworkUrl.isNullOrBlank()) {
                                                AsyncImage(
                                                    model = album.artworkUrl,
                                                    contentDescription = album.title,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                            } else {
                                                Icon(Icons.Rounded.Album, null, tint = WaveChordPalette.StudioAmber)
                                            }
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        Text(album.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(album.releaseYear ?: "", style = MaterialTheme.typography.labelSmall, color = WaveChordPalette.InkMuted)
                                    }
                                }
                            }
                        }
                    }
                }

                if (detail.topTracks.isNotEmpty()) {
                    item { Text("Tracks", style = MaterialTheme.typography.titleMedium) }
                    items(detail.topTracks.size) { index ->
                        val track = detail.topTracks[index]
                        TrackRowItem(
                            track = track,
                            isFavorite = track.id in favoriteIds,
                            onClick = { onPlayTracks(detail.topTracks, index) },
                            onToggleFavorite = { onToggleFavorite(track) },
                            onAddToPlaylist = onAddToPlaylist,
                            onEnqueueNext = onEnqueueNext,
                            onDownload = onDownloadTrack,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AlbumDetailScreen(
    result: Result<AlbumDetailModel>?,
    favoriteIds: Set<String>,
    onBack: () -> Unit,
    onPlayTracks: (List<MediaTrack>, Int) -> Unit,
    onToggleFavorite: (MediaTrack) -> Unit,
    onAddToPlaylist: (MediaTrack) -> Unit,
    onEnqueueNext: (MediaTrack) -> Unit,
    contentPadding: PaddingValues,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WaveChordPalette.ObsidianCanvas)
            .padding(top = contentPadding.calculateTopPadding()),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Text("Album", style = MaterialTheme.typography.headlineSmall)
        }

        val detail = result?.getOrNull()
        if (result == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = WaveChordPalette.ResonanceCyan)
            }
        } else if (detail == null) {
            Text(
                text = result.exceptionOrNull()?.message ?: "Failed to load album",
                color = WaveChordPalette.CrimsonAlert,
                modifier = Modifier.padding(16.dp),
            )
        } else {
            val playable = detail.tracks.filter { !(it.localUri ?: it.streamUrl).isNullOrBlank() }
            LazyColumn(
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
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(92.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(WaveChordPalette.GlassSurface),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (!detail.summary.artworkUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = detail.summary.artworkUrl,
                                        contentDescription = detail.summary.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Icon(Icons.Rounded.Album, null, tint = WaveChordPalette.StudioAmber)
                                }
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(detail.summary.title, style = MaterialTheme.typography.headlineSmall)
                                Text(detail.summary.artistName, style = MaterialTheme.typography.bodyLarge, color = WaveChordPalette.InkMuted)
                                Text(
                                    text = listOfNotNull(detail.summary.releaseYear, "${detail.tracks.size} tracks").joinToString(" • "),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = WaveChordPalette.ResonanceCyan,
                                )
                                if (playable.isNotEmpty()) {
                                    Button(onClick = { onPlayTracks(playable, 0) }) {
                                        Text("Play Album")
                                    }
                                }
                            }
                        }
                    }
                }
                items(detail.tracks.size) { index ->
                    val track = detail.tracks[index]
                    TrackRowItem(
                        track = track,
                        isFavorite = track.id in favoriteIds,
                        onClick = {
                            if (playable.isNotEmpty()) {
                                val pIdx = playable.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                                onPlayTracks(playable, pIdx)
                            }
                        },
                        onToggleFavorite = { onToggleFavorite(track) },
                        onAddToPlaylist = onAddToPlaylist,
                        onEnqueueNext = onEnqueueNext,
                    )
                }
            }
        }
    }
}
