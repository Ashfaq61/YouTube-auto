package com.example.data.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.local.AppDatabase
import com.example.data.local.LogEntity
import com.example.data.network.QuotaManager
import com.example.data.scheduler.UploadManager
import com.example.data.secure.SecurePrefs
import com.example.domain.auth.ChannelAuthManager
import com.example.domain.clips.ClipEngineOrchestrator
import com.example.domain.clips.RoomClipPersistence
import com.example.domain.clips.SupoClipConfig
import com.example.domain.clips.SupoClipRestClient
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Resumes active SupoClip REST tasks from Room checkpoints after device restart or network recovery
 * and auto-retries approved failed YouTube clip uploads via Part A's UploadManager.
 */
class ClipEngineWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val dao = AppDatabase.getDatabase(applicationContext).appDao()
        val securePrefs = SecurePrefs(applicationContext)
        val quotaManager = QuotaManager(applicationContext)
        val uploadManager = UploadManager(applicationContext, quotaManager, securePrefs)
        val channelAuthManager = ChannelAuthManager(applicationContext, dao, securePrefs)

        val config = SupoClipConfig(
            serverUrl = securePrefs.supoclipServerUrl,
            apiKey = securePrefs.supoclipApiKey
        )
        if (!config.isConfigured()) {
            return Result.success()
        }

        val clipsDir = File(applicationContext.filesDir, "clips").apply { mkdirs() }
        val orchestrator = ClipEngineOrchestrator(
            persistence = RoomClipPersistence(dao),
            restClient = SupoClipRestClient(redactor = { securePrefs.redactSecrets(it) }),
            clipsDir = clipsDir,
            redactor = { securePrefs.redactSecrets(it) }
        )

        val summary = orchestrator.runWorkerSweep(
            config = config,
            globalKillSwitch = securePrefs.globalKillSwitch
        ) { channelId, file, clip ->
            val tokenRes = channelAuthManager.getValidAccessToken(channelId)
            val token = tokenRes.getOrNull()
            if (token.isNullOrBlank()) {
                UploadManager.UploadResult(
                    success = false,
                    videoId = null,
                    message = tokenRes.exceptionOrNull()?.localizedMessage
                        ?: "چینل کے لیے Google OAuth ٹوکن موجود نہیں (دوبارہ لاگ اِن درکار ہے)"
                )
            } else {
                uploadManager.uploadVideoFile(
                    file = file,
                    title = clip.title,
                    description = "${clip.viralityReason}\n\n#Shorts #UrduCartoon #ToonPilot",
                    tags = listOf("Urdu", "Shorts", "Cartoon", "ToonPilot"),
                    oauthAccessToken = token,
                    privacyStatus = "public"
                )
            }
        }

        try {
            dao.insertLog(
                LogEntity(
                    channelId = securePrefs.activeChannelId,
                    level = "INFO",
                    message = securePrefs.redactSecrets(
                        "ClipEngineWorker sweep: jobs=${summary.processedJobs}, ready=${summary.completedJobs}, retry=${summary.failedOrRetryingJobs}, blocked=${summary.blockedJobs}, pubRetry=${summary.retriedPublishes}, pubOk=${summary.successfulPublishes}"
                    )
                )
            )
        } catch (_: Exception) {}

        val hasIncompleteWork = dao.getResumableClipJobsOnce().isNotEmpty() ||
            dao.getClipsPendingPublishOnce().any { it.publishRetryCount < 5 }

        return if (hasIncompleteWork) Result.retry() else Result.success()
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "toon_pilot_clip_engine_worker"

        fun enqueueNow(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = OneTimeWorkRequestBuilder<ClipEngineWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.REPLACE, req)
        }
    }
}
