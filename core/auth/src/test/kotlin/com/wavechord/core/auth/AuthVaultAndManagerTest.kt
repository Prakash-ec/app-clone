package com.wavechord.core.auth

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.wavechord.core.model.AccountSession
import com.wavechord.core.model.AuthMethod
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AuthVaultAndManagerTest {

    private lateinit var context: Context
    private lateinit var cipher: SecretCipher
    private lateinit var store: EncryptedSessionStore

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        cipher = SoftwareAesGcmCipher()
        store = EncryptedSessionStore(context, cipher)
        store.logoutAll()
    }

    @After
    fun tearDown() {
        store.logoutAll()
    }

    @Test
    fun `EncryptedSessionStore encrypts at rest and supports multi-account switching and logout`() {
        val acc1 = AccountSession(
            sessionId = "s1",
            email = "alice@example.com",
            displayName = "Alice",
            accessToken = "secret_token_alice",
            authMethod = AuthMethod.OAUTH_PKCE,
        )
        val acc2 = AccountSession(
            sessionId = "s2",
            email = "bob@example.com",
            displayName = "Bob",
            authMethod = AuthMethod.CREDENTIAL_MANAGER,
        )

        store.upsertAndActivate(acc1)
        store.upsertAndActivate(acc2)
        store.setCustomYouTubeApiKey("AIzaSyTestKey123")

        assertEquals("s2", store.activeSession()?.sessionId)
        assertTrue(store.switchAccountWithJournal("s1"))
        assertEquals("s1", store.activeSession()?.sessionId)

        // Verify disk file is encrypted and does not contain plaintext tokens/API keys
        val rawVault = java.io.File(context.filesDir, "vault/wavechord_auth.enc").readText()
        assertFalse(rawVault.contains("secret_token_alice"))
        assertFalse(rawVault.contains("AIzaSyTestKey123"))

        // Re-open store with same cipher and verify full reload
        val reloaded = EncryptedSessionStore(context, cipher)
        assertEquals("s1", reloaded.activeSession()?.sessionId)
        assertEquals("AIzaSyTestKey123", reloaded.current().customYouTubeApiKey)

        reloaded.removeSession("s1")
        assertEquals("s2", reloaded.activeSession()?.sessionId)
        reloaded.logoutAll()
        assertNull(reloaded.activeSession())
    }

    @Test
    fun `GoogleAuthManager refreshes expired OAuth token via MockWebServer`() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"access_token":"fresh_access_xyz","expires_in":3600}"""),
        )
        server.start()

        try {
            val expired = AccountSession(
                sessionId = "s1",
                email = "alice@example.com",
                displayName = "Alice",
                accessToken = "old_expired_token",
                refreshToken = "refresh_abc",
                oauthExpiresAtMs = 1_000L,
                scopes = listOf(GoogleAuthManager.YOUTUBE_READONLY_SCOPE),
                authMethod = AuthMethod.OAUTH_PKCE,
            )
            store.upsertAndActivate(expired)
            store.setCustomOAuthClientId("test-client-id.apps.googleusercontent.com")

            val authManager = GoogleAuthManager(
                context = context,
                sessionStore = store,
                tokenEndpointUrl = server.url("/token").toString(),
            )

            val refreshed = authManager.ensureValidYouTubeAccessToken(nowMs = 10_000_000L)
            assertEquals("fresh_access_xyz", refreshed)
            assertNotNull(store.activeSession())
            assertEquals("fresh_access_xyz", store.activeSession()?.accessToken)
        } finally {
            server.shutdown()
        }
    }
}
