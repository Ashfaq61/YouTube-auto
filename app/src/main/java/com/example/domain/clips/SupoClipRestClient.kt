package com.example.domain.clips

import com.example.data.secure.SecurePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class SupoClipConfig(
    val serverUrl: String,
    val apiKey: String
) {
    fun isConfigured(): Boolean = serverUrl.trim().isNotEmpty() && apiKey.trim().isNotEmpty()
}

data class SupoClipUploadResponse(
    val sourceRef: String,
    val rawFileName: String
)

data class SupoClipTaskStatus(
    val taskId: String,
    val status: String, // queued, processing, completed, failed, cancelled
    val progressPercent: Int,
    val stage: String,
    val errorMessage: String = ""
)

data class SupoClipRemoteClip(
    val remoteClipId: String,
    val remoteTaskId: String,
    val title: String,
    val viralityScore: Int,
    val viralityReason: String,
    val durationSeconds: Double,
    val downloadUrl: String
)

sealed class SupoClipResult<out T> {
    data class Success<T>(val data: T) : SupoClipResult<T>()
    data class Blocked(val reasonUrdu: String) : SupoClipResult<Nothing>()
    data class Error(val httpCode: Int = 0, val message: String) : SupoClipResult<Nothing>()
}

/**
 * REST-only client for self-hosted SupoClip FastAPI backend based strictly on docs/api-reference.md.
 * Zero SupoClip source code is embedded. Own channels only.
 * Never logs or leaks the SupoClip API key; strips auth headers when following external S3 presigned URLs.
 */
class SupoClipRestClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build(),
    private val redactor: (String) -> String = { SecurePrefs.redactRegexSecrets(it) }
) {

    fun validateConfig(config: SupoClipConfig): SupoClipResult.Blocked? {
        val url = config.serverUrl.trim().trimEnd('/')
        val key = config.apiKey.trim()
        if (url.isBlank() || key.isBlank()) {
            return SupoClipResult.Blocked(
                "بلاک شدہ (BLOCKED): Settings میں SupoClip Server URL اور API Key درج کریں۔"
            )
        }
        val parsed = url.toHttpUrlOrNull()
        if (parsed == null || (parsed.scheme != "https" && parsed.scheme != "http")) {
            return SupoClipResult.Blocked(
                "بلاک شدہ (BLOCKED): SupoClip Server URL درست HTTP/HTTPS فارمیٹ میں نہیں ہے۔"
            )
        }
        return null
    }

    private fun redactWithKey(raw: String, apiKey: String): String {
        val withoutKey = if (apiKey.length >= 4) raw.replace(apiKey, "sk_••••REDACTED") else raw
        return redactor(withoutKey)
    }

    private fun normalizedBaseUrl(serverUrl: String): String = serverUrl.trim().trimEnd('/')

    private fun addAuthHeaders(builder: Request.Builder, apiKey: String): Request.Builder {
        val clean = apiKey.trim()
        return builder
            .addHeader("Authorization", "Bearer $clean")
            .addHeader("x-api-key", clean)
    }

    /**
     * GET /tasks/ — Verifies connectivity and API key auth against SupoClip FastAPI backend.
     */
    suspend fun checkConnection(config: SupoClipConfig): SupoClipResult<Int> = withContext(Dispatchers.IO) {
        validateConfig(config)?.let { return@withContext it }
        val base = normalizedBaseUrl(config.serverUrl)
        val req = addAuthHeaders(Request.Builder().url("$base/tasks/").get(), config.apiKey).build()
        try {
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext SupoClipResult.Error(
                        resp.code,
                        "HTTP ${resp.code}: ${redactWithKey(body.take(220), config.apiKey)}"
                    )
                }
                val count = parseTasksCount(body)
                SupoClipResult.Success(count)
            }
        } catch (e: Exception) {
            SupoClipResult.Error(0, redactWithKey(e.localizedMessage ?: e.javaClass.simpleName, config.apiKey))
        }
    }

    /**
     * POST /upload — Uploads a user-owned source MP4 file directly to SupoClip backend.
     */
    suspend fun uploadSourceVideo(
        config: SupoClipConfig,
        videoFile: File
    ): SupoClipResult<SupoClipUploadResponse> = withContext(Dispatchers.IO) {
        validateConfig(config)?.let { return@withContext it }
        if (!videoFile.exists() || videoFile.length() <= 0L) {
            return@withContext SupoClipResult.Blocked("بلاک شدہ: منتخب کردہ ویڈیو فائل موجود نہیں یا خالی ہے۔")
        }

        val base = normalizedBaseUrl(config.serverUrl)
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "file",
                videoFile.name,
                videoFile.asRequestBody("video/mp4".toMediaType())
            )
            .build()

        val req = addAuthHeaders(
            Request.Builder().url("$base/upload").post(multipart),
            config.apiKey
        ).build()

        try {
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext SupoClipResult.Error(
                        resp.code,
                        "Upload ناکام (HTTP ${resp.code}): ${redactWithKey(body.take(240), config.apiKey)}"
                    )
                }
                val parsed = parseUploadResponse(body, videoFile.name)
                    ?: return@withContext SupoClipResult.Error(resp.code, "Upload جواب میں source reference نہیں ملا۔")
                SupoClipResult.Success(parsed)
            }
        } catch (e: Exception) {
            SupoClipResult.Error(0, redactWithKey(e.localizedMessage ?: "Upload failed", config.apiKey))
        }
    }

    /**
     * POST /tasks/ — Creates a new SupoClip processing task for a user-owned source reference.
     */
    suspend fun createClipTask(
        config: SupoClipConfig,
        sourceUrlOrRef: String,
        clipLength: String = "auto",
        instructions: String = ""
    ): SupoClipResult<String> = withContext(Dispatchers.IO) {
        validateConfig(config)?.let { return@withContext it }
        if (sourceUrlOrRef.isBlank()) {
            return@withContext SupoClipResult.Blocked("بلاک شدہ: Task بنانے کے لیے source reference خالی ہے۔")
        }

        val base = normalizedBaseUrl(config.serverUrl)
        val payload = JSONObject().apply {
            put("source", JSONObject().apply {
                put("url", sourceUrlOrRef.trim())
            })
            if (clipLength.isNotBlank()) {
                put("clip_length", clipLength.trim().lowercase())
            }
            if (instructions.isNotBlank()) {
                put("instructions", instructions.trim())
            }
        }.toString()

        val req = addAuthHeaders(
            Request.Builder()
                .url("$base/tasks/")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType())),
            config.apiKey
        ).build()

        try {
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext SupoClipResult.Error(
                        resp.code,
                        "Create Task ناکام (HTTP ${resp.code}): ${redactWithKey(body.take(240), config.apiKey)}"
                    )
                }
                val taskId = parseTaskId(body)
                if (taskId.isBlank()) {
                    return@withContext SupoClipResult.Error(resp.code, "SupoClip نے task_id واپس نہیں کیا۔")
                }
                SupoClipResult.Success(taskId)
            }
        } catch (e: Exception) {
            SupoClipResult.Error(0, redactWithKey(e.localizedMessage ?: "Create task failed", config.apiKey))
        }
    }

    /**
     * GET /tasks/{task_id} — Fetches current task status and metadata.
     */
    suspend fun getTaskStatus(
        config: SupoClipConfig,
        taskId: String
    ): SupoClipResult<SupoClipTaskStatus> = withContext(Dispatchers.IO) {
        validateConfig(config)?.let { return@withContext it }
        val base = normalizedBaseUrl(config.serverUrl)
        val req = addAuthHeaders(
            Request.Builder().url("$base/tasks/${taskId.trim()}").get(),
            config.apiKey
        ).build()

        try {
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext SupoClipResult.Error(
                        resp.code,
                        "Task Status ناکام (HTTP ${resp.code}): ${redactWithKey(body.take(220), config.apiKey)}"
                    )
                }
                SupoClipResult.Success(parseTaskStatus(taskId, body))
            }
        } catch (e: Exception) {
            SupoClipResult.Error(0, redactWithKey(e.localizedMessage ?: "Task status failed", config.apiKey))
        }
    }

    /**
     * GET /tasks/{task_id}/progress — Polls progress endpoint (supports both JSON and SSE data: lines).
     */
    suspend fun getTaskProgress(
        config: SupoClipConfig,
        taskId: String
    ): SupoClipResult<SupoClipTaskStatus> = withContext(Dispatchers.IO) {
        validateConfig(config)?.let { return@withContext it }
        val base = normalizedBaseUrl(config.serverUrl)
        val req = addAuthHeaders(
            Request.Builder()
                .url("$base/tasks/${taskId.trim()}/progress")
                .addHeader("Accept", "text/event-stream, application/json")
                .get(),
            config.apiKey
        ).build()

        try {
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext SupoClipResult.Error(
                        resp.code,
                        "Progress پولنگ ناکام (HTTP ${resp.code}): ${redactWithKey(body.take(220), config.apiKey)}"
                    )
                }
                val jsonPayload = extractLatestJsonFromJsonOrSse(body)
                SupoClipResult.Success(parseTaskStatus(taskId, jsonPayload))
            }
        } catch (e: Exception) {
            SupoClipResult.Error(0, redactWithKey(e.localizedMessage ?: "Progress check failed", config.apiKey))
        }
    }

    /**
     * POST /tasks/{task_id}/resume — Resumes an interrupted or cancelled SupoClip task.
     */
    suspend fun resumeTask(
        config: SupoClipConfig,
        taskId: String
    ): SupoClipResult<SupoClipTaskStatus> = withContext(Dispatchers.IO) {
        validateConfig(config)?.let { return@withContext it }
        val base = normalizedBaseUrl(config.serverUrl)
        val req = addAuthHeaders(
            Request.Builder()
                .url("$base/tasks/${taskId.trim()}/resume")
                .post("{}".toRequestBody("application/json; charset=utf-8".toMediaType())),
            config.apiKey
        ).build()

        try {
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext SupoClipResult.Error(
                        resp.code,
                        "Task Resume ناکام (HTTP ${resp.code}): ${redactWithKey(body.take(220), config.apiKey)}"
                    )
                }
                SupoClipResult.Success(parseTaskStatus(taskId, body))
            }
        } catch (e: Exception) {
            SupoClipResult.Error(0, redactWithKey(e.localizedMessage ?: "Resume failed", config.apiKey))
        }
    }

    /**
     * GET /tasks/{task_id}/clips — Lists all generated clips for a task with virality score & reason.
     */
    suspend fun listTaskClips(
        config: SupoClipConfig,
        taskId: String
    ): SupoClipResult<List<SupoClipRemoteClip>> = withContext(Dispatchers.IO) {
        validateConfig(config)?.let { return@withContext it }
        val base = normalizedBaseUrl(config.serverUrl)
        val req = addAuthHeaders(
            Request.Builder().url("$base/tasks/${taskId.trim()}/clips").get(),
            config.apiKey
        ).build()

        try {
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext SupoClipResult.Error(
                        resp.code,
                        "Clips لسٹ ناکام (HTTP ${resp.code}): ${redactWithKey(body.take(220), config.apiKey)}"
                    )
                }
                SupoClipResult.Success(parseClipsResponse(taskId, body, base))
            }
        } catch (e: Exception) {
            SupoClipResult.Error(0, redactWithKey(e.localizedMessage ?: "List clips failed", config.apiKey))
        }
    }

    /**
     * Downloads a clip MP4 from its returned download_url to destinationFile.
     * Sends API auth headers ONLY when targeting the configured SupoClip host (never leaks key to external S3 URLs).
     */
    suspend fun downloadClipFile(
        config: SupoClipConfig,
        downloadUrl: String,
        destinationFile: File
    ): SupoClipResult<File> = withContext(Dispatchers.IO) {
        validateConfig(config)?.let { return@withContext it }
        if (downloadUrl.isBlank()) {
            return@withContext SupoClipResult.Blocked("بلاک شدہ: Clip کا download_url موجود نہیں۔")
        }

        val base = normalizedBaseUrl(config.serverUrl)
        val resolvedUrl = if (downloadUrl.startsWith("http://") || downloadUrl.startsWith("https://")) {
            downloadUrl
        } else {
            "$base/${downloadUrl.trimStart('/')}"
        }

        val baseHost = base.toHttpUrlOrNull()?.host
        val targetHost = resolvedUrl.toHttpUrlOrNull()?.host
        val reqBuilder = Request.Builder().url(resolvedUrl).get()
        if (baseHost != null && targetHost != null && baseHost.equals(targetHost, ignoreCase = true)) {
            addAuthHeaders(reqBuilder, config.apiKey)
        }

        try {
            destinationFile.parentFile?.mkdirs()
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val err = resp.body?.string().orEmpty()
                    return@withContext SupoClipResult.Error(
                        resp.code,
                        "Download ناکام (HTTP ${resp.code}): ${redactWithKey(err.take(200), config.apiKey)}"
                    )
                }
                val stream = resp.body?.byteStream()
                    ?: return@withContext SupoClipResult.Error(resp.code, "خالی download stream موصول ہوئی۔")
                FileOutputStream(destinationFile).use { fos ->
                    stream.copyTo(fos)
                }
                if (!destinationFile.exists() || destinationFile.length() <= 0L) {
                    return@withContext SupoClipResult.Error(resp.code, "ڈاؤن لوڈ ہونے والی فائل 0 bytes ہے۔")
                }
                SupoClipResult.Success(destinationFile)
            }
        } catch (e: Exception) {
            SupoClipResult.Error(0, redactWithKey(e.localizedMessage ?: "Download failed", config.apiKey))
        }
    }

    internal fun parseTasksCount(raw: String): Int {
        return try {
            val trimmed = raw.trim()
            if (trimmed.startsWith("[")) {
                JSONArray(trimmed).length()
            } else {
                val obj = JSONObject(trimmed)
                obj.optJSONArray("tasks")?.length()
                    ?: obj.optJSONArray("items")?.length()
                    ?: obj.optInt("total", 0)
            }
        } catch (_: Exception) {
            0
        }
    }

    internal fun parseUploadResponse(raw: String, fallbackName: String): SupoClipUploadResponse? {
        return try {
            val obj = JSONObject(raw)
            val ref = obj.optString("url", "")
                .ifBlank { obj.optString("file_url", "") }
                .ifBlank { obj.optString("file_path", "") }
                .ifBlank { obj.optString("path", "") }
                .ifBlank { obj.optString("source_url", "") }
                .ifBlank { obj.optString("id", "") }
            if (ref.isBlank()) return null
            SupoClipUploadResponse(
                sourceRef = ref,
                rawFileName = obj.optString("filename", fallbackName).ifBlank { fallbackName }
            )
        } catch (_: Exception) {
            null
        }
    }

    internal fun parseTaskId(raw: String): String {
        return try {
            val obj = JSONObject(raw)
            obj.optString("task_id", "")
                .ifBlank { obj.optString("id", "") }
        } catch (_: Exception) {
            ""
        }
    }

    internal fun parseTaskStatus(fallbackTaskId: String, raw: String): SupoClipTaskStatus {
        return try {
            val obj = JSONObject(raw)
            val id = obj.optString("task_id", "").ifBlank { obj.optString("id", fallbackTaskId) }
            val status = obj.optString("status", obj.optString("state", "processing")).lowercase()
            val progressRaw = when {
                obj.has("progress") && obj.opt("progress") is Number -> obj.optDouble("progress", 0.0)
                obj.has("percent") -> obj.optDouble("percent", 0.0)
                status == "completed" || status == "done" -> 100.0
                else -> 0.0
            }
            val pct = if (progressRaw in 0.0..1.0 && status != "completed" && progressRaw > 0.0) {
                (progressRaw * 100.0).toInt()
            } else {
                progressRaw.toInt().coerceIn(0, 100)
            }
            val stage = obj.optString("stage", obj.optString("step", obj.optString("message", status)))
            val err = obj.optString("error", obj.optString("error_message", ""))
            SupoClipTaskStatus(
                taskId = id,
                status = status,
                progressPercent = pct,
                stage = stage,
                errorMessage = err
            )
        } catch (_: Exception) {
            SupoClipTaskStatus(fallbackTaskId, "unknown", 0, "Invalid JSON")
        }
    }

    internal fun extractLatestJsonFromJsonOrSse(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("{")) return trimmed
        var lastJson = "{}"
        trimmed.lines().forEach { line ->
            val l = line.trim()
            if (l.startsWith("data:")) {
                val payload = l.removePrefix("data:").trim()
                if (payload.startsWith("{")) {
                    lastJson = payload
                }
            }
        }
        return lastJson
    }

    internal fun parseClipsResponse(taskId: String, raw: String, baseUrl: String): List<SupoClipRemoteClip> {
        val trimmed = raw.trim()
        val arr = try {
            if (trimmed.startsWith("[")) {
                JSONArray(trimmed)
            } else {
                val obj = JSONObject(trimmed)
                obj.optJSONArray("clips") ?: obj.optJSONArray("items") ?: JSONArray()
            }
        } catch (_: Exception) {
            return emptyList()
        }

        val out = mutableListOf<SupoClipRemoteClip>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val clipId = item.optString("id", "").ifBlank { item.optString("clip_id", "clip_$i") }
            val title = item.optString("title", "Clip #${i + 1}").ifBlank { "Clip #${i + 1}" }

            // Handle both top-level virality_score and nested score objects
            val rawScore = when {
                item.has("virality_score") -> item.optDouble("virality_score", 0.0)
                item.has("score") -> item.optDouble("score", 0.0)
                else -> item.optJSONObject("virality")?.optDouble("overall", 0.0) ?: 0.0
            }
            val scoreInt = if (rawScore > 0.0 && rawScore <= 10.0) {
                (rawScore * 10.0).toInt().coerceIn(0, 100)
            } else {
                rawScore.toInt().coerceIn(0, 100)
            }

            val reason = item.optString("virality_reason", "")
                .ifBlank { item.optString("reason", "") }
                .ifBlank { item.optString("hook_reason", "") }
                .ifBlank { item.optJSONObject("virality")?.optString("reason", "").orEmpty() }

            val dur = item.optDouble("duration", item.optDouble("duration_seconds", 0.0))
            val dlRaw = item.optString("download_url", "")
                .ifBlank { item.optString("file_url", "") }
                .ifBlank { item.optString("video_url", "") }
                .ifBlank { item.optString("url", "") }
            val dlResolved = when {
                dlRaw.isBlank() -> ""
                dlRaw.startsWith("http://") || dlRaw.startsWith("https://") -> dlRaw
                else -> "${baseUrl.trimEnd('/')}/${dlRaw.trimStart('/')}"
            }

            out.add(
                SupoClipRemoteClip(
                    remoteClipId = clipId,
                    remoteTaskId = taskId,
                    title = title,
                    viralityScore = scoreInt,
                    viralityReason = reason,
                    durationSeconds = dur,
                    downloadUrl = dlResolved
                )
            )
        }
        return out
    }
}
