package com.example.domain.health

import android.content.Context
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.StatFs
import com.example.data.local.AppDatabase
import com.example.data.network.QuotaManager
import com.example.data.secure.ApiProvider
import com.example.data.secure.SecurePrefs
import kotlinx.coroutines.runBlocking

data class ComponentHealth(
    val componentName: String,
    val status: String, // OK, WARN, ERROR
    val details: String
)

class HealthMonitor(private val context: Context? = null) {
    fun checkHealth(): List<ComponentHealth> {
        val appContext = context ?: return listOf(
            ComponentHealth(
                "Context",
                "WARN",
                "HealthMonitor initialized without Context; pass Context for live diagnostics."
            )
        )

        val securePrefs = SecurePrefs(appContext)
        val quotaManager = QuotaManager(appContext)
        val dao = AppDatabase.getDatabase(appContext).appDao()

        // 1. MediaCodec Hardware/Software Check
        val (hasAvc, hasAac) = try {
            val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            val avc = codecs.any { it.isEncoder && it.supportedTypes.any { t -> t.equals(MediaFormat.MIMETYPE_VIDEO_AVC, true) } }
            val aac = codecs.any { it.isEncoder && it.supportedTypes.any { t -> t.equals(MediaFormat.MIMETYPE_AUDIO_AAC, true) } }
            avc to aac
        } catch (_: Exception) {
            false to false
        }
        val renderHealth = when {
            hasAvc && hasAac -> ComponentHealth("Render Engine", "OK", "H.264 Video & AAC Audio encoders available.")
            hasAvc -> ComponentHealth("Render Engine", "WARN", "H.264 encoder present, AAC encoder missing.")
            else -> ComponentHealth("Render Engine", "ERROR", "No MediaCodec H.264 video encoder detected on device.")
        }

        // 2. YouTube OAuth Auth
        val activeChannelId = securePrefs.activeChannelId
        val activeChannel = try { runBlocking { dao.getChannelById(activeChannelId) } } catch (_: Exception) { null }
        val hasToken = activeChannel != null && securePrefs.hasValidChannelOAuthToken(
            activeChannel.id,
            activeChannel.accessToken,
            activeChannel.tokenExpiry
        )
        val authHealth = when {
            activeChannel == null -> ComponentHealth("YouTube Auth", "WARN", "کوئی فعال چینل موجود نہیں؛ Channels میں شامل کریں۔")
            hasToken -> ComponentHealth("YouTube Auth", "OK", "چینل '${activeChannel.name}' کا OAuth ٹوکن موجود ہے۔")
            else -> ComponentHealth("YouTube Auth", "ERROR", "چینل '${activeChannel.name}' کا OAuth ٹوکن موجود نہیں یا میعاد ختم۔")
        }

        // 3. API Quota
        val usedUnits = quotaManager.getUsedUnits()
        val quotaHealth = when {
            usedUnits >= 10_000 -> ComponentHealth("API Quota", "ERROR", "روزانہ کوٹہ ختم ($usedUnits / 10,000 یونٹس)۔")
            usedUnits >= 8_000 -> ComponentHealth("API Quota", "WARN", "کوٹہ 80% سے زیادہ استعمال ہوا ($usedUnits / 10,000)۔")
            else -> ComponentHealth("API Quota", "OK", "آج کا استعمال: $usedUnits / 10,000 یونٹس۔")
        }

        // 4. AI & YouTube API Keys
        val usableAi = ApiProvider.entries.filter { it.isAiProvider }
            .flatMap { securePrefs.getKeysForProvider(it.id) }
            .count { it.isUsable() }
        val usableYt = securePrefs.getKeysForProvider(ApiProvider.YOUTUBE.id).count { it.isUsable() }
        val keysHealth = when {
            usableAi > 0 && usableYt > 0 -> ComponentHealth("API Keys", "OK", "فعال کلیدیں: AI=$usableAi, YouTube=$usableYt")
            usableAi > 0 || usableYt > 0 -> ComponentHealth("API Keys", "WARN", "ناقص/ادھوری کلیدیں: AI=$usableAi, YouTube=$usableYt")
            else -> ComponentHealth("API Keys", "ERROR", "کوئی فعال AI یا YouTube API کلید موجود نہیں۔")
        }

        // 5. Storage & Room Database
        val storageHealth = try {
            val freeMb = StatFs(appContext.filesDir.absolutePath).availableBytes / (1024L * 1024L)
            val totalJobs = runBlocking { dao.getAllQueueOnce().size }
            val latestFailedStep = runBlocking { dao.getLatestFailedPipelineStep() }
            if (freeMb < 100L) {
                ComponentHealth("Storage & DB", "ERROR", "خالی جگہ کم ہے (${freeMb} MB)۔ محفوظ جابز: $totalJobs")
            } else if (latestFailedStep != null) {
                val safeErr = securePrefs.redactSecrets(latestFailedStep.errorMessage.take(120))
                ComponentHealth(
                    "Storage & Pipeline",
                    "WARN",
                    "$freeMb MB خالی • $totalJobs جابز • آخری ناکام مرحلہ (${latestFailedStep.step}): $safeErr"
                )
            } else {
                ComponentHealth("Storage & DB", "OK", "Room DB فعال ($totalJobs جابز) • $freeMb MB خالی جگہ۔")
            }
        } catch (e: Exception) {
            ComponentHealth("Storage & DB", "ERROR", "DB/Storage error: ${e.localizedMessage}")
        }

        return listOf(renderHealth, authHealth, quotaHealth, keysHealth, storageHealth)
    }
}
