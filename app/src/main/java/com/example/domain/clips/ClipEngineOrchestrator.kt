package com.example.domain.clips

import com.example.data.local.AppDao
import com.example.data.local.AuditLogEntity
import com.example.data.local.ChannelEntity
import com.example.data.local.ClipEntity
import com.example.data.local.ClipJobEntity
import com.example.data.local.QueueEntity
import com.example.data.scheduler.UploadManager
import com.example.data.secure.SecurePrefs
import com.example.domain.auth.ChannelAuthManager
import java.io.File

interface ClipPersistence {
    suspend fun getResumableClipJobs(): List<ClipJobEntity>
    suspend fun getClipJobById(id: Long): ClipJobEntity?
    suspend fun insertClipJob(job: ClipJobEntity): Long
    suspend fun updateClipJob(job: ClipJobEntity)

    suspend fun getClipsForJob(clipJobId: Long): List<ClipEntity>
    suspend fun getClipByRemoteId(remoteTaskId: String, remoteClipId: String): ClipEntity?
    suspend fun getClipById(id: Long): ClipEntity?
    suspend fun insertClip(clip: ClipEntity): Long
    suspend fun updateClip(clip: ClipEntity)
    suspend fun getClipsPendingPublish(): List<ClipEntity>

    suspend fun insertApprovalQueueJob(queueJob: QueueEntity): Long
    suspend fun getApprovalQueueJobById(queueId: Long): QueueEntity?
    suspend fun updateApprovalQueueJob(queueJob: QueueEntity)
    suspend fun getChannelById(channelId: Long): ChannelEntity?
    suspend fun appendAudit(entry: AuditLogEntity)
}

class RoomClipPersistence(private val dao: AppDao) : ClipPersistence {
    override suspend fun getResumableClipJobs(): List<ClipJobEntity> = dao.getResumableClipJobsOnce()
    override suspend fun getClipJobById(id: Long): ClipJobEntity? = dao.getClipJobById(id)
    override suspend fun insertClipJob(job: ClipJobEntity): Long = dao.insertClipJob(job)
    override suspend fun updateClipJob(job: ClipJobEntity) = dao.updateClipJob(job)

    override suspend fun getClipsForJob(clipJobId: Long): List<ClipEntity> = dao.getClipsForJobOnce(clipJobId)
    override suspend fun getClipByRemoteId(remoteTaskId: String, remoteClipId: String): ClipEntity? =
        dao.getClipByRemoteId(remoteTaskId, remoteClipId)
    override suspend fun getClipById(id: Long): ClipEntity? = dao.getClipById(id)
    override suspend fun insertClip(clip: ClipEntity): Long = dao.insertClip(clip)
    override suspend fun updateClip(clip: ClipEntity) = dao.updateClip(clip)
    override suspend fun getClipsPendingPublish(): List<ClipEntity> = dao.getClipsPendingPublishOnce()

    override suspend fun insertApprovalQueueJob(queueJob: QueueEntity): Long = dao.insertQueueReturnId(queueJob)
    override suspend fun getApprovalQueueJobById(queueId: Long): QueueEntity? = dao.getQueueJobById(queueId)
    override suspend fun updateApprovalQueueJob(queueJob: QueueEntity) = dao.updateQueue(queueJob)
    override suspend fun getChannelById(channelId: Long): ChannelEntity? = dao.getChannelById(channelId)
    override suspend fun appendAudit(entry: AuditLogEntity) {
        try { dao.appendAuditLog(entry) } catch (_: Exception) {}
    }
}

sealed class CreateClipJobOutcome {
    data class Created(val jobId: Long) : CreateClipJobOutcome()
    data class Blocked(val reasonUrdu: String) : CreateClipJobOutcome()
}

data class ClipWorkerSweepSummary(
    val processedJobs: Int,
    val completedJobs: Int,
    val failedOrRetryingJobs: Int,
    val blockedJobs: Int,
    val retriedPublishes: Int,
    val successfulPublishes: Int
)

/**
 * Pure-Kotlin orchestrator driving SupoClip REST task checkpoints, worker resume, clip downloads,
 * and Part A approval-gated YouTube publishing/retry. Testable in pure JVM without Android runtime.
 */
class ClipEngineOrchestrator(
    private val persistence: ClipPersistence,
    private val restClient: SupoClipRestClient,
    private val clipsDir: File,
    private val redactor: (String) -> String = { SecurePrefs.redactRegexSecrets(it) }
) {

    suspend fun enqueueOwnedClipJob(
        channelId: Long,
        sourceTitle: String,
        sourceFilePath: String,
        rightsConfirmed: Boolean,
        clipLengthPreset: String = "auto",
        instructions: String = "",
        config: SupoClipConfig
    ): CreateClipJobOutcome {
        if (!rightsConfirmed) {
            persistence.appendAudit(
                AuditLogEntity(
                    channelId = channelId,
                    actor = "CLIP_ENGINE",
                    action = "CLIP_TASK_BLOCKED",
                    targetRef = sourceTitle,
                    policyDecision = "BLOCKED",
                    details = "Ownership/rights confirmation checkbox was not checked"
                )
            )
            return CreateClipJobOutcome.Blocked(
                "بلاک شدہ: پہلے تصدیق کریں کہ اس ویڈیو کے مکمل حقوق آپ کے پاس ہیں (Own/Rights Checkbox)۔"
            )
        }

        restClient.validateConfig(config)?.let { blocked ->
            return CreateClipJobOutcome.Blocked(blocked.reasonUrdu)
        }

        val src = File(sourceFilePath)
        if (!src.exists() || src.length() <= 0L) {
            return CreateClipJobOutcome.Blocked("بلاک شدہ: منتخب کردہ ویڈیو فائل موجود نہیں یا خالی ہے۔")
        }

        val now = System.currentTimeMillis()
        val id = persistence.insertClipJob(
            ClipJobEntity(
                channelId = channelId,
                sourceTitle = sourceTitle.trim().ifBlank { src.nameWithoutExtension },
                sourceFilePath = sourceFilePath,
                clipLengthPreset = clipLengthPreset,
                instructions = instructions.trim(),
                rightsConfirmed = true,
                rightsConfirmedAt = now,
                state = ClipJobEntity.STATE_QUEUED,
                checkpointStep = ClipJobEntity.CHECKPOINT_NONE,
                createdAt = now,
                updatedAt = now
            )
        )
        persistence.appendAudit(
            AuditLogEntity(
                channelId = channelId,
                actor = "CLIP_ENGINE",
                action = "CLIP_TASK_QUEUED",
                targetRef = "clip_job#$id",
                policyDecision = "ALLOWED",
                details = "User confirmed video ownership rights; queued for SupoClip REST processing"
            )
        )
        return CreateClipJobOutcome.Created(id)
    }

    /**
     * Processes one checkpoint step or full available sequence for a ClipJobEntity so WorkManager
     * can safely resume from UPLOADED / TASK_SUBMITTED / CLIPS_FETCHED after crashes or network drops.
     */
    suspend fun processClipJob(jobId: Long, config: SupoClipConfig): ClipJobEntity? {
        var job = persistence.getClipJobById(jobId) ?: return null
        if (!job.rightsConfirmed) {
            job = job.copy(
                state = ClipJobEntity.STATE_BLOCKED,
                lastError = "حقوق کی تصدیق موجود نہیں — صرف اپنی ملکیتی ویڈیوز کلپ کی جا سکتی ہیں۔",
                updatedAt = System.currentTimeMillis()
            )
            persistence.updateClipJob(job)
            return job
        }

        restClient.validateConfig(config)?.let { blocked ->
            job = job.copy(
                state = ClipJobEntity.STATE_BLOCKED,
                lastError = blocked.reasonUrdu,
                updatedAt = System.currentTimeMillis()
            )
            persistence.updateClipJob(job)
            return job
        }

        try {
            // Checkpoint 1: Upload source MP4 if not yet uploaded
            if (job.checkpointStep == ClipJobEntity.CHECKPOINT_NONE || job.remoteUploadRef.isBlank()) {
                job = job.copy(
                    state = ClipJobEntity.STATE_UPLOADING_SOURCE,
                    progressStage = "سورس ویڈیو SupoClip سرور پر اپلوڈ ہو رہی ہے...",
                    progressPercent = 10,
                    updatedAt = System.currentTimeMillis()
                )
                persistence.updateClipJob(job)

                when (val up = restClient.uploadSourceVideo(config, File(job.sourceFilePath))) {
                    is SupoClipResult.Blocked -> return markBlocked(job, up.reasonUrdu)
                    is SupoClipResult.Error -> return markRetryOrFail(job, up.message)
                    is SupoClipResult.Success -> {
                        job = job.copy(
                            remoteUploadRef = up.data.sourceRef,
                            checkpointStep = ClipJobEntity.CHECKPOINT_UPLOADED,
                            progressPercent = 25,
                            progressStage = "اپلوڈ مکمل — Task شروع کیا جا رہا ہے...",
                            lastError = "",
                            updatedAt = System.currentTimeMillis()
                        )
                        persistence.updateClipJob(job)
                    }
                }
            }

            // Checkpoint 2: Create task if not yet submitted
            if (job.checkpointStep == ClipJobEntity.CHECKPOINT_UPLOADED || job.remoteTaskId.isBlank()) {
                when (val created = restClient.createClipTask(
                    config = config,
                    sourceUrlOrRef = job.remoteUploadRef,
                    clipLength = job.clipLengthPreset,
                    instructions = job.instructions
                )) {
                    is SupoClipResult.Blocked -> return markBlocked(job, created.reasonUrdu)
                    is SupoClipResult.Error -> return markRetryOrFail(job, created.message)
                    is SupoClipResult.Success -> {
                        job = job.copy(
                            remoteTaskId = created.data,
                            state = ClipJobEntity.STATE_TASK_CREATED,
                            checkpointStep = ClipJobEntity.CHECKPOINT_TASK_SUBMITTED,
                            progressPercent = 35,
                            progressStage = "SupoClip Task #${created.data} جاری ہے",
                            lastError = "",
                            updatedAt = System.currentTimeMillis()
                        )
                        persistence.updateClipJob(job)
                    }
                }
            }

            // Checkpoint 3: Poll task status/progress
            if (job.checkpointStep == ClipJobEntity.CHECKPOINT_TASK_SUBMITTED) {
                val statusRes = restClient.getTaskStatus(config, job.remoteTaskId)
                val statusObj = when (statusRes) {
                    is SupoClipResult.Blocked -> return markBlocked(job, statusRes.reasonUrdu)
                    is SupoClipResult.Error -> return markRetryOrFail(job, statusRes.message)
                    is SupoClipResult.Success -> statusRes.data
                }

                // Also enrich with /progress when task is still running
                val effectiveStatus = if (statusObj.status !in setOf("completed", "done", "failed", "error")) {
                    when (val prog = restClient.getTaskProgress(config, job.remoteTaskId)) {
                        is SupoClipResult.Success -> prog.data.copy(
                            status = if (prog.data.status == "unknown") statusObj.status else prog.data.status
                        )
                        else -> statusObj
                    }
                } else {
                    statusObj
                }

                when (effectiveStatus.status) {
                    "failed", "error" -> {
                        return markRetryOrFail(
                            job,
                            effectiveStatus.errorMessage.ifBlank { "SupoClip سرور پر Task ناکام ہوا" }
                        )
                    }
                    "cancelled", "paused" -> {
                        val res = restClient.resumeTask(config, job.remoteTaskId)
                        if (res is SupoClipResult.Error) {
                            return markRetryOrFail(job, res.message)
                        }
                        job = job.copy(
                            state = ClipJobEntity.STATE_PROCESSING,
                            progressStage = "Task دوبارہ شروع (Resumed)",
                            updatedAt = System.currentTimeMillis()
                        )
                        persistence.updateClipJob(job)
                        return job
                    }
                    "completed", "done", "finished" -> {
                        when (val clipsRes = restClient.listTaskClips(config, job.remoteTaskId)) {
                            is SupoClipResult.Blocked -> return markBlocked(job, clipsRes.reasonUrdu)
                            is SupoClipResult.Error -> return markRetryOrFail(job, clipsRes.message)
                            is SupoClipResult.Success -> {
                                upsertRemoteClips(job, clipsRes.data)
                                job = job.copy(
                                    state = ClipJobEntity.STATE_CLIPS_READY,
                                    checkpointStep = ClipJobEntity.CHECKPOINT_CLIPS_FETCHED,
                                    progressPercent = 100,
                                    progressStage = "${clipsRes.data.size} کلپس تیار ہیں",
                                    lastError = "",
                                    updatedAt = System.currentTimeMillis()
                                )
                                persistence.updateClipJob(job)
                            }
                        }
                    }
                    else -> {
                        job = job.copy(
                            state = ClipJobEntity.STATE_PROCESSING,
                            progressPercent = effectiveStatus.progressPercent.coerceIn(35, 95),
                            progressStage = effectiveStatus.stage.ifBlank { effectiveStatus.status },
                            lastError = "",
                            updatedAt = System.currentTimeMillis()
                        )
                        persistence.updateClipJob(job)
                        return job
                    }
                }
            }

            // Checkpoint 4: Download clips that haven't been downloaded locally yet
            if (job.checkpointStep == ClipJobEntity.CHECKPOINT_CLIPS_FETCHED) {
                val clips = persistence.getClipsForJob(job.id)
                var allDownloaded = true
                for (clip in clips) {
                    if (clip.downloadState != ClipEntity.DOWNLOAD_DOWNLOADED && clip.downloadUrl.isNotBlank()) {
                        val dest = File(clipsDir, "clip_${job.id}_${clip.id}_${clip.remoteClipId.take(12)}.mp4")
                        when (val dl = restClient.downloadClipFile(config, clip.downloadUrl, dest)) {
                            is SupoClipResult.Success -> {
                                persistence.updateClip(
                                    clip.copy(
                                        localFilePath = dl.data.absolutePath,
                                        downloadState = ClipEntity.DOWNLOAD_DOWNLOADED,
                                        lastError = "",
                                        updatedAt = System.currentTimeMillis()
                                    )
                                )
                            }
                            is SupoClipResult.Blocked -> {
                                allDownloaded = false
                                persistence.updateClip(
                                    clip.copy(
                                        downloadState = ClipEntity.DOWNLOAD_FAILED,
                                        lastError = redactSafe(dl.reasonUrdu, config.apiKey),
                                        updatedAt = System.currentTimeMillis()
                                    )
                                )
                            }
                            is SupoClipResult.Error -> {
                                allDownloaded = false
                                persistence.updateClip(
                                    clip.copy(
                                        downloadState = ClipEntity.DOWNLOAD_FAILED,
                                        lastError = redactSafe(dl.message, config.apiKey),
                                        updatedAt = System.currentTimeMillis()
                                    )
                                )
                            }
                        }
                    }
                }
                if (allDownloaded) {
                    job = job.copy(
                        state = ClipJobEntity.STATE_CLIPS_READY,
                        checkpointStep = ClipJobEntity.CHECKPOINT_COMPLETED,
                        progressPercent = 100,
                        updatedAt = System.currentTimeMillis()
                    )
                    persistence.updateClipJob(job)
                }
            }
            return job
        } catch (e: Exception) {
            return markRetryOrFail(job, e.localizedMessage ?: e.javaClass.simpleName)
        }
    }

    suspend fun downloadSingleClip(clipId: Long, config: SupoClipConfig): SupoClipResult<ClipEntity> {
        val clip = persistence.getClipById(clipId)
            ?: return SupoClipResult.Error(0, "Clip نہیں ملا")
        restClient.validateConfig(config)?.let { return it }

        persistence.updateClip(clip.copy(downloadState = ClipEntity.DOWNLOAD_DOWNLOADING, updatedAt = System.currentTimeMillis()))
        val dest = File(clipsDir, "clip_${clip.clipJobId}_${clip.id}_${clip.remoteClipId.take(12)}.mp4")
        return when (val dl = restClient.downloadClipFile(config, clip.downloadUrl, dest)) {
            is SupoClipResult.Success -> {
                val updated = clip.copy(
                    localFilePath = dl.data.absolutePath,
                    downloadState = ClipEntity.DOWNLOAD_DOWNLOADED,
                    lastError = "",
                    updatedAt = System.currentTimeMillis()
                )
                persistence.updateClip(updated)
                SupoClipResult.Success(updated)
            }
            is SupoClipResult.Blocked -> {
                val msg = redactSafe(dl.reasonUrdu, config.apiKey)
                persistence.updateClip(clip.copy(downloadState = ClipEntity.DOWNLOAD_FAILED, lastError = msg, updatedAt = System.currentTimeMillis()))
                SupoClipResult.Blocked(msg)
            }
            is SupoClipResult.Error -> {
                val msg = redactSafe(dl.message, config.apiKey)
                persistence.updateClip(clip.copy(downloadState = ClipEntity.DOWNLOAD_FAILED, lastError = msg, updatedAt = System.currentTimeMillis()))
                SupoClipResult.Error(dl.httpCode, msg)
            }
        }
    }

    /**
     * Enqueues a downloaded clip into Toon Pilot's own approval queue (Part A uploader).
     * Never uses SupoClip's own publishing. Requires user approval before uploading.
     */
    suspend fun sendClipToApprovalQueue(clipId: Long): Result<Long> {
        val clip = persistence.getClipById(clipId)
            ?: return Result.failure(IllegalArgumentException("Clip نہیں ملا"))
        val localFile = File(clip.localFilePath)
        if (!localFile.exists() || localFile.length() <= 0L) {
            return Result.failure(IllegalStateException("پہلے Clip ڈاؤن لوڈ کریں"))
        }
        val now = System.currentTimeMillis()
        val queueId = persistence.insertApprovalQueueJob(
            QueueEntity(
                channelId = clip.channelId,
                videoType = "Short",
                title = clip.title,
                script = clip.viralityReason,
                status = "PENDING_APPROVAL",
                scheduledTime = now,
                outputFilePath = localFile.absolutePath,
                requestedPrivacy = "public",
                updatedAt = now
            )
        )
        persistence.updateClip(
            clip.copy(
                publishState = ClipEntity.PUBLISH_PENDING_APPROVAL,
                queueJobId = queueId,
                updatedAt = now
            )
        )
        persistence.appendAudit(
            AuditLogEntity(
                channelId = clip.channelId,
                actor = "CLIP_ENGINE",
                action = "CLIP_QUEUED_FOR_APPROVAL",
                targetRef = "clip#${clip.id}->queue#$queueId",
                policyDecision = "REQUIRES_APPROVAL",
                details = "Queued downloaded clip (${clip.viralityScore}/100) for user approval via Part A uploader"
            )
        )
        return Result.success(queueId)
    }

    suspend fun approveClipForPublish(clipId: Long): Result<ClipEntity> {
        val clip = persistence.getClipById(clipId)
            ?: return Result.failure(IllegalArgumentException("Clip نہیں ملا"))
        val now = System.currentTimeMillis()
        val updated = clip.copy(
            publishState = ClipEntity.PUBLISH_APPROVED,
            lastError = "",
            updatedAt = now
        )
        persistence.updateClip(updated)
        if (clip.queueJobId > 0L) {
            persistence.getApprovalQueueJobById(clip.queueJobId)?.let { q ->
                persistence.updateApprovalQueueJob(q.copy(status = "APPROVED", updatedAt = now))
            }
        }
        persistence.appendAudit(
            AuditLogEntity(
                channelId = clip.channelId,
                actor = "USER_APPROVED",
                action = "CLIP_PUBLISH_APPROVED",
                targetRef = "clip#${clip.id}",
                policyDecision = "ALLOWED",
                details = "User approved clip '${clip.title}' for Part A YouTube upload"
            )
        )
        return Result.success(updated)
    }

    /**
     * Publishes approved clips or auto-retries previously failed clip publishes using Part A's UploadManager.
     */
    suspend fun publishApprovedOrFailedClip(
        clip: ClipEntity,
        uploader: suspend (channelId: Long, file: File, clip: ClipEntity) -> UploadManager.UploadResult
    ): ClipEntity {
        if (clip.publishState != ClipEntity.PUBLISH_APPROVED && clip.publishState != ClipEntity.PUBLISH_FAILED_RETRY_QUEUED) {
            return clip
        }
        val file = File(clip.localFilePath)
        if (!file.exists() || file.length() <= 0L) {
            val failed = clip.copy(
                publishState = ClipEntity.PUBLISH_FAILED_RETRY_QUEUED,
                publishRetryCount = clip.publishRetryCount + 1,
                lastError = "کلپ فائل موجود نہیں",
                updatedAt = System.currentTimeMillis()
            )
            persistence.updateClip(failed)
            return failed
        }

        persistence.updateClip(clip.copy(publishState = ClipEntity.PUBLISH_PUBLISHING, updatedAt = System.currentTimeMillis()))
        val res = uploader(clip.channelId, file, clip)
        val now = System.currentTimeMillis()

        val nextState = when {
            res.isLockedPrivate -> ClipEntity.PUBLISH_LOCKED_PRIVATE
            res.success -> ClipEntity.PUBLISH_LIVE
            else -> ClipEntity.PUBLISH_FAILED_RETRY_QUEUED
        }
        val updated = clip.copy(
            publishState = nextState,
            youtubeVideoId = res.videoId ?: clip.youtubeVideoId,
            publishRetryCount = if (res.success || res.isLockedPrivate) clip.publishRetryCount else clip.publishRetryCount + 1,
            lastError = if (res.success) "" else redactor(res.message),
            updatedAt = now
        )
        persistence.updateClip(updated)

        if (clip.queueJobId > 0L) {
            persistence.getApprovalQueueJobById(clip.queueJobId)?.let { q ->
                persistence.updateApprovalQueueJob(
                    q.copy(
                        status = when {
                            res.isLockedPrivate -> "LOCKED_PRIVATE"
                            res.success -> "LIVE"
                            else -> "FAILED"
                        },
                        videoId = res.videoId ?: q.videoId,
                        privacyStatus = res.privacyStatus,
                        uploadStatus = res.uploadStatus,
                        errorMessage = if (res.success) "" else redactor(res.message),
                        updatedAt = now
                    )
                )
            }
        }
        return updated
    }

    /**
     * Resumes all active/interrupted SupoClip jobs AND auto-retries failed approved clip publishes.
     */
    suspend fun runWorkerSweep(
        config: SupoClipConfig,
        globalKillSwitch: Boolean,
        uploader: suspend (channelId: Long, file: File, clip: ClipEntity) -> UploadManager.UploadResult
    ): ClipWorkerSweepSummary {
        var processed = 0
        var completed = 0
        var retrying = 0
        var blocked = 0
        var retriedPublishes = 0
        var successPublishes = 0

        val jobs = persistence.getResumableClipJobs()
        for (job in jobs) {
            processed++
            val updated = processClipJob(job.id, config) ?: continue
            when (updated.state) {
                ClipJobEntity.STATE_CLIPS_READY -> completed++
                ClipJobEntity.STATE_BLOCKED -> blocked++
                ClipJobEntity.STATE_FAILED -> retrying++
            }
        }

        if (!globalKillSwitch) {
            val pendingPubs = persistence.getClipsPendingPublish()
            for (clip in pendingPubs) {
                if (clip.publishRetryCount < 5) {
                    retriedPublishes++
                    val res = publishApprovedOrFailedClip(clip, uploader)
                    if (res.publishState == ClipEntity.PUBLISH_LIVE) {
                        successPublishes++
                    }
                }
            }
        }

        return ClipWorkerSweepSummary(
            processedJobs = processed,
            completedJobs = completed,
            failedOrRetryingJobs = retrying,
            blockedJobs = blocked,
            retriedPublishes = retriedPublishes,
            successfulPublishes = successPublishes
        )
    }

    private suspend fun upsertRemoteClips(job: ClipJobEntity, remoteClips: List<SupoClipRemoteClip>) {
        val now = System.currentTimeMillis()
        for (rc in remoteClips) {
            val existing = persistence.getClipByRemoteId(rc.remoteTaskId, rc.remoteClipId)
            if (existing == null) {
                persistence.insertClip(
                    ClipEntity(
                        channelId = job.channelId,
                        clipJobId = job.id,
                        remoteTaskId = rc.remoteTaskId,
                        remoteClipId = rc.remoteClipId,
                        title = rc.title,
                        viralityScore = rc.viralityScore,
                        viralityReason = rc.viralityReason,
                        durationSeconds = rc.durationSeconds,
                        downloadUrl = rc.downloadUrl,
                        createdAt = now,
                        updatedAt = now
                    )
                )
            } else {
                persistence.updateClip(
                    existing.copy(
                        title = rc.title,
                        viralityScore = rc.viralityScore,
                        viralityReason = rc.viralityReason,
                        durationSeconds = rc.durationSeconds,
                        downloadUrl = rc.downloadUrl.ifBlank { existing.downloadUrl },
                        updatedAt = now
                    )
                )
            }
        }
    }

    private suspend fun markBlocked(job: ClipJobEntity, reason: String): ClipJobEntity {
        val updated = job.copy(
            state = ClipJobEntity.STATE_BLOCKED,
            lastError = reason,
            updatedAt = System.currentTimeMillis()
        )
        persistence.updateClipJob(updated)
        return updated
    }

    private suspend fun markRetryOrFail(job: ClipJobEntity, rawError: String): ClipJobEntity {
        val safeErr = redactor(rawError)
        val nextRetry = job.retryCount + 1
        val finalState = if (nextRetry >= job.maxRetries) ClipJobEntity.STATE_FAILED else job.state
        val updated = job.copy(
            state = finalState,
            retryCount = nextRetry,
            lastError = safeErr,
            updatedAt = System.currentTimeMillis()
        )
        persistence.updateClipJob(updated)
        return updated
    }

    private fun redactSafe(raw: String, apiKey: String): String {
        val withoutKey = if (apiKey.length >= 4) raw.replace(apiKey, "sk_••••REDACTED") else raw
        return redactor(withoutKey)
    }
}
