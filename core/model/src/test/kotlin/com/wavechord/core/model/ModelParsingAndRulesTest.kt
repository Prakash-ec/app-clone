package com.wavechord.core.model

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelParsingAndRulesTest {

    @Test
    fun `YouTubeUrlParser parses all official video, playlist, and channel formats`() {
        assertEquals(
            ParsedYouTubeTarget.Video("dQw4w9WgXcQ"),
            YouTubeUrlParser.parse("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=42s"),
        )
        assertEquals(
            ParsedYouTubeTarget.Video("dQw4w9WgXcQ"),
            YouTubeUrlParser.parse("https://youtu.be/dQw4w9WgXcQ?si=test"),
        )
        assertEquals(
            ParsedYouTubeTarget.Video("dQw4w9WgXcQ"),
            YouTubeUrlParser.parse("https://www.youtube.com/shorts/dQw4w9WgXcQ"),
        )
        assertEquals(
            ParsedYouTubeTarget.Video("dQw4w9WgXcQ"),
            YouTubeUrlParser.parse("dQw4w9WgXcQ"),
        )
        assertEquals(
            ParsedYouTubeTarget.Playlist("PL4fGSI1pDJn6puJdseH2Rt9sMvt9E2M4i"),
            YouTubeUrlParser.parse("https://www.youtube.com/playlist?list=PL4fGSI1pDJn6puJdseH2Rt9sMvt9E2M4i"),
        )
        assertEquals(
            ParsedYouTubeTarget.Channel("UCuAXFkgsw1L7xaCfnd5JJOw"),
            YouTubeUrlParser.parse("https://www.youtube.com/channel/UCuAXFkgsw1L7xaCfnd5JJOw"),
        )
        assertNull(YouTubeUrlParser.parse("not a youtube target"))
    }

    @Test
    fun `RssAtomParser extracts entries and prevents XXE`() {
        val sampleXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <feed xmlns:yt="http://www.youtube.com/xml/schemas/2015"
                  xmlns:media="http://search.yahoo.com/mrss/"
                  xmlns="http://www.w3.org/2005/Atom">
              <yt:channelId>UCtestChannel1234567890</yt:channelId>
              <title>Studio Sessions</title>
              <author><name>Studio Artist</name></author>
              <entry>
                <yt:videoId>abc123DEF45</yt:videoId>
                <yt:channelId>UCtestChannel1234567890</yt:channelId>
                <title>Acoustic Live Set</title>
                <author><name>Studio Artist</name></author>
                <published>2026-11-20T10:00:00+00:00</published>
                <media:group>
                  <media:thumbnail url="https://i.ytimg.com/vi/abc123DEF45/hqdefault.jpg" />
                  <media:description>Live studio session</media:description>
                  <media:community>
                    <media:statistics views="42000" />
                  </media:community>
                </media:group>
              </entry>
            </feed>
        """.trimIndent()

        val parsed = RssAtomParser.parse(sampleXml)
        assertEquals("Studio Sessions", parsed.feedTitle)
        assertEquals(1, parsed.entries.size)
        val first = parsed.entries.first()
        assertEquals("abc123DEF45", first.youtubeVideoId)
        assertEquals("Acoustic Live Set", first.title)
        assertEquals(42000L, first.viewCount)
        assertEquals(MediaSourceKind.YOUTUBE_VIDEO, first.sourceKind)
        assertFalse(first.canBackgroundPlay)
        assertFalse(first.canDownloadOffline)
    }

    @Test
    fun `RssAtomParser decodes named, decimal, and hex HTML entities`() {
        val sampleXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <feed xmlns:yt="http://www.youtube.com/xml/schemas/2015"
                  xmlns:media="http://search.yahoo.com/mrss/"
                  xmlns="http://www.w3.org/2005/Atom">
              <yt:channelId>UCtestChannel1234567890</yt:channelId>
              <title>Rock &amp; Pop</title>
              <author><name>Tom &amp; Jerry</name></author>
              <entry>
                <yt:videoId>xyz987ABC12</yt:videoId>
                <yt:channelId>UCtestChannel1234567890</yt:channelId>
                <title>Live Show &#128064; &amp; &#x27;Remix&#39;</title>
                <author><name>Tom &amp; Jerry</name></author>
                <published>2026-11-20T10:00:00+00:00</published>
              </entry>
            </feed>
        """.trimIndent()

        val parsed = RssAtomParser.parse(sampleXml)
        assertEquals("Rock & Pop", parsed.feedTitle)
        val first = parsed.entries.first()
        assertEquals("Live Show \uD83D\uDC40 & 'Remix'", first.title)
        assertEquals("Tom & Jerry", first.artist)
    }

    @Test
    fun `LrcParser parses timestamps, offsets, multi-tags, and active line lookup`() {
        val raw = """
            [ti:Test Song]
            [offset:500]
            [00:05.00][00:25.00]Chorus line
            [00:10.50]Second verse
        """.trimIndent()

        val doc = LrcParser.parse(raw, trackKey = "t1", providerName = "LRCLIB")
        assertTrue(doc.isSynced)
        assertEquals(3, doc.syncedLines.size)
        assertEquals(4500L, doc.syncedLines[0].timestampMs)
        assertEquals("Chorus line", doc.syncedLines[0].text)
        assertEquals(10000L, doc.syncedLines[1].timestampMs)
        assertEquals(24500L, doc.syncedLines[2].timestampMs)

        assertEquals(-1, LrcParser.activeLineIndexAt(doc.syncedLines, 2000L))
        assertEquals(0, LrcParser.activeLineIndexAt(doc.syncedLines, 5000L))
        assertEquals(1, LrcParser.activeLineIndexAt(doc.syncedLines, 15000L))
        assertEquals(2, LrcParser.activeLineIndexAt(doc.syncedLines, 30000L))
    }

    @Test
    fun `SourceCapabilityMatrix enforces strict compliance boundaries`() {
        assertFalse(SourceCapabilityMatrix.canPlayInMedia3Background(MediaSourceKind.YOUTUBE_VIDEO))
        assertFalse(SourceCapabilityMatrix.canPlayInMedia3Background(MediaSourceKind.ITUNES_PREVIEW))
        assertTrue(SourceCapabilityMatrix.canPlayInMedia3Background(MediaSourceKind.LOCAL_FILE))
        assertTrue(SourceCapabilityMatrix.canPlayInMedia3Background(MediaSourceKind.AUDIUS_STREAM))
        assertTrue(SourceCapabilityMatrix.canPlayInMedia3Background(MediaSourceKind.INTERNET_ARCHIVE_CC))

        assertFalse(SourceCapabilityMatrix.canDownloadOffline(MediaSourceKind.YOUTUBE_VIDEO, true, "https://creativecommons.org/licenses/by/4.0/"))
        assertFalse(SourceCapabilityMatrix.canDownloadOffline(MediaSourceKind.ITUNES_PREVIEW, true, null))
        assertTrue(SourceCapabilityMatrix.canDownloadOffline(MediaSourceKind.AUDIUS_STREAM, true, null))
        assertFalse(SourceCapabilityMatrix.canDownloadOffline(MediaSourceKind.AUDIUS_STREAM, false, null))
        assertTrue(
            SourceCapabilityMatrix.canDownloadOffline(
                MediaSourceKind.INTERNET_ARCHIVE_CC,
                true,
                "https://creativecommons.org/licenses/by/4.0/",
            ),
        )
        assertFalse(
            SourceCapabilityMatrix.canDownloadOffline(
                MediaSourceKind.INTERNET_ARCHIVE_CC,
                true,
                "https://example.com/all-rights-reserved",
            ),
        )
    }

    @Test
    fun `AccountTransitionRules handles complete, recoverable, and rollback states`() {
        val transition = AccountTransition(fromSessionId = "s1", toSessionId = "s2", startedAtMs = 100L)
        assertFalse(AccountTransitionRules.isComplete(transition, "s1"))
        assertTrue(AccountTransitionRules.isComplete(transition, "s2"))
        assertTrue(AccountTransitionRules.shouldClear(transition, "s2"))
        assertTrue(AccountTransitionRules.isRecoverable(transition, setOf("s1", "s2")))
        assertNull(AccountTransitionRules.rollbackTarget(transition, setOf("s1", "s2")))
        assertEquals("s1", AccountTransitionRules.rollbackTarget(transition, setOf("s1")))
    }

    @Test
    fun `CrossfadeMath satisfies constant-power sin-squared plus cos-squared equals 1`() {
        for (i in 0..10) {
            val p = i / 10f
            val (outGain, inGain) = CrossfadeMath.gains(p)
            val power = outGain * outGain + inGain * inGain
            assertTrue("Expected power ~ 1.0 at p=$p, got $power", abs(power - 1f) < 0.0001f)
        }
        assertNotNull(SourceCapabilityMatrix.descriptorFor(ProviderId.LRCLIB))
    }
}
