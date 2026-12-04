package com.example.data.worker

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.ToonPilotApp
import com.example.data.local.AppDatabase
import com.example.data.local.LogEntity
import com.example.data.secure.SecurePrefs
import com.example.domain.alerts.TelegramNotifier
import com.example.domain.reports.ReportBuilder
import com.example.domain.reports.ReportType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ScheduledReportWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    private val dao = AppDatabase.getDatabase(context).appDao()
    private val securePrefs = SecurePrefs(context)

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            if (securePrefs.globalKillSwitch || !securePrefs.scheduledReportsEnabled) {
                return@withContext Result.success()
            }

            val channels = dao.getAllChannelsOnce()
            val activeChannel = channels.firstOrNull { it.id == securePrefs.activeChannelId } ?: channels.firstOrNull()
            val channelId = activeChannel?.id ?: 0L

            val snapshotsByChannel = channels.associate { ch ->
                ch.id to dao.getSnapshotsForChannelOnce(ch.id)
            }
            val report = ReportBuilder.buildReport(
                type = ReportType.DAILY,
                channel = activeChannel,
                allChannels = channels,
                snapshotsByChannel = snapshotsByChannel,
                videos = dao.getVideoStatsForChannelOnce(channelId),
                videoIntel = dao.getVideoIntelligenceOnce(channelId),
                compReports = dao.getCompetitorReportsOnce(channelId),
                jobs = dao.getAllQueueOnce().filter { it.channelId == channelId },
                analystReports = dao.getAnalystReportsOnce(channelId)
            )
            dao.insertSavedReport(report)

            postLocalNotification(report.title, report.summaryUrdu)

            if (securePrefs.telegramBotToken.isNotBlank() && securePrefs.telegramChatId.isNotBlank()) {
                TelegramNotifier(securePrefs.telegramBotToken, securePrefs.telegramChatId)
                    .sendAlert("${report.title}\n${report.summaryUrdu}")
            }

            Result.success()
        } catch (e: Exception) {
            try {
                dao.insertLog(
                    LogEntity(
                        channelId = securePrefs.activeChannelId,
                        level = "WARN",
                        message = securePrefs.redactSecrets("ScheduledReportWorker error: ${e.localizedMessage}")
                    )
                )
            } catch (_: Exception) {}
            Result.retry()
        }
    }

    private fun postLocalNotification(title: String, body: String) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted = ContextCompat.checkSelfPermission(
                    applicationContext,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) return
            }
            val notif = NotificationCompat.Builder(applicationContext, ToonPilotApp.CHANNEL_ID_ALERTS)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(applicationContext).notify(9021, notif)
        } catch (_: Exception) {}
    }
}
