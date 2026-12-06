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
    private val context: Context? = null,
    private val quotaManager: QuotaManager,
    private val securePrefs: SecurePrefs? = context?.let { SecurePrefs(it) },
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build(),
    private val uploadBaseUrl: String = "https://www.googleapis.com/upload/youtube/v3/videos",
    private val redactor: (String) -> String = { securePrefs?.redactSecrets(it) ?: SecurePrefs.redactRegexSecrets(it) }
) {
    data class UploadResult(
        val success: Boolean,
        val videoId: String?,
        val message: String,
        val uploadStatus: String = "",
        val privacyStatus: String = "",
        val sessionUrl: String = "",
        val bytesSent: Long = 0L,
        val bytesTotal: Long = 0L,
        val isLockedPrivate: Boolean = false,
        val warningUrdu: String = ""
    )

    data class ProcessingStatusResult(
        val success: Boolean,
        val uploadStatus: String = "",
        val privacyStatus: String = "",
        val processingStatus: String = "",
        val rejectionReason: String = "",
        val failureReason: String = "",
        val message: String = "",
        val isLockedPrivate: Boolean = false
    )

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
        maxRetries: Int = 3,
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

        // Strict security & policy rule: upload URLs must NEVER contain API keys
        require(!uploadBaseUrl.contains("key=")) {
            "YouTube API Key must never be used for video upload! Only OAuth Bearer token is permitted."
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

            val initUrl = "$uploadBaseUrl?uploadType=resumable&part=snippet,status"
            val initReq = Request.Builder()
                .url(initUrl)
                .addHeader("Authorization", "Bearer $token")
                .addHeader("X-Upload-Content-Length", totalBytes.toString())
                .addHeader("X-Upload-Content-Type", "video/mp4")
                .post(metadataJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            val sessionUrl = client.newCall(initReq).execute().use { resp ->
                val errBody = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val safe = redactor(errBody.take(300))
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

            // Resumable transfer with retry and exponential backoff
            var bytesUploaded = 0L
            var attempt = 0
            var finalResponseJson: String? = null

            while (attempt <= maxRetries && finalResponseJson == null) {
                try {
                    val currentOffset = bytesUploaded
                    val remainingBytes = totalBytes - currentOffset
                    var lastReported = currentOffset

                    val body = object : RequestBody() {
                        override fun contentType(): MediaType = "video/mp4".toMediaType()
                        override fun contentLength(): Long = remainingBytes
                        override fun writeTo(sink: BufferedSink) {
                            file.source().use { rawSource ->
                                val buffer = okio.Buffer()
                                var skipped = 0L
                                while (skipped < currentOffset) {
                                    val toSkip = minOf(16_384L, currentOffset - skipped)
                                    val read = rawSource.read(buffer, toSkip)
                                    if (read == -1L) break
                                    buffer.clear()
                                    skipped += read
                                }
                                var sentSoFar = currentOffset
                                var read: Long
                                while (rawSource.read(buffer, 16_384L).also { read = it } != -1L) {
                                    sink.write(buffer, read)
                                    sentSoFar += read
                                    if (sentSoFar == totalBytes || sentSoFar - lastReported >= 65_536L) {
                                        lastReported = sentSoFar
                                        bytesUploaded = sentSoFar
                                        kotlinx.coroutines.runBlocking {
                                            onProgress(sentSoFar, totalBytes)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    val putReq = Request.Builder()
                        .url(sessionUrl)
                        .addHeader("Content-Range", "bytes $currentOffset-${totalBytes - 1}/$totalBytes")
                        .put(body)
                        .build()

                    client.newCall(putReq).execute().use { resp ->
                        val code = resp.code
                        val respBody = resp.body?.string().orEmpty()
                        if (code in 200..299) {
                            finalResponseJson = respBody
                        } else if (code == 308) {
                            // Resume Incomplete - query progress range
                            val rangeHeader = resp.header("Range")
                            if (!rangeHeader.isNullOrBlank() && rangeHeader.startsWith("bytes=0-")) {
                                val lastByte = rangeHeader.substringAfter("bytes=0-").toLongOrNull() ?: currentOffset
                                bytesUploaded = lastByte + 1
                            }
                            attempt++
                            if (attempt <= maxRetries) {
                                kotlinx.coroutines.delay(1000L * (1L shl (attempt - 1)))
                            }
                        } else if (code in 500..599 || code == 429) {
                            attempt++
                            if (attempt <= maxRetries) {
                                kotlinx.coroutines.delay(1000L * (1L shl (attempt - 1)))
                                // Query resume offset before retrying
                                val offset = queryUploadProgress(sessionUrl, totalBytes)
                                if (offset >= 0L) {
                                    bytesUploaded = offset
                                }
                            } else {
                                val safe = redactor(respBody.take(300))
                                return@withContext UploadResult(
                                    success = false,
                                    videoId = null,
                                    message = "YouTube Upload ناکام بعد از ریٹرائز (HTTP $code): $safe",
                                    sessionUrl = sessionUrl,
                                    bytesSent = bytesUploaded,
                                    bytesTotal = totalBytes
                                )
                            }
                        } else {
                            val safe = redactor(respBody.take(300))
                            return@withContext UploadResult(
                                success = false,
                                videoId = null,
                                message = "YouTube Upload مسترد (HTTP $code): $safe",
                                sessionUrl = sessionUrl,
                                bytesSent = bytesUploaded,
                                bytesTotal = totalBytes
                            )
                        }
                    }
                } catch (e: Exception) {
                    attempt++
                    if (attempt <= maxRetries) {
                        kotlinx.coroutines.delay(1000L * (1L shl (attempt - 1)))
                        val offset = queryUploadProgress(sessionUrl, totalBytes)
                        if (offset >= 0L) {
                            bytesUploaded = offset
                        }
                    } else {
                        val safe = redactor(e.localizedMessage ?: e.javaClass.simpleName)
                        return@withContext UploadResult(
                            success = false,
                            videoId = null,
                            message = "نیٹ ورک منقطع ہوا بعد از ریٹرائز: $safe",
                            sessionUrl = sessionUrl,
                            bytesSent = bytesUploaded,
                            bytesTotal = totalBytes
                        )
                    }
                }
            }

            if (finalResponseJson == null) {
                return@withContext UploadResult(
                    false,
                    null,
                    "اپلوڈ مکمل نہیں ہو سکا (ری ٹرائیز ختم)۔",
                    sessionUrl = sessionUrl,
                    bytesSent = bytesUploaded,
                    bytesTotal = totalBytes
                )
            }

            onProgress(totalBytes, totalBytes)
            val obj = try { JSONObject(finalResponseJson!!) } catch (_: Exception) { JSONObject() }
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

            // Requirement 5: If YouTube locked the video to private, show red Urdu warning and do NOT report success
            val isLockedPrivate = cleanPrivacy != "private" && actualPrivacy.equals("private", ignoreCase = true)
            if (isLockedPrivate) {
                val warn = "🚨 یوٹیوب نے ویڈیو کو خودکار Private پر لاک کر دیا ہے (API Project Audit / Compliance درکار ہے)۔"
                return@withContext UploadResult(
                    success = false, // DO NOT REPORT SUCCESS!
                    videoId = videoId,
                    message = warn,
                    uploadStatus = actualUploadStatus,
                    privacyStatus = actualPrivacy,
                    sessionUrl = sessionUrl,
                    bytesSent = totalBytes,
                    bytesTotal = totalBytes,
                    isLockedPrivate = true,
                    warningUrdu = warn
                )
            }

            UploadResult(
                success = true,
                videoId = videoId,
                message = "اپلوڈ مکمل! Video ID: $videoId ($actualPrivacy)",
                uploadStatus = actualUploadStatus,
                privacyStatus = actualPrivacy,
                sessionUrl = sessionUrl,
                bytesSent = totalBytes,
                bytesTotal = totalBytes,
                isLockedPrivate = false
            )
        } catch (e: Exception) {
            val safe = redactor(e.localizedMessage ?: e.javaClass.simpleName)
            UploadResult(false, null, "نیٹ ورک/اپلوڈ ایرر: $safe", bytesTotal = totalBytes)
        }
    }

    private fun queryUploadProgress(sessionUrl: String, totalBytes: Long): Long {
        return try {
            val req = Request.Builder()
                .url(sessionUrl)
                .addHeader("Content-Range", "bytes */$totalBytes")
                .put("".toRequestBody())
                .build()
            client.newCall(req).execute().use { resp ->
                val rangeHeader = resp.header("Range")
                if (!rangeHeader.isNullOrBlank() && rangeHeader.startsWith("bytes=0-")) {
                    (rangeHeader.substringAfter("bytes=0-").toLongOrNull() ?: 0L) + 1L
                } else {
                    0L
                }
            }
        } catch (_: Exception) {
            -1L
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
                    val safe = redactor(raw.take(250))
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

                val isLocked = privacyStatus.equals("private", ignoreCase = true)
                ProcessingStatusResult(
                    success = true,
                    uploadStatus = uploadStatus,
                    privacyStatus = privacyStatus,
                    processingStatus = processingStatus,
                    rejectionReason = rejectionReason,
                    failureReason = failureReason,
                    message = "upload=$uploadStatus, privacy=$privacyStatus, processing=$processingStatus",
                    isLockedPrivate = isLocked
                )
            }
        } catch (e: Exception) {
            ProcessingStatusResult(
                false,
                message = redactor(e.localizedMessage ?: e.javaClass.simpleName)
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
