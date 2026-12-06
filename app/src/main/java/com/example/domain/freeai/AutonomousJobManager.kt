package com.example.domain.freeai

import com.example.data.local.AppDao
import com.example.data.local.AuditLogEntity
import com.example.data.local.FreeAiJobEntity
import com.example.data.local.FreeAiModelCacheEntity
import com.example.data.secure.ApiProvider
import com.example.data.secure.SecurePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class AutonomousDispatchSummary(
    val modeUsed: String, // FREE_AI_KEYFRAME or RIG_SILENT
    val fallbackReason: String,
    val providerSelected: FreeGpuProviderType,
    val modelSelected: String,
    val jobsEnqueued: Int,
    val jobsSucceeded: Int,
    val jobsFallback: Int,
    val totalEstimatedCostUsd: Double
)

interface FreeAiSettingsProvider {
    fun currentEndpointConfig(): FreeGpuEndpointConfig
    fun preferredImageModelId(): String
    fun preferredVideoModelId(): String
}

class SecurePrefsFreeAiSettingsProvider(
    private val securePrefs: SecurePrefs
) : FreeAiSettingsProvider {
    override fun currentEndpointConfig(): FreeGpuEndpointConfig {
        val hfToken = securePrefs.getNextActiveKey(ApiProvider.HUGGINGFACE.id)?.key.orEmpty()
        return FreeGpuEndpointConfig(
            hfZeroGpuSpaceUrl = securePrefs.hfZeroGpuSpaceUrl,
            hfToken = hfToken,
            kaggleUsername = securePrefs.kaggleUsername,
            kaggleApiKey = securePrefs.kaggleApiKey,
            colabBridgeUrl = securePrefs.colabBridgeUrl,
            freeComfyUiUrl = securePrefs.freeComfyUiUrl,
            spendingLimitUsd = securePrefs.freeAiSpendingLimitUsd,
            freeAiModeEnabled = securePrefs.freeAiModeEnabled
        )
    }

    override fun preferredImageModelId(): String = securePrefs.preferredFreeImageModelId
    override fun preferredVideoModelId(): String = securePrefs.preferredFreeVideoModelId
}

/**
 * Autonomous Job Manager for Zero Paid API / Free AI Engine Mode:
 * - Model selection (Z-Image-Turbo, FLUX.1-schnell, Wan 2.2, Wan-Animate-2, LTX-2.5, ToonCrafter)
 * - GPU availability detection & free quota monitoring
 * - Room-backed persistent job queue with retry & recovery
 * - Model & asset download cache with LRU size enforcement
 * - Strict $0.00 Zero-Spend Protection
 */
class AutonomousJobManager(
    private val dao: AppDao,
    private val settingsProvider: FreeAiSettingsProvider,
    private val cacheRootDir: File,
    private val adapters: List<FreeGpuProviderAdapter> = listOf(
        FreeComfyUiAdapter(),
        HfZeroGpuAdapter(),
        KaggleNotebookAdapter(),
        GoogleColabAdapter()
    )
) {

    constructor(
        dao: AppDao,
        securePrefs: SecurePrefs,
        cacheRootDir: File,
        adapters: List<FreeGpuProviderAdapter> = listOf(
            FreeComfyUiAdapter(),
            HfZeroGpuAdapter(),
            KaggleNotebookAdapter(),
            GoogleColabAdapter()
        )
    ) : this(dao, SecurePrefsFreeAiSettingsProvider(securePrefs), cacheRootDir, adapters)

    fun currentEndpointConfig(): FreeGpuEndpointConfig = settingsProvider.currentEndpointConfig()

    suspend fun detectAllGpuProviders(
        config: FreeGpuEndpointConfig = currentEndpointConfig()
    ): List<FreeQuotaStatus> = withContext(Dispatchers.IO) {
        val remoteStatuses = adapters.map { it.probeAvailability(config) }
        val localRig = FreeQuotaStatus(
            provider = FreeGpuProviderType.LOCAL_RIG_SILENT,
            available = true,
            quotaExhausted = false,
            estimatedVramGb = 0,
            hardwareLabel = "On-Device CPU/MediaCodec",
            detail = "Always available $0.00 fallback (Rig Silent)"
        )
        remoteStatuses + localRig
    }

    fun selectModelForTask(
        taskType: String,
        availableVramGb: Int,
        provider: FreeGpuProviderType
    ): AiModelSpec {
        val category = when (taskType.uppercase()) {
            "CHARACTER_SHEET" -> AiModelCategory.CHARACTER_PIPELINE
            "VIDEO_CLIP" -> AiModelCategory.VIDEO_GENERATION
            "FRAME_INTERP" -> AiModelCategory.FRAME_INTERPOLATION
            else -> AiModelCategory.IMAGE_GENERATION
        }
        val preferred = when (category) {
            AiModelCategory.IMAGE_GENERATION -> settingsProvider.preferredImageModelId()
            AiModelCategory.VIDEO_GENERATION -> settingsProvider.preferredVideoModelId()
            else -> null
        }
        return FreeAiModelCatalog.selectBestFreeModel(
            category = category,
            preferredModelId = preferred,
            availableVramGb = availableVramGb.coerceAtLeast(8),
            provider = if (provider == FreeGpuProviderType.LOCAL_RIG_SILENT) null else provider
        ) ?: FreeAiModelCatalog.catalog.first()
    }

    suspend fun enqueuePlanJobs(
        channelId: Long,
        queueJobId: Long,
        plan: HybridProductionPlan
    ): List<Long> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val insertedIds = mutableListOf<Long>()

        plan.characterSheets.forEach { sheet ->
            val id = dao.insertFreeAiJob(
                FreeAiJobEntity(
                    channelId = channelId,
                    queueJobId = queueJobId,
                    taskType = "CHARACTER_SHEET",
                    prompt = sheet.referencePrompt,
                    negativePrompt = sheet.negativePrompt,
                    characterKey = sheet.characterKey,
                    modelId = plan.imageModelId,
                    gpuProvider = FreeGpuProviderType.HF_ZEROGPU.id,
                    status = "QUEUED",
                    modeUsed = plan.modeUsed,
                    fallbackReason = plan.fallbackReason,
                    estimatedCostUsd = 0.0,
                    createdAt = now,
                    updatedAt = now
                )
            )
            insertedIds.add(id)
        }

        plan.backgroundPlates.forEach { plate ->
            val id = dao.insertFreeAiJob(
                FreeAiJobEntity(
                    channelId = channelId,
                    queueJobId = queueJobId,
                    taskType = "BACKGROUND_PLATE",
                    prompt = plate.prompt,
                    modelId = plan.imageModelId,
                    gpuProvider = FreeGpuProviderType.HF_ZEROGPU.id,
                    status = "QUEUED",
                    modeUsed = plan.modeUsed,
                    fallbackReason = plan.fallbackReason,
                    estimatedCostUsd = 0.0,
                    createdAt = now,
                    updatedAt = now
                )
            )
            insertedIds.add(id)
        }

        insertedIds
    }

    suspend fun processPendingQueue(
        channelId: Long = 1L,
        nowMs: Long = System.currentTimeMillis()
    ): AutonomousDispatchSummary = withContext(Dispatchers.IO) {
        val config = currentEndpointConfig()
        val statuses = detectAllGpuProviders(config)
        val readyAdapter = adapters.firstOrNull { adapter ->
            statuses.any { it.provider == adapter.providerType && it.available && !it.quotaExhausted }
        }
        val readyStatus = readyAdapter?.let { a -> statuses.firstOrNull { it.provider == a.providerType } }

        val pending = dao.getPendingFreeAiJobsOnce().filter { it.nextRetryAt <= nowMs }
        var succeeded = 0
        var fallbacks = 0
        var lastFallbackReason = ""

        pending.forEach { job ->
            val spendGuard = ZeroSpendGuard.evaluateProviderDispatch(
                providerNameOrUrl = readyAdapter?.providerType?.id ?: "LOCAL_RIG_SILENT",
                modelId = job.modelId,
                estimatedCostUsd = job.estimatedCostUsd,
                spendingLimitUsd = config.spendingLimitUsd,
                freeAiModeEnabled = config.freeAiModeEnabled
            )
            if (!spendGuard.allowed) {
                dao.updateFreeAiJob(
                    job.copy(
                        status = "BLOCKED_ZERO_SPEND",
                        modeUsed = "RIG_SILENT",
                        fallbackReason = spendGuard.blockedReason,
                        lastError = spendGuard.blockedReason,
                        updatedAt = nowMs
                    )
                )
                lastFallbackReason = spendGuard.blockedReason
                fallbacks++
                return@forEach
            }

            if (readyAdapter == null) {
                val quotaHit = statuses.firstOrNull { it.quotaExhausted }
                val reason = if (quotaHit != null) {
                    ZeroSpendGuard.formatQuotaExhaustedNotice(quotaHit.provider, quotaHit.retryAfterSeconds)
                } else {
                    "No free GPU provider online (HF ZeroGPU / Kaggle / Colab Bridge / ComfyUI) — fell back to Rig Silent ($0)"
                }
                lastFallbackReason = reason
                dao.updateFreeAiJob(
                    job.copy(
                        gpuProvider = FreeGpuProviderType.LOCAL_RIG_SILENT.id,
                        status = "FALLBACK_RIG",
                        modeUsed = "RIG_SILENT",
                        fallbackReason = reason,
                        updatedAt = nowMs
                    )
                )
                fallbacks++
                return@forEach
            }

            val model = selectModelForTask(
                taskType = job.taskType,
                availableVramGb = readyStatus?.estimatedVramGb ?: 15,
                provider = readyAdapter.providerType
            )
            val seed = HybridAiCartoonEngine.seedForCharacter(job.characterKey.ifBlank { job.prompt })
            val dispatch = readyAdapter.submitImageJob(
                config = config,
                modelId = model.modelId,
                prompt = job.prompt,
                negativePrompt = job.negativePrompt,
                width = 1080,
                height = 1920,
                seed = seed
            )

            if (dispatch.success) {
                succeeded++
                dao.updateFreeAiJob(
                    job.copy(
                        modelId = model.modelId,
                        gpuProvider = dispatch.providerUsed.id,
                        status = "DISPATCHED",
                        modeUsed = "FREE_AI_KEYFRAME",
                        fallbackReason = "",
                        remoteJobId = dispatch.remoteJobId,
                        updatedAt = nowMs
                    )
                )
            } else {
                val nextRetryCount = job.retryCount + 1
                val canRetry = !dispatch.quotaExhausted && nextRetryCount < job.maxRetries
                val backoffMs = (30_000L shl job.retryCount.coerceAtMost(4))
                lastFallbackReason = dispatch.fallbackReason
                fallbacks++
                dao.updateFreeAiJob(
                    job.copy(
                        gpuProvider = FreeGpuProviderType.LOCAL_RIG_SILENT.id,
                        status = if (canRetry) "FAILED_RETRYABLE" else "FALLBACK_RIG",
                        modeUsed = "RIG_SILENT",
                        fallbackReason = dispatch.fallbackReason,
                        retryCount = nextRetryCount,
                        nextRetryAt = if (canRetry) nowMs + backoffMs else 0L,
                        lastError = dispatch.fallbackReason,
                        updatedAt = nowMs
                    )
                )
            }
        }

        val modeUsed = if (succeeded > 0) "FREE_AI_KEYFRAME" else "RIG_SILENT"
        val summaryReason = if (succeeded > 0) "" else lastFallbackReason.ifBlank {
            statuses.firstOrNull { !it.available }?.detail ?: "Free GPU inactive — Rig Silent used ($0)"
        }

        dao.appendAuditLog(
            AuditLogEntity(
                channelId = channelId,
                actor = "AUTONOMOUS_FREE_JOB_MANAGER",
                action = "QUEUE_PROCESSED",
                targetRef = "jobs:${pending.size}",
                policyDecision = "ZERO_SPEND_ALLOWED",
                details = "mode=$modeUsed, ok=$succeeded, fallback=$fallbacks, cost=$0.00"
            )
        )

        AutonomousDispatchSummary(
            modeUsed = modeUsed,
            fallbackReason = summaryReason,
            providerSelected = readyAdapter?.providerType ?: FreeGpuProviderType.LOCAL_RIG_SILENT,
            modelSelected = settingsProvider.preferredImageModelId(),
            jobsEnqueued = pending.size,
            jobsSucceeded = succeeded,
            jobsFallback = fallbacks,
            totalEstimatedCostUsd = 0.0
        )
    }

    /**
     * Recovers interrupted DISPATCHED / POLLING jobs after process restart back into QUEUED / FAILED_RETRYABLE.
     */
    suspend fun recoverStalledJobs(nowMs: Long = System.currentTimeMillis()): Int = withContext(Dispatchers.IO) {
        val stalled = dao.getAllFreeAiJobsOnce().filter {
            it.status == "DISPATCHED" || it.status == "POLLING"
        }
        var recovered = 0
        stalled.forEach { job ->
            if (job.retryCount < job.maxRetries) {
                dao.updateFreeAiJob(
                    job.copy(
                        status = "FAILED_RETRYABLE",
                        nextRetryAt = nowMs,
                        lastError = "Recovered after restart",
                        updatedAt = nowMs
                    )
                )
                recovered++
            } else {
                dao.updateFreeAiJob(
                    job.copy(
                        status = "FALLBACK_RIG",
                        modeUsed = "RIG_SILENT",
                        fallbackReason = "Max retries exceeded after recovery — fell back to Rig Silent",
                        updatedAt = nowMs
                    )
                )
            }
        }
        recovered
    }

    suspend fun cacheWorkflowOrNotebookArtifact(
        modelId: String,
        artifactKey: String,
        artifactType: String,
        content: String,
        licenseSpdx: String = "Apache-2.0"
    ): FreeAiModelCacheEntity = withContext(Dispatchers.IO) {
        cacheRootDir.mkdirs()
        val safeName = artifactKey.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val ext = when (artifactType) {
            "NOTEBOOK_IPYNB" -> ".ipynb"
            "WORKFLOW_JSON" -> ".json"
            else -> ".txt"
        }
        val file = File(cacheRootDir, "$safeName$ext")
        file.writeText(content)
        val now = System.currentTimeMillis()
        val existing = dao.getModelCacheEntryByKey(artifactKey)
        val entry = (existing ?: FreeAiModelCacheEntity(
            modelId = modelId,
            artifactKey = artifactKey,
            artifactType = artifactType,
            localPath = file.absolutePath,
            sizeBytes = file.length(),
            licenseSpdx = licenseSpdx,
            createdAt = now
        )).copy(
            localPath = file.absolutePath,
            sizeBytes = file.length(),
            lastUsedAt = now
        )
        val id = dao.insertModelCacheEntry(entry)
        evictCacheIfOverLimit(maxTotalBytes = 100L * 1024L * 1024L)
        entry.copy(id = if (entry.id > 0) entry.id else id)
    }

    suspend fun evictCacheIfOverLimit(maxTotalBytes: Long) = withContext(Dispatchers.IO) {
        val entries = dao.getAllModelCacheEntriesOnce().toMutableList()
        var total = entries.sumOf { it.sizeBytes }
        while (total > maxTotalBytes && entries.isNotEmpty()) {
            val oldest = entries.removeAt(0)
            try { File(oldest.localPath).delete() } catch (_: Exception) {}
            dao.deleteModelCacheEntry(oldest)
            total -= oldest.sizeBytes
        }
    }
}
