package com.example.domain.freeai

import com.example.data.local.AppDao
import com.example.data.local.AuditLogEntity
import com.example.data.local.FreeAiJobEntity
import com.example.data.local.FreeAiModelCacheEntity
import com.example.data.secure.ApiProvider
import com.example.data.secure.SecurePrefs
import com.example.domain.cartoon.SilentGagScriptJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class AutonomousDispatchSummary(
    val modeUsed: String, // FREE_AI_KEYFRAME, FREE_AI_VIDEO, or FREE_AI_FAILED
    val fallbackReason: String,
    val providerSelected: FreeGpuProviderType,
    val modelSelected: String,
    val jobsEnqueued: Int,
    val jobsSucceeded: Int,
    val jobsFallback: Int,
    val totalEstimatedCostUsd: Double
)

data class AiProductionExecutionResult(
    val success: Boolean,
    val inferenceStatus: String, // SUCCEEDED, FAILED_PROVIDER_UNCONFIGURED, FAILED_IMAGE_GENERATION, FAILED_VIDEO_GENERATION, BLOCKED_ZERO_SPEND
    val modeUsed: String, // FREE_AI_KEYFRAME, FREE_AI_VIDEO, FREE_AI_FAILED
    val errorReason: String,
    val actualImageModelId: String,
    val actualVideoModelId: String,
    val providerName: String,
    val gpuExecutionProvider: String,
    val characterSheetFile: File? = null,
    val backgroundPlateFiles: List<File> = emptyList(),
    val sceneKeyframeFiles: List<File> = emptyList(),
    val generatedVideoFiles: List<File> = emptyList(),
    val providerStatuses: List<FreeQuotaStatus> = emptyList(),
    val executionLogs: List<String> = emptyList(),
    val generationTimestampMs: Long = System.currentTimeMillis()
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
 * - Real end-to-end AI execution (Z-Image-Turbo image generation + Wan 2.2 video generation)
 * - GPU availability detection & free quota monitoring
 * - Room-backed persistent job queue with retry, recovery, and provenance logs
 * - Strictly disables silent fallback to legacy vector renderer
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
        val localLegacy = FreeQuotaStatus(
            provider = FreeGpuProviderType.LOCAL_RIG_SILENT,
            available = false, // Never chosen automatically as an AI provider
            quotaExhausted = false,
            estimatedVramGb = 0,
            hardwareLabel = "Legacy Vector Canvas (Explicit Mode Only)",
            detail = "Disabled in AI Illustrated Mode (only runs if explicitly selected)"
        )
        remoteStatuses + localLegacy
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

    /**
     * Runs the complete real AI generation workflow for a production job:
     * 1. Probes remote free GPU providers ($0.00 spend guard enforced).
     * 2. If none available, FAILS cleanly with exact connection status (no legacy vector fallback!).
     * 3. Dispatches, polls, and downloads character sheet + background plates + gag keyframes (Z-Image-Turbo).
     * 4. Dispatches, polls, and downloads video animation clip (Wan 2.2 / LTX-2.5) conditioned on keyframe.
     */
    suspend fun runFullAiProduction(
        channelId: Long,
        queueJobId: Long,
        script: SilentGagScriptJson,
        plan: HybridProductionPlan,
        assetOutputDir: File,
        jobNonce: String = System.currentTimeMillis().toString()
    ): AiProductionExecutionResult = withContext(Dispatchers.IO) {
        val nowMs = System.currentTimeMillis()
        val config = currentEndpointConfig()
        val logs = mutableListOf<String>()
        logs.add("[$nowMs] Starting Free AI Production (jobId=$queueJobId, nonce=$jobNonce, spendCap=$${"%.2f".format(config.spendingLimitUsd)})")

        val statuses = detectAllGpuProviders(config)
        statuses.filter { it.provider != FreeGpuProviderType.LOCAL_RIG_SILENT }.forEach { st ->
            logs.add("PROBE ${st.provider.id}: available=${st.available}, vram=${st.estimatedVramGb}GB, detail=${st.detail}")
        }

        val readyAdapter = adapters.firstOrNull { adapter ->
            statuses.any { it.provider == adapter.providerType && it.available && !it.quotaExhausted }
        }
        val readyStatus = readyAdapter?.let { a -> statuses.firstOrNull { it.provider == a.providerType } }

        val imageModelId = selectModelForTask("SCENE_KEYFRAME", readyStatus?.estimatedVramGb ?: 15, readyAdapter?.providerType ?: FreeGpuProviderType.FREE_COMFYUI).modelId
        val videoModelId = selectModelForTask("VIDEO_CLIP", readyStatus?.estimatedVramGb ?: 15, readyAdapter?.providerType ?: FreeGpuProviderType.FREE_COMFYUI).modelId

        if (readyAdapter == null) {
            val quotaHit = statuses.firstOrNull { it.quotaExhausted }
            val reason = if (quotaHit != null) {
                ZeroSpendGuard.formatQuotaExhaustedNotice(quotaHit.provider, quotaHit.retryAfterSeconds)
            } else {
                val summary = statuses.filter { it.provider != FreeGpuProviderType.LOCAL_RIG_SILENT }
                    .joinToString("; ") { "${it.provider.displayName}: ${it.detail}" }
                "No Free AI GPU provider connected ($summary). Legacy vector fallback is DISABLED."
            }
            logs.add("ABORT: $reason")
            dao.insertFreeAiJob(
                FreeAiJobEntity(
                    channelId = channelId,
                    queueJobId = queueJobId,
                    taskType = "PROVIDER_PROBE",
                    prompt = script.titleMetadata,
                    modelId = imageModelId,
                    gpuProvider = "NONE_ONLINE",
                    status = "FAILED_PROVIDER_UNCONFIGURED",
                    modeUsed = "FREE_AI_FAILED",
                    fallbackReason = reason,
                    lastError = reason,
                    providerUsedHardware = "NONE",
                    executionLog = logs.joinToString("\n"),
                    createdAt = nowMs,
                    updatedAt = nowMs
                )
            )
            return@withContext AiProductionExecutionResult(
                success = false,
                inferenceStatus = "FAILED_PROVIDER_UNCONFIGURED",
                modeUsed = "FREE_AI_FAILED",
                errorReason = reason,
                actualImageModelId = imageModelId,
                actualVideoModelId = videoModelId,
                providerName = "NONE",
                gpuExecutionProvider = "UNAVAILABLE",
                providerStatuses = statuses,
                executionLogs = logs,
                generationTimestampMs = nowMs
            )
        }

        val gpuHardware = readyStatus?.hardwareLabel?.ifBlank { readyAdapter.providerType.displayName }
            ?: readyAdapter.providerType.displayName
        val zeroCheck = ZeroSpendGuard.evaluateProviderDispatch(
            providerNameOrUrl = readyAdapter.providerType.id,
            modelId = imageModelId,
            estimatedCostUsd = 0.0,
            spendingLimitUsd = config.spendingLimitUsd,
            freeAiModeEnabled = config.freeAiModeEnabled
        )
        if (!zeroCheck.allowed) {
            logs.add("ZERO_SPEND_BLOCK: ${zeroCheck.blockedReason}")
            return@withContext AiProductionExecutionResult(
                success = false,
                inferenceStatus = "BLOCKED_ZERO_SPEND",
                modeUsed = "FREE_AI_FAILED",
                errorReason = zeroCheck.blockedReason,
                actualImageModelId = imageModelId,
                actualVideoModelId = videoModelId,
                providerName = readyAdapter.providerType.id,
                gpuExecutionProvider = gpuHardware,
                providerStatuses = statuses,
                executionLogs = logs,
                generationTimestampMs = nowMs
            )
        }

        val jobOutDir = File(assetOutputDir, "job_${queueJobId}_$jobNonce").apply { mkdirs() }
        val width = script.targetWidth()
        val height = script.targetHeight()

        // Step A: Generate Character Turnaround Reference Sheet (fresh, never cached)
        var charSheetFile: File? = null
        val leadSheet = plan.characterSheets.firstOrNull()
        if (leadSheet != null) {
            val charSeed = leadSheet.consistencySeed + (jobNonce.hashCode().toLong() and 0xFFL)
            val charRes = readyAdapter.submitImageJob(
                config = config,
                modelId = imageModelId,
                prompt = "${leadSheet.referencePrompt} [run=$jobNonce]",
                negativePrompt = leadSheet.negativePrompt,
                width = width,
                height = height,
                seed = charSeed,
                outputDir = jobOutDir
            )
            logs.addAll(charRes.executionLogs)
            persistAiJobRecord(channelId, queueJobId, "CHARACTER_SHEET", leadSheet.referencePrompt, imageModelId, readyAdapter.providerType, gpuHardware, charRes, nowMs)
            if (!charRes.success || charRes.downloadedFilePath.isBlank()) {
                val err = "Character reference generation failed on ${readyAdapter.providerType.displayName}: ${charRes.fallbackReason}"
                return@withContext AiProductionExecutionResult(
                    success = false,
                    inferenceStatus = "FAILED_IMAGE_GENERATION",
                    modeUsed = "FREE_AI_FAILED",
                    errorReason = err,
                    actualImageModelId = imageModelId,
                    actualVideoModelId = videoModelId,
                    providerName = readyAdapter.providerType.id,
                    gpuExecutionProvider = gpuHardware,
                    providerStatuses = statuses,
                    executionLogs = logs,
                    generationTimestampMs = nowMs
                )
            }
            charSheetFile = File(charRes.downloadedFilePath)
        }

        // Step B: Generate >=3 Distinct Background Plates
        val bgFiles = mutableListOf<File>()
        plan.backgroundPlates.take(3).forEachIndexed { idx, plate ->
            val plateSeed = HybridAiCartoonEngine.seedForCharacter("${plate.plateKey}_$jobNonce")
            val bgRes = readyAdapter.submitImageJob(
                config = config,
                modelId = imageModelId,
                prompt = "${plate.prompt} [run=$jobNonce]",
                negativePrompt = "characters, people, text, watermark, blurry",
                width = width,
                height = height,
                seed = plateSeed,
                outputDir = jobOutDir
            )
            logs.addAll(bgRes.executionLogs)
            persistAiJobRecord(channelId, queueJobId, "BACKGROUND_PLATE", plate.prompt, imageModelId, readyAdapter.providerType, gpuHardware, bgRes, nowMs)
            if (!bgRes.success || bgRes.downloadedFilePath.isBlank()) {
                val err = "Background plate #${idx + 1} failed: ${bgRes.fallbackReason}"
                return@withContext AiProductionExecutionResult(
                    success = false,
                    inferenceStatus = "FAILED_IMAGE_GENERATION",
                    modeUsed = "FREE_AI_FAILED",
                    errorReason = err,
                    actualImageModelId = imageModelId,
                    actualVideoModelId = videoModelId,
                    providerName = readyAdapter.providerType.id,
                    gpuExecutionProvider = gpuHardware,
                    characterSheetFile = charSheetFile,
                    backgroundPlateFiles = bgFiles,
                    providerStatuses = statuses,
                    executionLogs = logs,
                    generationTimestampMs = nowMs
                )
            }
            bgFiles.add(File(bgRes.downloadedFilePath))
        }

        // Step C: Generate Fresh Scene Keyframe Artworks for Each Gag
        val sceneFiles = mutableListOf<File>()
        val primaryShots = script.gags.mapIndexed { idx, gag ->
            plan.shotPlans.firstOrNull { it.gagNumber == gag.gagNumber && it.shotIndex == 1 }
                ?: plan.shotPlans[idx % plan.shotPlans.size]
        }
        primaryShots.forEachIndexed { idx, shot ->
            val shotSeed = (leadSheet?.consistencySeed ?: 2026L) + (idx * 37L) + (jobNonce.hashCode().toLong() and 0xFFL)
            val sceneRes = readyAdapter.submitImageJob(
                config = config,
                modelId = imageModelId,
                prompt = "${shot.prompt} [shot=${idx + 1}, run=$jobNonce]",
                negativePrompt = "text, subtitle, watermark, stick figure, flat circle, blurry",
                width = width,
                height = height,
                seed = shotSeed,
                outputDir = jobOutDir
            )
            logs.addAll(sceneRes.executionLogs)
            persistAiJobRecord(channelId, queueJobId, "SCENE_KEYFRAME", shot.prompt, imageModelId, readyAdapter.providerType, gpuHardware, sceneRes, nowMs)
            if (!sceneRes.success || sceneRes.downloadedFilePath.isBlank()) {
                val err = "Scene keyframe #${idx + 1} failed: ${sceneRes.fallbackReason}"
                return@withContext AiProductionExecutionResult(
                    success = false,
                    inferenceStatus = "FAILED_IMAGE_GENERATION",
                    modeUsed = "FREE_AI_FAILED",
                    errorReason = err,
                    actualImageModelId = imageModelId,
                    actualVideoModelId = videoModelId,
                    providerName = readyAdapter.providerType.id,
                    gpuExecutionProvider = gpuHardware,
                    characterSheetFile = charSheetFile,
                    backgroundPlateFiles = bgFiles,
                    sceneKeyframeFiles = sceneFiles,
                    providerStatuses = statuses,
                    executionLogs = logs,
                    generationTimestampMs = nowMs
                )
            }
            sceneFiles.add(File(sceneRes.downloadedFilePath))
        }

        // Step D: Generate AI Video Motion Clip via Wan 2.2 / Video Model conditioned on keyframe
        val videoFiles = mutableListOf<File>()
        val leadKeyframe = sceneFiles.firstOrNull() ?: charSheetFile
        val videoPrompt = primaryShots.firstOrNull()?.prompt ?: script.titleMetadata
        val videoRes = readyAdapter.submitVideoJob(
            config = config,
            videoModelId = videoModelId,
            referenceImageFile = leadKeyframe,
            prompt = "$videoPrompt, smooth 2D cartoon character walking and banana peel slapstick motion, expressive reaction",
            negativePrompt = "static image, frozen frames, text, watermark, deformed limbs",
            width = width,
            height = height,
            seed = (leadSheet?.consistencySeed ?: 2026L) + 999L,
            outputDir = jobOutDir
        )
        logs.addAll(videoRes.executionLogs)
        persistAiJobRecord(channelId, queueJobId, "VIDEO_CLIP", videoPrompt, videoModelId, readyAdapter.providerType, gpuHardware, videoRes, nowMs)

        if (!videoRes.success || videoRes.downloadedFilePath.isBlank()) {
            val err = "Video generation ($videoModelId) failed on ${readyAdapter.providerType.displayName}: ${videoRes.fallbackReason}"
            return@withContext AiProductionExecutionResult(
                success = false,
                inferenceStatus = "FAILED_VIDEO_GENERATION",
                modeUsed = "FREE_AI_FAILED",
                errorReason = err,
                actualImageModelId = imageModelId,
                actualVideoModelId = videoModelId,
                providerName = readyAdapter.providerType.id,
                gpuExecutionProvider = gpuHardware,
                characterSheetFile = charSheetFile,
                backgroundPlateFiles = bgFiles,
                sceneKeyframeFiles = sceneFiles,
                providerStatuses = statuses,
                executionLogs = logs,
                generationTimestampMs = nowMs
            )
        }
        videoFiles.add(File(videoRes.downloadedFilePath))

        logs.add("SUCCESS: All AI images (${1 + bgFiles.size + sceneFiles.size}) & video clips (${videoFiles.size}) downloaded cleanly at $0.00.")

        AiProductionExecutionResult(
            success = true,
            inferenceStatus = "SUCCEEDED",
            modeUsed = "FREE_AI_VIDEO",
            errorReason = "",
            actualImageModelId = imageModelId,
            actualVideoModelId = videoModelId,
            providerName = readyAdapter.providerType.id,
            gpuExecutionProvider = gpuHardware,
            characterSheetFile = charSheetFile,
            backgroundPlateFiles = bgFiles,
            sceneKeyframeFiles = sceneFiles,
            generatedVideoFiles = videoFiles,
            providerStatuses = statuses,
            executionLogs = logs,
            generationTimestampMs = nowMs
        )
    }

    private suspend fun persistAiJobRecord(
        channelId: Long,
        queueJobId: Long,
        taskType: String,
        prompt: String,
        modelId: String,
        provider: FreeGpuProviderType,
        hardwareLabel: String,
        res: FreeGpuDispatchResult,
        nowMs: Long
    ) {
        dao.insertFreeAiJob(
            FreeAiJobEntity(
                channelId = channelId,
                queueJobId = queueJobId,
                taskType = taskType,
                prompt = prompt,
                modelId = modelId,
                gpuProvider = provider.id,
                status = if (res.success) "COMPLETED" else if (res.quotaExhausted) "QUOTA_EXHAUSTED" else "FAILED",
                modeUsed = res.modeUsed,
                fallbackReason = res.fallbackReason,
                remoteJobId = res.remoteJobId,
                outputAssetPath = res.downloadedFilePath,
                estimatedCostUsd = 0.0,
                lastError = res.fallbackReason,
                providerUsedHardware = hardwareLabel,
                executionLog = res.executionLogs.joinToString("\n"),
                createdAt = nowMs,
                updatedAt = nowMs
            )
        )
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
                    gpuProvider = FreeGpuProviderType.FREE_COMFYUI.id,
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
                    gpuProvider = FreeGpuProviderType.FREE_COMFYUI.id,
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
        var failures = 0
        var lastErrorReason = ""
        val outDir = File(cacheRootDir, "outputs").apply { mkdirs() }

        pending.forEach { job ->
            val spendGuard = ZeroSpendGuard.evaluateProviderDispatch(
                providerNameOrUrl = readyAdapter?.providerType?.id ?: "FREE_COMFYUI",
                modelId = job.modelId,
                estimatedCostUsd = job.estimatedCostUsd,
                spendingLimitUsd = config.spendingLimitUsd,
                freeAiModeEnabled = config.freeAiModeEnabled
            )
            if (!spendGuard.allowed) {
                dao.updateFreeAiJob(
                    job.copy(
                        status = "BLOCKED_ZERO_SPEND",
                        modeUsed = "FREE_AI_FAILED",
                        fallbackReason = spendGuard.blockedReason,
                        lastError = spendGuard.blockedReason,
                        updatedAt = nowMs
                    )
                )
                lastErrorReason = spendGuard.blockedReason
                failures++
                return@forEach
            }

            if (readyAdapter == null) {
                val quotaHit = statuses.firstOrNull { it.quotaExhausted }
                val reason = if (quotaHit != null) {
                    ZeroSpendGuard.formatQuotaExhaustedNotice(quotaHit.provider, quotaHit.retryAfterSeconds)
                } else {
                    "No free GPU provider online (ComfyUI / HF ZeroGPU / Kaggle / Colab Bridge) — legacy fallback disabled"
                }
                lastErrorReason = reason
                dao.updateFreeAiJob(
                    job.copy(
                        gpuProvider = "NONE_ONLINE",
                        status = "FAILED_RETRYABLE",
                        modeUsed = "FREE_AI_FAILED",
                        fallbackReason = reason,
                        lastError = reason,
                        updatedAt = nowMs
                    )
                )
                failures++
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
                seed = seed,
                outputDir = outDir
            )

            if (dispatch.success) {
                succeeded++
                dao.updateFreeAiJob(
                    job.copy(
                        modelId = model.modelId,
                        gpuProvider = dispatch.providerUsed.id,
                        status = "COMPLETED",
                        modeUsed = dispatch.modeUsed,
                        fallbackReason = "",
                        remoteJobId = dispatch.remoteJobId,
                        outputAssetPath = dispatch.downloadedFilePath,
                        providerUsedHardware = dispatch.hardwareLabel,
                        executionLog = dispatch.executionLogs.joinToString("\n"),
                        updatedAt = nowMs
                    )
                )
            } else {
                val nextRetryCount = job.retryCount + 1
                val canRetry = !dispatch.quotaExhausted && nextRetryCount < job.maxRetries
                val backoffMs = (30_000L shl job.retryCount.coerceAtMost(4))
                lastErrorReason = dispatch.fallbackReason
                failures++
                dao.updateFreeAiJob(
                    job.copy(
                        gpuProvider = dispatch.providerUsed.id,
                        status = if (canRetry) "FAILED_RETRYABLE" else "FAILED",
                        modeUsed = "FREE_AI_FAILED",
                        fallbackReason = dispatch.fallbackReason,
                        retryCount = nextRetryCount,
                        nextRetryAt = if (canRetry) nowMs + backoffMs else 0L,
                        lastError = dispatch.fallbackReason,
                        executionLog = dispatch.executionLogs.joinToString("\n"),
                        updatedAt = nowMs
                    )
                )
            }
        }

        val modeUsed = if (succeeded > 0) "FREE_AI_KEYFRAME" else "FREE_AI_FAILED"
        val summaryReason = if (succeeded > 0) "" else lastErrorReason.ifBlank {
            statuses.firstOrNull { !it.available }?.detail ?: "Free GPU offline"
        }

        dao.appendAuditLog(
            AuditLogEntity(
                channelId = channelId,
                actor = "AUTONOMOUS_FREE_JOB_MANAGER",
                action = "QUEUE_PROCESSED",
                targetRef = "jobs:${pending.size}",
                policyDecision = "ZERO_SPEND_ALLOWED",
                details = "mode=$modeUsed, ok=$succeeded, failed=$failures, cost=$0.00"
            )
        )

        AutonomousDispatchSummary(
            modeUsed = modeUsed,
            fallbackReason = summaryReason,
            providerSelected = readyAdapter?.providerType ?: FreeGpuProviderType.FREE_COMFYUI,
            modelSelected = settingsProvider.preferredImageModelId(),
            jobsEnqueued = pending.size,
            jobsSucceeded = succeeded,
            jobsFallback = failures,
            totalEstimatedCostUsd = 0.0
        )
    }

    /**
     * Recovers interrupted DISPATCHED / POLLING jobs after process restart back into FAILED_RETRYABLE.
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
                        status = "FAILED",
                        modeUsed = "FREE_AI_FAILED",
                        fallbackReason = "Max retries exceeded after recovery",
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
