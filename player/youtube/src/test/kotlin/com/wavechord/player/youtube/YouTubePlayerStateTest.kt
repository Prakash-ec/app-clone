package com.wavechord.player.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class YouTubePlayerStateTest {

    @Test
    fun `YouTubePlayerController tracks bridge events, errors, and JS commands`() {
        val executed = mutableListOf<String>()
        val controller = YouTubePlayerController()
        controller.attachSink(object : YouTubeCommandSink {
            override fun evaluateJs(script: String) {
                executed.add(script)
            }
        })

        controller.loadVideo("dQw4w9WgXcQ", startMs = 5_000L)
        assertTrue(executed.last().contains("loadVideo('dQw4w9WgXcQ', 5.0)"))

        controller.onBridgeEvent("ready", "{}")
        assertTrue(controller.state.value.isApiReady)

        controller.onBridgeEvent(
            "state",
            """{"state":1,"currentTime":12.5,"duration":212.0,"playbackRate":1.25,"currentQuality":"hd720"}""",
        )
        assertTrue(controller.state.value.isPlaying)
        assertEquals(12_500L, controller.state.value.positionMs)
        assertEquals(212_000L, controller.state.value.durationMs)
        assertEquals(1.25f, controller.state.value.playbackRate)
        assertEquals("hd720", controller.state.value.currentQuality)

        controller.onBridgeEvent(
            "meta",
            """{"modules":["captions"],"availableQualities":["hd1080","hd720"],"currentQuality":"hd720"}""",
        )
        assertTrue(controller.state.value.captionsAvailable)
        assertEquals(listOf("hd1080", "hd720"), controller.state.value.availableQualities)

        controller.setCaptionsEnabled(true, "en")
        assertTrue(controller.state.value.captionsEnabled)
        assertTrue(executed.last().contains("setCaptionsEnabled(true, 'en')"))

        controller.setVolume(65)
        assertEquals(65, controller.state.value.volume)
        assertFalse(controller.state.value.isMuted)
        assertTrue(executed.last().contains("setVolume(65)"))

        controller.toggleMute()
        assertTrue(controller.state.value.isMuted)
        assertTrue(executed.last().contains("setMuted(true)"))

        controller.onBridgeEvent("error", """{"code":150}""")
        assertFalse(controller.state.value.isPlaying)
        assertEquals(150, controller.state.value.errorCode)
        assertTrue(controller.state.value.errorMessage!!.contains("disabled embedded playback"))

        controller.retry()
        assertTrue(executed.last().contains("loadVideo('dQw4w9WgXcQ'"))
    }
}
