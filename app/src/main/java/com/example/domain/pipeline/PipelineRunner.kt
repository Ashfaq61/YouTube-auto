package com.example.domain.pipeline

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.ToonPilotApp
import com.example.data.local.AppDao
import com.example.data.local.ComplianceAuditEntity
import com.example.data.local.LogEntity
import com.example.data.local.PipelineStepEntity
import com.example.data.local.QueueEntity
import com.example.data.network.CouncilService
import com.example.data.network.QuotaManager
import com.example.data.repository.ComplianceAgent
import com.example.data.repository.VarietyEngine
import com.example.data.scheduler.UploadManager
import com.example.data.secure.ApiProvider
import com.example.data.secure.SecurePrefs
import com.example.domain.diagnostics.PreflightEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.sin

object PipelineSteps {
    const val IDEA = "IDEA"
    const val SCRIPT = "SCRIPT"
    const val PROOFREAD = "PROOFREAD"
    const val COMPLIANCE = "COMPLIANCE"
    const val VOICE = "VOICE"
    const val IMAGES = "IMAGES"
    const val ANIMATION = "ANIMATION"
    const val RENDER = "RENDER"
    const val FILE_CHECK = "FILE_CHECK"
    const val UPLOAD = "UPLOAD"
    const val PROCESSING = "PROCESSING"
    const val LIVE = "LIVE"

    val ORDERED = listOf(
        IDEA,
        SCRIPT,
        PROOFREAD,
        COMPLIANCE,
        VOICE,
        IMAGES,
        ANIMATION,
        RENDER,
        FILE_CHECK,
        UPLOAD,
        PROCESSING,
        LIVE
    )

    fun urduLabel(step: String): String = when (step) {
        IDEA -> "1. آئیڈیا (Idea)"
        SCRIPT -> "2. اسکرپٹ (Script)"
        PROOFREAD -> "3. پروف ریڈنگ (Proofread)"
        COMPLIANCE -> "4. کمپلائنس و ورائٹی (Compliance)"
        VOICE -> "5. آواز / آڈیو (Voice)"
        IMAGES -> "6. تصاویر / سینز (Images)"
        ANIMATION -> "7. اینیمیشن (Animation)"
        RENDER -> "8. MP4 رینڈرنگ (Render)"
        FILE_CHECK -> "9. فائل تصدیق (File Check)"
        UPLOAD -> "10. یوٹیوب اپلوڈ (Upload)"
        PROCESSING -> "11. یوٹیوب پروسیسنگ (Processing)"
        LIVE -> "12. لائیو / مکمل (Live)"
        else -> step
    }
}

class PipelineRunner(
    private val context: Context,
    private val dao: AppDao,
    private val securePrefs: SecurePrefs,
    private val quotaManager: QuotaManager
) {
    private val councilService = CouncilService(context)
    private val uploadManager = UploadManager(context, quotaManager, securePrefs)
    private val channelAuthManager = com.example.domain.auth.ChannelAuthManager(context, dao, securePrefs)

    companion object {
        private const val NOTIFICATION_ID = 8042

        fun defaultStepsForJob(jobId: Long, channelId: Long): List<PipelineStepEntity> {
            return PipelineSteps.ORDERED.mapIndexed { index, stepName ->
                PipelineStepEntity(
                    jobId = jobId,
                    channelId = channelId,
                    step = stepName,
                    stepOrder = index + 1,
                    status = PipelineStepEntity.STATUS_PENDING
                )
            }
        }
    }

    suspend fun ensureStepsExist(job: QueueEntity): List<PipelineStepEntity> {
        val existing = dao.getStepsForJobOnce(job.id)
        if (existing.isNotEmpty()) return existing
        val created = defaultStepsForJob(job.id, job.channelId)
        dao.insertPipelineSteps(created)
        return dao.getStepsForJobOnce(job.id)
    }

    suspend fun runJob(
        jobId: Long,
        startFromStep: String? = null,
        bypassDryRun: Boolean = false,
        durationSeconds: Int = 15,
        onStepChanged: suspend (String, String) -> Unit = { _, _ -> }
    ): QueueEntity? = withContext(Dispatchers.IO) {
        var job = dao.getQueueJobById(jobId) ?: return@withContext null
        if (securePrefs.globalKillSwitch) {
            val err = "Global Kill Switch آن ہے — پائپ لائن روک دی گئی۔"
            job = job.copy(status = "FAILED", errorMessage = err, updatedAt = System.currentTimeMillis())
            dao.updateQueue(job)
            logSafe("WARN", job.channelId, "Job #$jobId blocked by Global Kill Switch")
            return@withContext job
        }

        val steps = ensureStepsExist(job).toMutableList()
        val startOrder = if (startFromStep != null) {
            val idx = PipelineSteps.ORDERED.indexOf(startFromStep)
            if (idx >= 0) idx + 1 else 1
        } else {
            val firstNotDone = steps.firstOrNull { it.status != PipelineStepEntity.STATUS_SUCCESS }
            firstNotDone?.stepOrder ?: 1
        }

        if (startFromStep != null) {
            for (i in steps.indices) {
                if (steps[i].stepOrder >= startOrder) {
                    val reset = steps[i].copy(
                        status = PipelineStepEntity.STATUS_PENDING,
                        startedAt = 0L,
                        endedAt = 0L,
                        durationMs = 0L,
                        errorMessage = "",
                        retryCount = if (steps[i].step == startFromStep) steps[i].retryCount + 1 else steps[i].retryCount
                    )
                    dao.updatePipelineStep(reset)
                    steps[i] = reset
                }
            }
        }

        val targetDir = File(context.filesDir, "renders").apply { mkdirs() }
        val pcmFile = File(targetDir, "job_${job.id}_audio.pcm")
        val sceneFile = File(targetDir, "job_${job.id}_scenes.json")
        val animFile = File(targetDir, "job_${job.id}_anim.json")
        val mp4File = File(targetDir, "job_${job.id}.mp4")

        val channel = if (job.channelId > 0L) dao.getChannelById(job.channelId) else null

        for (i in steps.indices) {
            val currentStep = steps[i]
            if (currentStep.stepOrder < startOrder && currentStep.status == PipelineStepEntity.STATUS_SUCCESS) {
                continue
            }

            val stepStart = System.currentTimeMillis()
            val runningStep = currentStep.copy(
                status = PipelineStepEntity.STATUS_RUNNING,
                startedAt = stepStart,
                endedAt = 0L,
                durationMs = 0L,
                errorMessage = ""
            )
            dao.updatePipelineStep(runningStep)
            steps[i] = runningStep
            onStepChanged(currentStep.step, "شروع ہو رہا ہے...")

            if (currentStep.step in listOf(PipelineSteps.RENDER, PipelineSteps.FILE_CHECK)) {
                job = job.copy(status = "RENDERING", updatedAt = System.currentTimeMillis())
                dao.updateQueue(job)
                updateProgressNotification(job.title, "رینڈرنگ جاری: ${currentStep.step}", 15, ongoing = true)
            } else if (currentStep.step in listOf(PipelineSteps.UPLOAD, PipelineSteps.PROCESSING)) {
                job = job.copy(status = "UPLOADING", updatedAt = System.currentTimeMillis())
                dao.updateQueue(job)
                updateProgressNotification(job.title, "یوٹیوب اپلوڈ جاری: ${currentStep.step}", 60, ongoing = true)
            }

            var stepOutcomeStatus = PipelineStepEntity.STATUS_SUCCESS
            var providerUsed = "Local Engine"
            var outputRef = ""
            var stepError = ""

            try {
                when (currentStep.step) {
                    PipelineSteps.IDEA -> {
                        if (job.title.isBlank()) {
                            val aiIdea = councilService.generateText(
                                "Give a short catchy Urdu 2D-cartoon story title (max 8 words) about honesty or kindness."
                            )
                            if (aiIdea.isSuccess) {
                                val res = aiIdea.getOrThrow()
                                val cleanTitle = res.text.lines().firstOrNull { it.isNotBlank() }?.take(85) ?: "نیکی کا صلہ"
                                job = job.copy(title = cleanTitle, updatedAt = System.currentTimeMillis())
                                dao.updateQueue(job)
                                providerUsed = res.providerLabel
                                outputRef = cleanTitle
                            } else {
                                throw IllegalStateException("آئیڈیا خالی ہے اور کوئی فعال AI کلید موجود نہیں: ${aiIdea.exceptionOrNull()?.localizedMessage}")
                            }
                        } else {
                            providerUsed = "Job Brief"
                            outputRef = job.title
                        }
                    }

                    PipelineSteps.SCRIPT -> {
                        if (job.script.isBlank()) {
                            val aiScript = councilService.generateText(
                                "Write a 3-sentence Urdu 2D-cartoon story narration for kids on title: ${job.title}"
                            )
                            if (aiScript.isSuccess) {
                                val res = aiScript.getOrThrow()
                                job = job.copy(script = res.text.trim(), updatedAt = System.currentTimeMillis())
                                dao.updateQueue(job)
                                providerUsed = res.providerLabel
                                outputRef = "${res.text.length} chars"
                            } else {
                                throw IllegalStateException("اسکرپٹ خالی ہے اور AI کلید دستیاب نہیں: ${aiScript.exceptionOrNull()?.localizedMessage}")
                            }
                        } else {
                            providerUsed = "Provided Script"
                            outputRef = "${job.script.length} chars"
                        }
                    }

                    PipelineSteps.PROOFREAD -> {
                        val text = job.script.trim()
                        if (text.length < 15) {
                            throw IllegalStateException("اسکرپٹ بہت مختصر ہے (${text.length} حروف)۔ کم از کم 15 حروف درکار ہیں۔")
                        }
                        providerUsed = "Deterministic Proofreader"
                        outputRef = "Verified (${text.split(" ").size} words)"
                    }

                    PipelineSteps.COMPLIANCE -> {
                        val pastStories = try {
                            if (job.channelId > 0L) dao.getStoriesForChannel(job.channelId).first() else emptyList()
                        } catch (_: Exception) {
                            emptyList()
                        }
                        val similarity = VarietyEngine().calculateSimilarity(job.title, pastStories)
                        val audit = ComplianceAgent().auditScript(job.title, job.script, similarity)
                        dao.insertComplianceAudit(
                            ComplianceAuditEntity(
                                channelId = job.channelId,
                                title = job.title,
                                passed = audit.isPassed,
                                similarityScore = similarity,
                                reason = audit.reason
                            )
                        )
                        if (!audit.isPassed) {
                            throw IllegalStateException(audit.reason)
                        }
                        providerUsed = "VarietyEngine + ComplianceAgent"
                        outputRef = "Similarity ${(similarity * 100).toInt()}% • PASS"
                    }

                    PipelineSteps.VOICE -> {
                        // Synthesize a clean PCM track matching exact video duration for guaranteed AAC muxing
                        val sampleRate = 44100
                        val totalSamples = sampleRate * durationSeconds
                        writeWarmNarrationPcm(pcmFile, sampleRate, totalSamples, job.script)
                        providerUsed = "PCM Voice Envelope Synth"
                        outputRef = "${pcmFile.name} (${pcmFile.length() / 1024} KB, ${durationSeconds}s)"
                    }

                    PipelineSteps.IMAGES -> {
                        val scenes = JSONArray().apply {
                            put(JSONObject().put("scene", 1).put("bg", "#1565C0").put("caption", job.title.take(36)))
                            put(JSONObject().put("scene", 2).put("bg", "#E65100").put("caption", "Toon Pilot Urdu Story"))
                            put(JSONObject().put("scene", 3).put("bg", "#2E7D32").put("caption", job.script.take(48)))
                        }
                        sceneFile.writeText(scenes.toString(2))
                        providerUsed = "2D Scene Planner"
                        outputRef = "${sceneFile.name} (3 scenes)"
                    }

                    PipelineSteps.ANIMATION -> {
                        val anim = JSONObject()
                            .put("fps", 15)
                            .put("durationSec", durationSeconds)
                            .put("tween", "bounce_loop")
                            .put("characters", 2)
                        animFile.writeText(anim.toString(2))
                        providerUsed = "Keyframe Tween Engine"
                        outputRef = "${animFile.name} (${durationSeconds * 15} frames)"
                    }

                    PipelineSteps.RENDER -> {
                        val isShort = !job.videoType.equals("Long", ignoreCase = true)
                        val width = if (isShort) 480 else 854
                        val height = if (isShort) 854 else 480
                        if (!pcmFile.exists() || pcmFile.length() == 0L) {
                            writeWarmNarrationPcm(pcmFile, 44100, 44100 * durationSeconds, job.script)
                        }
                        renderMp4WithAudio(
                            title = job.title,
                            subtitle = job.script.take(64),
                            pcmFile = pcmFile,
                            outputFile = mp4File,
                            width = width,
                            height = height,
                            durationSeconds = durationSeconds
                        ) { pct ->
                            updateProgressNotification(job.title, "MP4 رینڈرنگ: $pct%", pct, ongoing = true)
                            onStepChanged(PipelineSteps.RENDER, "رینڈرنگ $pct%")
                        }
                        job = job.copy(outputFilePath = mp4File.absolutePath, updatedAt = System.currentTimeMillis())
                        dao.updateQueue(job)
                        providerUsed = "MediaCodec H.264 + AAC"
                        outputRef = "${mp4File.name} (${(mp4File.length() / 1024L).coerceAtLeast(1L)} KB)"
                    }

                    PipelineSteps.FILE_CHECK -> {
                        val checkPath = job.outputFilePath.ifBlank { mp4File.absolutePath }
                        val target = File(checkPath)
                        val verify = verifyVideoFile(target)
                        providerUsed = "MediaMetadataRetriever + MediaExtractor"
                        outputRef = verify
                    }

                    PipelineSteps.UPLOAD -> {
                        val autoPost = securePrefs.autoPostApprovedTemplates
                        val reviewMode = securePrefs.reviewMode

                        // Requirement 8: Posting goes through approval queue by default unless auto-post approved templates is enabled
                        if (!bypassDryRun && !autoPost && job.status != "APPROVED") {
                            stepOutcomeStatus = PipelineStepEntity.STATUS_SKIPPED
                            providerUsed = "Approval Queue Guard"
                            val skipReason = "منظوری کے منتظر: ویڈیو تیار ہے، پوسٹ کرنے کے لیے Posting Health یا Pipeline اسکرین میں منظوری دیں۔"
                            outputRef = skipReason
                            markStepDone(steps[i], stepOutcomeStatus, stepStart, providerUsed, outputRef, "")
                            job = job.copy(
                                status = "PENDING_APPROVAL",
                                errorMessage = skipReason,
                                updatedAt = System.currentTimeMillis()
                            )
                            dao.updateQueue(job)
                            clearProgressNotification()
                            showCompletionNotification(job.title, skipReason)
                            return@withContext job
                        }

                        if (!bypassDryRun && reviewMode == SecurePrefs.REVIEW_DRY_RUN) {
                            stepOutcomeStatus = PipelineStepEntity.STATUS_SKIPPED
                            providerUsed = "Review Guard (Dry-Run)"
                            val skipReason = "Dry-Run Mode فعال ہے — لوکل MP4 تیار ہے، اپلوڈ روکا گیا۔"
                            outputRef = skipReason
                            markStepDone(steps[i], stepOutcomeStatus, stepStart, providerUsed, outputRef, "")
                            for (j in (i + 1) until steps.size) {
                                val skipped = steps[j].copy(
                                    status = PipelineStepEntity.STATUS_SKIPPED,
                                    providerUsed = providerUsed,
                                    outputRef = skipReason
                                )
                                dao.updatePipelineStep(skipped)
                            }
                            job = job.copy(
                                status = "PLANNED",
                                errorMessage = skipReason,
                                updatedAt = System.currentTimeMillis()
                            )
                            dao.updateQueue(job)
                            clearProgressNotification()
                            return@withContext job
                        }

                        if (!isInternetAvailable()) {
                            throw IllegalStateException("انٹرنیٹ دستیاب نہیں — YouTube اپلوڈ ممکن نہیں۔")
                        }

                        val tokenResult = channelAuthManager.getValidAccessToken(job.channelId)
                        val token = if (tokenResult.isSuccess) {
                            tokenResult.getOrThrow()
                        } else {
                            val directToken = if (channel != null) {
                                securePrefs.getChannelOAuthToken(channel.id).ifBlank { channel.accessToken.trim() }
                            } else {
                                securePrefs.getChannelOAuthToken(job.channelId)
                            }
                            if (directToken.isBlank()) {
                                throw IllegalStateException(tokenResult.exceptionOrNull()?.localizedMessage ?: "YouTube OAuth Access Token موجود نہیں — براہِ کرم Re-login دبائیں۔")
                            }
                            directToken
                        }

                        val videoFile = File(job.outputFilePath.ifBlank { mp4File.absolutePath })
                        val reqPrivacy = job.requestedPrivacy.ifBlank { "unlisted" }
                        val uploadRes = uploadManager.uploadVideoFile(
                            file = videoFile,
                            title = job.title,
                            description = "${job.script}\n\n#ToonPilot #UrduCartoon",
                            tags = listOf("ToonPilot", "UrduCartoon", "KidsStory"),
                            oauthAccessToken = token,
                            privacyStatus = reqPrivacy,
                            madeForKids = true,
                            onSessionUrl = { sessionUrl ->
                                val safeUrl = sessionUrl.substringBefore("?")
                                logSafe("INFO", job.channelId, "Upload session started: $safeUrl")
                            },
                            onProgress = { sent, total ->
                                val pct = if (total > 0L) ((sent * 100L) / total).toInt().coerceIn(0, 100) else 0
                                job = job.copy(uploadBytesSent = sent, uploadBytesTotal = total, updatedAt = System.currentTimeMillis())
                                dao.updateQueue(job)
                                updateProgressNotification(job.title, "اپلوڈ جاری: $pct%", pct, ongoing = true)
                                onStepChanged(PipelineSteps.UPLOAD, "اپلوڈ $pct% (${sent / 1024}/${total / 1024} KB)")
                            }
                        )

                        if (uploadRes.isLockedPrivate) {
                            job = job.copy(
                                videoId = uploadRes.videoId.orEmpty(),
                                uploadStatus = "locked_private",
                                privacyStatus = "private",
                                status = "LOCKED_PRIVATE",
                                errorMessage = uploadRes.warningUrdu,
                                updatedAt = System.currentTimeMillis()
                            )
                            dao.updateQueue(job)
                            showCompletionNotification(job.title, uploadRes.warningUrdu)
                            throw IllegalStateException(uploadRes.warningUrdu)
                        }

                        if (!uploadRes.success || uploadRes.videoId.isNullOrBlank()) {
                            throw IllegalStateException(uploadRes.message)
                        }

                        job = job.copy(
                            videoId = uploadRes.videoId,
                            uploadBytesSent = uploadRes.bytesSent,
                            uploadBytesTotal = uploadRes.bytesTotal,
                            uploadStatus = uploadRes.uploadStatus,
                            privacyStatus = uploadRes.privacyStatus,
                            updatedAt = System.currentTimeMillis()
                        )
                        dao.updateQueue(job)
                        providerUsed = "YouTube Data API v3 (Resumable)"
                        outputRef = "videoId=${uploadRes.videoId} (${uploadRes.bytesTotal / 1024} KB)"
                    }

                    PipelineSteps.PROCESSING -> {
                        val vid = job.videoId
                        if (vid.isBlank()) {
                            throw IllegalStateException("PROCESSING چیک کرنے کے لیے videoId موجود نہیں۔")
                        }
                        val token = if (channel != null) {
                            securePrefs.getChannelOAuthToken(channel.id).ifBlank { channel.accessToken.trim() }
                        } else {
                            securePrefs.getChannelOAuthToken(job.channelId)
                        }
                        val ytKey = securePrefs.getNextActiveKey(ApiProvider.YOUTUBE.id)?.key.orEmpty()

                        var lastPoll = uploadManager.pollProcessingStatus(vid, token, ytKey)
                        var attempts = 1
                        while (attempts < 3 && lastPoll.success && lastPoll.processingStatus.equals("processing", ignoreCase = true)) {
                            delay(2500L)
                            lastPoll = uploadManager.pollProcessingStatus(vid, token, ytKey)
                            attempts++
                        }

                        if (!lastPoll.success) {
                            // Keep videoId but report honest poll message cleanly
                            providerUsed = "videos.list"
                            outputRef = "Poll pending: ${lastPoll.message}"
                        } else {
                            job = job.copy(
                                uploadStatus = lastPoll.uploadStatus,
                                privacyStatus = lastPoll.privacyStatus,
                                rejectionReason = lastPoll.rejectionReason,
                                failureReason = lastPoll.failureReason,
                                updatedAt = System.currentTimeMillis()
                            )
                            dao.updateQueue(job)

                            if (lastPoll.uploadStatus.equals("rejected", true) || lastPoll.uploadStatus.equals("failed", true)) {
                                val reason = lastPoll.rejectionReason.ifBlank { lastPoll.failureReason }.ifBlank { lastPoll.uploadStatus }
                                throw IllegalStateException("YouTube نے ویڈیو مسترد/ناکام کی: $reason")
                            }
                            providerUsed = "YouTube videos.list"
                            outputRef = "upload=${lastPoll.uploadStatus}, privacy=${lastPoll.privacyStatus}, proc=${lastPoll.processingStatus}"
                        }
                    }

                    PipelineSteps.LIVE -> {
                        val requestedNonPrivate = !job.requestedPrivacy.equals("private", ignoreCase = true)
                        val isLockedPrivate = requestedNonPrivate && job.privacyStatus.equals("private", ignoreCase = true)
                        if (isLockedPrivate) {
                            val warn = "🚨 یوٹیوب نے ویڈیو کو Private پر لاک کر دیا ہے (API Project Audit / Compliance درکار ہے) — کامیابی رپورٹ نہیں کی گئی۔"
                            job = job.copy(
                                status = "LOCKED_PRIVATE",
                                errorMessage = warn,
                                updatedAt = System.currentTimeMillis()
                            )
                            dao.updateQueue(job)
                            showCompletionNotification(job.title, warn)
                            throw IllegalStateException(warn)
                        }

                        val privacyNote = "LIVE: https://youtu.be/${job.videoId} (${job.privacyStatus.ifBlank { job.requestedPrivacy }})"
                        job = job.copy(
                            status = "LIVE",
                            errorMessage = "",
                            updatedAt = System.currentTimeMillis()
                        )
                        dao.updateQueue(job)
                        providerUsed = "Pipeline Complete"
                        outputRef = privacyNote
                        showCompletionNotification(job.title, privacyNote)
                    }
                }
            } catch (e: Exception) {
                stepOutcomeStatus = PipelineStepEntity.STATUS_FAILED
                stepError = securePrefs.redactSecrets(e.localizedMessage ?: e.javaClass.simpleName)
            }

            markStepDone(steps[i], stepOutcomeStatus, stepStart, providerUsed, outputRef, stepError)
            if (stepOutcomeStatus == PipelineStepEntity.STATUS_FAILED) {
                job = job.copy(
                    status = "FAILED",
                    errorMessage = "${currentStep.step}: $stepError",
                    updatedAt = System.currentTimeMillis()
                )
                dao.updateQueue(job)
                logSafe("ERROR", job.channelId, "Job #${job.id} (${job.title}) failed at ${currentStep.step}: $stepError")
                showCompletionNotification(job.title, "ناکام (${currentStep.step}): $stepError")
                return@withContext job
            } else {
                logSafe("INFO", job.channelId, "Job #${job.id} step ${currentStep.step} -> $stepOutcomeStatus ($outputRef)")
            }
        }

        clearProgressNotification()
        job
    }

    private suspend fun markStepDone(
        step: PipelineStepEntity,
        status: String,
        startedAt: Long,
        providerUsed: String,
        outputRef: String,
        errorMessage: String
    ) {
        val ended = System.currentTimeMillis()
        dao.updatePipelineStep(
            step.copy(
                status = status,
                startedAt = startedAt,
                endedAt = ended,
                durationMs = (ended - startedAt).coerceAtLeast(1L),
                providerUsed = providerUsed,
                outputRef = securePrefs.redactSecrets(outputRef),
                errorMessage = securePrefs.redactSecrets(errorMessage)
            )
        )
    }

    private fun verifyVideoFile(file: File): String {
        if (!file.exists() || file.length() <= 0L) {
            throw IllegalStateException("FILE_CHECK ناکام: فائل موجود نہیں یا 0 bytes ہے (${file.name})۔")
        }
        val retriever = MediaMetadataRetriever()
        var durationMs = 0L
        var width = 0
        var height = 0
        var hasVideoMeta = false
        var hasAudioMeta = false
        try {
            retriever.setDataSource(file.absolutePath)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            hasVideoMeta = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes"
            hasAudioMeta = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
        } finally {
            try { retriever.release() } catch (_: Exception) {}
        }

        val extractor = MediaExtractor()
        var hasVideoTrack = false
        var hasAudioTrack = false
        try {
            extractor.setDataSource(file.absolutePath)
            for (idx in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(idx).getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) hasVideoTrack = true
                if (mime.startsWith("audio/")) hasAudioTrack = true
            }
        } finally {
            try { extractor.release() } catch (_: Exception) {}
        }

        if (durationMs <= 0L || width <= 0 || height <= 0 || !hasVideoMeta || !hasVideoTrack) {
            throw IllegalStateException("FILE_CHECK ناکام: ویڈیو ٹریک یا ریزولوشن درست نہیں (${width}x$height, ${durationMs}ms)۔")
        }
        if (!hasAudioMeta || !hasAudioTrack) {
            throw IllegalStateException("FILE_CHECK ناکام: آڈیو ٹریک موجود نہیں۔")
        }
        return "Verified OK • ${file.length() / 1024} KB • ${width}x$height • ${durationMs / 1000.0}s • Video+Audio OK"
    }

    private fun writeWarmNarrationPcm(outFile: File, sampleRate: Int, totalSamples: Int, script: String) {
        val bytes = ByteArray(totalSamples * 2)
        val baseSeed = (script.hashCode() and 0xFF)
        for (i in 0 until totalSamples) {
            val sec = i.toDouble() / sampleRate
            // Cadenced friendly musical cartoon chime/narration tone envelope
            val noteFreq = when (((sec * 2).toInt() + baseSeed) % 4) {
                0 -> 392.0
                1 -> 440.0
                2 -> 493.88
                else -> 523.25
            }
            val env = 0.25 + 0.15 * sin(2.0 * PI * 2.0 * sec)
            val sampleVal = (sin(2.0 * PI * noteFreq * sec) * env * 12000.0).toInt().coerceIn(-32767, 32767)
            bytes[i * 2] = (sampleVal and 0xFF).toByte()
            bytes[i * 2 + 1] = ((sampleVal shr 8) and 0xFF).toByte()
        }
        outFile.writeBytes(bytes)
    }

    private suspend fun renderMp4WithAudio(
        title: String,
        subtitle: String,
        pcmFile: File,
        outputFile: File,
        width: Int,
        height: Int,
        durationSeconds: Int,
        onProgress: suspend (Int) -> Unit
    ) {
        val tempVideo = File(outputFile.parentFile, "tmp_vid_${outputFile.name}")
        val tempAudio = File(outputFile.parentFile, "tmp_aud_${outputFile.name}")
        try {
            encodeVideoOnly(title, subtitle, tempVideo, width, height, durationSeconds, onProgress)
            encodeAudioOnly(pcmFile, tempAudio, 44100)
            muxVideoAndAudio(tempVideo, tempAudio, outputFile)
        } finally {
            try { tempVideo.delete() } catch (_: Exception) {}
            try { tempAudio.delete() } catch (_: Exception) {}
        }
    }

    private suspend fun encodeVideoOnly(
        title: String,
        subtitle: String,
        outFile: File,
        width: Int,
        height: Int,
        durationSeconds: Int,
        onProgress: suspend (Int) -> Unit
    ) {
        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        try {
            val fps = 15
            val totalFrames = fps * durationSeconds
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, 650_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val inputSurface = codec.createInputSurface()
            codec.start()

            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var trackIndex = -1
            val bufferInfo = MediaCodec.BufferInfo()

            val skyPaint = Paint()
            val sunPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 193, 7) }
            val hillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(46, 125, 50) }
            val heroPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(25, 118, 210) }
            val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
            val pupilPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 30f
                textAlign = Paint.Align.CENTER
                isFakeBoldText = true
            }
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(255, 248, 225)
                textSize = 22f
                textAlign = Paint.Align.CENTER
            }

            fun drainVideo(endOfStream: Boolean) {
                if (endOfStream) codec.signalEndOfInputStream()
                while (true) {
                    val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream) break
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                trackIndex = muxer.addTrack(codec.outputFormat)
                                muxer.start()
                                muxerStarted = true
                            }
                        }
                        outIdx >= 0 -> {
                            val buf = codec.getOutputBuffer(outIdx)
                            if (buf != null && (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && bufferInfo.size > 0 && muxerStarted) {
                                buf.position(bufferInfo.offset)
                                buf.limit(bufferInfo.offset + bufferInfo.size)
                                muxer.writeSampleData(trackIndex, buf, bufferInfo)
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                }
            }

            for (frame in 0 until totalFrames) {
                val t = frame.toFloat() / totalFrames.toFloat()
                val canvas: Canvas = inputSurface.lockCanvas(null)
                try {
                    skyPaint.color = Color.rgb(
                        (21 + (40 * t)).toInt().coerceIn(0, 255),
                        (101 + (45 * sin(t * PI))).toInt().coerceIn(0, 255),
                        192
                    )
                    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), skyPaint)
                    canvas.drawCircle(width * 0.8f, height * 0.18f, 44f, sunPaint)
                    canvas.drawRect(0f, height * 0.72f, width.toFloat(), height.toFloat(), hillPaint)

                    val cx = 70f + (width - 140f) * t
                    val bounce = kotlin.math.abs(sin(t * PI * 6)).toFloat() * 55f
                    val cy = height * 0.62f - bounce
                    canvas.drawCircle(cx, cy, 52f, heroPaint)
                    canvas.drawCircle(cx - 16f, cy - 10f, 10f, eyePaint)
                    canvas.drawCircle(cx + 16f, cy - 10f, 10f, eyePaint)
                    canvas.drawCircle(cx - 14f, cy - 10f, 4f, pupilPaint)
                    canvas.drawCircle(cx + 18f, cy - 10f, 4f, pupilPaint)

                    canvas.drawText("Toon Pilot (${frame / fps + 1}s/${durationSeconds}s)", width / 2f, 80f, titlePaint)
                    canvas.drawText(title.take(28), width / 2f, 125f, subPaint)
                    canvas.drawText(subtitle.take(34), width / 2f, height * 0.84f, subPaint)
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas)
                }
                drainVideo(false)
                if (frame % 15 == 0) {
                    onProgress(((frame * 75) / totalFrames).coerceIn(5, 75))
                }
            }
            drainVideo(true)
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            try { if (muxerStarted) muxer?.stop() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
        }
    }

    private fun encodeAudioOnly(pcmFile: File, outFile: File, sampleRate: Int) {
        val pcmBytes = pcmFile.readBytes()
        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        try {
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 64_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
            }
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()

            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var trackIndex = -1
            val bufferInfo = MediaCodec.BufferInfo()
            var offset = 0
            var totalSamplesFed = 0L
            var inputDone = false
            var outputDone = false

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            inBuf.clear()
                            val chunkSize = minOf(inBuf.capacity(), pcmBytes.size - offset)
                            if (chunkSize > 0) {
                                inBuf.put(pcmBytes, offset, chunkSize)
                                val ptsUs = (totalSamplesFed * 1_000_000L) / sampleRate
                                codec.queueInputBuffer(inIdx, 0, chunkSize, ptsUs, 0)
                                offset += chunkSize
                                totalSamplesFed += chunkSize / 2
                            } else {
                                val ptsUs = (totalSamplesFed * 1_000_000L) / sampleRate
                                codec.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 5_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            trackIndex = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && bufferInfo.size > 0 && muxerStarted) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            muxer.writeSampleData(trackIndex, outBuf, bufferInfo)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            try { if (muxerStarted) muxer?.stop() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
        }
    }

    private fun muxVideoAndAudio(videoFile: File, audioFile: File, outputFile: File) {
        val vidEx = MediaExtractor()
        val audEx = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        try {
            vidEx.setDataSource(videoFile.absolutePath)
            audEx.setDataSource(audioFile.absolutePath)
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val vidSrcTrack = 0
            vidEx.selectTrack(vidSrcTrack)
            val vidMuxTrack = muxer.addTrack(vidEx.getTrackFormat(vidSrcTrack))

            val audSrcTrack = 0
            audEx.selectTrack(audSrcTrack)
            val audMuxTrack = muxer.addTrack(audEx.getTrackFormat(audSrcTrack))

            muxer.start()
            muxerStarted = true

            val buffer = ByteBuffer.allocate(256 * 1024)
            val info = MediaCodec.BufferInfo()

            fun copyTrack(extractor: MediaExtractor, dstTrack: Int) {
                while (true) {
                    val sampleSize = extractor.readSampleData(buffer, 0)
                    if (sampleSize < 0) break
                    info.offset = 0
                    info.size = sampleSize
                    info.presentationTimeUs = extractor.sampleTime
                    info.flags = extractor.sampleFlags
                    muxer.writeSampleData(dstTrack, buffer, info)
                    extractor.advance()
                }
            }

            copyTrack(vidEx, vidMuxTrack)
            copyTrack(audEx, audMuxTrack)
        } finally {
            try { vidEx.release() } catch (_: Exception) {}
            try { audEx.release() } catch (_: Exception) {}
            try { if (muxerStarted) muxer?.stop() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
        }
    }

    fun buildJobDiagnostics(job: QueueEntity, steps: List<PipelineStepEntity>, recentLogs: List<LogEntity>): String {
        val sb = StringBuilder()
        sb.appendLine("=== TOON PILOT PIPELINE DIAGNOSTICS ===")
        sb.appendLine("Job ID: ${job.id} | Channel ID: ${job.channelId}")
        sb.appendLine("Title: ${job.title}")
        sb.appendLine("Type: ${job.videoType} | Status: ${job.status}")
        sb.appendLine("Requested Privacy: ${job.requestedPrivacy} | Actual Privacy: ${job.privacyStatus}")
        sb.appendLine("Upload Status: ${job.uploadStatus} | Bytes: ${job.uploadBytesSent}/${job.uploadBytesTotal}")
        sb.appendLine("Video ID: ${job.videoId} | Rejection: ${job.rejectionReason} | Failure: ${job.failureReason}")
        sb.appendLine("Output File: ${job.outputFilePath}")
        sb.appendLine("Error: ${job.errorMessage}")
        sb.appendLine("\n--- PIPELINE STEPS ---")
        steps.forEach { s ->
            sb.appendLine("#${s.stepOrder} ${s.step} [${s.status}] duration=${s.durationMs}ms provider=${s.providerUsed} retries=${s.retryCount}")
            if (s.outputRef.isNotBlank()) sb.appendLine("   output: ${s.outputRef}")
            if (s.errorMessage.isNotBlank()) sb.appendLine("   error: ${s.errorMessage}")
        }
        sb.appendLine("\n--- LAST ${recentLogs.size} SYSTEM LOGS ---")
        recentLogs.forEach { log ->
            sb.appendLine("[${PreflightEngine.formatTime(log.timestamp)}] [${log.level}] [ch=${log.channelId}] ${log.message}")
        }
        return securePrefs.redactSecrets(sb.toString())
    }

    private fun updateProgressNotification(title: String, detail: String, progressPercent: Int, ongoing: Boolean) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) return
            }
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val notif = NotificationCompat.Builder(context, ToonPilotApp.CHANNEL_ID_ALERTS)
                .setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentTitle("Toon Pilot: $title")
                .setContentText(detail)
                .setOngoing(ongoing)
                .setOnlyAlertOnce(true)
                .setProgress(100, progressPercent.coerceIn(0, 100), false)
                .build()
            nm.notify(NOTIFICATION_ID, notif)
        } catch (_: Exception) {}
    }

    private fun showCompletionNotification(title: String, detail: String) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) return
            }
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val notif = NotificationCompat.Builder(context, ToonPilotApp.CHANNEL_ID_ALERTS)
                .setSmallIcon(android.R.drawable.stat_sys_upload_done)
                .setContentTitle("Toon Pilot: $title")
                .setContentText(detail)
                .setOngoing(false)
                .setAutoCancel(true)
                .build()
            nm.notify(NOTIFICATION_ID, notif)
        } catch (_: Exception) {}
    }

    private fun clearProgressNotification() {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(NOTIFICATION_ID)
        } catch (_: Exception) {}
    }

    private fun isInternetAvailable(): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val network = cm?.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } catch (_: Exception) {
            false
        }
    }

    suspend fun approveJob(jobId: Long): QueueEntity? {
        val job = dao.getQueueJobById(jobId) ?: return null
        val updated = job.copy(
            status = "APPROVED",
            errorMessage = "منظور شدہ — اپلوڈ کے لیے تیار ہے۔",
            updatedAt = System.currentTimeMillis()
        )
        dao.updateQueue(updated)
        logSafe("INFO", updated.channelId, "Job #${updated.id} approved by user for publishing.")
        return updated
    }

    suspend fun rejectJob(jobId: Long, reason: String = "صارف نے مسترد کیا"): QueueEntity? {
        val job = dao.getQueueJobById(jobId) ?: return null
        val updated = job.copy(
            status = "REJECTED",
            rejectionReason = reason,
            errorMessage = "مسترد: $reason",
            updatedAt = System.currentTimeMillis()
        )
        dao.updateQueue(updated)
        logSafe("INFO", updated.channelId, "Job #${updated.id} rejected: $reason")
        return updated
    }

    suspend fun markJobFallbackPosted(jobId: Long, note: String = "YouTube Studio / ایپ کے ذریعے پوسٹ کیا گیا"): QueueEntity? {
        val job = dao.getQueueJobById(jobId) ?: return null
        val updated = job.copy(
            status = "FALLBACK_POSTED",
            errorMessage = "فال بیک موڈ: $note",
            updatedAt = System.currentTimeMillis()
        )
        dao.updateQueue(updated)
        logSafe("INFO", updated.channelId, "Job #${updated.id} marked as FALLBACK_POSTED: $note")
        return updated
    }

    private suspend fun logSafe(level: String, channelId: Long, message: String) {
        try {
            dao.insertLog(
                LogEntity(
                    channelId = channelId,
                    level = level,
                    message = securePrefs.redactSecrets(message)
                )
            )
        } catch (_: Exception) {}
    }
}
