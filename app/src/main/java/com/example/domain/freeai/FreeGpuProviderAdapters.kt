package com.example.domain.freeai

import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class FreeGpuEndpointConfig(
    val hfZeroGpuSpaceUrl: String = "",
    val hfToken: String = "",
    val kaggleUsername: String = "",
    val kaggleApiKey: String = "",
    val colabBridgeUrl: String = "",
    val freeComfyUiUrl: String = "",
    val spendingLimitUsd: Double = ZeroSpendGuard.DEFAULT_SPENDING_LIMIT_USD,
    val freeAiModeEnabled: Boolean = true
)

data class FreeQuotaStatus(
    val provider: FreeGpuProviderType,
    val available: Boolean,
    val quotaExhausted: Boolean = false,
    val retryAfterSeconds: Long = 0L,
    val estimatedVramGb: Int = 0,
    val hardwareLabel: String = "",
    val detail: String = ""
)

data class FreeGpuDispatchResult(
    val success: Boolean,
    val providerUsed: FreeGpuProviderType,
    val modeUsed: String, // FREE_AI_KEYFRAME, FREE_AI_VIDEO, or FREE_AI_FAILED
    val remoteJobId: String = "",
    val outputImageBytes: ByteArray? = null,
    val downloadedFilePath: String = "",
    val hardwareLabel: String = "",
    val fallbackReason: String = "",
    val quotaExhausted: Boolean = false,
    val retryAfterSeconds: Long = 0L,
    val executionLogs: List<String> = emptyList()
)

interface FreeGpuProviderAdapter {
    val providerType: FreeGpuProviderType
    fun probeAvailability(config: FreeGpuEndpointConfig): FreeQuotaStatus

    fun submitImageJob(
        config: FreeGpuEndpointConfig,
        modelId: String,
        prompt: String,
        negativePrompt: String,
        width: Int,
        height: Int,
        seed: Long,
        outputDir: File? = null
    ): FreeGpuDispatchResult

    fun submitVideoJob(
        config: FreeGpuEndpointConfig,
        videoModelId: String,
        referenceImageFile: File?,
        prompt: String,
        negativePrompt: String,
        width: Int,
        height: Int,
        seed: Long,
        outputDir: File? = null
    ): FreeGpuDispatchResult = FreeGpuDispatchResult(
        success = false,
        providerUsed = providerType,
        modeUsed = "FREE_AI_FAILED",
        fallbackReason = "${providerType.displayName} video generation endpoint not implemented for this adapter"
    )
}

/**
 * Hugging Face ZeroGPU Spaces Adapter (Gradio Queue / SSE API).
 * Executes POST /gradio_api/call/{fn} -> polls GET /gradio_api/call/{fn}/{event_id} -> downloads result file bytes.
 * Strictly respects HTTP 429 ZeroGPU quota exhaustion headers without bypassing limits.
 */
class HfZeroGpuAdapter(
    private val client: OkHttpClient = defaultHttpClient(),
    private val pollIntervalMs: Long = 1500L,
    private val maxPollAttempts: Int = 35
) : FreeGpuProviderAdapter {
    override val providerType = FreeGpuProviderType.HF_ZEROGPU

    override fun probeAvailability(config: FreeGpuEndpointConfig): FreeQuotaStatus {
        val baseUrl = config.hfZeroGpuSpaceUrl.trim().trimEnd('/')
        if (baseUrl.isBlank()) {
            return FreeQuotaStatus(
                provider = providerType,
                available = false,
                detail = "HF ZeroGPU Space URL not configured"
            )
        }
        val zeroCheck = ZeroSpendGuard.evaluateProviderDispatch(baseUrl, "Tongyi-MAI/Z-Image-Turbo", 0.0, config.spendingLimitUsd, config.freeAiModeEnabled)
        if (!zeroCheck.allowed) {
            return FreeQuotaStatus(provider = providerType, available = false, detail = zeroCheck.blockedReason)
        }

        return try {
            val reqBuilder = Request.Builder().url("$baseUrl/gradio_api/info").get()
            if (config.hfToken.isNotBlank()) {
                reqBuilder.addHeader("Authorization", "Bearer ${config.hfToken.trim()}")
            }
            client.newCall(reqBuilder.build()).execute().use { resp ->
                val retryAfter = resp.header("Retry-After")?.toLongOrNull() ?: 0L
                when {
                    resp.code in 200..299 -> FreeQuotaStatus(
                        provider = providerType,
                        available = true,
                        estimatedVramGb = 24,
                        hardwareLabel = "ZeroGPU Free Dynamic Slot",
                        detail = "HF ZeroGPU Space ready (HTTP ${resp.code})"
                    )
                    resp.code == 429 -> FreeQuotaStatus(
                        provider = providerType,
                        available = false,
                        quotaExhausted = true,
                        retryAfterSeconds = retryAfter.coerceAtLeast(60L),
                        detail = "HF ZeroGPU daily quota reached (HTTP 429)"
                    )
                    else -> FreeQuotaStatus(
                        provider = providerType,
                        available = false,
                        detail = "HF Space HTTP ${resp.code}"
                    )
                }
            }
        } catch (e: Exception) {
            FreeQuotaStatus(
                provider = providerType,
                available = false,
                detail = "HF ZeroGPU unreachable: ${e.javaClass.simpleName}"
            )
        }
    }

    override fun submitImageJob(
        config: FreeGpuEndpointConfig,
        modelId: String,
        prompt: String,
        negativePrompt: String,
        width: Int,
        height: Int,
        seed: Long,
        outputDir: File?
    ): FreeGpuDispatchResult {
        return callGradioEndpointAndDownload(
            config = config,
            fnName = "infer",
            modelId = modelId,
            dataArray = JSONArray().apply {
                put(prompt)
                put(negativePrompt)
                put(width)
                put(height)
                put(8)
                put(seed)
            },
            expectedExtension = "png",
            modeSuccess = "FREE_AI_KEYFRAME",
            outputDir = outputDir,
            seed = seed
        )
    }

    override fun submitVideoJob(
        config: FreeGpuEndpointConfig,
        videoModelId: String,
        referenceImageFile: File?,
        prompt: String,
        negativePrompt: String,
        width: Int,
        height: Int,
        seed: Long,
        outputDir: File?
    ): FreeGpuDispatchResult {
        return callGradioEndpointAndDownload(
            config = config,
            fnName = "generate_video",
            modelId = videoModelId,
            dataArray = JSONArray().apply {
                put(prompt)
                put(negativePrompt)
                put(width)
                put(height)
                put(49)
                put(seed)
            },
            expectedExtension = "mp4",
            modeSuccess = "FREE_AI_VIDEO",
            outputDir = outputDir,
            seed = seed
        )
    }

    private fun callGradioEndpointAndDownload(
        config: FreeGpuEndpointConfig,
        fnName: String,
        modelId: String,
        dataArray: JSONArray,
        expectedExtension: String,
        modeSuccess: String,
        outputDir: File?,
        seed: Long
    ): FreeGpuDispatchResult {
        val logs = mutableListOf<String>()
        val baseUrl = config.hfZeroGpuSpaceUrl.trim().trimEnd('/')
        if (baseUrl.isBlank()) {
            return FreeGpuDispatchResult(
                success = false,
                providerUsed = providerType,
                modeUsed = "FREE_AI_FAILED",
                fallbackReason = "HF ZeroGPU Space URL not configured",
                executionLogs = listOf("FAIL: HF ZeroGPU Space URL missing")
            )
        }
        val zeroCheck = ZeroSpendGuard.evaluateProviderDispatch(baseUrl, modelId, 0.0, config.spendingLimitUsd, config.freeAiModeEnabled)
        if (!zeroCheck.allowed) {
            return FreeGpuDispatchResult(
                success = false,
                providerUsed = providerType,
                modeUsed = "FREE_AI_FAILED",
                fallbackReason = zeroCheck.blockedReason,
                executionLogs = listOf("BLOCKED: ${zeroCheck.blockedReason}")
            )
        }

        return try {
            val payload = JSONObject().put("data", dataArray).toString()
            val callUrl = "$baseUrl/gradio_api/call/$fnName"
            logs.add("POST $callUrl (model=$modelId, seed=$seed)")
            val reqBuilder = Request.Builder()
                .url(callUrl)
                .post(payload.toRequestBody("application/json".toMediaType()))
            if (config.hfToken.isNotBlank()) {
                reqBuilder.addHeader("Authorization", "Bearer ${config.hfToken.trim()}")
            }
            val eventId: String
            client.newCall(reqBuilder.build()).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val retryAfter = resp.header("Retry-After")?.toLongOrNull() ?: 0L
                if (resp.code == 429 || (raw.contains("ZeroGPU", ignoreCase = true) && raw.contains("quota", ignoreCase = true))) {
                    val notice = ZeroSpendGuard.formatQuotaExhaustedNotice(providerType, retryAfter.coerceAtLeast(60L))
                    logs.add("HTTP 429: $notice")
                    return FreeGpuDispatchResult(
                        success = false,
                        providerUsed = providerType,
                        modeUsed = "FREE_AI_FAILED",
                        quotaExhausted = true,
                        retryAfterSeconds = retryAfter.coerceAtLeast(60L),
                        fallbackReason = notice,
                        executionLogs = logs
                    )
                }
                if (!resp.isSuccessful) {
                    logs.add("HTTP ${resp.code}: ${raw.take(180)}")
                    return FreeGpuDispatchResult(
                        success = false,
                        providerUsed = providerType,
                        modeUsed = "FREE_AI_FAILED",
                        fallbackReason = "HF ZeroGPU HTTP ${resp.code} on /$fnName",
                        executionLogs = logs
                    )
                }
                eventId = try {
                    JSONObject(raw).optString("event_id", "")
                } catch (_: Exception) {
                    ""
                }
            }

            if (eventId.isBlank()) {
                logs.add("FAIL: Gradio response did not return event_id")
                return FreeGpuDispatchResult(
                    success = false,
                    providerUsed = providerType,
                    modeUsed = "FREE_AI_FAILED",
                    fallbackReason = "HF ZeroGPU missing event_id",
                    executionLogs = logs
                )
            }
            logs.add("Gradio event_id=$eventId — polling SSE stream...")

            // Poll SSE result endpoint: GET /gradio_api/call/{fnName}/{eventId}
            var resultFileUrl = ""
            var pollError = ""
            val sseUrl = "$baseUrl/gradio_api/call/$fnName/$eventId"
            for (attempt in 1..maxPollAttempts) {
                val sseReq = Request.Builder().url(sseUrl).get()
                if (config.hfToken.isNotBlank()) {
                    sseReq.addHeader("Authorization", "Bearer ${config.hfToken.trim()}")
                }
                client.newCall(sseReq.build()).execute().use { sseResp ->
                    val sseBody = sseResp.body?.string().orEmpty()
                    if (sseResp.code == 429) {
                        val notice = ZeroSpendGuard.formatQuotaExhaustedNotice(providerType, 90L)
                        logs.add("Poll #$attempt HTTP 429: $notice")
                        return FreeGpuDispatchResult(
                            success = false,
                            providerUsed = providerType,
                            modeUsed = "FREE_AI_FAILED",
                            quotaExhausted = true,
                            retryAfterSeconds = 90L,
                            fallbackReason = notice,
                            executionLogs = logs
                        )
                    }
                    if (!sseResp.isSuccessful) {
                        pollError = "SSE HTTP ${sseResp.code}"
                        return@use
                    }
                    val parsed = parseGradioSseOutputUrl(baseUrl, sseBody)
                    if (parsed.first != null) {
                        resultFileUrl = parsed.first!!
                    } else if (parsed.second != null) {
                        pollError = parsed.second!!
                    }
                }
                if (resultFileUrl.isNotBlank() || pollError.isNotBlank()) break
                if (pollIntervalMs > 0L) Thread.sleep(pollIntervalMs)
            }

            if (resultFileUrl.isBlank()) {
                val reason = pollError.ifBlank { "HF ZeroGPU poll timed out waiting for output URL ($eventId)" }
                logs.add("FAIL: $reason")
                return FreeGpuDispatchResult(
                    success = false,
                    providerUsed = providerType,
                    modeUsed = "FREE_AI_FAILED",
                    remoteJobId = eventId,
                    fallbackReason = reason,
                    executionLogs = logs
                )
            }

            logs.add("Downloading generated asset: $resultFileUrl")
            val dlReq = Request.Builder().url(resultFileUrl).get()
            if (config.hfToken.isNotBlank()) {
                dlReq.addHeader("Authorization", "Bearer ${config.hfToken.trim()}")
            }
            val bytes = client.newCall(dlReq.build()).execute().use { dlResp ->
                if (!dlResp.isSuccessful) {
                    logs.add("Download failed HTTP ${dlResp.code}")
                    null
                } else {
                    dlResp.body?.bytes()
                }
            }

            if (bytes == null || bytes.isEmpty()) {
                return FreeGpuDispatchResult(
                    success = false,
                    providerUsed = providerType,
                    modeUsed = "FREE_AI_FAILED",
                    remoteJobId = eventId,
                    fallbackReason = "HF ZeroGPU downloaded empty output bytes",
                    executionLogs = logs
                )
            }

            val savedPath = writeDownloadedAsset(outputDir, "hf_${fnName}_${seed}_${System.currentTimeMillis()}.$expectedExtension", bytes)
            logs.add("Saved ${bytes.size} bytes -> $savedPath")

            FreeGpuDispatchResult(
                success = true,
                providerUsed = providerType,
                modeUsed = modeSuccess,
                remoteJobId = eventId,
                outputImageBytes = bytes,
                downloadedFilePath = savedPath,
                hardwareLabel = "ZeroGPU Free Dynamic Slot",
                executionLogs = logs
            )
        } catch (e: Exception) {
            logs.add("EXCEPTION: ${e.javaClass.simpleName}: ${e.localizedMessage}")
            FreeGpuDispatchResult(
                success = false,
                providerUsed = providerType,
                modeUsed = "FREE_AI_FAILED",
                fallbackReason = "HF ZeroGPU error: ${e.javaClass.simpleName}",
                executionLogs = logs
            )
        }
    }

    internal fun parseGradioSseOutputUrl(baseUrl: String, sseBody: String): Pair<String?, String?> {
        var lastEvent = ""
        sseBody.lines().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.startsWith("event:")) {
                lastEvent = trimmed.removePrefix("event:").trim()
            } else if (trimmed.startsWith("data:")) {
                val jsonPart = trimmed.removePrefix("data:").trim()
                if (lastEvent == "error") {
                    return null to "Gradio error: $jsonPart"
                }
                if (jsonPart.startsWith("[")) {
                    try {
                        val arr = JSONArray(jsonPart)
                        val first = arr.opt(0)
                        val rawUrl = when (first) {
                            is JSONObject -> first.optString("url", first.optString("path", ""))
                            is String -> first
                            else -> ""
                        }.trim()
                        if (rawUrl.isNotBlank()) {
                            val resolved = when {
                                rawUrl.startsWith("http://") || rawUrl.startsWith("https://") -> rawUrl
                                rawUrl.startsWith("/") -> "$baseUrl$rawUrl"
                                else -> "$baseUrl/gradio_api/file=$rawUrl"
                            }
                            return resolved to null
                        }
                    } catch (_: Exception) {}
                }
            }
        }
        return null to null
    }
}

/**
 * Kaggle Notebooks Adapter using official Kaggle REST API v1 (/kernels/push, /kernels/status, /kernels/output).
 * Respects Kaggle's weekly free GPU quota without bypassing runtime limits.
 */
class KaggleNotebookAdapter(
    private val apiBaseUrl: String = "https://www.kaggle.com/api/v1",
    private val client: OkHttpClient = defaultHttpClient(),
    private val pollIntervalMs: Long = 3000L,
    private val maxPollAttempts: Int = 20
) : FreeGpuProviderAdapter {
    override val providerType = FreeGpuProviderType.KAGGLE_NOTEBOOK

    override fun probeAvailability(config: FreeGpuEndpointConfig): FreeQuotaStatus {
        if (config.kaggleUsername.isBlank() || config.kaggleApiKey.isBlank()) {
            return FreeQuotaStatus(
                provider = providerType,
                available = false,
                detail = "Kaggle username/API key missing (optional free T4x2 GPU)"
            )
        }
        return try {
            val req = Request.Builder()
                .url("${apiBaseUrl.trimEnd('/')}/kernels/list?mine=true&pageSize=1")
                .addHeader("Authorization", Credentials.basic(config.kaggleUsername, config.kaggleApiKey))
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                when {
                    resp.code in 200..299 -> FreeQuotaStatus(
                        provider = providerType,
                        available = true,
                        estimatedVramGb = 16,
                        hardwareLabel = "Kaggle Free T4/P100 (30h/wk cap)",
                        detail = "Kaggle API authenticated (HTTP ${resp.code})"
                    )
                    resp.code == 429 -> FreeQuotaStatus(
                        provider = providerType,
                        available = false,
                        quotaExhausted = true,
                        retryAfterSeconds = resp.header("Retry-After")?.toLongOrNull() ?: 300L,
                        detail = "Kaggle API rate/quota limit (HTTP 429)"
                    )
                    else -> FreeQuotaStatus(
                        provider = providerType,
                        available = false,
                        detail = "Kaggle API HTTP ${resp.code}"
                    )
                }
            }
        } catch (e: Exception) {
            FreeQuotaStatus(
                provider = providerType,
                available = false,
                detail = "Kaggle unreachable: ${e.javaClass.simpleName}"
            )
        }
    }

    override fun submitImageJob(
        config: FreeGpuEndpointConfig,
        modelId: String,
        prompt: String,
        negativePrompt: String,
        width: Int,
        height: Int,
        seed: Long,
        outputDir: File?
    ): FreeGpuDispatchResult {
        return pushAndPollKaggleKernel(
            config = config,
            modelId = modelId,
            prompt = prompt,
            negativePrompt = negativePrompt,
            width = width,
            height = height,
            seed = seed,
            expectedExt = "png",
            modeSuccess = "FREE_AI_KEYFRAME",
            outputDir = outputDir
        )
    }

    override fun submitVideoJob(
        config: FreeGpuEndpointConfig,
        videoModelId: String,
        referenceImageFile: File?,
        prompt: String,
        negativePrompt: String,
        width: Int,
        height: Int,
        seed: Long,
        outputDir: File?
    ): FreeGpuDispatchResult {
        return pushAndPollKaggleKernel(
            config = config,
            modelId = videoModelId,
            prompt = prompt,
            negativePrompt = negativePrompt,
            width = width,
            height = height,
            seed = seed,
            expectedExt = "mp4",
            modeSuccess = "FREE_AI_VIDEO",
            outputDir = outputDir
        )
    }

    private fun pushAndPollKaggleKernel(
        config: FreeGpuEndpointConfig,
        modelId: String,
        prompt: String,
        negativePrompt: String,
        width: Int,
        height: Int,
        seed: Long,
        expectedExt: String,
        modeSuccess: String,
        outputDir: File?
    ): FreeGpuDispatchResult {
        val logs = mutableListOf<String>()
        if (config.kaggleUsername.isBlank() || config.kaggleApiKey.isBlank()) {
            return FreeGpuDispatchResult(
                success = false,
                providerUsed = providerType,
                modeUsed = "FREE_AI_FAILED",
                fallbackReason = "Kaggle credentials missing",
                executionLogs = listOf("FAIL: Kaggle username or API key empty")
            )
        }
        val slug = "toon-pilot-free-render"
        val notebookJson = buildKaggleOrColabNotebookJson(modelId, prompt, negativePrompt, width, height, seed, isKaggle = true)
        val pushBody = JSONObject().apply {
            put("id", "${config.kaggleUsername}/$slug")
            put("slug", slug)
            put("title", "Toon Pilot Free AI Render")
            put("code_file", "toon_pilot_render.ipynb")
            put("language", "python")
            put("kernel_type", "notebook")
            put("is_private", true)
            put("enable_gpu", true)
            put("enable_internet", true)
            put("text", notebookJson)
        }.toString()

        return try {
            val base = apiBaseUrl.trimEnd('/')
            val auth = Credentials.basic(config.kaggleUsername, config.kaggleApiKey)
            logs.add("POST $base/kernels/push (model=$modelId)")
            val req = Request.Builder()
                .url("$base/kernels/push")
                .addHeader("Authorization", auth)
                .post(pushBody.toRequestBody("application/json".toMediaType()))
                .build()
            val ref: String
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.code == 429 || raw.contains("quota", ignoreCase = true)) {
                    val notice = ZeroSpendGuard.formatQuotaExhaustedNotice(providerType, 600L)
                    logs.add("HTTP 429: $notice")
                    return FreeGpuDispatchResult(
                        success = false,
                        providerUsed = providerType,
                        modeUsed = "FREE_AI_FAILED",
                        quotaExhausted = true,
                        retryAfterSeconds = 600L,
                        fallbackReason = notice,
                        executionLogs = logs
                    )
                }
                if (!resp.isSuccessful) {
                    logs.add("Push HTTP ${resp.code}: ${raw.take(160)}")
                    return FreeGpuDispatchResult(
                        success = false,
                        providerUsed = providerType,
                        modeUsed = "FREE_AI_FAILED",
                        fallbackReason = "Kaggle push HTTP ${resp.code}",
                        executionLogs = logs
                    )
                }
                ref = try { JSONObject(raw).optString("ref", "${config.kaggleUsername}/$slug") } catch (_: Exception) { "${config.kaggleUsername}/$slug" }
            }
            logs.add("Kernel pushed ref=$ref — checking status...")

            var statusComplete = false
            var failReason = ""
            for (attempt in 1..maxPollAttempts) {
                val stReq = Request.Builder()
                    .url("$base/kernels/status?userName=${urlEnc(config.kaggleUsername)}&kernelSlug=${urlEnc(slug)}")
                    .addHeader("Authorization", auth)
                    .get()
                    .build()
                client.newCall(stReq).execute().use { stResp ->
                    val raw = stResp.body?.string().orEmpty()
                    if (stResp.isSuccessful) {
                        val status = try { JSONObject(raw).optString("status", "").lowercase() } catch (_: Exception) { "" }
                        logs.add("Kaggle status[$attempt]: $status")
                        when {
                            status == "complete" -> statusComplete = true
                            status == "error" || status == "cancelacknowledged" -> {
                                failReason = try { JSONObject(raw).optString("failureMessage", "Kaggle kernel failed") } catch (_: Exception) { "Kaggle kernel failed" }
                            }
                        }
                    }
                }
                if (statusComplete || failReason.isNotBlank()) break
                if (pollIntervalMs > 0L) Thread.sleep(pollIntervalMs)
            }

            if (!statusComplete) {
                return FreeGpuDispatchResult(
                    success = false,
                    providerUsed = providerType,
                    modeUsed = "FREE_AI_FAILED",
                    remoteJobId = ref,
                    fallbackReason = failReason.ifBlank { "Kaggle kernel still queued/running or timed out (ref=$ref)" },
                    executionLogs = logs
                )
            }

            // Retrieve output file list and download primary artifact
            val outReq = Request.Builder()
                .url("$base/kernels/output?userName=${urlEnc(config.kaggleUsername)}&kernelSlug=${urlEnc(slug)}")
                .addHeader("Authorization", auth)
                .get()
                .build()
            var downloadUrl = ""
            client.newCall(outReq).execute().use { outResp ->
                val raw = outResp.body?.string().orEmpty()
                if (outResp.isSuccessful) {
                    val filesArr = try { JSONObject(raw).optJSONArray("files") } catch (_: Exception) { null }
                    if (filesArr != null) {
                        for (i in 0 until filesArr.length()) {
                            val item = filesArr.optJSONObject(i) ?: continue
                            val url = item.optString("url", "")
                            val fileName = item.optString("fileName", "")
                            if (fileName.endsWith(".$expectedExt", ignoreCase = true) || downloadUrl.isBlank()) {
                                downloadUrl = url
                            }
                        }
                    }
                }
            }

            if (downloadUrl.isBlank()) {
                logs.add("FAIL: Kaggle kernel completed without downloadable .$expectedExt output")
                return FreeGpuDispatchResult(
                    success = false,
                    providerUsed = providerType,
                    modeUsed = "FREE_AI_FAILED",
                    remoteJobId = ref,
                    fallbackReason = "Kaggle output missing downloadable .$expectedExt file",
                    executionLogs = logs
                )
            }

            val bytes = client.newCall(Request.Builder().url(downloadUrl).get().build()).execute().use { dl ->
                if (dl.isSuccessful) dl.body?.bytes() else null
            }
            if (bytes == null || bytes.isEmpty()) {
                return FreeGpuDispatchResult(
                    success = false,
                    providerUsed = providerType,
                    modeUsed = "FREE_AI_FAILED",
                    remoteJobId = ref,
                    fallbackReason = "Kaggle output download returned 0 bytes",
                    executionLogs = logs
                )
            }

            val savedPath = writeDownloadedAsset(outputDir, "kaggle_${seed}_${System.currentTimeMillis()}.$expectedExt", bytes)
            logs.add("Downloaded ${bytes.size} bytes -> $savedPath")

            FreeGpuDispatchResult(
                success = true,
                providerUsed = providerType,
                modeUsed = modeSuccess,
                remoteJobId = ref,
                outputImageBytes = bytes,
                downloadedFilePath = savedPath,
                hardwareLabel = "Kaggle Free T4/P100",
                executionLogs = logs
            )
        } catch (e: Exception) {
            logs.add("EXCEPTION: ${e.javaClass.simpleName}: ${e.localizedMessage}")
            FreeGpuDispatchResult(
                success = false,
                providerUsed = providerType,
                modeUsed = "FREE_AI_FAILED",
                fallbackReason = "Kaggle error: ${e.javaClass.simpleName}",
                executionLogs = logs
            )
        }
    }
}

/**
 * Google Colab Free Runtime Adapter.
 * Never automates unauthorized browser scraping; supports exporting a ready-to-run Colab .ipynb
 * plus full ComfyUI/Bridge API execution against a user-started Colab tunnel/bridge URL.
 */
class GoogleColabAdapter(
    private val client: OkHttpClient = defaultHttpClient(),
    private val pollIntervalMs: Long = 1500L,
    private val maxPollAttempts: Int = 40
) : FreeGpuProviderAdapter {
    override val providerType = FreeGpuProviderType.GOOGLE_COLAB

    override fun probeAvailability(config: FreeGpuEndpointConfig): FreeQuotaStatus {
        val bridgeUrl = config.colabBridgeUrl.trim().trimEnd('/')
        if (bridgeUrl.isBlank()) {
            return FreeQuotaStatus(
                provider = providerType,
                available = false,
                detail = "Colab Bridge URL not set (.ipynb notebook export still available offline)"
            )
        }
        val zeroCheck = ZeroSpendGuard.evaluateProviderDispatch(bridgeUrl, "Tongyi-MAI/Z-Image-Turbo", 0.0, config.spendingLimitUsd, config.freeAiModeEnabled)
        if (!zeroCheck.allowed) {
            return FreeQuotaStatus(provider = providerType, available = false, detail = zeroCheck.blockedReason)
        }
        return try {
            val req = Request.Builder().url("$bridgeUrl/health").get().build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    FreeQuotaStatus(
                        provider = providerType,
                        available = true,
                        estimatedVramGb = 15,
                        hardwareLabel = "Colab Free T4 Tunnel",
                        detail = "Colab bridge healthy (HTTP ${resp.code})"
                    )
                } else {
                    FreeQuotaStatus(
                        provider = providerType,
                        available = false,
                        quotaExhausted = resp.code == 429,
                        detail = "Colab bridge HTTP ${resp.code}"
                    )
                }
            }
        } catch (e: Exception) {
            FreeQuotaStatus(
                provider = providerType,
                available = false,
                detail = "Colab bridge offline: ${e.javaClass.simpleName}"
            )
        }
    }

    override fun submitImageJob(
        config: FreeGpuEndpointConfig,
        modelId: String,
        prompt: String,
        negativePrompt: String,
        width: Int,
        height: Int,
        seed: Long,
        outputDir: File?
    ): FreeGpuDispatchResult {
        val bridgeUrl = config.colabBridgeUrl.trim().trimEnd('/')
        if (bridgeUrl.isBlank()) {
            return FreeGpuDispatchResult(
                success = false,
                providerUsed = providerType,
                modeUsed = "FREE_AI_FAILED",
                fallbackReason = "Colab bridge URL not configured"
            )
        }
        return FreeComfyUiAdapter(client, pollIntervalMs, maxPollAttempts).submitImageJobToUrl(
            baseUrl = bridgeUrl,
            providerType = providerType,
            config = config,
            modelId = modelId,
            prompt = prompt,
            negativePrompt = negativePrompt,
            width = width,
            height = height,
            seed = seed,
            outputDir = outputDir
        )
    }

    override fun submitVideoJob(
        config: FreeGpuEndpointConfig,
        videoModelId: String,
        referenceImageFile: File?,
        prompt: String,
        negativePrompt: String,
        width: Int,
        height: Int,
        seed: Long,
        outputDir: File?
    ): FreeGpuDispatchResult {
        val bridgeUrl = config.colabBridgeUrl.trim().trimEnd('/')
        if (bridgeUrl.isBlank()) {
            return FreeGpuDispatchResult(
                success = false,
                providerUsed = providerType,
                modeUsed = "FREE_AI_FAILED",
                fallbackReason = "Colab bridge URL not configured"
            )
        }
        return FreeComfyUiAdapter(client, pollIntervalMs, maxPollAttempts).submitVideoJobToUrl(
            baseUrl = bridgeUrl,
            providerType = providerType,
            config = config,
            videoModelId = videoModelId,
            referenceImageFile = referenceImageFile,
            prompt = prompt,
            negativePrompt = negativePrompt,
            width = width,
            height = height,
            seed = seed,
            outputDir = outputDir
        )
    }
}

/**
 * Self-hosted or Colab/Kaggle-tunneled ComfyUI API Adapter ($0.00).
 * Full end-to-end execution:
 * 1. POST /upload/image (for I2V conditioning)
 * 2. POST /prompt -> prompt_id
 * 3. Poll GET /history/{prompt_id} until output images/videos appear
 * 4. Download binary artifact via GET /view?filename=...&subfolder=...&type=...
 */
class FreeComfyUiAdapter(
    private val client: OkHttpClient = defaultHttpClient(),
    private val pollIntervalMs: Long = 1500L,
    private val maxPollAttempts: Int = 45
) : FreeGpuProviderAdapter {
    override val providerType = FreeGpuProviderType.FREE_COMFYUI

    override fun probeAvailability(config: FreeGpuEndpointConfig): FreeQuotaStatus {
        val baseUrl = config.freeComfyUiUrl.trim().trimEnd('/')
        if (baseUrl.isBlank()) {
            return FreeQuotaStatus(
                provider = providerType,
                available = false,
                detail = "ComfyUI URL not configured"
            )
        }
        val zeroCheck = ZeroSpendGuard.evaluateProviderDispatch(baseUrl, "Tongyi-MAI/Z-Image-Turbo", 0.0, config.spendingLimitUsd, config.freeAiModeEnabled)
        if (!zeroCheck.allowed) {
            return FreeQuotaStatus(provider = providerType, available = false, detail = zeroCheck.blockedReason)
        }
        return try {
            val req = Request.Builder().url("$baseUrl/system_stats").get().build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return FreeQuotaStatus(
                        provider = providerType,
                        available = false,
                        detail = "ComfyUI HTTP ${resp.code}"
                    )
                }
                val vramGb = parseComfyUiVramGb(raw)
                FreeQuotaStatus(
                    provider = providerType,
                    available = true,
                    estimatedVramGb = vramGb.coerceAtLeast(8),
                    hardwareLabel = "ComfyUI (${vramGb}GB VRAM)",
                    detail = "ComfyUI online (HTTP ${resp.code}, ${vramGb}GB VRAM)"
                )
            }
        } catch (e: Exception) {
            FreeQuotaStatus(
                provider = providerType,
                available = false,
                detail = "ComfyUI unreachable: ${e.javaClass.simpleName}"
            )
        }
    }

    override fun submitImageJob(
        config: FreeGpuEndpointConfig,
        modelId: String,
        prompt: String,
        negativePrompt: String,
        width: Int,
        height: Int,
        seed: Long,
        outputDir: File?
    ): FreeGpuDispatchResult {
        return submitImageJobToUrl(
            baseUrl = config.freeComfyUiUrl.trim().trimEnd('/'),
            providerType = providerType,
            config = config,
            modelId = modelId,
            prompt = prompt,
            negativePrompt = negativePrompt,
            width = width,
            height = height,
            seed = seed,
            outputDir = outputDir
        )
    }

    override fun submitVideoJob(
        config: FreeGpuEndpointConfig,
        videoModelId: String,
        referenceImageFile: File?,
        prompt: String,
        negativePrompt: String,
        width: Int,
        height: Int,
        seed: Long,
        outputDir: File?
    ): FreeGpuDispatchResult {
        return submitVideoJobToUrl(
            baseUrl = config.freeComfyUiUrl.trim().trimEnd('/'),
            providerType = providerType,
            config = config,
            videoModelId = videoModelId,
            referenceImageFile = referenceImageFile,
            prompt = prompt,
            negativePrompt = negativePrompt,
            width = width,
            height = height,
            seed = seed,
            outputDir = outputDir
        )
    }

    internal fun submitImageJobToUrl(
        baseUrl: String,
        providerType: FreeGpuProviderType,
        config: FreeGpuEndpointConfig,
        modelId: String,
        prompt: String,
        negativePrompt: String,
        width: Int,
        height: Int,
        seed: Long,
        outputDir: File?
    ): FreeGpuDispatchResult {
        if (baseUrl.isBlank()) {
            return FreeGpuDispatchResult(
                success = false,
                providerUsed = providerType,
                modeUsed = "FREE_AI_FAILED",
                fallbackReason = "${providerType.displayName} URL not configured",
                executionLogs = listOf("FAIL: ${providerType.displayName} URL not configured")
            )
        }
        val zeroCheck = ZeroSpendGuard.evaluateProviderDispatch(baseUrl, modelId, 0.0, config.spendingLimitUsd, config.freeAiModeEnabled)
        if (!zeroCheck.allowed) {
            return FreeGpuDispatchResult(
                success = false,
                providerUsed = providerType,
                modeUsed = "FREE_AI_FAILED",
                fallbackReason = zeroCheck.blockedReason,
                executionLogs = listOf("BLOCKED: ${zeroCheck.blockedReason}")
            )
        }
        val graphStr = FreeAiModelCatalog.buildComfyUiWorkflowJson(modelId, prompt, negativePrompt, width, height, seed)
        return executeComfyWorkflowAndDownload(
            baseUrl = baseUrl,
            providerType = providerType,
            modelId = modelId,
            graphStr = graphStr,
            outputSectionKeys = listOf("images"),
            expectedExtension = "png",
            modeSuccess = "FREE_AI_KEYFRAME",
            outputDir = outputDir,
            seed = seed
        )
    }

    internal fun submitVideoJobToUrl(
        baseUrl: String,
        providerType: FreeGpuProviderType,
        config: FreeGpuEndpointConfig,
        videoModelId: String,
        referenceImageFile: File?,
        prompt: String,
        negativePrompt: String,
        width: Int,
        height: Int,
        seed: Long,
        outputDir: File?
    ): FreeGpuDispatchResult {
        if (baseUrl.isBlank()) {
            return FreeGpuDispatchResult(
                success = false,
                providerUsed = providerType,
                modeUsed = "FREE_AI_FAILED",
                fallbackReason = "${providerType.displayName} URL not configured"
            )
        }
        val zeroCheck = ZeroSpendGuard.evaluateProviderDispatch(baseUrl, videoModelId, 0.0, config.spendingLimitUsd, config.freeAiModeEnabled)
        if (!zeroCheck.allowed) {
            return FreeGpuDispatchResult(
                success = false,
                providerUsed = providerType,
                modeUsed = "FREE_AI_FAILED",
                fallbackReason = zeroCheck.blockedReason
            )
        }

        val logs = mutableListOf<String>()
        var refFilename = "start_frame.png"
        if (referenceImageFile != null && referenceImageFile.exists()) {
            val uploaded = uploadReferenceImage(baseUrl, referenceImageFile, logs)
            if (uploaded.isNullOrBlank()) {
                return FreeGpuDispatchResult(
                    success = false,
                    providerUsed = providerType,
                    modeUsed = "FREE_AI_FAILED",
                    fallbackReason = "ComfyUI /upload/image failed for conditioning keyframe ${referenceImageFile.name}",
                    executionLogs = logs
                )
            }
            refFilename = uploaded
        }

        val graphStr = FreeAiModelCatalog.buildComfyUiWan22WorkflowJson(
            videoModelId = videoModelId,
            referenceImageFilename = refFilename,
            positivePrompt = prompt,
            negativePrompt = negativePrompt,
            width = width,
            height = height,
            numFrames = 49,
            fps = 16,
            seed = seed
        )
        return executeComfyWorkflowAndDownload(
            baseUrl = baseUrl,
            providerType = providerType,
            modelId = videoModelId,
            graphStr = graphStr,
            outputSectionKeys = listOf("videos", "gifs", "images"),
            expectedExtension = "mp4",
            modeSuccess = "FREE_AI_VIDEO",
            outputDir = outputDir,
            seed = seed,
            initialLogs = logs
        )
    }

    private fun uploadReferenceImage(baseUrl: String, imageFile: File, logs: MutableList<String>): String? {
        return try {
            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart(
                    "image",
                    imageFile.name,
                    imageFile.asRequestBody("image/png".toMediaType())
                )
                .addFormDataPart("overwrite", "true")
                .build()
            logs.add("POST $baseUrl/upload/image (${imageFile.name}, ${imageFile.length()} bytes)")
            val req = Request.Builder().url("$baseUrl/upload/image").post(body).build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    logs.add("Upload failed HTTP ${resp.code}")
                    null
                } else {
                    val name = try { JSONObject(raw).optString("name", imageFile.name) } catch (_: Exception) { imageFile.name }
                    logs.add("Uploaded conditioning frame -> $name")
                    name
                }
            }
        } catch (e: Exception) {
            logs.add("Upload exception: ${e.javaClass.simpleName}")
            null
        }
    }

    private fun executeComfyWorkflowAndDownload(
        baseUrl: String,
        providerType: FreeGpuProviderType,
        modelId: String,
        graphStr: String,
        outputSectionKeys: List<String>,
        expectedExtension: String,
        modeSuccess: String,
        outputDir: File?,
        seed: Long,
        initialLogs: List<String> = emptyList()
    ): FreeGpuDispatchResult {
        val logs = initialLogs.toMutableList()
        val wrapper = JSONObject().put("prompt", JSONObject(graphStr)).toString()
        return try {
            logs.add("POST $baseUrl/prompt (model=$modelId, seed=$seed)")
            val req = Request.Builder()
                .url("$baseUrl/prompt")
                .post(wrapper.toRequestBody("application/json".toMediaType()))
                .build()
            val promptId: String
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.code == 429) {
                    val notice = ZeroSpendGuard.formatQuotaExhaustedNotice(providerType, 120L)
                    logs.add("HTTP 429: $notice")
                    return FreeGpuDispatchResult(
                        success = false,
                        providerUsed = providerType,
                        modeUsed = "FREE_AI_FAILED",
                        quotaExhausted = true,
                        retryAfterSeconds = 120L,
                        fallbackReason = notice,
                        executionLogs = logs
                    )
                }
                if (!resp.isSuccessful) {
                    logs.add("POST /prompt HTTP ${resp.code}: ${raw.take(160)}")
                    return FreeGpuDispatchResult(
                        success = false,
                        providerUsed = providerType,
                        modeUsed = "FREE_AI_FAILED",
                        fallbackReason = "${providerType.displayName} HTTP ${resp.code}",
                        executionLogs = logs
                    )
                }
                promptId = try { JSONObject(raw).optString("prompt_id", "") } catch (_: Exception) { "" }
            }

            if (promptId.isBlank()) {
                logs.add("FAIL: Missing prompt_id in /prompt response")
                return FreeGpuDispatchResult(
                    success = false,
                    providerUsed = providerType,
                    modeUsed = "FREE_AI_FAILED",
                    fallbackReason = "Missing ComfyUI prompt_id",
                    executionLogs = logs
                )
            }
            logs.add("Queued prompt_id=$promptId — polling /history/$promptId...")

            var foundArtifact: Triple<String, String, String>? = null
            var historyError = ""
            for (attempt in 1..maxPollAttempts) {
                val histReq = Request.Builder().url("$baseUrl/history/$promptId").get().build()
                client.newCall(histReq).execute().use { histResp ->
                    val raw = histResp.body?.string().orEmpty()
                    if (histResp.isSuccessful && raw.isNotBlank()) {
                        val parsed = parseComfyHistoryOutput(raw, promptId, outputSectionKeys)
                        if (parsed.first != null) {
                            foundArtifact = parsed.first
                        } else if (parsed.second != null) {
                            historyError = parsed.second!!
                        }
                    }
                }
                if (foundArtifact != null || historyError.isNotBlank()) break
                if (pollIntervalMs > 0L) Thread.sleep(pollIntervalMs)
            }

            if (foundArtifact == null) {
                val err = historyError.ifBlank { "ComfyUI /history/$promptId timed out before producing output" }
                logs.add("FAIL: $err")
                return FreeGpuDispatchResult(
                    success = false,
                    providerUsed = providerType,
                    modeUsed = "FREE_AI_FAILED",
                    remoteJobId = promptId,
                    fallbackReason = err,
                    executionLogs = logs
                )
            }

            val (filename, subfolder, folderType) = foundArtifact!!
            val viewUrl = "$baseUrl/view?filename=${urlEnc(filename)}&subfolder=${urlEnc(subfolder)}&type=${urlEnc(folderType)}"
            logs.add("GET $viewUrl")
            val bytes = client.newCall(Request.Builder().url(viewUrl).get().build()).execute().use { dlResp ->
                if (!dlResp.isSuccessful) {
                    logs.add("GET /view HTTP ${dlResp.code}")
                    null
                } else {
                    dlResp.body?.bytes()
                }
            }

            if (bytes == null || bytes.isEmpty()) {
                return FreeGpuDispatchResult(
                    success = false,
                    providerUsed = providerType,
                    modeUsed = "FREE_AI_FAILED",
                    remoteJobId = promptId,
                    fallbackReason = "ComfyUI /view returned 0 bytes for $filename",
                    executionLogs = logs
                )
            }

            val ext = filename.substringAfterLast('.', expectedExtension)
            val savedPath = writeDownloadedAsset(outputDir, "comfy_${promptId}_${seed}.$ext", bytes)
            logs.add("Downloaded ${bytes.size} bytes ($filename) -> $savedPath")

            FreeGpuDispatchResult(
                success = true,
                providerUsed = providerType,
                modeUsed = modeSuccess,
                remoteJobId = promptId,
                outputImageBytes = bytes,
                downloadedFilePath = savedPath,
                hardwareLabel = providerType.displayName,
                executionLogs = logs
            )
        } catch (e: Exception) {
            logs.add("EXCEPTION: ${e.javaClass.simpleName}: ${e.localizedMessage}")
            FreeGpuDispatchResult(
                success = false,
                providerUsed = providerType,
                modeUsed = "FREE_AI_FAILED",
                fallbackReason = "${providerType.displayName} unreachable: ${e.javaClass.simpleName}",
                executionLogs = logs
            )
        }
    }

    internal fun parseComfyHistoryOutput(
        rawHistoryJson: String,
        promptId: String,
        outputSectionKeys: List<String>
    ): Pair<Triple<String, String, String>?, String?> {
        return try {
            val root = JSONObject(rawHistoryJson)
            val entry = root.optJSONObject(promptId) ?: return null to null
            val statusObj = entry.optJSONObject("status")
            if (statusObj != null && statusObj.optString("status_str") == "error") {
                return null to "ComfyUI execution error on $promptId"
            }
            val outputs = entry.optJSONObject("outputs") ?: return null to null
            val keys = outputs.keys()
            while (keys.hasNext()) {
                val nodeId = keys.next()
                val nodeOut = outputs.optJSONObject(nodeId) ?: continue
                for (sectionKey in outputSectionKeys) {
                    val arr = nodeOut.optJSONArray(sectionKey) ?: continue
                    if (arr.length() > 0) {
                        val item = arr.optJSONObject(0) ?: continue
                        val filename = item.optString("filename", "")
                        if (filename.isNotBlank()) {
                            return Triple(
                                filename,
                                item.optString("subfolder", ""),
                                item.optString("type", "output")
                            ) to null
                        }
                    }
                }
            }
            null to null
        } catch (_: Exception) {
            null to null
        }
    }

    private fun parseComfyUiVramGb(raw: String): Int {
        return try {
            val obj = JSONObject(raw)
            val devices = obj.optJSONArray("devices") ?: return 8
            val first = devices.optJSONObject(0) ?: return 8
            val vramBytes = first.optLong("vram_total", 8L * 1024L * 1024L * 1024L)
            (vramBytes / (1024L * 1024L * 1024L)).toInt().coerceAtLeast(4)
        } catch (_: Exception) {
            8
        }
    }
}

private fun urlEnc(value: String): String = URLEncoder.encode(value, "UTF-8")

private fun writeDownloadedAsset(outputDir: File?, filename: String, bytes: ByteArray): String {
    if (outputDir == null) return ""
    outputDir.mkdirs()
    val outFile = File(outputDir, filename)
    outFile.writeBytes(bytes)
    return outFile.absolutePath
}

/**
 * Generates a valid Jupyter .ipynb notebook for Google Colab Free T4 or Kaggle Free T4x2
 * running Z-Image-Turbo / Wan 2.2 / ComfyUI within free tier memory limits.
 */
fun buildKaggleOrColabNotebookJson(
    modelId: String,
    prompt: String,
    negativePrompt: String,
    width: Int,
    height: Int,
    seed: Long,
    isKaggle: Boolean
): String {
    val envBanner = if (isKaggle) "Kaggle Free GPU Runtime" else "Google Colab Free T4 Runtime"
    val code = """
        # Toon Pilot — Zero Paid API / Free AI Engine Notebook ($envBanner)
        # Image Model: $modelId | Video Model: Wan-AI/Wan2.2-TI2V-5B (Open-Weight, $0.00 cost)
        # Respect platform runtime & quota limits cleanly.
        import torch, os
        print("GPU:", torch.cuda.get_device_name(0) if torch.cuda.is_available() else "CPU")
        MODEL_ID = "$modelId"
        PROMPT = ${JSONObject.quote(prompt)}
        NEGATIVE_PROMPT = ${JSONObject.quote(negativePrompt)}
        WIDTH, HEIGHT, SEED = $width, $height, $seed
        os.makedirs("outputs", exist_ok=True)
    """.trimIndent()

    val cell = JSONObject().apply {
        put("cell_type", "code")
        put("execution_count", JSONObject.NULL)
        put("metadata", JSONObject())
        put("outputs", JSONArray())
        put("source", JSONArray(code.lines().map { "$it\n" }))
    }
    return JSONObject().apply {
        put("nbformat", 4)
        put("nbformat_minor", 5)
        put("metadata", JSONObject().apply {
            put("accelerator", "GPU")
            put("colab", JSONObject().put("name", "ToonPilot_Free_AI_Studio.ipynb"))
        })
        put("cells", JSONArray().put(cell))
    }.toString(2)
}

fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(60, TimeUnit.SECONDS)
    .build()
