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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.NorthWest
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.wavechord.app.data.UnifiedSearchResult
import com.wavechord.app.data.YouTubeSearchCapabilityStatus
import com.wavechord.app.ui.components.AuthTierPill
import com.wavechord.app.ui.components.TrackRowItem
import com.wavechord.app.ui.components.VideoSkeletonCard
import com.wavechord.app.ui.components.YouTubeVideoCompactRow
import com.wavechord.app.ui.theme.WaveChordPalette
import com.wavechord.core.model.AuthTier
import com.wavechord.core.model.MediaTrack

private enum class SearchTab(val label: String) {
    ALL("All"),
    YOUTUBE("Videos"),
    MUSIC("Music"),
    ARTISTS_ALBUMS("Artists & Albums"),
    LOCAL("Local"),
}

@Composable
fun SearchScreen(
    query: String,
    suggestions: List<String>,
    isSearching: Boolean,
    isLoadingMore: Boolean,
    result: UnifiedSearchResult?,
    favoriteIds: Set<String>,
    onQueryChange: (String) -> Unit,
    onSubmitSearch: (String) -> Unit,
    onClearHistory: () -> Unit = {},
    onLoadMore: () -> Unit,
    onOpenSettingsForAuth: () -> Unit,
    onOpenVideo: (MediaTrack) -> Unit,
    onPlayAudioList: (List<MediaTrack>, Int) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onToggleFavorite: (MediaTrack) -> Unit,
    onAddToPlaylist: (MediaTrack) -> Unit,
    onEnqueueNext: (MediaTrack) -> Unit,
    onDownloadTrack: (MediaTrack) -> Unit,
    contentPadding: PaddingValues,
) {
    var selectedTab by remember { mutableStateOf(SearchTab.ALL) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(WaveChordPalette.ObsidianCanvas),
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding() + 10.dp,
            bottom = contentPadding.calculateBottomPadding() + 24.dp,
            start = 14.dp,
            end = 14.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = { Text("Search YouTube, music, or paste video URL") },
                leadingIcon = {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = WaveChordPalette.InkMuted)
                },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(Icons.Rounded.Clear, contentDescription = "Clear")
                            }
                        }
                        IconButton(onClick = { onSubmitSearch(query) }) {
                            Icon(Icons.Rounded.Search, contentDescription = "Search", tint = WaveChordPalette.ResonanceCyan)
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmitSearch(query) }),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(SearchTab.entries) { tab ->
                    val selected = selectedTab == tab
                    FilterChip(
                        selected = selected,
                        onClick = { selectedTab = tab },
                        label = { Text(tab.label) },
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
        }

        // Instant Search Suggestions (before or while editing query)
        if (suggestions.isNotEmpty() && !isSearching && (result == null || query != result.query)) {
            item(key = "sug_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Recent & Suggestions",
                        style = MaterialTheme.typography.labelLarge,
                        color = WaveChordPalette.InkMuted,
                    )
                    TextButton(onClick = onClearHistory) {
                        Text("Clear history")
                    }
                }
            }
            items(suggestions, key = { "sug_$it" }) { suggestion ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSubmitSearch(suggestion) }
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = WaveChordPalette.InkMuted,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = suggestion,
                        style = MaterialTheme.typography.bodyLarge,
                        color = WaveChordPalette.InkPrimary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(
                        imageVector = Icons.Rounded.NorthWest,
                        contentDescription = null,
                        tint = WaveChordPalette.InkMuted,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        if (isSearching) {
            items(3) {
                VideoSkeletonCard()
            }
        } else if (result == null) {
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
                        Text(
                            text = "Fast Multi-Source Discovery",
                            style = MaterialTheme.typography.titleMedium,
                            color = WaveChordPalette.InkPrimary,
                        )
                        Text(
                            text = "• Paste any YouTube link or video ID to open and play directly via oEmbed + Official YouTube Embed.\n" +
                                "• Search subscribed YouTube RSS channels, Audius, Internet Archive, iTunes Previews, MusicBrainz, and local device audio with zero API keys.\n" +
                                "• Global YouTube catalog search & pagination activate automatically via the WaveChord backend or your YouTube OAuth connection.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = WaveChordPalette.InkMuted,
                        )
                    }
                }
            }
        } else {
            if (selectedTab == SearchTab.ALL || selectedTab == SearchTab.YOUTUBE) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("YouTube Videos", style = MaterialTheme.typography.headlineSmall)
                        AuthTierPill(
                            when (result.youTubeStatus) {
                                YouTubeSearchCapabilityStatus.ReadyWithOAuth -> AuthTier.OAUTH_OPTIONAL
                                YouTubeSearchCapabilityStatus.ReadyWithApiKey,
                                YouTubeSearchCapabilityStatus.ReadyViaBackend -> AuthTier.PROVIDER_API_KEY_OPTIONAL
                                YouTubeSearchCapabilityStatus.RequiresOptionalKeyOrOAuth -> AuthTier.NO_KEY
                            },
                        )
                    }
                }

                result.youTubeDirectTarget?.let { direct ->
                    item(key = "direct_${direct.id}") {
                        YouTubeVideoCompactRow(
                            video = direct,
                            isFavorite = direct.id in favoriteIds,
                            onClick = { onOpenVideo(direct) },
                            onToggleFavorite = { onToggleFavorite(direct) },
                            onAddToPlaylist = onAddToPlaylist,
                        )
                    }
                }

                if (result.youTubeStatus == YouTubeSearchCapabilityStatus.RequiresOptionalKeyOrOAuth &&
                    result.youTubeDirectTarget == null
                ) {
                    item(key = "yt_setup_notice") {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = WaveChordPalette.SlateElevated,
                            border = BorderStroke(1.dp, WaveChordPalette.StudioAmber.copy(alpha = 0.4f)),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Rounded.Key,
                                    contentDescription = null,
                                    tint = WaveChordPalette.StudioAmber,
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Global YouTube Search Requires Backend Key or OAuth",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = WaveChordPalette.InkPrimary,
                                    )
                                    Text(
                                        text = "Matched ${result.youTubeFeedMatches.size} videos from public YouTube RSS feeds. Set YOUTUBE_DATA_API_KEY on the WaveChord backend or connect YouTube OAuth in Account for global search, or paste any YouTube video URL above to play directly.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = WaveChordPalette.InkMuted,
                                    )
                                }
                                TextButton(onClick = onOpenSettingsForAuth) {
                                    Text("Setup")
                                }
                            }
                        }
                    }
                }

                if (result.errors.isNotEmpty() && result.youTubeApiVideos.isEmpty()) {
                    item(key = "search_error_banner") {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = WaveChordPalette.CrimsonAlert.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, WaveChordPalette.CrimsonAlert.copy(alpha = 0.45f)),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Partial Provider Notice",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = WaveChordPalette.CrimsonAlert,
                                    )
                                    Text(
                                        text = result.errors.take(2).joinToString(" • "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = WaveChordPalette.InkMuted,
                                    )
                                }
                                TextButton(onClick = { onSubmitSearch(result.query) }) {
                                    Text("Retry")
                                }
                            }
                        }
                    }
                }

                if (result.youTubeApiVideos.isNotEmpty()) {
                    items(result.youTubeApiVideos, key = { "ytapi_${it.id}" }) { track ->
                        YouTubeVideoCompactRow(
                            video = track,
                            isFavorite = track.id in favoriteIds,
                            onClick = { onOpenVideo(track) },
                            onToggleFavorite = { onToggleFavorite(track) },
                            onAddToPlaylist = onAddToPlaylist,
                        )
                    }

                    if (!result.youTubeNextPageToken.isNullOrBlank()) {
                        item(key = "yt_pagination") {
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isLoadingMore) {
                                    CircularProgressIndicator(
                                        color = WaveChordPalette.ResonanceCyan,
                                        modifier = Modifier.size(28.dp),
                                    )
                                } else {
                                    OutlinedButton(onClick = onLoadMore) {
                                        Text("Load more YouTube results")
                                    }
                                }
                            }
                        }
                    }
                }

                if (result.youTubeFeedMatches.isNotEmpty()) {
                    items(result.youTubeFeedMatches, key = { "ytrss_${it.id}" }) { track ->
                        YouTubeVideoCompactRow(
                            video = track,
                            isFavorite = track.id in favoriteIds,
                            onClick = { onOpenVideo(track) },
                            onToggleFavorite = { onToggleFavorite(track) },
                            onAddToPlaylist = onAddToPlaylist,
                        )
                    }
                }
            }

            if ((selectedTab == SearchTab.ALL || selectedTab == SearchTab.ARTISTS_ALBUMS) &&
                (result.artists.isNotEmpty() || result.albums.isNotEmpty())
            ) {
                if (result.artists.isNotEmpty()) {
                    item { Text("Artists", style = MaterialTheme.typography.headlineSmall) }
                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(result.artists, key = { it.id }) { artist ->
                                Surface(
                                    modifier = Modifier
                                        .width(150.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onOpenArtist(artist.id) },
                                    color = WaveChordPalette.SlateElevated,
                                    border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Box(
                                            modifier = Modifier
                                                .size(56.dp)
                                                .clip(RoundedCornerShape(28.dp))
                                                .background(WaveChordPalette.GlassSurface),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (!artist.artworkUrl.isNullOrBlank()) {
                                                AsyncImage(
                                                    model = artist.artworkUrl,
                                                    contentDescription = artist.name,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.matchParentSize(),
                                                )
                                            } else {
                                                Icon(Icons.Rounded.Person, null, tint = WaveChordPalette.ResonanceCyan)
                                            }
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        Text(artist.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(artist.sourceLabel, style = MaterialTheme.typography.labelSmall, color = WaveChordPalette.InkMuted)
                                    }
                                }
                            }
                        }
                    }
                }

                if (result.albums.isNotEmpty()) {
                    item { Text("Albums", style = MaterialTheme.typography.headlineSmall) }
                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(result.albums, key = { it.id }) { album ->
                                Surface(
                                    modifier = Modifier
                                        .width(160.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onOpenAlbum(album.id) },
                                    color = WaveChordPalette.SlateElevated,
                                    border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(110.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(WaveChordPalette.GlassSurface),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (!album.artworkUrl.isNullOrBlank()) {
                                                AsyncImage(
                                                    model = album.artworkUrl,
                                                    contentDescription = album.title,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.matchParentSize(),
                                                )
                                            } else {
                                                Icon(Icons.Rounded.Album, null, tint = WaveChordPalette.StudioAmber)
                                            }
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        Text(album.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(album.artistName, style = MaterialTheme.typography.bodyMedium, color = WaveChordPalette.InkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (selectedTab == SearchTab.ALL || selectedTab == SearchTab.MUSIC) {
                val musicCombined = result.audiusTracks + result.internetArchiveTracks + result.iTunesPreviews
                if (musicCombined.isNotEmpty()) {
                    item { Text("Open Music & Official Previews", style = MaterialTheme.typography.headlineSmall) }
                    items(musicCombined, key = { "mus_${it.id}" }) { track ->
                        TrackRowItem(
                            track = track,
                            isFavorite = track.id in favoriteIds,
                            onClick = {
                                val idx = musicCombined.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                                onPlayAudioList(musicCombined, idx)
                            },
                            onToggleFavorite = { onToggleFavorite(track) },
                            onAddToPlaylist = onAddToPlaylist,
                            onEnqueueNext = onEnqueueNext,
                            onDownload = onDownloadTrack,
                        )
                    }
                }
            }

            if (selectedTab == SearchTab.ALL || selectedTab == SearchTab.LOCAL) {
                if (result.localTracks.isNotEmpty()) {
                    item { Text("Local Library Matches", style = MaterialTheme.typography.headlineSmall) }
                    items(result.localTracks, key = { "loc_${it.id}" }) { track ->
                        TrackRowItem(
                            track = track,
                            isFavorite = track.id in favoriteIds,
                            onClick = {
                                val idx = result.localTracks.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                                onPlayAudioList(result.localTracks, idx)
                            },
                            onToggleFavorite = { onToggleFavorite(track) },
                            onAddToPlaylist = onAddToPlaylist,
                            onEnqueueNext = onEnqueueNext,
                        )
                    }
                }
            }

            val noMatches = result.youTubeDirectTarget == null &&
                result.youTubeApiVideos.isEmpty() &&
                result.youTubeFeedMatches.isEmpty() &&
                result.audiusTracks.isEmpty() &&
                result.internetArchiveTracks.isEmpty() &&
                result.iTunesPreviews.isEmpty() &&
                result.localTracks.isEmpty()
            if (noMatches) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = WaveChordPalette.SlateElevated,
                        border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("No results found for \"${result.query}\"", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Try another keyword or paste a full YouTube watch URL.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = WaveChordPalette.InkMuted,
                            )
                            Button(onClick = { onSubmitSearch(result.query) }) {
                                Text("Retry search")
                            }
                        }
                    }
                }
            }

            if (result.errors.isNotEmpty()) {
                item {
                    Text(
                        text = result.errors.joinToString("\n"),
                        style = MaterialTheme.typography.labelSmall,
                        color = WaveChordPalette.CrimsonAlert,
                    )
                }
            }
        }
    }
}
