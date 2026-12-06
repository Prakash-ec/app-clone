package com.wavechord.core.auth

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.wavechord.core.model.AccountSession
import com.wavechord.core.model.AuthMethod
import com.wavechord.core.model.AuthResult
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.ResponseTypeValues
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import kotlin.coroutines.resume

/**
 * Official Google Sign-In (Android Credential Manager) & YouTube OAuth 2.0 PKCE (AppAuth)
 * session manager. Never collects passwords or uses cookie-scraping WebViews.
 */
class GoogleAuthManager(
    private val context: Context,
    private val sessionStore: EncryptedSessionStore,
    private val httpClient: OkHttpClient = OkHttpClient(),
    private val defaultServerClientId: String = "",
    private val defaultOAuthAndroidClientId: String = "",
    private val tokenEndpointUrl: String = GOOGLE_TOKEN_ENDPOINT,
    private val youtubeChannelsUrl: String = GOOGLE_YOUTUBE_CHANNELS_ENDPOINT,
) {
    private val credentialManager by lazy { CredentialManager.create(context) }

    fun effectiveOAuthClientId(): String? =
        sessionStore.current().customOAuthClientId?.takeIf { it.isNotBlank() }
            ?: defaultOAuthAndroidClientId.takeIf { it.isNotBlank() }

    fun effectiveServerClientId(): String? =
        defaultServerClientId.takeIf { it.isNotBlank() }

    fun isGoogleSignInConfigured(): Boolean = !effectiveServerClientId().isNullOrBlank()

    fun isYouTubeOAuthConfigured(): Boolean = !effectiveOAuthClientId().isNullOrBlank()

    /**
     * Sign in with Google via official Android Credential Manager (`GetGoogleIdOption`).
     * Requires an Activity context and a Google Cloud OAuth Web Client ID configured as
     * serverClientId in `local.properties` (`GOOGLE_SERVER_CLIENT_ID`).
     */
    suspend fun signInWithCredentialManager(activity: Activity): AuthResult {
        val serverClientId = effectiveServerClientId()
            ?: return AuthResult.NeedsConfiguration(
                "Google Sign-In is not configured. Set GOOGLE_SERVER_CLIENT_ID (Web OAuth Client ID) in local.properties and rebuild.",
            )

        return try {
            val googleIdOption = GetGoogleIdOption.Builder()
                .setFilterByAuthorizedAccounts(false)
                .setServerClientId(serverClientId)
                .setAutoSelectEnabled(false)
                .build()

            val request = GetCredentialRequest.Builder()
                .addCredentialOption(googleIdOption)
                .build()

            val result = credentialManager.getCredential(
                request = request,
                context = activity,
            )
            val credential = result.credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val googleId = GoogleIdTokenCredential.createFrom(credential.data)
                val email = googleId.id
                val existing = sessionStore.current().sessions.firstOrNull {
                    it.email.equals(email, ignoreCase = true)
                }
                val session = AccountSession(
                    sessionId = sha256(email.lowercase()),
                    email = email,
                    displayName = googleId.displayName ?: email.substringBefore('@'),
                    avatarUrl = googleId.profilePictureUri?.toString(),
                    idToken = googleId.idToken,
                    accessToken = existing?.accessToken,
                    refreshToken = existing?.refreshToken,
                    oauthExpiresAtMs = existing?.oauthExpiresAtMs ?: 0L,
                    scopes = existing?.scopes ?: listOf("openid", "email", "profile"),
                    authMethod = AuthMethod.CREDENTIAL_MANAGER,
                )
                sessionStore.upsertAndActivate(session)
                AuthResult.Success(session)
            } else {
                AuthResult.Failure("Unsupported credential type returned by system provider.")
            }
        } catch (_: GetCredentialCancellationException) {
            AuthResult.Cancelled
        } catch (e: NoCredentialException) {
            AuthResult.Failure(
                userMessage = "No Google account credential is available on this device or emulator.",
                technicalDetails = e.message,
            )
        } catch (e: Exception) {
            AuthResult.Failure(
                userMessage = "Google Sign-In could not be completed.",
                technicalDetails = e.message,
            )
        }
    }

    /**
     * Builds an official RFC 8252 AppAuth OAuth 2.0 PKCE Intent using Chrome Custom Tabs
     * for connecting optional YouTube account access (`youtube.readonly`).
     */
    fun buildYouTubeOAuthIntent(
        redirectUri: Uri = Uri.parse("${context.packageName}:/oauth2redirect"),
    ): Result<Intent> {
        val clientId = effectiveOAuthClientId()
            ?: return Result.failure(
                IllegalStateException(
                    "YouTube OAuth is not configured. Set GOOGLE_OAUTH_ANDROID_CLIENT_ID in local.properties (or add a custom Android OAuth Client ID in Settings).",
                ),
            )

        val serviceConfig = AuthorizationServiceConfiguration(
            Uri.parse(GOOGLE_AUTH_ENDPOINT),
            Uri.parse(tokenEndpointUrl),
        )
        val authRequest = AuthorizationRequest.Builder(
            serviceConfig,
            clientId,
            ResponseTypeValues.CODE,
            redirectUri,
        )
            .setScopes("openid", "email", "profile", YOUTUBE_READONLY_SCOPE)
            .build()

        val authService = AuthorizationService(context)
        val intent = authService.getAuthorizationRequestIntent(authRequest)
        authService.dispose()
        return Result.success(intent)
    }

    /**
     * Exchanges the OAuth 2.0 PKCE authorization response for access/refresh tokens
     * and persists the encrypted session into [EncryptedSessionStore].
     */
    suspend fun handleOAuthActivityResult(data: Intent?): AuthResult {
        if (data == null) return AuthResult.Cancelled
        val response = AuthorizationResponse.fromIntent(data)
        val ex = AuthorizationException.fromIntent(data)
        if (ex != null) {
            return if (ex.code == AuthorizationException.GeneralErrors.USER_CANCELED_AUTH_FLOW.code) {
                AuthResult.Cancelled
            } else {
                AuthResult.Failure(
                    userMessage = ex.errorDescription ?: "YouTube OAuth authorization failed.",
                    technicalDetails = "${ex.type}/${ex.code}: ${ex.error}",
                )
            }
        }
        if (response == null) {
            return AuthResult.Failure("No OAuth authorization response received.")
        }

        val authService = AuthorizationService(context)
        val tokenOutcome = suspendCancellableCoroutine<Result<net.openid.appauth.TokenResponse>> { cont ->
            authService.performTokenRequest(response.createTokenExchangeRequest()) { tokenResp, tokenEx ->
                if (tokenResp != null) {
                    cont.resume(Result.success(tokenResp))
                } else {
                    cont.resume(
                        Result.failure(
                            IllegalStateException(tokenEx?.errorDescription ?: "Token exchange failed"),
                        ),
                    )
                }
            }
        }
        authService.dispose()

        val tokenResp = tokenOutcome.getOrElse { err ->
            return AuthResult.Failure("Failed to exchange OAuth code for token.", err.message)
        }
        val accessToken = tokenResp.accessToken
            ?: return AuthResult.Failure("OAuth server returned no access token.")
        val expiresAt = tokenResp.accessTokenExpirationTime ?: (System.currentTimeMillis() + 3_500_000L)

        val userInfo = fetchGoogleUserInfo(accessToken)
        val existing = sessionStore.activeSession()
        val email = userInfo.email ?: existing?.email ?: "youtube-user@google"
        val displayName = userInfo.name ?: existing?.displayName ?: email.substringBefore('@')
        val avatar = userInfo.picture ?: existing?.avatarUrl
        val channelMeta = fetchYouTubeChannelMeta(accessToken).getOrNull()

        val session = AccountSession(
            sessionId = sha256(email.lowercase()),
            email = email,
            displayName = displayName,
            avatarUrl = avatar,
            idToken = tokenResp.idToken ?: existing?.idToken,
            accessToken = accessToken,
            refreshToken = tokenResp.refreshToken ?: existing?.refreshToken,
            oauthExpiresAtMs = expiresAt,
            scopes = listOf("openid", "email", "profile", YOUTUBE_READONLY_SCOPE),
            authMethod = AuthMethod.OAUTH_PKCE,
            youtubeChannelId = channelMeta?.channelId,
            youtubeChannelTitle = channelMeta?.title,
            youtubeChannelHandle = channelMeta?.handle,
            youtubeChannelAvatarUrl = channelMeta?.avatarUrl,
            youtubeSubscriberCount = channelMeta?.subscriberCount,
        )
        sessionStore.upsertAndActivate(session)
        return AuthResult.Success(session)
    }

    /**
     * Fetches or refreshes the authorized user's YouTube channel identity using `youtube.readonly`.
     * Clearly reports permission denied (403) or expired/revoked tokens (401).
     */
    suspend fun refreshAuthorizedYouTubeProfile(): AuthResult {
        val active = sessionStore.activeSession()
            ?: return AuthResult.Failure("Sign in with Google first to view your YouTube channel.")
        if (!active.hasYouTubeOAuth) {
            return AuthResult.NeedsConfiguration(
                "YouTube account access has not been granted yet. Tap Connect YouTube OAuth to authorize youtube.readonly.",
            )
        }
        val token = ensureValidYouTubeAccessToken()
            ?: return AuthResult.Failure(
                userMessage = "Your YouTube authorization expired. Please reconnect YouTube OAuth.",
                technicalDetails = "token_expired",
            )

        return fetchYouTubeChannelMeta(token).fold(
            onSuccess = { meta ->
                val updated = active.copy(
                    youtubeChannelId = meta.channelId,
                    youtubeChannelTitle = meta.title,
                    youtubeChannelHandle = meta.handle,
                    youtubeChannelAvatarUrl = meta.avatarUrl,
                    youtubeSubscriberCount = meta.subscriberCount,
                )
                sessionStore.upsertAndActivate(updated)
                AuthResult.Success(updated)
            },
            onFailure = { err ->
                AuthResult.Failure(
                    userMessage = err.message ?: "Unable to read YouTube channel information.",
                    technicalDetails = err.javaClass.simpleName,
                )
            },
        )
    }

    /**
     * Returns a valid OAuth access token for the active account, refreshing via the refresh token
     * if expired. Returns null if no OAuth-authorized YouTube session is connected.
     */
    suspend fun ensureValidYouTubeAccessToken(nowMs: Long = System.currentTimeMillis()): String? {
        val active = sessionStore.activeSession() ?: return null
        if (!active.hasYouTubeOAuth) return null
        if (!active.isTokenExpired(nowMs)) return active.accessToken

        val refreshToken = active.refreshToken ?: return null
        val clientId = effectiveOAuthClientId() ?: return null

        return withContext(Dispatchers.IO) {
            runCatching {
                val form = FormBody.Builder()
                    .add("client_id", clientId)
                    .add("grant_type", "refresh_token")
                    .add("refresh_token", refreshToken)
                    .build()
                val req = Request.Builder()
                    .url(tokenEndpointUrl)
                    .post(form)
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching null
                    val obj = JSONObject(resp.body?.string().orEmpty())
                    val newAccess = obj.optString("access_token").takeIf { it.isNotBlank() } ?: return@runCatching null
                    val expiresInSec = obj.optLong("expires_in", 3600L)
                    val refreshed = active.copy(
                        accessToken = newAccess,
                        oauthExpiresAtMs = nowMs + expiresInSec * 1000L,
                    )
                    sessionStore.upsertAndActivate(refreshed)
                    newAccess
                }
            }.getOrNull()
        }
    }

    fun switchAccount(sessionId: String): Boolean =
        sessionStore.switchAccountWithJournal(sessionId)

    suspend fun logoutAccount(sessionId: String) {
        val wasActive = sessionStore.activeSession()?.sessionId == sessionId
        sessionStore.removeSession(sessionId)
        if (wasActive && sessionStore.current().sessions.isEmpty()) {
            runCatching { credentialManager.clearCredentialState(ClearCredentialStateRequest()) }
        }
    }

    suspend fun logoutAll() {
        sessionStore.logoutAll()
        runCatching { credentialManager.clearCredentialState(ClearCredentialStateRequest()) }
    }

    private data class UserInfo(val email: String?, val name: String?, val picture: String?)
    private data class YouTubeChannelMeta(
        val channelId: String?,
        val title: String?,
        val handle: String?,
        val avatarUrl: String?,
        val subscriberCount: Long?,
    )

    private suspend fun fetchYouTubeChannelMeta(accessToken: String): Result<YouTubeChannelMeta> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "$youtubeChannelsUrl?part=snippet,statistics&mine=true"
                val req = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $accessToken")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.code == 401) {
                        error("YouTube authorization expired (HTTP 401). Please reconnect your YouTube account.")
                    }
                    if (resp.code == 403) {
                        error("YouTube permission was denied or the YouTube Data API v3 is not enabled for this OAuth client (HTTP 403).")
                    }
                    check(resp.isSuccessful) { "YouTube channel request failed (HTTP ${resp.code})." }
                    val obj = JSONObject(resp.body?.string().orEmpty())
                    val item = obj.optJSONArray("items")?.optJSONObject(0)
                        ?: return@runCatching YouTubeChannelMeta(
                            channelId = null,
                            title = "No YouTube channel on this Google account",
                            handle = null,
                            avatarUrl = null,
                            subscriberCount = null,
                        )
                    val snippet = item.optJSONObject("snippet") ?: JSONObject()
                    val stats = item.optJSONObject("statistics") ?: JSONObject()
                    val avatar = snippet.optJSONObject("thumbnails")
                        ?.optJSONObject("high")?.optString("url")?.takeIf { it.isNotBlank() }
                        ?: snippet.optJSONObject("thumbnails")
                            ?.optJSONObject("default")?.optString("url")?.takeIf { it.isNotBlank() }
                    YouTubeChannelMeta(
                        channelId = item.optString("id").takeIf { it.isNotBlank() },
                        title = snippet.optString("title").takeIf { it.isNotBlank() },
                        handle = snippet.optString("customUrl").takeIf { it.isNotBlank() },
                        avatarUrl = avatar,
                        subscriberCount = stats.optString("subscriberCount").toLongOrNull(),
                    )
                }
            }
        }

    private suspend fun fetchGoogleUserInfo(accessToken: String): UserInfo = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(GOOGLE_USERINFO_ENDPOINT)
                .header("Authorization", "Bearer $accessToken")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching UserInfo(null, null, null)
                val obj = JSONObject(resp.body?.string().orEmpty())
                UserInfo(
                    email = obj.optString("email").takeIf { it.isNotBlank() },
                    name = obj.optString("name").takeIf { it.isNotBlank() },
                    picture = obj.optString("picture").takeIf { it.isNotBlank() },
                )
            }
        }.getOrDefault(UserInfo(null, null, null))
    }

    companion object {
        const val YOUTUBE_READONLY_SCOPE = "https://www.googleapis.com/auth/youtube.readonly"
        const val DEFAULT_REDIRECT_URI = "com.wavechord.app:/oauth2redirect"
        private const val GOOGLE_AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
        private const val GOOGLE_TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"
        private const val GOOGLE_USERINFO_ENDPOINT = "https://openidconnect.googleapis.com/v1/userinfo"
        private const val GOOGLE_YOUTUBE_CHANNELS_ENDPOINT = "https://www.googleapis.com/youtube/v3/channels"

        fun sha256(value: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }.take(24)
        }
    }
}
