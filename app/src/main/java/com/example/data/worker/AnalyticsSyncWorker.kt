package com.example.data.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.data.analytics.ChannelAnalyticsRepository
import com.example.data.local.AppDatabase
import com.example.data.local.LogEntity
import com.example.data.network.QuotaManager
import com.example.data.secure.SecurePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AnalyticsSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val dao = AppDatabase.getDatabase(context).appDao()
    private val securePrefs = SecurePrefs(context)
    private val quotaManager = QuotaManager(context)
    private val repository = ChannelAnalyticsRepository(context, dao, securePrefs, quotaManager)

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            if (securePrefs.globalKillSwitch) {
                return@withContext Result.success()
            }
            val channels = dao.getAllChannelsOnce()
            for (ch in channels) {
                if (ch.status.equals("Active", ignoreCase = true)) {
                    repository.syncChannel(ch)
                }
            }
            Result.success()
        } catch (e: Exception) {
            try {
                dao.insertLog(
                    LogEntity(
                        channelId = securePrefs.activeChannelId,
                        level = "ERROR",
                        message = securePrefs.redactSecrets("AnalyticsSyncWorker error: ${e.localizedMessage}")
                    )
                )
            } catch (_: Exception) {}
            Result.retry()
        }
    }
}
