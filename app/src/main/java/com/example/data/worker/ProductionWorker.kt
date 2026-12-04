package com.example.data.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.data.local.AppDatabase
import com.example.data.local.LogEntity
import com.example.data.network.QuotaManager
import com.example.data.secure.SecurePrefs
import com.example.domain.pipeline.PipelineRunner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ProductionWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val dao = AppDatabase.getDatabase(context).appDao()
    private val securePrefs = SecurePrefs(context)
    private val quotaManager = QuotaManager(context)
    private val pipelineRunner = PipelineRunner(context, dao, securePrefs, quotaManager)

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            if (securePrefs.globalKillSwitch) {
                dao.insertLog(
                    LogEntity(
                        channelId = securePrefs.activeChannelId,
                        level = "WARN",
                        message = "ProductionWorker skipped: Global Kill Switch is active."
                    )
                )
                return@withContext Result.success()
            }

            val plannedJobs = dao.getAllQueueOnce()
                .filter { it.status.equals("PLANNED", ignoreCase = true) }

            for (job in plannedJobs) {
                pipelineRunner.runJob(jobId = job.id, bypassDryRun = false)
            }
            Result.success()
        } catch (e: Exception) {
            try {
                dao.insertLog(
                    LogEntity(
                        channelId = securePrefs.activeChannelId,
                        level = "ERROR",
                        message = securePrefs.redactSecrets("ProductionWorker error: ${e.localizedMessage}")
                    )
                )
            } catch (_: Exception) {}
            Result.retry()
        }
    }
}
