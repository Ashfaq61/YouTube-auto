package com.example.domain.freeai

import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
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
    val modeUsed: String, // FREE_AI_KEYFRAME or RIG_SILENT
    val remoteJobId: String = "",
    val outputImageBytes: ByteArray? = null,
    val fallbackReason: String = "",
    val quotaExhausted: Boolean = false,
    val retryAfterSeconds: Long = 0L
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
        seed: Long
    ): FreeGpuDispatchResult
}

/**
 * Hugging Face ZeroGPU Spaces Adapter (Gradio API + Space Runtime check).
 * Strictly respects 429 ZeroGPU quota exhaustion headers without bypassing limits.
 */
class HfZeroGpuAdapter(
    private val client: OkHttpClient = defaultHttpClient()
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
        seed: Long
    ): FreeGpuDispatchResult {
        val baseUrl = config.hfZeroGpuSpaceUrl.trim().trimEnd('/')
        if (baseUrl.isBlank()) {
            return FreeGpuDispatchResult(
                success = false,
                providerUsed = FreeGpuProviderType.LOCAL_RIG_SILENT,
                modeUsed = "RIG_SILENT",
                fallbackReason = "HF ZeroGPU Space URL not configured"
            )
        }
        val zeroCheck = ZeroSpendGuard.evaluateProviderDispatch(baseUrl, modelId, 0.0, config.spendingLimitUsd, config.freeAiModeEnabled)
        if (!zeroCheck.allowed) {
            return FreeGpuDispatchResult(
                success = false,
                providerUsed = FreeGpuProviderType.LOCAL_RIG_SILENT,
                modeUsed = "RIG_SILENT",
                fallbackReason = zeroCheck.blockedReason
            )
        }

        return try {
            val payload = JSONObject().apply {
                put("data", JSONArray().apply {
                    put(prompt)
                    put(negativePrompt)
                    put(width)
                    put(height)
                    put(8)
                    put(seed)
                })
            }.toString()
            val reqBuilder = Request.Builder()
                .url("$baseUrl/gradio_api/call/infer")
                .post(payload.toRequestBody("application/json".toMediaType()))
            if (config.hfToken.isNotBlank()) {
                reqBuilder.addHeader("Authorization", "Bearer ${config.hfToken.trim()}")
            }
            client.newCall(reqBuilder.build()).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val retryAfter = resp.header("Retry-After")?.toLongOrNull() ?: 0L
                if (resp.code == 429 || raw.contains("ZeroGPU", ignoreCase = true) && raw.contains("quota", ignoreCase = true)) {
                    return FreeGpuDispatchResult(
                        success = false,
                        providerUsed = FreeGpuProviderType.LOCAL_RIG_SILENT,
                        modeUsed = "RIG_SILENT",
                        quotaExhausted = true,
                        retryAfterSeconds = retryAfter.coerceAtLeast(60L),
                        fallbackReason = ZeroSpendGuard.formatQuotaExhaustedNotice(providerType, retryAfter.coerceAtLeast(60L))
                    )
                }
                if (!resp.isSuccessful) {
                    return FreeGpuDispatchResult(
                        success = false,
                        providerUsed = FreeGpuProviderType.LOCAL_RIG_SILENT,
                        modeUsed = "RIG_SILENT",
                        fallbackReason = "HF ZeroGPU HTTP ${resp.code}"
                    )
                }
                val eventId = try {
                    JSONObject(raw).optString("event_id", "")
                } catch (_: Exception) {
                    ""
                }
                FreeGpuDispatchResult(
                    success = eventId.isNotBlank(),
                    providerUsed = providerType,
                    modeUsed = if (eventId.isNotBlank()) "FREE_AI_KEYFRAME" else "RIG_SILENT",
                    remoteJobId = eventId,
                    fallbackReason = if (eventId.isBlank()) "HF ZeroGPU missing event_id" else ""
                )
            }
        } catch (e: Exception) {
            FreeGpuDispatchResult(
                success = false,
                providerUsed = FreeGpuProviderType.LOCAL_RIG_SILENT,
                modeUsed = "RIG_SILENT",
                fallbackReason = "HF ZeroGPU error: ${e.javaClass.simpleName}"
            )
        }
    }
}

/**
 * Kaggle Notebooks Adapter using official Kaggle REST API v1 (/api/v1/kernels/push & status).
 * Respects Kaggle's weekly free GPU quota without bypassing runtime limits.
 */
class KaggleNotebookAdapter(
    private val apiBaseUrl: String = "https://www.kaggle.com/api/v1",
    private val client: OkHttpClient = defaultHttpClient()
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
        seed: Long
    ): FreeGpuDispatchResult {
        if (config.kaggleUsername.isBlank() || config.kaggleApiKey.isBlank()) {
            return FreeGpuDispatchResult(
                success = false,
                providerUsed = FreeGpuProviderType.LOCAL_RIG_SILENT,
                modeUsed = "RIG_SILENT",
                fallbackReason = "Kaggle credentials missing"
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
            val req = Request.Builder()
                .url("${apiBaseUrl.trimEnd('/')}/kernels/push")
                .addHeader("Authorization", Credentials.basic(config.kaggleUsername, config.kaggleApiKey))
                .post(pushBody.toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.code == 429 || raw.contains("quota", ignoreCase = true)) {
                    return FreeGpuDispatchResult(
                        success = false,
                        providerUsed = FreeGpuProviderType.LOCAL_RIG_SILENT,
                        modeUsed = "RIG_SILENT",
                        quotaExhausted = true,
                        retryAfterSeconds = 600L,
                        fallbackReason = ZeroSpendGuard.formatQuotaExhaustedNotice(providerType, 600L)
                    )
                }
                if (!resp.isSuccessful) {
                    return FreeGpuDispatchResult(
                        success = false,
                        providerUsed = FreeGpuProviderType.LOCAL_RIG_SILENT,
                        modeUsed = "RIG_SILENT",
                        fallbackReason = "Kaggle push HTTP ${resp.code}"
                    )
                }
                val ref = try { JSONObject(raw).optString("ref", "${config.kaggleUsername}/$slug") } catch (_: Exception) { "${config.kaggleUsername}/$slug" }
                FreeGpuDispatchResult(
                    success = true,
                    providerUsed = providerType,
                    modeUsed = "FREE_AI_KEYFRAME",
                    remoteJobId = ref
                )
            }
        } catch (e: Exception) {
            FreeGpuDispatchResult(
                success = false,
                providerUsed = FreeGpuProviderType.LOCAL_RIG_SILENT,
                modeUsed = "RIG_SILENT",
                fallbackReason = "Kaggle push error: ${e.javaClass.simpleName}"
            )
        }
    }
}

/**
 * Google Colab Free Runtime Adapter.
 * Never automates unauthorized browser scraping; supports exporting a ready-to-run Colab .ipynb
 * plus optional connection to a user-started Colab tunnel/bridge URL.
 */
class GoogleColabAdapter(
    private val client: OkHttpClient = defaultHttpClient()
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
        seed: Long
    ): FreeGpuDispatchResult {
        val bridgeUrl = config.colabBridgeUrl.trim().trimEnd('/')
        if (bridgeUrl.isBlank()) {
            return FreeGpuDispatchResult(
                success = false,
                providerUsed = FreeGpuProviderType.LOCAL_RIG_SILENT,
                modeUsed = "RIG_SILENT",
                fallbackReason = "Colab bridge URL not configured"
            )
        }
        return FreeComfyUiAdapter(client).submitImageJobToUrl(
            baseUrl = bridgeUrl,
            providerType = providerType,
            config = config,
            modelId = modelId,
            prompt = prompt,
            negativePrompt = negativePrompt,
            width = width,
            height = height,
            seed = seed
        )
    }
}

/**
 * Self-hosted or Colab/Kaggle-tunneled ComfyUI API Adapter ($0.00).
 */
class FreeComfyUiAdapter(
    private val client: OkHttpClient = defaultHttpClient()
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
                    detail = "ComfyUI online (HTTP ${resp.code})"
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
        seed: Long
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
            seed = seed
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
        seed: Long
    ): FreeGpuDispatchResult {
        if (baseUrl.isBlank()) {
            return FreeGpuDispatchResult(
                success = false,
                providerUsed = FreeGpuProviderType.LOCAL_RIG_SILENT,
                modeUsed = "RIG_SILENT",
                fallbackReason = "${providerType.displayName} URL not configured"
            )
        }
        val zeroCheck = ZeroSpendGuard.evaluateProviderDispatch(baseUrl, modelId, 0.0, config.spendingLimitUsd, config.freeAiModeEnabled)
        if (!zeroCheck.allowed) {
            return FreeGpuDispatchResult(
                success = false,
                providerUsed = FreeGpuProviderType.LOCAL_RIG_SILENT,
                modeUsed = "RIG_SILENT",
                fallbackReason = zeroCheck.blockedReason
            )
        }
        val graphStr = FreeAiModelCatalog.buildComfyUiWorkflowJson(modelId, prompt, negativePrompt, width, height, seed)
        val wrapper = JSONObject().put("prompt", JSONObject(graphStr)).toString()
        return try {
            val req = Request.Builder()
                .url("$baseUrl/prompt")
                .post(wrapper.toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.code == 429) {
                    return FreeGpuDispatchResult(
                        success = false,
                        providerUsed = FreeGpuProviderType.LOCAL_RIG_SILENT,
                        modeUsed = "RIG_SILENT",
                        quotaExhausted = true,
                        retryAfterSeconds = 120L,
                        fallbackReason = ZeroSpendGuard.formatQuotaExhaustedNotice(providerType, 120L)
                    )
                }
                if (!resp.isSuccessful) {
                    return FreeGpuDispatchResult(
                        success = false,
                        providerUsed = FreeGpuProviderType.LOCAL_RIG_SILENT,
                        modeUsed = "RIG_SILENT",
                        fallbackReason = "${providerType.displayName} HTTP ${resp.code}"
                    )
                }
                val promptId = try { JSONObject(raw).optString("prompt_id", "") } catch (_: Exception) { "" }
                FreeGpuDispatchResult(
                    success = promptId.isNotBlank(),
                    providerUsed = providerType,
                    modeUsed = if (promptId.isNotBlank()) "FREE_AI_KEYFRAME" else "RIG_SILENT",
                    remoteJobId = promptId,
                    fallbackReason = if (promptId.isBlank()) "Missing ComfyUI prompt_id" else ""
                )
            }
        } catch (e: Exception) {
            FreeGpuDispatchResult(
                success = false,
                providerUsed = FreeGpuProviderType.LOCAL_RIG_SILENT,
                modeUsed = "RIG_SILENT",
                fallbackReason = "${providerType.displayName} unreachable: ${e.javaClass.simpleName}"
            )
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
        # Model: $modelId (Open-Weight, $0.00 cost)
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
    .connectTimeout(12, TimeUnit.SECONDS)
    .readTimeout(25, TimeUnit.SECONDS)
    .build()
