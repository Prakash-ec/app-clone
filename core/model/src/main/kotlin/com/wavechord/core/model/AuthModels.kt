package com.wavechord.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class AuthMethod {
    CREDENTIAL_MANAGER,
    OAUTH_PKCE,
}

@Serializable
data class AccountSession(
    val sessionId: String,
    val email: String,
    val displayName: String,
    val avatarUrl: String? = null,
    val idToken: String? = null,
    val accessToken: String? = null,
    val refreshToken: String? = null,
    val oauthExpiresAtMs: Long = 0L,
    val scopes: List<String> = emptyList(),
    val authMethod: AuthMethod,
    val youtubeChannelId: String? = null,
    val youtubeChannelTitle: String? = null,
    val youtubeChannelHandle: String? = null,
    val youtubeChannelAvatarUrl: String? = null,
    val youtubeSubscriberCount: Long? = null,
) {
    val hasYouTubeOAuth: Boolean
        get() = !accessToken.isNullOrBlank() &&
            scopes.any { it.contains("youtube", ignoreCase = true) }

    fun isTokenExpired(nowMs: Long, leewayMs: Long = 60_000L): Boolean =
        oauthExpiresAtMs <= 0L || (nowMs + leewayMs) >= oauthExpiresAtMs
}

/**
 * Persisted in encrypted storage so process death during an account switch
 * can be completed or rolled back deterministically on next launch.
 */
@Serializable
data class AccountTransition(
    val fromSessionId: String?,
    val toSessionId: String,
    val startedAtMs: Long,
)

object AccountTransitionRules {
    fun isComplete(transition: AccountTransition?, activeSessionId: String?): Boolean =
        transition == null || (transition.toSessionId == activeSessionId && transition.toSessionId.isNotBlank())

    fun shouldClear(transition: AccountTransition?, activeSessionId: String?): Boolean =
        transition != null && transition.toSessionId == activeSessionId

    fun isRecoverable(transition: AccountTransition?, availableSessionIds: Set<String>): Boolean =
        transition != null && transition.toSessionId in availableSessionIds

    fun rollbackTarget(transition: AccountTransition?, availableSessionIds: Set<String>): String? =
        if (transition != null && transition.toSessionId !in availableSessionIds) transition.fromSessionId else null
}

sealed interface AuthResult {
    data class Success(val session: AccountSession) : AuthResult
    data class NeedsConfiguration(val message: String) : AuthResult
    data object Cancelled : AuthResult
    data class Failure(val userMessage: String, val technicalDetails: String? = null) : AuthResult
}
