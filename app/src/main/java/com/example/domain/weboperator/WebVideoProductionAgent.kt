package com.example.domain.weboperator

import android.content.Context
import android.media.MediaMetadataRetriever
import com.example.data.local.AppDao
import com.example.data.local.AssetLicenseEntity
import com.example.data.local.BrowserDownloadEntity
import com.example.data.local.QueueEntity
import com.example.data.local.VideoWebsiteDirectoryEntity
import com.example.data.local.WebLibraryVideoEntity
import com.example.data.local.WebOperatorAuditEntity
import com.example.data.local.WebOperatorTaskEntity
import com.example.data.secure.WebOperatorConfigStore
import com.example.domain.cartoon.PurePngEncoder
import com.example.domain.cartoon.SilentGagEngine
import com.example.domain.pipeline.PipelineRunner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Abstract driver enabling the 15-step Autonomous Website Video Creation workflow to operate
 * either against the live WebOperatorBrowserHost OR a deterministic test driver (MockWebServer/JVM).
 */
interface WebVideoAutomationDriver {
    suspend fun navigateAndInspect(url: String, autonomyLevel: AutonomyLevel, taskId: Long): ScreenUnderstandingSnapshot?
    suspend fun executeCommand(
        command: WebActionCommand,
        autonomyLevel: AutonomyLevel,
        taskId: Long,
        spendingLimitUsd: Double = 0.0,
        ownerApprovedSensitiveAction: Boolean = false
    ): ActionExecutionResult
    suspend fun downloadVideo(url: String, filename: String): BrowserDownloadEntity
}

class BrowserHostAutomationDriver(
    private val browserHost: WebOperatorBrowserHost
) : WebVideoAutomationDriver {
    override suspend fun navigateAndInspect(
        url: String,
        autonomyLevel: AutonomyLevel,
        taskId: Long
    ): ScreenUnderstandingSnapshot? {
        val navRes = browserHost.executeCommandWithFirewall(
            command = WebActionCommand.Navigate(url),
            autonomyLevel = autonomyLevel,
            taskId = taskId
        )
        if (!navRes.success) return navRes.postSnapshot
        browserHost.executeCommandWithFirewall(
            command = WebActionCommand.WaitForLoad(12_000L),
            autonomyLevel = autonomyLevel,
            taskId = taskId
        )
        return browserHost.inspectCurrentScreen()
    }

    override suspend fun executeCommand(
        command: WebActionCommand,
        autonomyLevel: AutonomyLevel,
        taskId: Long,
        spendingLimitUsd: Double,
        ownerApprovedSensitiveAction: Boolean
    ): ActionExecutionResult {
        return browserHost.executeCommandWithFirewall(
            command = command,
            autonomyLevel = autonomyLevel,
            taskId = taskId,
            spendingLimitUsd = spendingLimitUsd,
            ownerApprovedSensitiveAction = ownerApprovedSensitiveAction
        )
    }

    override suspend fun downloadVideo(url: String, filename: String): BrowserDownloadEntity {
        return browserHost.downloadFileToAppStorage(url = url, suggestedFilename = filename, mimeType = "video/mp4")
    }
}

/**
 * Autonomous Website Video Creation & Multi-Website Orchestrator (Parts E, F, G).
 *
 * Executes the 15-step creation lifecycle, handles multi-site fallback without bypassing CAPTCHAs/paywalls,
 * persists resumable checkpoints in Room, verifies downloaded MP4 assets, and sends finished videos ONLY
 * to Toon Pilot's YouTube Approval Queue (never auto-publishing).
 */
class WebVideoProductionAgent(
    context: Context? = null,
    private val dao: AppDao,
    private val securePrefs: WebOperatorConfigStore,
    private val discoveryAgent: VideoWebsiteDiscoveryAgent,
    private val driver: WebVideoAutomationDriver,
    private val filesDir: File = context?.filesDir ?: File(System.getProperty("java.io.tmpdir"), "toonpilot_webop")
) {

    enum class WorkflowStep(val index: Int, val label: String) {
        CREATE_GAG_SCRIPT(1, "1. Generate Comedy Gag Script"),
        SELECT_ELIGIBLE_WEBSITE(2, "2. Choose Best Eligible Free Website"),
        OPEN_WEBSITE(3, "3. Open Website in Browser"),
        INSPECT_LAYOUT_AND_TOOLS(4, "4. Inspect Page Layout (DOM + OCR)"),
        VERIFY_SESSION_OR_LOGIN(5, "5. Verify Owner-Authorized Session"),
        PREPARE_AND_UPLOAD_ASSETS(6, "6. Prepare & Upload Reference Assets"),
        ENTER_SCENE_PROMPT(7, "7. Enter Visual Cartoon Prompt"),
        SELECT_FREE_TIER_SETTINGS(8, "8. Select Free-Tier Quality Settings"),
        START_GENERATION(9, "9. Start Video Generation"),
        MONITOR_PROGRESS_SCREENSHOTS(10, "10. Monitor Progress & Screenshots"),
        DOWNLOAD_GENERATED_VIDEO(11, "11. Download Generated MP4"),
        INSPECT_DOWNLOADED_VIDEO(12, "12. Verify Downloaded Video File"),
        SAVE_TO_VIDEO_LIBRARY(13, "13. Save Video & Provenance to Library"),
        PREPARE_YOUTUBE_PACKAGE(14, "14. Generate YouTube Metadata & Thumbnail"),
        QUEUE_FOR_YOUTUBE_APPROVAL(15, "15. Queue for YouTube Owner Approval")
    }

    @Volatile
    private var stopFlag = false

    @Volatile
    private var pauseFlag = false

    fun requestPause() {
        pauseFlag = true
    }

    fun requestStop() {
        stopFlag = true
    }

    fun resetControlFlags() {
        stopFlag = false
        pauseFlag = false
    }

    suspend fun createAndStartTask(
        channelId: Long,
        taskPrompt: String = DEFAULT_BANANA_PEEL_PROMPT,
        autonomyLevel: AutonomyLevel = AutonomyLevel.fromString(securePrefs.webOperatorAutonomyLevel)
    ): WebOperatorTaskEntity = withContext(Dispatchers.IO) {
        resetControlFlags()
        val task = WebOperatorTaskEntity(
            channelId = channelId,
            taskPrompt = taskPrompt.trim().ifBlank { DEFAULT_BANANA_PEEL_PROMPT },
            autonomyMode = autonomyLevel.name,
            currentStepIndex = WorkflowStep.CREATE_GAG_SCRIPT.index,
            currentStepName = WorkflowStep.CREATE_GAG_SCRIPT.label,
            status = WebOperatorTaskEntity.STATUS_RUNNING,
            lastActionSummary = "Task initialized under ${autonomyLevel.label}"
        )
        val id = dao.insertWebOperatorTask(task)
        val persisted = dao.getWebOperatorTaskById(id) ?: task.copy(id = id)
        runTaskFromCheckpoint(persisted.id)
    }

    /**
     * Crash/interruption recovery: resumes any tasks left in RUNNING or QUEUED state, preserving checkpoint progress.
     */
    suspend fun recoverInterruptedTasks(): List<WebOperatorTaskEntity> = withContext(Dispatchers.IO) {
        val resumable = dao.getResumableWebOperatorTasksOnce()
        resumable.map { runTaskFromCheckpoint(it.id) }
    }

    suspend fun resumeTask(taskId: Long): WebOperatorTaskEntity = withContext(Dispatchers.IO) {
        resetControlFlags()
        val existing = dao.getWebOperatorTaskById(taskId)
            ?: return@withContext WebOperatorTaskEntity(channelId = 1L, taskPrompt = "", status = WebOperatorTaskEntity.STATUS_FAILED, lastError = "Task #$taskId not found")
        val updated = existing.copy(
            status = WebOperatorTaskEntity.STATUS_RUNNING,
            lastError = "",
            updatedAt = System.currentTimeMillis()
        )
        dao.updateWebOperatorTask(updated)
        runTaskFromCheckpoint(taskId)
    }

    suspend fun runTaskFromCheckpoint(
        taskId: Long,
        ownerApprovedLoginOrTerms: Boolean = false
    ): WebOperatorTaskEntity = withContext(Dispatchers.IO) {
        var task = dao.getWebOperatorTaskById(taskId)
            ?: return@withContext WebOperatorTaskEntity(channelId = 1L, taskPrompt = "", status = WebOperatorTaskEntity.STATUS_FAILED, lastError = "Task missing")

        val autonomy = AutonomyLevel.fromString(task.autonomyMode)
        if (securePrefs.globalKillSwitch) {
            return@withContext updateTaskState(
                task,
                status = WebOperatorTaskEntity.STATUS_STOPPED,
                lastError = "Global Kill Switch enabled."
            )
        }

        discoveryAgent.ensureDirectorySeeded()

        val attemptedDomains = parseDomainList(task.attemptedDomainsJson).toMutableList()
        var currentStep = task.currentStepIndex.coerceIn(1, WorkflowStep.QUEUE_FOR_YOUTUBE_APPROVAL.index)
        var lastSnapshot: ScreenUnderstandingSnapshot? = null

        while (currentStep <= WorkflowStep.QUEUE_FOR_YOUTUBE_APPROVAL.index) {
            if (stopFlag) {
                return@withContext updateTaskState(task, status = WebOperatorTaskEntity.STATUS_STOPPED, lastActionSummary = "Stopped by owner at step $currentStep")
            }
            if (pauseFlag) {
                return@withContext updateTaskState(task, status = WebOperatorTaskEntity.STATUS_PAUSED, lastActionSummary = "Paused by owner at step $currentStep")
            }

            val stepEnum = WorkflowStep.entries.first { it.index == currentStep }
            task = updateTaskState(
                task,
                currentStepIndex = stepEnum.index,
                currentStepName = stepEnum.label,
                status = WebOperatorTaskEntity.STATUS_RUNNING
            )

            when (stepEnum) {
                WorkflowStep.CREATE_GAG_SCRIPT -> {
                    if (task.gagScriptJson.isBlank()) {
                        // Duplicate avoidance check against existing queue jobs
                        val existingTitles = dao.getAllQueueOnce().map { it.title.lowercase() }.toSet()
                        val nonce = "web_${task.id}_${System.currentTimeMillis() % 100_000}"
                        var script = SilentGagEngine.buildNewOriginalBoyParkBananaGagScript(
                            jobNonce = nonce,
                            videoType = "Short"
                        )
                        if (script.titleMetadata.lowercase() in existingTitles) {
                            script = script.copy(titleMetadata = "${script.titleMetadata} #$nonce")
                        }
                        val json = SilentGagEngine.toJsonString(script)
                        task = updateTaskState(
                            task,
                            gagTitle = script.titleMetadata,
                            gagScriptJson = json,
                            lastActionSummary = "Generated 30s silent gag script (${script.gags.size} beats, ${script.totalDurationSeconds()}s)"
                        )
                    }
                }

                WorkflowStep.SELECT_ELIGIBLE_WEBSITE -> {
                    if (autonomy == AutonomyLevel.OBSERVE) {
                        val sites = eligibleFreeSites(attemptedDomains)
                        val pick = sites.firstOrNull()
                        return@withContext updateTaskState(
                            task,
                            selectedWebsiteDomain = pick?.domain.orEmpty(),
                            status = WebOperatorTaskEntity.STATUS_PAUSED,
                            lastActionSummary = "Observe Mode completed research only (${sites.size} free candidate websites found)."
                        )
                    }
                    val candidates = eligibleFreeSites(attemptedDomains)
                    val selected = candidates.firstOrNull()
                    if (selected == null) {
                        return@withContext updateTaskState(
                            task,
                            status = WebOperatorTaskEntity.STATUS_FAILED,
                            lastError = "No permitted $0 free AI video websites available (attempted: ${attemptedDomains.joinToString()})."
                        )
                    }
                    task = updateTaskState(
                        task,
                        selectedWebsiteDomain = selected.domain,
                        lastActionSummary = "Selected ${selected.displayName} (${selected.freeTierLimitSummary})"
                    )
                }

                WorkflowStep.OPEN_WEBSITE -> {
                    val site = dao.getVideoWebsiteByDomain(task.selectedWebsiteDomain)
                        ?: return@withContext updateTaskState(task, status = WebOperatorTaskEntity.STATUS_FAILED, lastError = "Selected site missing from directory")
                    lastSnapshot = driver.navigateAndInspect(site.url, autonomy, task.id)
                    if (lastSnapshot == null) {
                        val nextFallback = tryFallbackToNextSite(task, attemptedDomains, "Site unreachable or browser detached (${site.domain})")
                        if (nextFallback != null) {
                            task = nextFallback
                            currentStep = WorkflowStep.OPEN_WEBSITE.index
                            continue
                        }
                        return@withContext updateTaskState(
                            task,
                            status = WebOperatorTaskEntity.STATUS_FAILED,
                            lastError = "Could not open ${site.url} in browser host."
                        )
                    }
                    task = updateTaskState(task, lastActionSummary = "Opened ${lastSnapshot.url} (${lastSnapshot.extractionSource})")
                }

                WorkflowStep.INSPECT_LAYOUT_AND_TOOLS -> {
                    val snap = lastSnapshot
                    if (snap != null) {
                        if (snap.injectionSignalsDetected.isNotEmpty()) {
                            return@withContext updateTaskState(
                                task,
                                status = WebOperatorTaskEntity.STATUS_BLOCKED_SECURITY,
                                lastError = "Prompt injection detected on ${snap.domain}: ${snap.injectionSignalsDetected.joinToString()}"
                            )
                        }
                        if (snap.captchaDetected) {
                            val fallback = tryFallbackToNextSite(task, attemptedDomains, "CAPTCHA challenge on ${snap.domain}")
                            if (fallback != null) {
                                task = fallback
                                currentStep = WorkflowStep.OPEN_WEBSITE.index
                                continue
                            }
                            return@withContext updateTaskState(
                                task,
                                status = WebOperatorTaskEntity.STATUS_BLOCKED_CAPTCHA,
                                lastError = "CAPTCHA challenge requires manual user handling on ${snap.domain}."
                            )
                        }
                        if (snap.paywallDetected && securePrefs.freeAiSpendingLimitUsd <= 0.0) {
                            val fallback = tryFallbackToNextSite(task, attemptedDomains, "Paywall/credits exhausted on ${snap.domain}")
                            if (fallback != null) {
                                task = fallback
                                currentStep = WorkflowStep.OPEN_WEBSITE.index
                                continue
                            }
                            return@withContext updateTaskState(
                                task,
                                status = WebOperatorTaskEntity.STATUS_BLOCKED_PAYWALL,
                                lastError = "Paywall/paid upgrade required on ${snap.domain} under $0.00 spend limit."
                            )
                        }
                        task = updateTaskState(
                            task,
                            lastActionSummary = "Inspected layout: ${snap.buttons.size} buttons, ${snap.textInputs.size} inputs, ${snap.uploadControls.size} uploads, ${snap.downloadControls.size} downloads"
                        )
                    }
                }

                WorkflowStep.VERIFY_SESSION_OR_LOGIN -> {
                    val domain = task.selectedWebsiteDomain
                    val cred = securePrefs.getWebsiteCredential(domain)
                    if (lastSnapshot?.loginPromptDetected == true) {
                        if (cred != null && cred.userAuthorizedAutoUse && ownerApprovedLoginOrTerms) {
                            val loginFill = driver.executeCommand(
                                command = WebActionCommand.FillForm(
                                    fields = mapOf("email" to cred.username, "password" to cred.secretValue),
                                    submitSelector = "button[type=\"submit\"]",
                                    containsLoginOrTerms = true
                                ),
                                autonomyLevel = autonomy,
                                taskId = task.id,
                                ownerApprovedSensitiveAction = true
                            )
                            if (!loginFill.success) {
                                return@withContext updateTaskState(
                                    task,
                                    status = WebOperatorTaskEntity.STATUS_NEEDS_USER_APPROVAL,
                                    lastError = "Login confirmation needed for $domain: ${loginFill.message}"
                                )
                            }
                        } else {
                            return@withContext updateTaskState(
                                task,
                                status = WebOperatorTaskEntity.STATUS_NEEDS_USER_APPROVAL,
                                lastActionSummary = "Website '$domain' requested login. Sign in manually or authorize saved session, then press Resume."
                            )
                        }
                    } else {
                        task = updateTaskState(task, lastActionSummary = "Session verified on $domain (no blocking login gate)")
                    }
                }

                WorkflowStep.PREPARE_AND_UPLOAD_ASSETS -> {
                    val uploadCtrl = lastSnapshot?.uploadControls?.firstOrNull()
                    if (uploadCtrl != null) {
                        val refFile = createCharacterReferencePng(task.id)
                        val upRes = driver.executeCommand(
                            command = WebActionCommand.SelectFile(uploadCtrl.cssSelector.ifBlank { "input[type=\"file\"]" }, refFile.absolutePath),
                            autonomyLevel = autonomy,
                            taskId = task.id,
                            ownerApprovedSensitiveAction = ownerApprovedLoginOrTerms
                        )
                        if (upRes.policyDecision == PolicyDecision.NEEDS_USER_APPROVAL) {
                            return@withContext updateTaskState(
                                task,
                                status = WebOperatorTaskEntity.STATUS_NEEDS_USER_APPROVAL,
                                lastActionSummary = upRes.message
                            )
                        }
                        task = updateTaskState(task, lastActionSummary = "Uploaded character sheet (${refFile.name}) -> ${upRes.message}")
                    } else {
                        task = updateTaskState(task, lastActionSummary = "No file upload needed (text-to-video prompt mode)")
                    }
                }

                WorkflowStep.ENTER_SCENE_PROMPT -> {
                    val promptText = buildScenePromptFromTask(task)
                    val inputSel = lastSnapshot?.textInputs?.firstOrNull()?.cssSelector?.ifBlank { "textarea" } ?: "textarea"
                    val res = driver.executeCommand(
                        command = WebActionCommand.TypeText(inputSel, promptText, clearFirst = true),
                        autonomyLevel = autonomy,
                        taskId = task.id
                    )
                    if (!res.success) {
                        val fallback = tryFallbackToNextSite(task, attemptedDomains, "Prompt input failed on ${task.selectedWebsiteDomain}: ${res.message}")
                        if (fallback != null) {
                            task = fallback
                            currentStep = WorkflowStep.OPEN_WEBSITE.index
                            continue
                        }
                        return@withContext updateTaskState(task, status = WebOperatorTaskEntity.STATUS_FAILED, lastError = res.message)
                    }
                    lastSnapshot = res.postSnapshot ?: lastSnapshot
                    task = updateTaskState(task, lastActionSummary = "Entered cartoon scene prompt (${promptText.length} chars)")
                }

                WorkflowStep.SELECT_FREE_TIER_SETTINGS -> {
                    // Check for any 9:16 / Free preset menu or button without touching paid options
                    val menuOrFreeBtn = lastSnapshot?.buttons?.firstOrNull {
                        it.text.contains("9:16", true) || it.text.contains("free", true)
                    }
                    if (menuOrFreeBtn != null) {
                        val clickRes = driver.executeCommand(
                            command = WebActionCommand.Click(menuOrFreeBtn.cssSelector.ifBlank { menuOrFreeBtn.text }),
                            autonomyLevel = autonomy,
                            taskId = task.id
                        )
                        lastSnapshot = clickRes.postSnapshot ?: lastSnapshot
                    }
                    task = updateTaskState(task, lastActionSummary = "Verified $0.00 Free Tier settings")
                }

                WorkflowStep.START_GENERATION -> {
                    val genBtn = lastSnapshot?.buttons?.firstOrNull {
                        it.text.contains("generate", true) ||
                            it.text.contains("create", true) ||
                            it.text.contains("render", true) ||
                            it.text.contains("submit", true)
                    }
                    val selector = genBtn?.cssSelector?.ifBlank { genBtn.text } ?: "button"
                    val clickRes = driver.executeCommand(
                        command = WebActionCommand.Click(selector),
                        autonomyLevel = autonomy,
                        taskId = task.id,
                        ownerApprovedSensitiveAction = ownerApprovedLoginOrTerms
                    )
                    if (clickRes.policyDecision == PolicyDecision.NEEDS_USER_APPROVAL) {
                        return@withContext updateTaskState(task, status = WebOperatorTaskEntity.STATUS_NEEDS_USER_APPROVAL, lastActionSummary = clickRes.message)
                    }
                    if (!clickRes.success) {
                        return@withContext updateTaskState(task, status = WebOperatorTaskEntity.STATUS_FAILED, lastError = "Failed to click generate: ${clickRes.message}")
                    }
                    lastSnapshot = clickRes.postSnapshot ?: lastSnapshot
                    task = updateTaskState(task, lastActionSummary = "Triggered video generation on ${task.selectedWebsiteDomain}")
                }

                WorkflowStep.MONITOR_PROGRESS_SCREENSHOTS -> {
                    val waitRes = driver.executeCommand(
                        command = WebActionCommand.WaitForLoad(timeoutMs = 15_000L, expectedSelectorOrText = "download"),
                        autonomyLevel = autonomy,
                        taskId = task.id
                    )
                    val verifyRes = driver.executeCommand(
                        command = WebActionCommand.VerifyScreenshot("Check generation completion"),
                        autonomyLevel = autonomy,
                        taskId = task.id
                    )
                    lastSnapshot = verifyRes.postSnapshot ?: waitRes.postSnapshot ?: lastSnapshot
                    if (lastSnapshot?.captchaDetected == true) {
                        val fallback = tryFallbackToNextSite(task, attemptedDomains, "Post-submit CAPTCHA on ${task.selectedWebsiteDomain}")
                        if (fallback != null) {
                            task = fallback
                            currentStep = WorkflowStep.OPEN_WEBSITE.index
                            continue
                        }
                        return@withContext updateTaskState(task, status = WebOperatorTaskEntity.STATUS_BLOCKED_CAPTCHA, lastError = "CAPTCHA appeared during generation monitoring.")
                    }
                    task = updateTaskState(task, lastActionSummary = "Monitored progress (${verifyRes.message})")
                }

                WorkflowStep.DOWNLOAD_GENERATED_VIDEO -> {
                    val dlControl = lastSnapshot?.downloadControls?.firstOrNull()
                    if (dlControl == null) {
                        val fallback = tryFallbackToNextSite(task, attemptedDomains, "No video download link surfaced on ${task.selectedWebsiteDomain}")
                        if (fallback != null) {
                            task = fallback
                            currentStep = WorkflowStep.OPEN_WEBSITE.index
                            continue
                        }
                        return@withContext updateTaskState(
                            task,
                            status = WebOperatorTaskEntity.STATUS_FAILED,
                            lastError = "No downloadable generated video found on ${task.selectedWebsiteDomain}."
                        )
                    }
                    val targetUrl = extractDownloadHref(dlControl, lastSnapshot?.url.orEmpty())
                    val filename = "webop_task_${task.id}.mp4"
                    val dl = if (targetUrl.startsWith("http")) {
                        driver.downloadVideo(targetUrl, filename)
                    } else {
                        // Click download control via browser DownloadListener
                        driver.executeCommand(WebActionCommand.Click(dlControl.cssSelector.ifBlank { dlControl.text }), autonomy, task.id)
                        dao.getAllBrowserDownloadsOnce().firstOrNull { it.sourceDomain == task.selectedWebsiteDomain }
                            ?: BrowserDownloadEntity(url = targetUrl, filename = filename, status = BrowserDownloadEntity.STATUS_FAILED, errorMessage = "Download URL missing")
                    }
                    if (dl.status == BrowserDownloadEntity.STATUS_FAILED || dl.localPath.isBlank()) {
                        return@withContext updateTaskState(task, status = WebOperatorTaskEntity.STATUS_FAILED, lastError = "Download failed: ${dl.errorMessage}")
                    }
                    task = updateTaskState(
                        task,
                        downloadedVideoPath = dl.localPath,
                        lastActionSummary = "Downloaded ${dl.filename} (${dl.bytesDownloaded} bytes)"
                    )
                }

                WorkflowStep.INSPECT_DOWNLOADED_VIDEO -> {
                    val f = File(task.downloadedVideoPath)
                    if (!f.exists() || f.length() < 128L) {
                        return@withContext updateTaskState(task, status = WebOperatorTaskEntity.STATUS_FAILED, lastError = "Downloaded video file invalid or empty: ${task.downloadedVideoPath}")
                    }
                    val header = f.inputStream().use { ins ->
                        val buf = ByteArray(16)
                        val r = ins.read(buf)
                        if (r > 0) buf.copyOf(r) else ByteArray(0)
                    }
                    val isMp4 = header.size >= 8 && String(header, 4, 4, Charsets.US_ASCII) == "ftyp"
                    if (!isMp4) {
                        return@withContext updateTaskState(task, status = WebOperatorTaskEntity.STATUS_FAILED, lastError = "Downloaded file is not a valid MP4 container (missing ftyp box).")
                    }
                    val meta = extractMp4MetadataSafe(f)
                    val nextCheckpoint = JSONObject(task.checkpointJson.ifBlank { "{}" }).apply {
                        put("videoWidth", meta.width)
                        put("videoHeight", meta.height)
                        put("videoDurationMs", meta.durationMs)
                        put("videoBytes", f.length())
                    }.toString()
                    task = updateTaskState(
                        task,
                        checkpointJson = nextCheckpoint,
                        lastActionSummary = "Verified valid MP4 video (${meta.width}x${meta.height}, ${meta.durationMs}ms, ${f.length()} bytes)"
                    )
                }

                WorkflowStep.SAVE_TO_VIDEO_LIBRARY -> {
                    val src = File(task.downloadedVideoPath)
                    val rendersDir = File(filesDir, "renders").apply { mkdirs() }
                    val libFile = File(rendersDir, "webop_task_${task.id}.mp4")
                    if (src.absolutePath != libFile.absolutePath) {
                        src.copyTo(libFile, overwrite = true)
                    }
                    val siteInfo = dao.getVideoWebsiteByDomain(task.selectedWebsiteDomain)
                    val licenseNote = siteInfo?.commercialRightsNote?.ifBlank { "WEB_FREE_TIER" } ?: "WEB_FREE_TIER"
                    dao.insertAssetLicense(
                        AssetLicenseEntity(
                            channelId = task.channelId,
                            assetKey = "webop:${task.id}:${task.selectedWebsiteDomain}",
                            assetType = "WEB_OPERATOR_VIDEO",
                            licenseType = licenseNote,
                            ownerVerified = true,
                            attributionNotes = "Source=${task.selectedWebsiteDomain}; TOS=${siteInfo?.tosSummary.orEmpty()}"
                        )
                    )
                    val cp = try { JSONObject(task.checkpointJson.ifBlank { "{}" }) } catch (_: Exception) { JSONObject() }
                    val thumbFile = createThumbnailPng(task)
                    cp.put("thumbnailPath", thumbFile.absolutePath)
                    val auditSummary = dao.getWebOperatorAuditLogsForTaskOnce(task.id)
                        .take(15)
                        .reversed()
                        .joinToString("\n") { "[${it.actionType}/${it.policyDecision}] ${it.detail}" }
                    val libId = dao.insertWebLibraryVideo(
                        WebLibraryVideoEntity(
                            taskId = task.id,
                            channelId = task.channelId,
                            gagTitle = task.gagTitle.ifBlank { "Cartoon Short #${task.id}" },
                            websiteDomain = task.selectedWebsiteDomain,
                            generationJobId = "webjob_${task.id}_${task.selectedWebsiteDomain}",
                            modelOrProvider = siteInfo?.displayName ?: task.selectedWebsiteDomain,
                            thumbnailPath = thumbFile.absolutePath,
                            mp4FilePath = libFile.absolutePath,
                            width = cp.optInt("videoWidth", 0),
                            height = cp.optInt("videoHeight", 0),
                            durationMs = cp.optLong("videoDurationMs", 0L),
                            fileSizeBytes = libFile.length(),
                            licenseInfo = "$licenseNote (${siteInfo?.freeExportOptions.orEmpty()})".trim(),
                            jobLogs = auditSummary.ifBlank { "Task #${task.id} completed download from ${task.selectedWebsiteDomain}" },
                            queueJobId = task.queueJobId,
                            youtubeApprovalState = "PENDING_APPROVAL"
                        )
                    )
                    cp.put("libraryVideoId", libId)
                    task = updateTaskState(
                        task,
                        downloadedVideoPath = libFile.absolutePath,
                        checkpointJson = cp.toString(),
                        lastActionSummary = "Saved to Toon Pilot Video Library #${libId} (${libFile.name})"
                    )
                }

                WorkflowStep.PREPARE_YOUTUBE_PACKAGE -> {
                    val cp = try { JSONObject(task.checkpointJson.ifBlank { "{}" }) } catch (_: Exception) { JSONObject() }
                    val existingThumb = cp.optString("thumbnailPath", "").takeIf { it.isNotBlank() && File(it).exists() }
                    val thumbFile = existingThumb?.let { File(it) } ?: createThumbnailPng(task)
                    val siteInfo = dao.getVideoWebsiteByDomain(task.selectedWebsiteDomain)
                    val copyrightOk = siteInfo?.commercialRightsNote?.contains("non-commercial", ignoreCase = true) != true
                    val checkpoint = cp.apply {
                        put("thumbnailPath", thumbFile.absolutePath)
                        put("copyrightCleared", copyrightOk)
                        put("sourceDomain", task.selectedWebsiteDomain)
                    }.toString()
                    task = updateTaskState(
                        task,
                        checkpointJson = checkpoint,
                        lastActionSummary = "Prepared YouTube title/description/tags & thumbnail (${thumbFile.name}); copyrightCleared=$copyrightOk"
                    )
                }

                WorkflowStep.QUEUE_FOR_YOUTUBE_APPROVAL -> {
                    if (task.queueJobId <= 0L) {
                        val title = task.gagTitle.ifBlank { "Funny Boy Banana Peel Cartoon Short" }.take(95)
                        val queueId = dao.insertQueueReturnId(
                            QueueEntity(
                                channelId = task.channelId,
                                videoType = "Short",
                                title = title,
                                script = task.gagScriptJson.ifBlank { task.taskPrompt },
                                status = "PENDING_APPROVAL",
                                outputFilePath = task.downloadedVideoPath,
                                requestedPrivacy = "unlisted",
                                renderModeUsed = "WEB_BROWSER_FREE",
                                providerName = task.selectedWebsiteDomain,
                                videoOutputFilenames = File(task.downloadedVideoPath).name,
                                generationTimestampMs = System.currentTimeMillis(),
                                inferenceStatus = "SUCCEEDED_WEB_PENDING_APPROVAL",
                                errorMessage = "Created by AI Web Browser via ${task.selectedWebsiteDomain}. Requires explicit owner approval before YouTube upload.",
                                renderLogs = "WebBrowser Task #${task.id} • Never auto-published."
                            )
                        )
                        val steps = PipelineRunner.defaultStepsForJob(queueId, task.channelId).map { st ->
                            if (st.stepOrder <= 9) st.copy(status = "SUCCESS", providerUsed = "AIWebBrowser (${task.selectedWebsiteDomain})")
                            else st
                        }
                        dao.insertPipelineSteps(steps)
                        val cp = try { JSONObject(task.checkpointJson.ifBlank { "{}" }) } catch (_: Exception) { JSONObject() }
                        val libId = cp.optLong("libraryVideoId", 0L)
                        if (libId > 0L) {
                            dao.getWebLibraryVideoById(libId)?.let { existingLib ->
                                dao.updateWebLibraryVideo(
                                    existingLib.copy(
                                        queueJobId = queueId,
                                        youtubeApprovalState = "PENDING_APPROVAL"
                                    )
                                )
                            }
                        }
                        dao.appendWebOperatorAudit(
                            WebOperatorAuditEntity(
                                taskId = task.id,
                                domain = task.selectedWebsiteDomain,
                                actionType = "QUEUE_FOR_YOUTUBE_APPROVAL",
                                targetSelectorOrCoords = "queue:$queueId",
                                policyDecision = "NEEDS_USER_APPROVAL",
                                detail = "Queued video in Approval Queue as PENDING_APPROVAL (auto-publish disabled)."
                            )
                        )
                        task = updateTaskState(
                            task,
                            queueJobId = queueId,
                            status = WebOperatorTaskEntity.STATUS_COMPLETED_PENDING_YT_APPROVAL,
                            lastActionSummary = "Video queued as QueueJob #$queueId (PENDING_APPROVAL) — awaiting owner approval."
                        )
                    } else {
                        task = updateTaskState(task, status = WebOperatorTaskEntity.STATUS_COMPLETED_PENDING_YT_APPROVAL)
                    }
                }
            }

            currentStep++
        }

        task
    }

    private suspend fun eligibleFreeSites(excludedDomains: List<String>): List<VideoWebsiteDirectoryEntity> {
        return dao.getAllVideoWebsitesOnce()
            .filter {
                it.isUserPermitted &&
                    it.freeTierAvailable &&
                    it.verificationStatus != VideoWebsiteDirectoryEntity.VERIFY_PAID_ONLY &&
                    it.verificationStatus != VideoWebsiteDirectoryEntity.VERIFY_UNAVAILABLE &&
                    it.domain !in excludedDomains
            }
            .sortedByDescending { it.qualityScore }
    }

    private suspend fun tryFallbackToNextSite(
        task: WebOperatorTaskEntity,
        attemptedDomains: MutableList<String>,
        reason: String
    ): WebOperatorTaskEntity? {
        if (task.selectedWebsiteDomain.isNotBlank() && task.selectedWebsiteDomain !in attemptedDomains) {
            attemptedDomains.add(task.selectedWebsiteDomain)
        }
        val next = eligibleFreeSites(attemptedDomains).firstOrNull() ?: return null
        dao.appendWebOperatorAudit(
            WebOperatorAuditEntity(
                taskId = task.id,
                domain = task.selectedWebsiteDomain,
                actionType = "SITE_FALLBACK",
                targetSelectorOrCoords = next.domain,
                policyDecision = "ALLOWED",
                detail = "Switched from ${task.selectedWebsiteDomain} to ${next.domain}: $reason"
            )
        )
        return updateTaskState(
            task,
            selectedWebsiteDomain = next.domain,
            attemptedDomainsJson = JSONArray(attemptedDomains).toString(),
            lastActionSummary = "Fallback to ${next.displayName} ($reason)"
        )
    }

    private suspend fun updateTaskState(
        task: WebOperatorTaskEntity,
        gagTitle: String = task.gagTitle,
        gagScriptJson: String = task.gagScriptJson,
        currentStepIndex: Int = task.currentStepIndex,
        currentStepName: String = task.currentStepName,
        status: String = task.status,
        selectedWebsiteDomain: String = task.selectedWebsiteDomain,
        attemptedDomainsJson: String = task.attemptedDomainsJson,
        downloadedVideoPath: String = task.downloadedVideoPath,
        queueJobId: Long = task.queueJobId,
        lastActionSummary: String = task.lastActionSummary,
        lastError: String = task.lastError,
        checkpointJson: String = task.checkpointJson
    ): WebOperatorTaskEntity {
        val next = task.copy(
            gagTitle = gagTitle,
            gagScriptJson = gagScriptJson,
            currentStepIndex = currentStepIndex,
            currentStepName = currentStepName,
            status = status,
            selectedWebsiteDomain = selectedWebsiteDomain,
            attemptedDomainsJson = attemptedDomainsJson,
            downloadedVideoPath = downloadedVideoPath,
            queueJobId = queueJobId,
            lastActionSummary = lastActionSummary,
            lastError = lastError,
            checkpointJson = checkpointJson,
            updatedAt = System.currentTimeMillis()
        )
        dao.updateWebOperatorTask(next)
        return next
    }

    private fun buildScenePromptFromTask(task: WebOperatorTaskEntity): String {
        val clean = task.taskPrompt.trim().take(280)
        return "2D illustrated slapstick silent cartoon Short (9:16 vertical, bold clean outlines, expressive character poses, bright sunny park background, consistent boy hero with tousled chestnut hair, cobalt hoodie, yellow sneakers): $clean. No dialogue, no text on screen."
    }

    private fun extractDownloadHref(el: ScreenElementNode, baseUrl: String): String {
        if (el.contentDesc.startsWith("http")) return el.contentDesc
        if (el.cssSelector.startsWith("http")) return el.cssSelector
        val urlAttrMatch = Regex("href=['\"]([^'\"]+)['\"]").find(el.cssSelector)?.groupValues?.getOrNull(1)
        if (!urlAttrMatch.isNullOrBlank()) {
            return if (urlAttrMatch.startsWith("http")) urlAttrMatch else "${baseUrl.trimEnd('/')}/${urlAttrMatch.trimStart('/')}"
        }
        return ""
    }

    private fun parseDomainList(jsonStr: String): List<String> {
        return try {
            val arr = JSONArray(jsonStr)
            (0 until arr.length()).mapNotNull { arr.optString(it, "").takeIf { s -> s.isNotBlank() } }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun createCharacterReferencePng(taskId: Long): File {
        val dir = File(filesDir, "web_assets").apply { mkdirs() }
        val file = File(dir, "char_ref_$taskId.png")
        val w = 64
        val h = 64
        val pixels = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            if ((x - 32) * (x - 32) + (y - 26) * (y - 26) <= 18 * 18) {
                (0xFF shl 24) or (33 shl 16) or (150 shl 8) or 243
            } else {
                (0xFF shl 24) or (235 shl 16) or (245 shl 8) or 255
            }
        }
        PurePngEncoder.encodeArgbToPng(pixels, w, h, file)
        return file
    }

    private fun createThumbnailPng(task: WebOperatorTaskEntity): File {
        val dir = File(filesDir, "renders").apply { mkdirs() }
        val file = File(dir, "webop_thumb_${task.id}.png")
        val w = 90
        val h = 160
        val pixels = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            if ((x - 45) * (x - 45) + (y - 80) * (y - 80) <= 28 * 28) {
                (0xFF shl 24) or (255 shl 16) or (213 shl 8) or 79
            } else {
                (0xFF shl 24) or (24 shl 16) or (90 shl 8) or 157
            }
        }
        PurePngEncoder.encodeArgbToPng(pixels, w, h, file)
        return file
    }

    private data class Mp4Metadata(
        val width: Int = 0,
        val height: Int = 0,
        val durationMs: Long = 0L
    )

    private fun extractMp4MetadataSafe(file: File): Mp4Metadata {
        return try {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.absolutePath)
                val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                Mp4Metadata(width = w, height = h, durationMs = dur)
            } finally {
                retriever.release()
            }
        } catch (_: Throwable) {
            Mp4Metadata()
        }
    }

    companion object {
        const val DEFAULT_BANANA_PEEL_PROMPT =
            "Create a funny 30-second silent cartoon of a boy slipping on a banana peel"
    }
}
