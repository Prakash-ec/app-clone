package com.wavechord.player.youtube

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class YouTubeEmbedSizingTest {

    @Test
    fun `IFrame API receives measured pixel dimensions and resizes with its container`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val html = context.assets.open("youtube_embed.html").bufferedReader().use { it.readText() }

        assertFalse("IFrame API dimensions must not be percentage strings", html.contains("width: '100%'"))
        assertFalse("IFrame API dimensions must not be percentage strings", html.contains("height: '100%'"))
        assertTrue("Player dimensions must come from the measured container", html.contains("width: playerWidth"))
        assertTrue("Player dimensions must come from the measured container", html.contains("height: playerHeight"))
        assertTrue("Existing IFrame must resize without recreation", html.contains("player.setSize(width, height)"))
        assertTrue("Container changes must be observed", html.contains("new ResizeObserver"))
    }

    @Test
    fun `player diagnostic messages redact OAuth tokens and API keys`() {
        val message = sanitizePlayerDiagnosticMessage(
            "request {\"access_token\":\"oauth-secret\", api_key=yt-secret} https://example.com/path?key=secret",
        )

        assertFalse(message.contains("oauth-secret"))
        assertFalse(message.contains("yt-secret"))
        assertFalse(message.contains("key=secret"))
        assertTrue(message.contains("[redacted]"))
    }
}
