package com.wavechord.core.library

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.wavechord.core.database.LocalTrackDao
import com.wavechord.core.database.LocalTrackEntity
import com.wavechord.core.model.LrcParser
import com.wavechord.core.model.LyricsDocument
import com.wavechord.core.model.MediaSourceKind
import com.wavechord.core.model.MediaTrack
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class LocalMediaScanner(
    private val context: Context,
    private val localTrackDao: LocalTrackDao,
) {
    fun hasAudioPermission(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
    }

    fun observeLocalTracks(): Flow<List<MediaTrack>> =
        localTrackDao.observeAll().map { rows -> rows.map { it.toMediaTrack() } }

    suspend fun scanMediaStore(filterNonMusic: Boolean = true): Result<List<MediaTrack>> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!hasAudioPermission()) {
                    return@runCatching emptyList()
                }
                val tracks = queryMediaStoreAudio(filterNonMusic)
                localTrackDao.replaceAll(tracks)
                tracks.map { it.toMediaTrack() }
            }
        }

    suspend fun scanSafFolder(treeUri: Uri): Result<List<MediaTrack>> = withContext(Dispatchers.IO) {
        runCatching {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
            val scanned = mutableListOf<LocalTrackEntity>()

            context.contentResolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                ),
                null,
                null,
                null,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val modCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                while (cursor.moveToNext()) {
                    val childId = cursor.getString(idCol) ?: continue
                    val name = cursor.getString(nameCol) ?: "Audio"
                    val mime = cursor.getString(mimeCol) ?: ""
                    if (!mime.startsWith("audio/") && !hasSupportedAudioExtension(name)) continue
                    val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                    val meta = extractRetrieverMetadata(fileUri, fallbackTitle = name.substringBeforeLast('.'))
                    val uriStr = fileUri.toString()
                    scanned.add(
                        LocalTrackEntity(
                            id = "local:$uriStr",
                            localUri = uriStr,
                            title = meta.title,
                            artist = meta.artist,
                            album = meta.album,
                            durationMs = meta.durationMs,
                            artworkUri = null,
                            mimeType = mime.ifBlank { null },
                            bitrateKbps = meta.bitrateKbps,
                            dateModifiedSec = cursor.getLong(modCol) / 1000L,
                        ),
                    )
                }
            }

            if (scanned.isNotEmpty()) {
                localTrackDao.insertAll(scanned)
            }
            scanned.map { it.toMediaTrack() }
        }
    }

    private fun queryMediaStoreAudio(filterNonMusic: Boolean): List<LocalTrackEntity> {
        val projection = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.ALBUM)
            add(MediaStore.Audio.Media.ALBUM_ID)
            add(MediaStore.Audio.Media.DURATION)
            add(MediaStore.Audio.Media.MIME_TYPE)
            add(MediaStore.Audio.Media.DATE_MODIFIED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(MediaStore.Audio.Media.BITRATE)
                add(MediaStore.Audio.Media.RELATIVE_PATH)
            } else {
                @Suppress("DEPRECATION")
                add(MediaStore.Audio.Media.DATA)
            }
        }.toTypedArray()

        val list = mutableListOf<LocalTrackEntity>()
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection,
            "${MediaStore.Audio.Media.IS_MUSIC} != 0",
            null,
            "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC",
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
            val modCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
            val bitrateCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                cursor.getColumnIndex(MediaStore.Audio.Media.BITRATE)
            } else {
                -1
            }
            val pathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
            } else {
                @Suppress("DEPRECATION")
                cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
            }

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val durationMs = cursor.getLong(durCol)
                val pathHint = if (pathCol >= 0) cursor.getString(pathCol).orEmpty().lowercase() else ""
                if (filterNonMusic) {
                    if (durationMs in 1L until MIN_MUSIC_DURATION_MS) continue
                    if (NON_MUSIC_SEGMENTS.any { pathHint.contains(it) }) continue
                }

                val contentUri = ContentUris.withAppendedId(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    id,
                ).toString()
                val albumId = cursor.getLong(albumIdCol)
                val artworkUri = if (albumId > 0L) {
                    Uri.parse("content://media/external/audio/albumart/$albumId").toString()
                } else {
                    null
                }
                val rawArtist = cursor.getString(artistCol).orEmpty()
                val artist = if (rawArtist.isBlank() || rawArtist == "<unknown>") "Unknown Artist" else rawArtist
                val rawAlbum = cursor.getString(albumCol).orEmpty()
                val album = rawAlbum.takeIf { it.isNotBlank() && it != "<unknown>" }
                val bitrateKbps = if (bitrateCol >= 0) {
                    cursor.getInt(bitrateCol).takeIf { it > 0 }?.div(1000)
                } else {
                    null
                }

                list.add(
                    LocalTrackEntity(
                        id = "local:$contentUri",
                        localUri = contentUri,
                        title = cursor.getString(titleCol)?.takeIf { it.isNotBlank() } ?: "Audio Track",
                        artist = artist,
                        album = album,
                        durationMs = durationMs,
                        artworkUri = artworkUri,
                        mimeType = cursor.getString(mimeCol),
                        bitrateKbps = bitrateKbps,
                        dateModifiedSec = cursor.getLong(modCol),
                    ),
                )
            }
        }
        return list
    }

    private data class RetrieverMeta(
        val title: String,
        val artist: String,
        val album: String?,
        val durationMs: Long,
        val bitrateKbps: Int?,
    )

    private fun extractRetrieverMetadata(uri: Uri, fallbackTitle: String): RetrieverMeta {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            val title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() } ?: fallbackTitle
            val artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.takeIf { it.isNotBlank() } ?: "Local Artist"
            val album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.takeIf { it.isNotBlank() }
            val dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val bitrate = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull()?.div(1000)
            RetrieverMeta(title, artist, album, dur, bitrate)
        } catch (_: Throwable) {
            RetrieverMeta(fallbackTitle, "Local Artist", null, 0L, null)
        } finally {
            runCatching { mmr.release() }
        }
    }

    fun readSidecarLyrics(track: MediaTrack): LyricsDocument? {
        val uriStr = track.localUri ?: return null
        val uri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: return null
        if (uri.scheme == "file") {
            val filePath = uri.path ?: return null
            val audioFile = File(filePath)
            val lrcFile = File(audioFile.parentFile, audioFile.nameWithoutExtension + ".lrc")
            if (lrcFile.exists() && lrcFile.isFile) {
                return LrcParser.parse(lrcFile.readText(), track.id, "Local .lrc Sidecar")
            }
        }
        return null
    }

    companion object {
        private const val MIN_MUSIC_DURATION_MS = 15_000L
        private val AUDIO_EXTS = setOf("mp3", "m4a", "flac", "ogg", "opus", "aac", "wav")
        private val NON_MUSIC_SEGMENTS = listOf(
            "alarms", "notifications", "ringtones", "recordings", "call_rec", "voice recorder",
            "whatsapp voice notes",
        )

        private fun hasSupportedAudioExtension(name: String): Boolean =
            name.substringAfterLast('.', "").lowercase() in AUDIO_EXTS

        fun LocalTrackEntity.toMediaTrack(): MediaTrack = MediaTrack(
            id = id,
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            artworkUrl = artworkUri,
            sourceKind = MediaSourceKind.LOCAL_FILE,
            streamUrl = localUri,
            localUri = localUri,
            mimeType = mimeType,
            bitrateKbps = bitrateKbps,
            licenseLabel = "Local Device File",
        )
    }
}
