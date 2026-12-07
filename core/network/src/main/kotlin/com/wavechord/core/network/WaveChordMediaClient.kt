package com.wavechord.core.network

import android.content.ContentResolver
import android.net.Uri
import com.wavechord.core.model.VideoAuthorizationState
import com.wavechord.core.model.VideoStreamType
import com.wavechord.core.model.VideoVariant
import com.wavechord.core.model.WaveChordVideo
import java.io.FileNotFoundException
import java.io.IOException
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.source
import org.json.JSONObject

data class MediaUploadSession(val mediaId: String, val uploadUrl: String, val uploadMethod: String, val requiredHeaders: Map<String, String>)

class WaveChordMediaClient(
    private val httpClient: OkHttpClient,
    private val baseUrl: String,
) {
    private val root = baseUrl.trimEnd('/')

    fun uploadOwnedVideo(
        contentResolver: ContentResolver,
        uri: Uri,
        title: String,
        description: String,
        mimeType: String,
        sizeBytes: Long,
        idToken: String,
        rightsAttested: Boolean,
    ): Result<String> = runCatching {
        require(idToken.isNotBlank()) { "Sign in before uploading a video." }
        require(rightsAttested) { "Confirm that you own or may distribute this video." }
        val createBody = JSONObject()
            .put("title", title.trim())
            .put("description", description.trim())
            .put("mimeType", mimeType)
            .put("sizeBytes", sizeBytes)
            .put("rightsAttestation", true)
            .toString().toRequestBody(JSON)
        val create = execute(Request.Builder().url("$root/api/media/uploads").header("Authorization", "Bearer $idToken").post(createBody).build())
        val session = MediaUploadSession(
            mediaId = create.getString("mediaId"),
            uploadUrl = resolveUrl(create.getString("uploadUrl")),
            uploadMethod = create.optString("uploadMethod", "PUT"),
            requiredHeaders = create.optJSONObject("requiredHeaders").asStringMap(),
        )
        val upload = object : RequestBody() {
            override fun contentType() = mimeType.toMediaTypeOrNull()
            override fun contentLength() = sizeBytes
            override fun writeTo(sink: okio.BufferedSink) {
                val input = contentResolver.openInputStream(uri) ?: throw FileNotFoundException("Selected video could not be opened.")
                input.use { stream -> sink.writeAll(stream.source()) }
            }
        }
        val uploadBuilder = Request.Builder().url(session.uploadUrl).method(session.uploadMethod, upload)
        session.requiredHeaders.forEach(uploadBuilder::header)
        if (session.requiredHeaders.isEmpty()) uploadBuilder.header("Content-Type", mimeType)
        execute(uploadBuilder.build(), includeErrorBody = true)
        val complete = Request.Builder()
            .url("$root/api/media/uploads/${session.mediaId}/complete")
            .header("Authorization", "Bearer $idToken")
            .post("{}".toRequestBody(JSON))
            .build()
        execute(complete)
        session.mediaId
    }

    fun loadVideo(mediaId: String, idToken: String): Result<WaveChordVideo> = runCatching {
        val request = Request.Builder().url("$root/api/media/$mediaId").header("Authorization", "Bearer $idToken").get().build()
        val obj = execute(request)
        val variants = obj.optJSONArray("variants")?.let { array ->
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                VideoVariant(
                    id = item.optString("id"),
                    width = item.optInt("width"),
                    height = item.optInt("height"),
                    mimeType = item.optString("mimeType"),
                    url = "",
                    sizeBytes = item.takeIf { it.has("sizeBytes") }?.optLong("sizeBytes"),
                    streamType = runCatching { VideoStreamType.valueOf(item.optString("streamType", "PROGRESSIVE")) }.getOrDefault(VideoStreamType.PROGRESSIVE),
                    bitrate = item.takeIf { it.has("bitrate") }?.optLong("bitrate"),
                )
            }
        }.orEmpty()
        WaveChordVideo(
            mediaId = obj.getString("mediaId"),
            ownerUserId = "",
            title = obj.optString("title", "WaveChord video"),
            description = obj.optString("description"),
            thumbnailUrl = obj.optString("thumbnailUrl").takeIf(String::isNotBlank),
            durationMs = obj.optLong("durationMs"),
            authorization = runCatching { VideoAuthorizationState.valueOf(obj.optString("authorization")) }.getOrDefault(VideoAuthorizationState.STREAM_ONLY),
            authorizationVerified = obj.optBoolean("authorizationVerified", false),
            authorizationEvidence = null,
            variants = variants,
        )
    }

    fun downloadLink(mediaId: String, variantId: String, idToken: String): Result<String> =
        createVariantLink(mediaId, variantId, idToken, "download-link")

    fun streamLink(mediaId: String, variantId: String, idToken: String): Result<String> =
        createVariantLink(mediaId, variantId, idToken, "stream-link")

    private fun createVariantLink(mediaId: String, variantId: String, idToken: String, kind: String): Result<String> = runCatching {
        val body = JSONObject().put("variantId", variantId).toString().toRequestBody(JSON)
        val request = Request.Builder().url("$root/api/media/$mediaId/$kind")
            .header("Authorization", "Bearer $idToken").post(body).build()
        val obj = execute(request)
        obj.optString("downloadUrl").takeIf(String::isNotBlank)
            ?: obj.optString("streamUrl").takeIf(String::isNotBlank)
            ?: throw IOException("Storage did not return a temporary media URL.")
    }

    private fun execute(request: Request, includeErrorBody: Boolean = false): JSONObject {
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val detail = if (includeErrorBody) response.body?.string().orEmpty() else ""
                throw IOException("WaveChord media HTTP ${response.code}${detail.takeIf(String::isNotBlank)?.let { ": $it" }.orEmpty()}")
            }
            val payload = response.body?.string().orEmpty()
            return if (payload.isBlank()) JSONObject() else runCatching { JSONObject(payload) }.getOrElse { JSONObject() }
        }
    }

    private fun resolveUrl(pathOrUrl: String): String =
        if (pathOrUrl.startsWith("/")) "$root$pathOrUrl" else pathOrUrl

    private fun JSONObject?.asStringMap(): Map<String, String> = buildMap {
        if (this@asStringMap == null) return@buildMap
        val keys = this@asStringMap.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            put(key, this@asStringMap.optString(key))
        }
    }

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaTypeOrNull()
    }
}
