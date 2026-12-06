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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.wavechord.app.data.ConnectionDiagnosticsSnapshot
import com.wavechord.app.ui.components.AuthTierPill
import com.wavechord.app.ui.components.formatCompactCount
import com.wavechord.app.ui.theme.WaveChordPalette
import com.wavechord.core.auth.AuthVaultSnapshot
import com.wavechord.core.auth.VaultSecurityDiagnostics
import com.wavechord.core.model.AppSettingsState
import com.wavechord.core.model.AuthTier
import com.wavechord.core.model.ProviderId
import com.wavechord.core.model.SourceCapabilityMatrix
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    settings: AppSettingsState,
    authVault: AuthVaultSnapshot,
    vaultDiagnostics: VaultSecurityDiagnostics,
    cacheUsageBytes: Long,
    onOpenAuthSheet: () -> Unit,
    onSaveCustomOAuthClientId: (oauthClientId: String?) -> Unit,
    onToggleProvider: (ProviderId, Boolean) -> Unit,
    onCrossfadeChanged: (Int) -> Unit,
    onOpenEqualizer: () -> Unit,
    onClearCache: () -> Unit,
    onWifiOnlyChanged: (Boolean) -> Unit,
    onFilterNonMusicChanged: (Boolean) -> Unit,
    onDynamicPaletteChanged: (Boolean) -> Unit,
    contentPadding: PaddingValues,
    isGoogleSignInConfigured: Boolean = false,
    isYouTubeOAuthConfigured: Boolean = false,
    connectionDiagnostics: ConnectionDiagnosticsSnapshot? = null,
    isTestingConnection: Boolean = false,
    onTestConnection: () -> Unit = {},
) {
    var oauthClientInput by remember(authVault.customOAuthClientId) {
        mutableStateOf(authVault.customOAuthClientId.orEmpty())
    }

    val activeSession = authVault.sessions.firstOrNull { it.sessionId == authVault.activeSessionId }
    val ytOAuthConnected = activeSession?.hasYouTubeOAuth == true
    val ytDataApiAvailable = (connectionDiagnostics?.youtubeDataApiAvailable == true) || ytOAuthConnected
    val backendOnline = connectionDiagnostics?.backendOnline == true

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(WaveChordPalette.ObsidianCanvas),
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding() + 12.dp,
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
            start = 16.dp,
            end = 16.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text("Settings", style = MaterialTheme.typography.headlineLarge)
        }

        // Authentication card
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = WaveChordPalette.SlateElevated,
                border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Security, null, tint = WaveChordPalette.ResonanceCyan)
                            Text("Google & YouTube Account", style = MaterialTheme.typography.titleMedium)
                        }
                        AuthTierPill(AuthTier.OAUTH_OPTIONAL)
                    }
                    Text(
                        text = if (activeSession != null) {
                            "Signed in as ${activeSession.displayName} (${activeSession.email})" +
                                if (activeSession.hasYouTubeOAuth) " • YouTube OAuth active" else " • Identity only"
                        } else {
                            "Not signed in. All local playback & open-provider discovery works without signing in."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = WaveChordPalette.InkMuted,
                    )
                    Text(
                        text = "Token Encryption: " + if (vaultDiagnostics.usingAndroidKeystore) {
                            "Android Keystore Hardware AES-256-GCM"
                        } else {
                            "AES-256-GCM Local Vault"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = WaveChordPalette.EmeraldOpen,
                    )
                    Button(onClick = onOpenAuthSheet) {
                        Icon(Icons.Rounded.AccountCircle, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Manage Accounts & Sign-In")
                    }
                }
            }
        }

        // Optional Provider Credentials & Automated Configuration Status
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = WaveChordPalette.SlateElevated,
                border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Key, null, tint = WaveChordPalette.StudioAmber)
                            Text("Optional Provider Credentials", style = MaterialTheme.typography.titleMedium)
                        }
                        AuthTierPill(AuthTier.PROVIDER_API_KEY_OPTIONAL)
                    }
                    Text(
                        text = "Google Sign-In uses the configured Web OAuth Client ID automatically, YouTube OAuth uses the configured Android OAuth Client via AppAuth PKCE, and global YouTube Data API search uses the server-side Render backend key. You never need to paste a shared YouTube API key into the app.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = WaveChordPalette.InkMuted,
                    )

                    ConfigStatusRow(
                        label = "Google Sign-In",
                        status = if (isGoogleSignInConfigured) "Configured" else "Not configured",
                        positive = isGoogleSignInConfigured,
                        detail = if (isGoogleSignInConfigured) {
                            "Uses configured Web OAuth Client ID via Android Credential Manager."
                        } else {
                            "Missing GOOGLE_SERVER_CLIENT_ID in local.properties (required for Credential Manager)."
                        },
                    )
                    ConfigStatusRow(
                        label = "YouTube OAuth",
                        status = if (ytOAuthConnected) "Connected" else "Not connected",
                        positive = ytOAuthConnected,
                        detail = when {
                            ytOAuthConnected -> "Connected as ${activeSession?.youtubeChannelTitle ?: "YouTube channel"} (AppAuth PKCE, youtube.readonly)."
                            isYouTubeOAuthConfigured || oauthClientInput.isNotBlank() ->
                                "Android OAuth client is configured. Connect your account from the Account tab to access your channel and personalized OAuth search."
                            else -> "Missing GOOGLE_OAUTH_ANDROID_CLIENT_ID in local.properties (or set an optional custom override below)."
                        },
                    )
                    ConfigStatusRow(
                        label = "YouTube Data API",
                        status = if (ytDataApiAvailable) "Available" else "Unavailable",
                        positive = ytDataApiAvailable,
                        detail = when {
                            connectionDiagnostics?.youtubeDataApiAvailable == true ->
                                "Available via server-side API key on https://wavechord-backend.onrender.com (no secrets in APK)."
                            ytOAuthConnected ->
                                "Available via your connected YouTube OAuth token."
                            else -> "Set YOUTUBE_DATA_API_KEY in Render environment variables for unauthenticated global search, or connect YouTube OAuth. Public RSS, oEmbed, Audius & local audio work without it."
                        },
                    )
                    ConfigStatusRow(
                        label = "Backend",
                        status = if (isTestingConnection && connectionDiagnostics == null) {
                            "Testing..."
                        } else if (backendOnline) {
                            "Online"
                        } else {
                            "Offline"
                        },
                        positive = backendOnline,
                        detail = when {
                            connectionDiagnostics == null ->
                                "Tap Test Connection to verify https://wavechord-backend.onrender.com and public discovery providers."
                            connectionDiagnostics.backendOnline ->
                                "https://wavechord-backend.onrender.com • ${connectionDiagnostics.backendLatencyMs}ms • YouTube RSS: ${if (connectionDiagnostics.rssReachable) "OK" else "Slow"} • Audius: ${if (connectionDiagnostics.audiusReachable) "OK" else "Slow"}"
                            else -> "https://wavechord-backend.onrender.com unreachable (${connectionDiagnostics.backendMessage}). Direct YouTube RSS, oEmbed, Audius & local playback still run."
                        },
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilledTonalButton(
                            onClick = onTestConnection,
                            enabled = !isTestingConnection,
                        ) {
                            if (isTestingConnection) {
                                CircularProgressIndicator(
                                    color = WaveChordPalette.ResonanceCyan,
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(if (isTestingConnection) "Testing..." else "Test Connection")
                        }
                    }

                    OutlinedTextField(
                        value = oauthClientInput,
                        onValueChange = { oauthClientInput = it },
                        label = { Text("Optional Custom Android OAuth Client ID Override") },
                        placeholder = { Text("Leave blank to use configured Android OAuth Client") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { onSaveCustomOAuthClientId(oauthClientInput) }) {
                            Icon(Icons.Rounded.Lock, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save Encrypted")
                        }
                        OutlinedButton(
                            onClick = {
                                oauthClientInput = ""
                                onSaveCustomOAuthClientId(null)
                            },
                        ) { Text("Reset Override") }
                    }
                }
            }
        }

        // Playback & Cache
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = WaveChordPalette.SlateElevated,
                border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Audio Engine, DSP & Cache", style = MaterialTheme.typography.titleMedium)

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Crossfade Duration", style = MaterialTheme.typography.bodyLarge)
                        Text("${settings.crossfadeSeconds}s", color = WaveChordPalette.ResonanceCyan, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = settings.crossfadeSeconds.toFloat(),
                        onValueChange = { onCrossfadeChanged(it.roundToInt()) },
                        valueRange = 0f..12f,
                        steps = 11,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("5-Band Equalizer & Presets", style = MaterialTheme.typography.bodyLarge)
                        FilledTonalButton(onClick = onOpenEqualizer) {
                            Icon(Icons.Rounded.Equalizer, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Open EQ")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Dynamic Album Palette", style = MaterialTheme.typography.bodyLarge)
                            Text("Tint Now Playing using artwork colors", style = MaterialTheme.typography.bodyMedium, color = WaveChordPalette.InkMuted)
                        }
                        Switch(checked = settings.useDynamicAlbumPalette, onCheckedChange = onDynamicPaletteChanged)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Wi-Fi Only Offline Downloads", style = MaterialTheme.typography.bodyLarge)
                            Text("Applies strictly to authorized open audio", style = MaterialTheme.typography.bodyMedium, color = WaveChordPalette.InkMuted)
                        }
                        Switch(checked = settings.wifiOnlyDownloads, onCheckedChange = onWifiOnlyChanged)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Filter Non-Music Audio", style = MaterialTheme.typography.bodyLarge)
                            Text("Exclude ringtones, alarms & short clips", style = MaterialTheme.typography.bodyMedium, color = WaveChordPalette.InkMuted)
                        }
                        Switch(checked = settings.filterNonMusicAudio, onCheckedChange = onFilterNonMusicChanged)
                    }

                    val mbUsed = String.format(Locale.US, "%.1f MB", cacheUsageBytes / (1024.0 * 1024.0))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Authorized Audio Cache", style = MaterialTheme.typography.bodyLarge)
                            Text("Used: $mbUsed (excludes YouTube & previews)", style = MaterialTheme.typography.bodyMedium, color = WaveChordPalette.InkMuted)
                        }
                        OutlinedButton(onClick = onClearCache) {
                            Icon(Icons.Rounded.CleaningServices, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Clear")
                        }
                    }
                }
            }
        }

        // Capability Matrix & Independent Providers
        item {
            Text("Capability Matrix & Providers", style = MaterialTheme.typography.headlineSmall)
        }
        items(SourceCapabilityMatrix.providers, key = { it.id.name }) { provider ->
            val enabled = provider.id in settings.enabledProviders
            Surface(
                shape = RoundedCornerShape(14.dp),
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
                            Text(provider.displayName, style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(4.dp))
                            AuthTierPill(provider.authTier)
                        }
                        Switch(
                            checked = enabled,
                            onCheckedChange = { onToggleProvider(provider.id, it) },
                        )
                    }
                    Text(provider.description, style = MaterialTheme.typography.bodyMedium, color = WaveChordPalette.InkMuted)
                    Text(
                        text = "License / Terms: ${provider.licenseName} • Background Audio: ${if (provider.supportsBackgroundAudio) "Yes" else "No"} • Offline: ${if (provider.supportsOfflineDownload) "Yes" else "No"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = WaveChordPalette.ResonanceCyan,
                    )
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = WaveChordPalette.SlateElevated,
                border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Clean-Room Open-Source Licenses", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Built from scratch using Apache-2.0 / MIT permissive dependencies only: Jetpack Compose & Material 3, Jetpack Media3, Room, WorkManager, AndroidX Credentials, AppAuth-Android (Apache-2.0), WebKit, Palette, Coil 3 (Apache-2.0), Haze (Apache-2.0), OkHttp (Apache-2.0), Kotlinx Serialization/Coroutines (Apache-2.0). Zero GPL/AGPL dependencies, zero BotGuard or ad-stripping.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = WaveChordPalette.InkMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun ConfigStatusRow(
    label: String,
    status: String,
    positive: Boolean,
    detail: String,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = WaveChordPalette.GlassSurface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = WaveChordPalette.InkPrimary,
                )
                Text(
                    text = status,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (positive) WaveChordPalette.EmeraldOpen else WaveChordPalette.StudioAmber,
                )
            }
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = WaveChordPalette.InkMuted,
            )
        }
    }
}

@Composable
fun AccountScreen(
    authVault: AuthVaultSnapshot,
    authBanner: String?,
    isAuthLoading: Boolean,
    vaultDiagnostics: VaultSecurityDiagnostics,
    onSignInWithGoogle: () -> Unit,
    onConnectYouTubeOAuth: () -> Unit,
    onRefreshYouTubeProfile: () -> Unit,
    onSwitchAccount: (String) -> Unit,
    onLogoutAccount: (String) -> Unit,
    onLogoutAll: () -> Unit,
    onDismissBanner: () -> Unit,
    onOpenSettings: () -> Unit,
    contentPadding: PaddingValues,
    isGoogleSignInConfigured: Boolean = true,
    isYouTubeOAuthConfigured: Boolean = true,
) {
    val activeSession = authVault.sessions.firstOrNull { it.sessionId == authVault.activeSessionId }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WaveChordPalette.ObsidianCanvas)
            .verticalScroll(rememberScrollState())
            .padding(
                top = contentPadding.calculateTopPadding() + 12.dp,
                bottom = contentPadding.calculateBottomPadding() + 28.dp,
                start = 16.dp,
                end = 16.dp,
            ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Account", style = MaterialTheme.typography.headlineLarge)
            FilledTonalButton(onClick = onOpenSettings) {
                Icon(Icons.Rounded.Settings, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Settings")
            }
        }

        if (isAuthLoading) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(
                    color = WaveChordPalette.ResonanceCyan,
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                )
                Text("Verifying account & permissions...", style = MaterialTheme.typography.bodyMedium)
            }
        }

        if (!authBanner.isNullOrBlank()) {
            Surface(
                color = WaveChordPalette.GlassSurface,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, WaveChordPalette.ResonanceCyan.copy(alpha = 0.5f)),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(authBanner, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = onDismissBanner) { Text("OK") }
                }
            }
        }

        // Google & YouTube Identity Card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = WaveChordPalette.SlateElevated,
            border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val avatar = activeSession?.youtubeChannelAvatarUrl ?: activeSession?.avatarUrl
                    if (!avatar.isNullOrBlank()) {
                        AsyncImage(
                            model = avatar,
                            contentDescription = activeSession?.displayName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(48.dp).clip(CircleShape),
                        )
                    } else {
                        Icon(
                            Icons.Rounded.AccountCircle,
                            contentDescription = null,
                            tint = if (activeSession != null) WaveChordPalette.ResonanceCyan else WaveChordPalette.InkMuted,
                            modifier = Modifier.size(48.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = activeSession?.displayName ?: "Not signed in",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = activeSession?.email ?: "Sign in with Google or connect YouTube OAuth (optional)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = WaveChordPalette.InkMuted,
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AuthTierPill(if (activeSession?.hasYouTubeOAuth == true) AuthTier.OAUTH_OPTIONAL else AuthTier.NO_KEY)
                    if (activeSession?.hasYouTubeOAuth == true) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = WaveChordPalette.YouTubeRed.copy(alpha = 0.14f),
                        ) {
                            Text(
                                text = "youtube.readonly Authorized",
                                style = MaterialTheme.typography.labelSmall,
                                color = WaveChordPalette.YouTubeRed,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }

                if (activeSession?.hasYouTubeOAuth == true) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = WaveChordPalette.GlassSurface,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.SmartDisplay, null, tint = WaveChordPalette.YouTubeRed)
                                Column {
                                    Text(
                                        text = activeSession.youtubeChannelTitle ?: "YouTube Account Connected",
                                        style = MaterialTheme.typography.titleMedium,
                                    )
                                    val meta = buildList {
                                        activeSession.youtubeChannelHandle?.let(::add)
                                        activeSession.youtubeSubscriberCount?.let {
                                            add("${formatCompactCount(it)} subscribers")
                                        }
                                    }.joinToString(" • ")
                                    if (meta.isNotEmpty()) {
                                        Text(meta, style = MaterialTheme.typography.labelSmall, color = WaveChordPalette.InkMuted)
                                    }
                                }
                            }
                            IconButton(onClick = onRefreshYouTubeProfile) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh YouTube channel")
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onSignInWithGoogle,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.PersonAdd, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Google Sign-In")
                    }
                    FilledTonalButton(
                        onClick = onConnectYouTubeOAuth,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Key, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (activeSession?.hasYouTubeOAuth == true) "Reconnect YT" else "YouTube OAuth")
                    }
                }
                Text(
                    text = "Google Sign-In: ${if (isGoogleSignInConfigured) "Configured" else "Not configured"} • " +
                        "YouTube OAuth: ${if (activeSession?.hasYouTubeOAuth == true) "Connected" else if (isYouTubeOAuthConfigured) "Ready (Not connected)" else "Not configured"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = WaveChordPalette.InkMuted,
                )
            }
        }

        // Permissions & Security Transparency
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = WaveChordPalette.SlateElevated,
            border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Permissions & Token Security", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "• Google Sign-In uses Android Credential Manager (openid, email, profile) and never grants YouTube access automatically.\n" +
                        "• YouTube access requests only the read-only scope (https://www.googleapis.com/auth/youtube.readonly) via AppAuth OAuth 2.0 PKCE when you choose it.\n" +
                        "• Encryption: ${if (vaultDiagnostics.usingAndroidKeystore) "Android Keystore Hardware AES-256-GCM" else "AES-256-GCM Local Vault"} (excluded from Auto Backup).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = WaveChordPalette.InkMuted,
                )
            }
        }

        if (authVault.sessions.isNotEmpty()) {
            Text("Saved Accounts (${authVault.sessions.size})", style = MaterialTheme.typography.titleMedium)
            authVault.sessions.forEach { session ->
                val isActive = session.sessionId == authVault.activeSessionId
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { if (!isActive) onSwitchAccount(session.sessionId) },
                    color = if (isActive) WaveChordPalette.GlassSurface else WaveChordPalette.SlateElevated,
                    border = BorderStroke(
                        1.dp,
                        if (isActive) WaveChordPalette.ResonanceCyan else WaveChordPalette.HairlineBorder,
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (isActive) Icons.Rounded.CheckCircle else Icons.Rounded.SwapHoriz,
                            contentDescription = null,
                            tint = if (isActive) WaveChordPalette.ResonanceCyan else WaveChordPalette.InkMuted,
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(session.displayName, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "${session.email} • ${session.authMethod.name}" +
                                    if (session.hasYouTubeOAuth) " • YouTube ReadOnly" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = WaveChordPalette.InkMuted,
                            )
                        }
                        IconButton(onClick = { onLogoutAccount(session.sessionId) }) {
                            Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = "Sign out account")
                        }
                    }
                }
            }
            OutlinedButton(
                onClick = onLogoutAll,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Sign Out All Accounts")
            }
        }
    }
}

@Composable
fun AuthAccountSheet(
    authVault: AuthVaultSnapshot,
    authBanner: String?,
    vaultDiagnostics: VaultSecurityDiagnostics,
    onSignInWithGoogle: () -> Unit,
    onConnectYouTubeOAuth: () -> Unit,
    onSwitchAccount: (String) -> Unit,
    onLogoutAccount: (String) -> Unit,
    onLogoutAll: () -> Unit,
    onDismissBanner: () -> Unit,
    onClose: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Accounts & Authentication", style = MaterialTheme.typography.headlineSmall)
            TextButton(onClick = onClose) { Text("Done") }
        }

        Text(
            text = "WaveChord uses official Android Credential Manager for Google Sign-In and AppAuth OAuth 2.0 PKCE via Chrome Custom Tabs for optional YouTube connection. Passwords are never collected or stored.",
            style = MaterialTheme.typography.bodyMedium,
            color = WaveChordPalette.InkMuted,
        )

        if (!authBanner.isNullOrBlank()) {
            Surface(
                color = WaveChordPalette.GlassSurface,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, WaveChordPalette.ResonanceCyan.copy(alpha = 0.5f)),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(authBanner, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = onDismissBanner) { Text("OK") }
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onSignInWithGoogle,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Rounded.PersonAdd, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Google Sign-In")
            }
            FilledTonalButton(
                onClick = onConnectYouTubeOAuth,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Rounded.Key, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("YouTube OAuth")
            }
        }

        if (authVault.sessions.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = WaveChordPalette.SlateElevated,
                border = BorderStroke(1.dp, WaveChordPalette.HairlineBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "No accounts connected yet. You can still use full local music playback, RSS feeds, oEmbed, Audius, MusicBrainz, Internet Archive, and LRCLIB without signing in.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = WaveChordPalette.InkMuted,
                    modifier = Modifier.padding(14.dp),
                )
            }
        } else {
            Text("Saved Sessions (${authVault.sessions.size})", style = MaterialTheme.typography.titleMedium)
            authVault.sessions.forEach { session ->
                val isActive = session.sessionId == authVault.activeSessionId
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { if (!isActive) onSwitchAccount(session.sessionId) },
                    color = if (isActive) WaveChordPalette.GlassSurface else WaveChordPalette.SlateElevated,
                    border = BorderStroke(
                        1.dp,
                        if (isActive) WaveChordPalette.ResonanceCyan else WaveChordPalette.HairlineBorder,
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (isActive) Icons.Rounded.CheckCircle else Icons.Rounded.SwapHoriz,
                            contentDescription = null,
                            tint = if (isActive) WaveChordPalette.ResonanceCyan else WaveChordPalette.InkMuted,
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(session.displayName, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "${session.email} • ${session.authMethod.name}" +
                                    if (session.hasYouTubeOAuth) " • YouTube ReadOnly" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = WaveChordPalette.InkMuted,
                            )
                        }
                        IconButton(onClick = { onLogoutAccount(session.sessionId) }) {
                            Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = "Sign out account")
                        }
                    }
                }
            }
            OutlinedButton(
                onClick = onLogoutAll,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Sign Out All Accounts")
            }
        }

        Text(
            text = "Keystore backed: ${vaultDiagnostics.usingAndroidKeystore} • Auto-backup excluded",
            style = MaterialTheme.typography.labelSmall,
            color = WaveChordPalette.InkMuted,
        )
    }
}
