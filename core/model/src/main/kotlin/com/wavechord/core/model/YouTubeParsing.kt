package com.wavechord.core.model

import java.io.StringReader
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource

sealed interface ParsedYouTubeTarget {
    data class Video(val videoId: String) : ParsedYouTubeTarget
    data class Playlist(val playlistId: String) : ParsedYouTubeTarget
    data class Channel(val channelId: String) : ParsedYouTubeTarget
}

object YouTubeUrlParser {

    private val videoIdPattern = Regex("""^[A-Za-z0-9_-]{11}$""")
    private val playlistIdPattern = Regex("""^(PL|UU|UULF|UUSH|OLAK5uy_|RD|LL)[A-Za-z0-9_-]{8,}$""")
    private val channelIdPattern = Regex("""^UC[A-Za-z0-9_-]{20,}$""")
    private val watchVParam = Regex("""[?&]v=([A-Za-z0-9_-]{11})""")
    private val listParam = Regex("""[?&]list=([A-Za-z0-9_-]{10,})""")
    private val youtuBePath = Regex("""youtu\.be/([A-Za-z0-9_-]{11})""")
    private val specialPath = Regex("""youtube\.com/(?:shorts|embed|live)/([A-Za-z0-9_-]{11})""")
    private val channelPath = Regex("""youtube\.com/channel/(UC[A-Za-z0-9_-]{20,})""")

    fun parse(input: String): ParsedYouTubeTarget? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null

        if (videoIdPattern.matches(trimmed)) return ParsedYouTubeTarget.Video(trimmed)
        if (channelIdPattern.matches(trimmed)) return ParsedYouTubeTarget.Channel(trimmed)
        if (playlistIdPattern.matches(trimmed)) return ParsedYouTubeTarget.Playlist(trimmed)

        watchVParam.find(trimmed)?.groupValues?.get(1)?.let {
            return ParsedYouTubeTarget.Video(it)
        }
        youtuBePath.find(trimmed)?.groupValues?.get(1)?.let {
            return ParsedYouTubeTarget.Video(it)
        }
        specialPath.find(trimmed)?.groupValues?.get(1)?.let {
            return ParsedYouTubeTarget.Video(it)
        }
        channelPath.find(trimmed)?.groupValues?.get(1)?.let {
            return ParsedYouTubeTarget.Channel(it)
        }
        listParam.find(trimmed)?.groupValues?.get(1)?.let {
            return ParsedYouTubeTarget.Playlist(it)
        }
        return null
    }
}

data class ParsedRssFeed(
    val feedTitle: String,
    val channelId: String?,
    val authorName: String?,
    val entries: List<MediaTrack>,
)

object RssAtomParser {

    private const val YT_NS = "http://www.youtube.com/xml/schemas/2015"
    private const val MEDIA_NS = "http://search.yahoo.com/mrss/"

    fun parse(xml: String, fallbackFeedTitle: String = "YouTube Feed"): ParsedRssFeed {
        require(!xml.contains("<!DOCTYPE", ignoreCase = true) && !xml.contains("<!ENTITY", ignoreCase = true)) {
            "DOCTYPE / ENTITY declarations are prohibited in RSS XML."
        }
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { isXIncludeAware = false }
            runCatching { isExpandEntityReferences = false }
        }
        val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
        val root = doc.documentElement

        val feedTitle = root.directChildText("title")?.takeIf { it.isNotBlank() } ?: fallbackFeedTitle
        val feedChannelId = root.directChildTextNS(YT_NS, "channelId")
        val feedAuthor = root.directChildElement("author")?.directChildText("name")

        val entryNodes = root.getElementsByTagName("entry")
        val tracks = buildList {
            for (i in 0 until entryNodes.length) {
                val entry = entryNodes.item(i) as? Element ?: continue
                val videoId = entry.directChildTextNS(YT_NS, "videoId") ?: continue
                val channelId = entry.directChildTextNS(YT_NS, "channelId") ?: feedChannelId
                val title = decodeHtmlEntities(entry.directChildText("title") ?: "Untitled Video")
                val author = decodeHtmlEntities(
                    entry.directChildElement("author")?.directChildText("name")
                        ?: feedAuthor
                        ?: feedTitle,
                )
                val published = entry.directChildText("published")

                val mediaGroup = entry.directChildElementNS(MEDIA_NS, "group")
                val thumbnailUrl = mediaGroup?.directChildElementNS(MEDIA_NS, "thumbnail")
                    ?.getAttribute("url")
                    ?.takeIf { it.isNotBlank() }
                    ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
                val description = mediaGroup?.directChildTextNS(MEDIA_NS, "description")?.let(::decodeHtmlEntities)
                val views = mediaGroup?.directChildElementNS(MEDIA_NS, "community")
                    ?.directChildElementNS(MEDIA_NS, "statistics")
                    ?.getAttribute("views")
                    ?.toLongOrNull()

                add(
                    MediaTrack(
                        id = "yt:$videoId",
                        title = title,
                        artist = author,
                        artworkUrl = thumbnailUrl,
                        sourceKind = MediaSourceKind.YOUTUBE_VIDEO,
                        youtubeVideoId = videoId,
                        channelId = channelId,
                        channelTitle = author,
                        licenseLabel = "YouTube Standard Embed",
                        publishedAt = published,
                        viewCount = views,
                        description = description,
                    ),
                )
            }
        }

        return ParsedRssFeed(
            feedTitle = feedTitle,
            channelId = feedChannelId,
            authorName = feedAuthor,
            entries = tracks,
        )
    }

    private fun Element.directChildElement(localName: String): Element? {
        for (i in 0 until childNodes.length) {
            val child = childNodes.item(i)
            if (child.nodeType == Node.ELEMENT_NODE) {
                val el = child as Element
                if ((el.localName ?: el.tagName) == localName) return el
            }
        }
        return null
    }

    private fun Element.directChildElementNS(ns: String, localName: String): Element? {
        for (i in 0 until childNodes.length) {
            val child = childNodes.item(i)
            if (child.nodeType == Node.ELEMENT_NODE) {
                val el = child as Element
                if (el.namespaceURI == ns && el.localName == localName) return el
            }
        }
        return null
    }

    private fun Element.directChildText(localName: String): String? =
        directChildElement(localName)?.textContent?.trim()

    private fun Element.directChildTextNS(ns: String, localName: String): String? =
        directChildElementNS(ns, localName)?.textContent?.trim()

    private val numericEntityRegex = Regex("""&#(x[0-9a-fA-F]+|\d+);""")

    fun decodeHtmlEntities(raw: String): String {
        if (!raw.contains('&')) return raw
        val named = raw
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
        return numericEntityRegex.replace(named) { m ->
            val token = m.groupValues[1]
            val cp = if (token.startsWith("x", ignoreCase = true)) {
                token.drop(1).toIntOrNull(16)
            } else {
                token.toIntOrNull(10)
            }
            if (cp != null && cp in 1..0x10FFFF) {
                String(Character.toChars(cp))
            } else {
                m.value
            }
        }
    }
}
