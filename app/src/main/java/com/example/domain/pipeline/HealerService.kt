package com.example.domain.pipeline

import android.content.Context
import com.example.data.local.AppDao
import com.example.data.local.ChannelEntity
import com.example.data.local.LogEntity
import com.example.data.local.PipelineStepEntity
import com.example.data.local.QueueEntity
import com.example.data.network.QuotaManager
import com.example.data.scheduler.UploadManager
import com.example.data.secure.ApiProvider
import com.example.data.secure.SecurePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class HealerSummary(
    val verifiedLiveCount: Int,
    val recoveredStalledCount: Int,
    val privateAuditWarnings: Int,
    val notes: List<String>
)

class HealerService(
    private val context: Context,
    private val dao: AppDao,
    private val securePrefs: SecurePrefs,
    private val quotaManager: QuotaManager
) {
    private val uploadManager = UploadManager(context, quotaManager, securePrefs)

    suspend fun verifyAndHealChannel(channel: ChannelEntity? = null): HealerSummary = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val allJobs = dao.getAllQueueOnce().filter { channel == null || it.channelId == channel.id }
        val ytKey = securePrefs.getNextActiveKey(ApiProvider.YOUTUBE.id)?.key.orEmpty()

        val summary = runVerificationAndHealing(
            jobs = allJobs,
            nowMillis = now,
            ytKey = ytKey,
            getStepsForJob = { dao.getStepsForJobOnce(it) },
            updateStep = { dao.updatePipelineStep(it) },
            updateQueue = { dao.updateQueue(it) },
            getOAuthTokenForChannel = { securePrefs.getChannelOAuthToken(it) },
            pollStatus = { videoId, token, key -> uploadManager.pollProcessingStatus(videoId, token, key) }
        )

        val summaryText = "Healer run: verified=${summary.verifiedLiveCount}, recovered=${summary.recoveredStalledCount}, privateAuditWarnings=${summary.privateAuditWarnings}"
        try {
            dao.insertLog(
                LogEntity(
                    channelId = channel?.id ?: securePrefs.activeChannelId,
                    level = if (summary.privateAuditWarnings > 0 || summary.recoveredStalledCount > 0) "WARN" else "INFO",
                    message = securePrefs.redactSecrets(summaryText)
                )
            )
        } catch (_: Exception) {}

        summary
    }

    companion object {
        const val STALLED_THRESHOLD_MS = 30 * 60 * 1000L

        fun isJobStalled(job: QueueEntity, nowMillis: Long, thresholdMs: Long = STALLED_THRESHOLD_MS): Boolean {
            if (job.status != "RENDERING" && job.status != "UPLOADING") return false
            val lastUpdate = job.updatedAt.takeIf { it > 0L } ?: job.scheduledTime
            return (nowMillis - lastUpdate) > thresholdMs
        }

        suspend fun runVerificationAndHealing(
            jobs: List<QueueEntity>,
            nowMillis: Long,
            ytKey: String,
            getStepsForJob: suspend (Long) -> List<PipelineStepEntity>,
            updateStep: suspend (PipelineStepEntity) -> Unit,
            updateQueue: suspend (QueueEntity) -> Unit,
            getOAuthTokenForChannel: (Long) -> String,
            pollStatus: suspend (videoId: String, oauthToken: String, apiKey: String) -> UploadManager.ProcessingStatusResult
        ): HealerSummary {
            var verifiedCount = 0
            var recoveredCount = 0
            var auditWarnings = 0
            val notes = mutableListOf<String>()

            // 1. Recover stalled jobs stuck in RENDERING / UPLOADING for > 30 minutes
            jobs.filter { isJobStalled(it, nowMillis) }.forEach { job ->
                val steps = getStepsForJob(job.id)
                steps.filter { it.status == PipelineStepEntity.STATUS_RUNNING }.forEach { running ->
                    updateStep(
                        running.copy(
                            status = PipelineStepEntity.STATUS_FAILED,
                            endedAt = nowMillis,
                            durationMs = (nowMillis - running.startedAt).coerceAtLeast(1L),
                            errorMessage = "HealerService: جاب 30 منٹ سے رکی ہوئی تھی — Retry کریں۔"
                        )
                    )
                }
                updateQueue(
                    job.copy(
                        status = "FAILED",
                        errorMessage = "HealerService: رکی ہوئی جاب بحال کی گئی (Retry دستیاب)۔",
                        updatedAt = nowMillis
                    )
                )
                recoveredCount++
                notes.add("Job #${job.id} (${job.title}) recovered from stalled ${job.status}.")
            }

            // 2. Post-upload verification loop for LIVE jobs with videoId
            jobs.filter { it.status == "LIVE" && it.videoId.isNotBlank() }.take(10).forEach { job ->
                val token = getOAuthTokenForChannel(job.channelId)
                if (token.isNotBlank() || ytKey.isNotBlank()) {
                    val poll = pollStatus(job.videoId, token, ytKey)
                    if (poll.success) {
                        verifiedCount++
                        val updated = job.copy(
                            uploadStatus = poll.uploadStatus,
                            privacyStatus = poll.privacyStatus,
                            rejectionReason = poll.rejectionReason,
                            failureReason = poll.failureReason,
                            updatedAt = nowMillis
                        )
                        updateQueue(updated)

                        if (job.requestedPrivacy.equals("public", true) && poll.privacyStatus.equals("private", true)) {
                            auditWarnings++
                            notes.add("Job #${job.id}: YouTube ne private rakha (API audit chahiye)")
                        }
                        if (poll.uploadStatus.equals("rejected", true) || poll.uploadStatus.equals("failed", true)) {
                            val err = poll.rejectionReason.ifBlank { poll.failureReason }.ifBlank { poll.uploadStatus }
                            updateQueue(updated.copy(status = "FAILED", errorMessage = "Post-upload check: $err"))
                            notes.add("Job #${job.id} rejected/failed by YouTube: $err")
                        }
                    }
                }
            }

            return HealerSummary(verifiedCount, recoveredCount, auditWarnings, notes)
        }
    }
}
