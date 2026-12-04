package com.example.data.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.data.local.AppDatabase
import com.example.data.network.QuotaManager
import com.example.data.secure.SecurePrefs
import com.example.domain.pipeline.HealerService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class VerificationWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val dao = AppDatabase.getDatabase(context).appDao()
    private val securePrefs = SecurePrefs(context)
    private val quotaManager = QuotaManager(context)
    private val healerService = HealerService(context, dao, securePrefs, quotaManager)

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        return@withContext try {
            if (securePrefs.globalKillSwitch) {
                Result.success()
            } else {
                healerService.verifyAndHealChannel(null)
                Result.success()
            }
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
