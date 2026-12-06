package com.wavechord.core.model

import kotlinx.serialization.Serializable

@Serializable
data class LyricLine(
    val timestampMs: Long,
    val text: String,
)

@Serializable
data class LyricsDocument(
    val trackKey: String,
    val providerName: String,
    val syncedLines: List<LyricLine> = emptyList(),
    val plainLyrics: String? = null,
) {
    val isSynced: Boolean get() = syncedLines.isNotEmpty()
}

object LrcParser {

    private val tagRegex = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val offsetRegex = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)

    fun parse(
        rawLrc: String,
        trackKey: String,
        providerName: String,
    ): LyricsDocument {
        val normalized = rawLrc.replace("\r\n", "\n").replace("\r", "\n")
        val offsetMs = offsetRegex.find(normalized)?.groupValues?.get(1)?.toLongOrNull() ?: 0L

        val parsedLines = mutableListOf<LyricLine>()
        val plainBuilder = mutableListOf<String>()

        for (line in normalized.lineSequence()) {
            val matches = tagRegex.findAll(line).toList()
            if (matches.isEmpty()) {
                val trimmed = line.trim()
                if (trimmed.isNotEmpty() && !trimmed.startsWith("[")) {
                    plainBuilder.add(trimmed)
                }
                continue
            }

            val lyricText = line.substring(matches.last().range.last + 1).trim()
            if (lyricText.isNotEmpty()) {
                plainBuilder.add(lyricText)
            }
            for (match in matches) {
                val minutes = match.groupValues[1].toLongOrNull() ?: continue
                val seconds = match.groupValues[2].toLongOrNull() ?: continue
                val fracRaw = match.groupValues.getOrNull(3).orEmpty()
                val millis = when (fracRaw.length) {
                    0 -> 0L
                    1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
                    else -> fracRaw.take(3).toLongOrNull() ?: 0L
                }
                val ts = (minutes * 60_000L + seconds * 1_000L + millis - offsetMs).coerceAtLeast(0L)
                if (lyricText.isNotEmpty()) {
                    parsedLines.add(LyricLine(timestampMs = ts, text = lyricText))
                }
            }
        }

        val sorted = parsedLines.sortedBy { it.timestampMs }
        val plain = if (plainBuilder.isNotEmpty()) plainBuilder.joinToString("\n") else null
        return LyricsDocument(
            trackKey = trackKey,
            providerName = providerName,
            syncedLines = sorted,
            plainLyrics = plain,
        )
    }

    fun activeLineIndexAt(lines: List<LyricLine>, positionMs: Long): Int {
        if (lines.isEmpty() || positionMs < lines.first().timestampMs) return -1
        var low = 0
        var high = lines.lastIndex
        var ans = 0
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].timestampMs <= positionMs) {
                ans = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return ans
    }
}
