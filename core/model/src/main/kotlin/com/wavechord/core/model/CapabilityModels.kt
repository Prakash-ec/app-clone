package com.wavechord.core.model

import kotlinx.serialization.Serializable

/**
 * Explicitly classifies which credential or playback policy governs a capability or provider,
 * ensuring the UI never silently substitutes mock data or disguises restricted behavior.
 */
@Serializable
enum class AuthTier(val badgeLabel: String, val summary: String) {
    NO_KEY(
        badgeLabel = "No API Key",
        summary = "Works immediately with public interfaces and local/open catalogs; no key required.",
    ),
    OAUTH_OPTIONAL(
        badgeLabel = "OAuth Optional",
        summary = "Uses official Google / YouTube OAuth 2.0 when connected by the user.",
    ),
    PROVIDER_API_KEY_OPTIONAL(
        badgeLabel = "Optional API Key",
        summary = "Optional user-supplied provider API key unlocks extended cloud search and metadata.",
    ),
    AUTHORIZED_PLAYBACK_ONLY(
        badgeLabel = "Authorized Playback",
        summary = "Background audio, caching, and offline saving apply strictly to local or explicitly licensed media.",
    ),
}

@Serializable
enum class ProviderId {
    YOUTUBE_RSS,
    YOUTUBE_OEMBED,
    YOUTUBE_DATA_API_V3,
    AUDIUS,
    MUSICBRAINZ,
    ITUNES_PREVIEWS,
    INTERNET_ARCHIVE,
    LRCLIB,
    LOCAL_MEDIASTORE,
}

@Serializable
enum class MediaSourceKind(
    val displayLabel: String,
    val supportsBackgroundAudio: Boolean,
    val supportsAudioCache: Boolean,
) {
    LOCAL_FILE(
        displayLabel = "Local Device",
        supportsBackgroundAudio = true,
        supportsAudioCache = false, // Already stored locally on device
    ),
    AUDIUS_STREAM(
        displayLabel = "Audius Open",
        supportsBackgroundAudio = true,
        supportsAudioCache = true,
    ),
    INTERNET_ARCHIVE_CC(
        displayLabel = "Internet Archive CC",
        supportsBackgroundAudio = true,
        supportsAudioCache = true,
    ),
    ITUNES_PREVIEW(
        displayLabel = "iTunes 30s Preview",
        supportsBackgroundAudio = false, // Streamed foreground preview only per Apple API terms
        supportsAudioCache = false,
    ),
    YOUTUBE_VIDEO(
        displayLabel = "YouTube Official Embed",
        supportsBackgroundAudio = false, // Played exclusively via visible YouTube IFrame Player / PiP
        supportsAudioCache = false,
    ),
}

@Serializable
data class ProviderDescriptor(
    val id: ProviderId,
    val displayName: String,
    val description: String,
    val authTier: AuthTier,
    val licenseName: String,
    val officialDocsUrl: String,
    val supportsBackgroundAudio: Boolean,
    val supportsOfflineDownload: Boolean,
    val supportsSearch: Boolean,
    val isEnabledByDefault: Boolean = true,
)

object SourceCapabilityMatrix {

    val providers: List<ProviderDescriptor> = listOf(
        ProviderDescriptor(
            id = ProviderId.YOUTUBE_RSS,
            displayName = "YouTube Public RSS Feeds",
            description = "Fetches recent uploads from public YouTube channel and playlist Atom XML feeds without an API key.",
            authTier = AuthTier.NO_KEY,
            licenseName = "Public Atom Feed",
            officialDocsUrl = "https://support.google.com/youtube/answer/6224564",
            supportsBackgroundAudio = false,
            supportsOfflineDownload = false,
            supportsSearch = false,
        ),
        ProviderDescriptor(
            id = ProviderId.YOUTUBE_OEMBED,
            displayName = "YouTube oEmbed Metadata",
            description = "Resolves official title, channel author, thumbnail, and embed dimensions for any public YouTube video URL.",
            authTier = AuthTier.NO_KEY,
            licenseName = "Public oEmbed API",
            officialDocsUrl = "https://oembed.com/",
            supportsBackgroundAudio = false,
            supportsOfflineDownload = false,
            supportsSearch = false,
        ),
        ProviderDescriptor(
            id = ProviderId.YOUTUBE_DATA_API_V3,
            displayName = "YouTube Data API v3 (Optional)",
            description = "Unlocks full YouTube video/channel search, detailed stats, and user playlists via optional OAuth 2.0 or user API key.",
            authTier = AuthTier.PROVIDER_API_KEY_OPTIONAL,
            licenseName = "Google APIs ToS",
            officialDocsUrl = "https://developers.google.com/youtube/v3",
            supportsBackgroundAudio = false,
            supportsOfflineDownload = false,
            supportsSearch = true,
        ),
        ProviderDescriptor(
            id = ProviderId.AUDIUS,
            displayName = "Audius Open Music",
            description = "API-key-free decentralized music catalog with full background streaming and creator-permitted downloads.",
            authTier = AuthTier.NO_KEY,
            licenseName = "Audius API / Creator CC & OML",
            officialDocsUrl = "https://docs.audius.org/developers/api/rest-api",
            supportsBackgroundAudio = true,
            supportsOfflineDownload = true,
            supportsSearch = true,
        ),
        ProviderDescriptor(
            id = ProviderId.MUSICBRAINZ,
            displayName = "MusicBrainz + Cover Art Archive",
            description = "Open music encyclopedia providing artist pages, album discographies, release tracklists, and cover art.",
            authTier = AuthTier.NO_KEY,
            licenseName = "CC0 / CC BY-SA 2.0 / ODbL",
            officialDocsUrl = "https://musicbrainz.org/doc/MusicBrainz_API",
            supportsBackgroundAudio = false,
            supportsOfflineDownload = false,
            supportsSearch = true,
        ),
        ProviderDescriptor(
            id = ProviderId.ITUNES_PREVIEWS,
            displayName = "iTunes Catalog & 30s Previews",
            description = "Public catalog lookup and official 30-second AAC song previews streamed in foreground only.",
            authTier = AuthTier.NO_KEY,
            licenseName = "Apple Search API Terms",
            officialDocsUrl = "https://developer.apple.com/library/archive/documentation/AudioVideo/Conceptual/iTuneSearchAPI/",
            supportsBackgroundAudio = false,
            supportsOfflineDownload = false,
            supportsSearch = true,
        ),
        ProviderDescriptor(
            id = ProviderId.INTERNET_ARCHIVE,
            displayName = "Internet Archive Open Audio",
            description = "Public domain and Creative Commons audio recordings supporting full Media3 playback and offline saving.",
            authTier = AuthTier.NO_KEY,
            licenseName = "Public Domain / Creative Commons",
            officialDocsUrl = "https://archive.org/services/docs/api/",
            supportsBackgroundAudio = true,
            supportsOfflineDownload = true,
            supportsSearch = true,
        ),
        ProviderDescriptor(
            id = ProviderId.LRCLIB,
            displayName = "LRCLIB Synced Lyrics",
            description = "Open-source crowdsourced synced (.lrc) and plain lyrics API with no API key required.",
            authTier = AuthTier.NO_KEY,
            licenseName = "MIT",
            officialDocsUrl = "https://lrclib.net/docs",
            supportsBackgroundAudio = false,
            supportsOfflineDownload = false,
            supportsSearch = true,
        ),
        ProviderDescriptor(
            id = ProviderId.LOCAL_MEDIASTORE,
            displayName = "Device MediaStore & SAF",
            description = "User-owned local device audio files and folder trees with gapless Media3 playback, EQ, crossfade, and local .lrc.",
            authTier = AuthTier.AUTHORIZED_PLAYBACK_ONLY,
            licenseName = "User-Owned Media",
            officialDocsUrl = "https://developer.android.com/training/data-storage/shared/media",
            supportsBackgroundAudio = true,
            supportsOfflineDownload = false,
            supportsSearch = true,
        ),
    )

    fun descriptorFor(id: ProviderId): ProviderDescriptor =
        providers.first { it.id == id }

    fun canPlayInMedia3Background(kind: MediaSourceKind): Boolean =
        kind.supportsBackgroundAudio

    fun canDownloadOffline(
        kind: MediaSourceKind,
        isCreatorDownloadable: Boolean,
        licenseUrl: String?,
    ): Boolean = when (kind) {
        MediaSourceKind.LOCAL_FILE -> false
        MediaSourceKind.YOUTUBE_VIDEO -> false
        MediaSourceKind.ITUNES_PREVIEW -> false
        MediaSourceKind.AUDIUS_STREAM -> isCreatorDownloadable
        MediaSourceKind.INTERNET_ARCHIVE_CC -> {
            val normalized = licenseUrl.orEmpty().lowercase()
            normalized.contains("creativecommons.org") || normalized.contains("publicdomain")
        }
    }
}
