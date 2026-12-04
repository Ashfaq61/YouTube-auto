package com.example.data.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.data.insights.InsightsRepository
import com.example.data.local.AppDatabase
import com.example.data.local.LogEntity
import com.example.data.network.QuotaManager
import com.example.data.secure.SecurePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class WatchlistSnapshotWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val dao = AppDatabase.getDatabase(context).appDao()
    private val securePrefs = SecurePrefs(context)
    private val quotaManager = QuotaManager(context)
    private val repo = InsightsRepository(context, dao, securePrefs, quotaManager)

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            if (securePrefs.globalKillSwitch) {
                return@withContext Result.success()
            }
            val watchlist = dao.getAllWatchlistOnce()
            for (item in watchlist) {
                if (!quotaManager.hasQuota(10)) break
                repo.analyzeChannelAndSave(
                    workspaceChannelId = item.channelId,
                    rawInput = item.youtubeChannelId,
                    saveToWatchlist = true,
                    markCompetitor = item.isCompetitor
                )
            }
            Result.success()
        } catch (e: Exception) {
            try {
                dao.insertLog(
                    LogEntity(
                        channelId = securePrefs.activeChannelId,
                        level = "WARN",
                        message = securePrefs.redactSecrets("WatchlistSnapshotWorker error: ${e.localizedMessage}")
                    )
                )
            } catch (_: Exception) {}
            Result.retry()
        }
    }
}
