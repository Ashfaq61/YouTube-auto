package com.example.data.scheduler

import android.content.Context
import com.example.data.network.QuotaManager
import com.example.data.secure.SecurePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import okio.source
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

class UploadManager(
    private val context: Context,
    private val quotaManager: QuotaManager,
    private val securePrefs: SecurePrefs = SecurePrefs(context)
) {
    data class UploadResult(
        val success: Boolean,
        val videoId: String?,
        val message: String,
        val uploadStatus: String = "",
        val privacyStatus: String = "",
        val sessionUrl: String = "",
        val bytesSent: Long = 0L,
        val bytesTotal: Long = 0L
    )

    data class ProcessingStatusResult(
        val success: Boolean,
        val uploadStatus: String = "",
        val privacyStatus: String = "",
        val processingStatus: String = "",
        val rejectionReason: String = "",
        val failureReason: String = "",
        val message: String = ""
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    /**
     * Kept for signature safety; strictly refuses fake/demo uploads when no verified MP4 + OAuth token is supplied.
     */
    suspend fun uploadVideo(
        title: String,
        description: String,
        tags: List<String>,
        isShort: Boolean
    ): UploadResult {
        return UploadResult(
            success = false,
            videoId = null,
            message = "Not connected: بغیر رینڈر شدہ MP4 فائل اور OAuth ٹوکن کے ڈیمو اپلوڈ بند ہے — Pipeline یا Pre-flight ٹیسٹ استعمال کریں۔"
        )
    }

    suspend fun uploadVideoFile(
        file: File,
        title: String,
        description: String,
        tags: List<String>,
        oauthAccessToken: String,
        privacyStatus: String = "unlisted",
        madeForKids: Boolean = true,
        onSessionUrl: suspend (String) -> Unit = {},
        onProgress: suspend (bytesSent: Long, bytesTotal: Long) -> Unit = { _, _ -> }
    ): UploadResult = withContext(Dispatchers.IO) {
        val fileErr = validateFileForUpload(file)
        if (fileErr != null) {
            return@withContext UploadResult(false, null, fileErr)
        }
        val token = oauthAccessToken.trim()
        if (token.isEmpty()) {
            return@withContext UploadResult(
                false,
                null,
                "Not connected: YouTube OAuth Access Token (youtube.upload) موجود نہیں۔"
            )
        }
        if (!quotaManager.hasQuota(1600)) {
            return@withContext UploadResult(
                false,
                null,
                "یوٹیوب API کوٹہ ناکافی ہے (videos.insert کے لیے 1600 یونٹس درکار ہیں؛ خرچ: ${quotaManager.getUsedUnits()}/10,000)۔"
            )
        }

        val totalBytes = file.length()
        try {
            val cleanPrivacy = privacyStatus.lowercase().takeIf { it in setOf("public", "unlisted", "private") } ?: "unlisted"
            val metadataJson = JSONObject().apply {
                put("snippet", JSONObject().apply {
                    put("title", title.take(100))
                    put("description", description)
                    put("categoryId", "1")
                    if (tags.isNotEmpty()) {
                        put("tags", JSONArray(tags))
                    }
                })
                put("status", JSONObject().apply {
                    put("privacyStatus", cleanPrivacy)
                    put("selfDeclaredMadeForKids", madeForKids)
                })
            }.toString()

            val initReq = Request.Builder()
                .url("https://www.googleapis.com/upload/youtube/v3/videos?uploadType=resumable&part=snippet,status")
                .addHeader("Authorization", "Bearer $token")
                .addHeader("X-Upload-Content-Length", totalBytes.toString())
                .addHeader("X-Upload-Content-Type", "video/mp4")
                .post(metadataJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            val sessionUrl = client.newCall(initReq).execute().use { resp ->
                val errBody = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val safe = securePrefs.redactSecrets(errBody.take(300))
                    return@withContext UploadResult(
                        false,
                        null,
                        "YouTube Upload Init ناکام (HTTP ${resp.code}): $safe",
                        bytesTotal = totalBytes
                    )
                }
                resp.header("Location") ?: return@withContext UploadResult(
                    false,
                    null,
                    "YouTube Resumable Session URL موصول نہیں ہوا۔",
                    bytesTotal = totalBytes
                )
            }

            quotaManager.consumeUnits(1600)
            onSessionUrl(sessionUrl)
            onProgress(0L, totalBytes)

            var lastReported = 0L
            val progressBody = object : RequestBody() {
                override fun contentType(): MediaType = "video/mp4".toMediaType()
                override fun contentLength(): Long = totalBytes
                override fun writeTo(sink: BufferedSink) {
                    file.source().use { source ->
                        val buffer = okio.Buffer()
                        var uploaded = 0L
                        var read: Long
                        while (source.read(buffer, 16_384L).also { read = it } != -1L) {
                            sink.write(buffer, read)
                            uploaded += read
                            if (uploaded == totalBytes || uploaded - lastReported >= 65_536L) {
                                lastReported = uploaded
                                kotlinx.coroutines.runBlocking {
                                    onProgress(uploaded, totalBytes)
                                }
                            }
                        }
                    }
                }
            }

            val putReq = Request.Builder()
                .url(sessionUrl)
                .put(progressBody)
                .build()

            client.newCall(putReq).execute().use { resp ->
                val rawBody = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val safe = securePrefs.redactSecrets(rawBody.take(300))
                    return@withContext UploadResult(
                        success = false,
                        videoId = null,
                        message = "YouTube Video Upload ناکام (HTTP ${resp.code}): $safe",
                        sessionUrl = sessionUrl,
                        bytesSent = lastReported,
                        bytesTotal = totalBytes
                    )
                }

                onProgress(totalBytes, totalBytes)
                val obj = try { JSONObject(rawBody) } catch (_: Exception) { JSONObject() }
                val videoId = obj.optString("id", "")
                if (videoId.isBlank()) {
                    return@withContext UploadResult(
                        false,
                        null,
                        "اپلوڈ مکمل مگر YouTube نے videoId نہیں بھیجا۔",
                        sessionUrl = sessionUrl,
                        bytesSent = totalBytes,
                        bytesTotal = totalBytes
                    )
                }
                val statusObj = obj.optJSONObject("status")
                val actualUploadStatus = statusObj?.optString("uploadStatus", "uploaded").orEmpty()
                val actualPrivacy = statusObj?.optString("privacyStatus", cleanPrivacy).orEmpty()

                UploadResult(
                    success = true,
                    videoId = videoId,
                    message = "اپلوڈ مکمل! Video ID: $videoId ($actualPrivacy)",
                    uploadStatus = actualUploadStatus,
                    privacyStatus = actualPrivacy,
                    sessionUrl = sessionUrl,
                    bytesSent = totalBytes,
                    bytesTotal = totalBytes
                )
            }
        } catch (e: Exception) {
            val safe = securePrefs.redactSecrets(e.localizedMessage ?: e.javaClass.simpleName)
            UploadResult(false, null, "نیٹ ورک/اپلوڈ ایرر: $safe", bytesTotal = totalBytes)
        }
    }

    suspend fun pollProcessingStatus(
        videoId: String,
        oauthAccessToken: String,
        apiKey: String
    ): ProcessingStatusResult = withContext(Dispatchers.IO) {
        if (videoId.isBlank()) {
            return@withContext ProcessingStatusResult(false, message = "videoId خالی ہے")
        }
        val cleanToken = oauthAccessToken.trim()
        val cleanKey = apiKey.trim()
        if (cleanToken.isEmpty() && cleanKey.isEmpty()) {
            return@withContext ProcessingStatusResult(
                false,
                message = "Not connected: اسٹیٹس چیک کرنے کے لیے OAuth Token یا YouTube API Key درکار ہے۔"
            )
        }

        val url = if (cleanToken.isNotEmpty()) {
            "https://www.googleapis.com/youtube/v3/videos?part=status,processingDetails,snippet&id=$videoId"
        } else {
            "https://www.googleapis.com/youtube/v3/videos?part=status,processingDetails,snippet&id=$videoId&key=$cleanKey"
        }

        val reqBuilder = Request.Builder().url(url).get()
        if (cleanToken.isNotEmpty()) {
            reqBuilder.addHeader("Authorization", "Bearer $cleanToken")
        }

        return@withContext try {
            quotaManager.consumeUnits(1)
            client.newCall(reqBuilder.build()).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val safe = securePrefs.redactSecrets(raw.take(250))
                    return@use ProcessingStatusResult(
                        false,
                        message = "videos.list ناکام (HTTP ${resp.code}): $safe"
                    )
                }
                val root = JSONObject(raw)
                val items = root.optJSONArray("items")
                val item = items?.optJSONObject(0)
                    ?: return@use ProcessingStatusResult(false, message = "YouTube پر ویڈیو $videoId ابھی نظر نہیں آئی")

                val statusObj = item.optJSONObject("status") ?: JSONObject()
                val procObj = item.optJSONObject("processingDetails") ?: JSONObject()
                val uploadStatus = statusObj.optString("uploadStatus", "")
                val privacyStatus = statusObj.optString("privacyStatus", "")
                val rejectionReason = statusObj.optString("rejectionReason", "")
                val failureReason = statusObj.optString("failureReason", "")
                val processingStatus = procObj.optString("processingStatus", "")

                ProcessingStatusResult(
                    success = true,
                    uploadStatus = uploadStatus,
                    privacyStatus = privacyStatus,
                    processingStatus = processingStatus,
                    rejectionReason = rejectionReason,
                    failureReason = failureReason,
                    message = "upload=$uploadStatus, privacy=$privacyStatus, processing=$processingStatus"
                )
            }
        } catch (e: Exception) {
            ProcessingStatusResult(
                false,
                message = securePrefs.redactSecrets(e.localizedMessage ?: e.javaClass.simpleName)
            )
        }
    }

    companion object {
        fun validateFileForUpload(file: File): String? {
            return if (!file.exists() || file.length() <= 0L) {
                "MP4 فائل موجود نہیں یا خالی ہے۔"
            } else {
                null
            }
        }
    }
}
