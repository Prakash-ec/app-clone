package com.wavechord.app.ui.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import com.wavechord.app.ui.components.SourceKindPill
import com.wavechord.app.ui.components.formatDurationMs
import com.wavechord.app.ui.theme.WaveChordPalette
import com.wavechord.core.model.EqualizerPreset
import com.wavechord.core.model.EqualizerState
import com.wavechord.core.model.LrcParser
import com.wavechord.core.model.LyricsDocument
import com.wavechord.core.model.MediaTrack
import com.wavechord.player.media3.MusicPlaybackUiState
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun NowPlayingSheet(
    state: MusicPlaybackUiState,
    lyrics: LyricsDocument?,
    isLyricsLoading: Boolean,
    dynamicAccent: Color?,
    favoriteIds: Set<String>,
    onClose: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: (MediaTrack) -> Unit,
    onAddToPlaylist: (MediaTrack) -> Unit,
    onJumpQueueIndex: (Int) -> Unit,
    onMoveQueueItem: (Int, Int) -> Unit,
    onRemoveQueueItem: (Int) -> Unit,
    onCrossfadeChanged: (Int) -> Unit,
    onEqualizerEnabledChanged: (Boolean) -> Unit,
    onEqualizerPresetSelected: (EqualizerPreset) -> Unit,
    onEqualizerBandChanged: (Int, Float) -> Unit,
) {
    val track = state.currentTrack
    var selectedTab by remember { mutableIntStateOf(0) }
    val accent = dynamicAccent ?: WaveChordPalette.ResonanceCyan

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        accent.copy(alpha = 0.24f),
                        WaveChordPalette.ObsidianCanvas,
                        WaveChordPalette.ObsidianCanvas,
                    ),
                ),
            )
            .padding(top = 12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Collapse player")
            }
            Text(
                text = if (track?.canBackgroundPlay == true) "Background Media3" else "Foreground Preview",
                style = MaterialTheme.typography.labelMedium,
                color = WaveChordPalette.InkMuted,
            )
            if (track != null) {
                IconButton(onClick = { onAddToPlaylist(track) }) {
                    Icon(Icons.Rounded.PlaylistAdd, contentDescription = "Add to playlist")
                }
            } else {
                Spacer(Modifier.width(48.dp))
            }
        }

        TabRow(
            selectedTabIndex = selectedTab,
            containerColor = Color.Transparent,
            contentColor = accent,
        ) {
            Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Player") })
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("Queue (${state.queue.size})") },
            )
            Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("EQ & Mix") })
            Tab(selected = selectedTab == 3, onClick = { selectedTab = 3 }, text = { Text("Lyrics") })
        }

        when (selectedTab) {
            0 -> PlayerControlsTab(
                state = state,
                track = track,
                accent = accent,
                isFavorite = track?.id in favoriteIds,
                onTogglePlayPause = onTogglePlayPause,
                onSeekTo = onSeekTo,
                onSkipPrevious = onSkipPrevious,
                onSkipNext = onSkipNext,
                onToggleShuffle = onToggleShuffle,
                onCycleRepeat = onCycleRepeat,
                onToggleFavorite = onToggleFavorite,
            )
            1 -> QueueTab(
                queue = state.queue,
                currentIndex = state.currentIndex,
                onJump = onJumpQueueIndex,
                onMove = onMoveQueueItem,
                onRemove = onRemoveQueueItem,
            )
            2 -> EqualizerAndCrossfadeTab(
                crossfadeSeconds = state.crossfadeSeconds,
                eq = state.equalizer,
                onCrossfadeChanged = onCrossfadeChanged,
                onEnabledChanged = onEqualizerEnabledChanged,
                onPresetSelected = onEqualizerPresetSelected,
                onBandChanged = onEqualizerBandChanged,
            )
            3 -> LyricsTab(
                lyrics = lyrics,
                isLoading = isLyricsLoading,
                positionMs = state.positionMs,
                accent = accent,
                onSeekTo = onSeekTo,
            )
        }
    }
}

@Composable
private fun PlayerControlsTab(
    state: MusicPlaybackUiState,
    track: MediaTrack?,
    accent: Color,
    isFavorite: Boolean,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: (MediaTrack) -> Unit,
) {
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubProgress by remember { mutableFloatStateOf(0f) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(0.84f)
                .aspectRatio(1f)
                .clip(RoundedCornerShape(24.dp))
                .background(WaveChordPalette.SlateElevated),
            contentAlignment = Alignment.Center,
        ) {
            if (!track?.artworkUrl.isNullOrBlank()) {
                AsyncImage(
                    model = track?.artworkUrl,
                    contentDescription = track?.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(72.dp),
                )
            }
        }

        Spacer(Modifier.height(22.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track?.title ?: "Nothing playing",
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = track?.artist ?: "Select a track from Discovery or Library",
                    style = MaterialTheme.typography.bodyLarge,
                    color = WaveChordPalette.InkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                track?.let {
                    Spacer(Modifier.height(6.dp))
                    SourceKindPill(it.sourceKind)
                }
            }
            if (track != null) {
                IconButton(onClick = { onToggleFavorite(track) }) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = "Favorite",
                        tint = if (isFavorite) WaveChordPalette.StudioAmber else WaveChordPalette.InkMuted,
                    )
                }
            }
        }

        if (state.policyNotice != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = state.policyNotice!!,
                style = MaterialTheme.typography.labelMedium,
                color = WaveChordPalette.StudioAmber,
            )
        }

        Spacer(Modifier.height(14.dp))

        val dur = state.durationMs.coerceAtLeast(1L)
        val fraction = if (isScrubbing) {
            scrubProgress
        } else {
            (state.positionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
        }

        Slider(
            value = fraction,
            onValueChange = {
                isScrubbing = true
                scrubProgress = it
            },
            onValueChangeFinished = {
                onSeekTo((scrubProgress * dur).toLong())
                isScrubbing = false
            },
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(formatDurationMs(state.positionMs), style = MaterialTheme.typography.labelMedium, color = WaveChordPalette.InkMuted)
            Text(formatDurationMs(state.durationMs), style = MaterialTheme.typography.labelMedium, color = WaveChordPalette.InkMuted)
        }

        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onToggleShuffle) {
                Icon(
                    Icons.Rounded.Shuffle,
                    contentDescription = "Shuffle",
                    tint = if (state.shuffleEnabled) accent else WaveChordPalette.InkMuted,
                )
            }
            IconButton(onClick = onSkipPrevious) {
                Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(36.dp))
            }
            Surface(
                modifier = Modifier
                    .size(68.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onTogglePlayPause),
                color = accent,
                shape = CircleShape,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (state.isPlaying) "Pause" else "Play",
                        tint = WaveChordPalette.ObsidianCanvas,
                        modifier = Modifier.size(36.dp),
                    )
                }
            }
            IconButton(onClick = onSkipNext) {
                Icon(Icons.Rounded.SkipNext, contentDescription = "Next", modifier = Modifier.size(36.dp))
            }
            IconButton(onClick = onCycleRepeat) {
                Icon(
                    imageVector = if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    contentDescription = "Repeat",
                    tint = if (state.repeatMode != Player.REPEAT_MODE_OFF) accent else WaveChordPalette.InkMuted,
                )
            }
        }
    }
}

@Composable
private fun QueueTab(
    queue: List<MediaTrack>,
    currentIndex: Int,
    onJump: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    onRemove: (Int) -> Unit,
) {
    if (queue.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Playback queue is empty", color = WaveChordPalette.InkMuted)
        }
        return
    }
    LazyColumn(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(queue, key = { idx, t -> "${t.id}_$idx" }) { idx, item ->
            val isCurrent = idx == currentIndex
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onJump(idx) },
                color = if (isCurrent) WaveChordPalette.GlassSurface else WaveChordPalette.SlateElevated,
                border = BorderStroke(
                    1.dp,
                    if (isCurrent) WaveChordPalette.ResonanceCyan else WaveChordPalette.HairlineBorder,
                ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (isCurrent) WaveChordPalette.ResonanceCyan else WaveChordPalette.InkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = item.artist,
                            style = MaterialTheme.typography.bodyMedium,
                            color = WaveChordPalette.InkMuted,
                            maxLines = 1,
                        )
                    }
                    IconButton(onClick = { if (idx > 0) onMove(idx, idx - 1) }, enabled = idx > 0) {
                        Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up")
                    }
                    IconButton(onClick = { if (idx < queue.lastIndex) onMove(idx, idx + 1) }, enabled = idx < queue.lastIndex) {
                        Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down")
                    }
                    IconButton(onClick = { onRemove(idx) }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Remove")
                    }
                }
            }
        }
    }
}

@Composable
private fun EqualizerAndCrossfadeTab(
    crossfadeSeconds: Int,
    eq: EqualizerState,
    onCrossfadeChanged: (Int) -> Unit,
    onEnabledChanged: (Boolean) -> Unit,
    onPresetSelected: (EqualizerPreset) -> Unit,
    onBandChanged: (Int, Float) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = WaveChordPalette.SlateElevated,
            border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Equal-Power Crossfade", style = MaterialTheme.typography.titleMedium)
                    Text("${crossfadeSeconds}s", color = WaveChordPalette.ResonanceCyan, fontWeight = FontWeight.Bold)
                }
                Text(
                    text = "Dual-deck sin/cos constant-power overlap (0s = gapless).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = WaveChordPalette.InkMuted,
                )
                Slider(
                    value = crossfadeSeconds.toFloat(),
                    onValueChange = { onCrossfadeChanged(it.roundToInt()) },
                    valueRange = 0f..12f,
                    steps = 11,
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = WaveChordPalette.SlateElevated,
            border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Equalizer, null, tint = WaveChordPalette.StudioAmber)
                        Text("5-Band Parametric EQ", style = MaterialTheme.typography.titleMedium)
                    }
                    Switch(checked = eq.enabled, onCheckedChange = onEnabledChanged)
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(EqualizerPreset.entries.filter { it != EqualizerPreset.CUSTOM }) { preset ->
                        FilterChip(
                            selected = eq.preset == preset,
                            onClick = { onPresetSelected(preset) },
                            label = { Text(preset.displayName) },
                        )
                    }
                }

                EqualizerState.BAND_LABELS.forEachIndexed { idx, label ->
                    val db = eq.bandLevelsDb.getOrElse(idx) { 0f }
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(label, style = MaterialTheme.typography.labelMedium)
                            Text(
                                text = String.format(Locale.US, "%+.1f dB", db),
                                style = MaterialTheme.typography.labelMedium,
                                color = WaveChordPalette.ResonanceCyan,
                            )
                        }
                        Slider(
                            value = db,
                            onValueChange = { onBandChanged(idx, it) },
                            valueRange = EqualizerState.MIN_DB..EqualizerState.MAX_DB,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricsTab(
    lyrics: LyricsDocument?,
    isLoading: Boolean,
    positionMs: Long,
    accent: Color,
    onSeekTo: (Long) -> Unit,
) {
    if (isLoading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = accent)
        }
        return
    }
    if (lyrics == null) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.Lyrics, null, tint = WaveChordPalette.InkMuted, modifier = Modifier.size(40.dp))
                Spacer(Modifier.height(8.dp))
                Text("No lyrics found for this track on local sidecar or LRCLIB.", color = WaveChordPalette.InkMuted)
            }
        }
        return
    }

    if (lyrics.isSynced) {
        val activeIdx = LrcParser.activeLineIndexAt(lyrics.syncedLines, positionMs)
        val listState = rememberLazyListState()
        LaunchedEffect(activeIdx) {
            if (activeIdx >= 0) {
                listState.animateScrollToItem((activeIdx - 2).coerceAtLeast(0))
            }
        }

        Column(modifier = Modifier.fillMaxSize()) {
            Text(
                text = "Synced Lyrics • ${lyrics.providerName}",
                style = MaterialTheme.typography.labelMedium,
                color = WaveChordPalette.InkMuted,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            LazyColumn(
                state = listState,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                itemsIndexed(lyrics.syncedLines) { idx, line ->
                    val active = idx == activeIdx
                    Text(
                        text = line.text,
                        style = if (active) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyLarge,
                        color = if (active) accent else WaveChordPalette.InkMuted,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onSeekTo(line.timestampMs) }
                            .padding(vertical = 4.dp, horizontal = 6.dp),
                    )
                }
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            Text(
                text = "Lyrics • ${lyrics.providerName}",
                style = MaterialTheme.typography.labelMedium,
                color = WaveChordPalette.InkMuted,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = lyrics.plainLyrics.orEmpty(),
                style = MaterialTheme.typography.bodyLarge,
                color = WaveChordPalette.InkPrimary,
            )
        }
    }
}
