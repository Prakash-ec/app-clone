package com.wavechord.core.auth

import android.content.Context
import com.wavechord.core.model.AccountSession
import com.wavechord.core.model.AccountTransition
import com.wavechord.core.model.AccountTransitionRules
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class AuthVaultSnapshot(
    val sessions: List<AccountSession> = emptyList(),
    val activeSessionId: String? = null,
    val pendingTransition: AccountTransition? = null,
    val customYouTubeApiKey: String? = null,
    val customOAuthClientId: String? = null,
)

data class VaultSecurityDiagnostics(
    val usingAndroidKeystore: Boolean,
    val recoveredFromCorruptedVault: Boolean = false,
)

/**
 * Encrypted persistent vault storing multi-account sessions, crash-safe switch journal,
 * and optional user-supplied credentials. Uses atomic temp-file replacement and is excluded
 * from cloud backups via backup_rules.xml & data_extraction_rules.xml.
 */
class EncryptedSessionStore(
    context: Context,
    private val cipher: SecretCipher? = null,
    deferLoad: Boolean = false,
) {
    private val appContext = context.applicationContext
    private val resolvedCipher: SecretCipher by lazy { cipher ?: buildBestCipher(appContext) }
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val vaultDir = File(appContext.filesDir, "vault").apply { mkdirs() }
    private val vaultFile = File(vaultDir, "wavechord_auth.enc")
    private val tempFile = File(vaultDir, "wavechord_auth.enc.tmp")

    private var recoveredCorruption = false
    private var initializedFromDisk = false
    private val lock = Any()

    private val _state = MutableStateFlow(
        if (deferLoad) AuthVaultSnapshot() else loadInitial().also { initializedFromDisk = true },
    )
    val state: StateFlow<AuthVaultSnapshot> = _state.asStateFlow()

    val diagnostics: VaultSecurityDiagnostics
        get() = VaultSecurityDiagnostics(
            usingAndroidKeystore = resolvedCipher.isHardwareKeystoreBacked,
            recoveredFromCorruptedVault = recoveredCorruption,
        )

    fun ensureLoadedFromDisk() {
        synchronized(lock) {
            if (!initializedFromDisk) {
                val loaded = loadInitial()
                initializedFromDisk = true
                _state.value = loaded
            }
        }
    }

    fun current(): AuthVaultSnapshot = _state.value

    fun activeSession(): AccountSession? {
        val snapshot = _state.value
        val activeId = snapshot.activeSessionId ?: return null
        return snapshot.sessions.firstOrNull { it.sessionId == activeId }
    }

    fun upsertAndActivate(session: AccountSession) {
        update { cur ->
            val updatedList = cur.sessions.filterNot { it.sessionId == session.sessionId } + session
            cur.copy(
                sessions = updatedList,
                activeSessionId = session.sessionId,
                pendingTransition = null,
            )
        }
    }

    fun switchAccountWithJournal(targetSessionId: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        return synchronized(lock) {
            val cur = _state.value
            if (cur.sessions.none { it.sessionId == targetSessionId }) return@synchronized false
            val journal = AccountTransition(
                fromSessionId = cur.activeSessionId,
                toSessionId = targetSessionId,
                startedAtMs = nowMs,
            )
            // Phase 1: write crash-recovery journal before switching active account
            persistLocked(cur.copy(pendingTransition = journal))
            // Phase 2: switch active account and clear journal
            persistLocked(
                _state.value.copy(
                    activeSessionId = targetSessionId,
                    pendingTransition = null,
                ),
            )
            true
        }
    }

    fun recoverPendingTransitionOnStartup() {
        synchronized(lock) {
            val cur = _state.value
            val pending = cur.pendingTransition ?: return
            val availableIds = cur.sessions.map { it.sessionId }.toSet()
            when {
                AccountTransitionRules.shouldClear(pending, cur.activeSessionId) -> {
                    persistLocked(cur.copy(pendingTransition = null))
                }
                AccountTransitionRules.isRecoverable(pending, availableIds) -> {
                    persistLocked(cur.copy(activeSessionId = pending.toSessionId, pendingTransition = null))
                }
                else -> {
                    val rollback = AccountTransitionRules.rollbackTarget(pending, availableIds)
                        ?.takeIf { it in availableIds }
                        ?: cur.sessions.firstOrNull()?.sessionId
                    persistLocked(cur.copy(activeSessionId = rollback, pendingTransition = null))
                }
            }
        }
    }

    fun removeSession(sessionId: String) {
        update { cur ->
            val remaining = cur.sessions.filterNot { it.sessionId == sessionId }
            val nextActive = when {
                cur.activeSessionId != sessionId -> cur.activeSessionId
                else -> remaining.firstOrNull()?.sessionId
            }
            cur.copy(
                sessions = remaining,
                activeSessionId = nextActive,
                pendingTransition = null,
            )
        }
    }

    fun logoutAll() {
        update { cur ->
            cur.copy(
                sessions = emptyList(),
                activeSessionId = null,
                pendingTransition = null,
            )
        }
    }

    fun setCustomYouTubeApiKey(apiKey: String?) {
        update { cur -> cur.copy(customYouTubeApiKey = apiKey?.trim()?.takeIf { it.isNotEmpty() }) }
    }

    fun setCustomOAuthClientId(clientId: String?) {
        update { cur -> cur.copy(customOAuthClientId = clientId?.trim()?.takeIf { it.isNotEmpty() }) }
    }

    private fun update(transform: (AuthVaultSnapshot) -> AuthVaultSnapshot) {
        synchronized(lock) {
            val next = transform(_state.value)
            persistLocked(next)
        }
    }

    private fun loadInitial(): AuthVaultSnapshot {
        if (!vaultFile.exists()) return AuthVaultSnapshot()
        return try {
            val bytes = vaultFile.readBytes()
            val decrypted = resolvedCipher.decrypt(bytes).decodeToString()
            json.decodeFromString<AuthVaultSnapshot>(decrypted)
        } catch (_: Throwable) {
            recoveredCorruption = true
            runCatching { vaultFile.delete() }
            AuthVaultSnapshot()
        }
    }

    private fun persistLocked(snapshot: AuthVaultSnapshot) {
        val raw = json.encodeToString(snapshot).encodeToByteArray()
        val encrypted = resolvedCipher.encrypt(raw)
        tempFile.writeBytes(encrypted)
        if (vaultFile.exists()) vaultFile.delete()
        if (!tempFile.renameTo(vaultFile)) {
            vaultFile.writeBytes(encrypted)
            tempFile.delete()
        }
        _state.value = snapshot
    }

    companion object {
        private fun buildBestCipher(context: Context): SecretCipher {
            val ks = AndroidKeystoreCipher()
            return if (ks.isHardwareKeystoreBacked) {
                ks
            } else {
                // Only reached on Robolectric or devices without AndroidKeyStore support
                val deviceFile = File(context.noBackupFilesDir, "wc_fallback.key")
                val key = if (deviceFile.exists() && deviceFile.length() == 32L) {
                    deviceFile.readBytes()
                } else {
                    ByteArray(32).also {
                        java.security.SecureRandom().nextBytes(it)
                        deviceFile.writeBytes(it)
                    }
                }
                SoftwareAesGcmCipher(key)
            }
        }
    }
}
