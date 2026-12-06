package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppDatabase
import com.example.data.local.ChannelEntity
import com.example.data.local.QueueEntity
import com.example.data.network.QuotaManager
import com.example.data.secure.SecurePrefs
import com.example.domain.auth.ChannelAuthInfo
import com.example.domain.auth.ChannelAuthManager
import com.example.domain.pipeline.PipelineRunner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class QuotaDisplayInfo(
    val usedUnits: Int = 0,
    val totalLimit: Int = 10000,
    val remainingUnits: Int = 10000,
    val costPerUpload: Int = 1600,
    val possibleUploadsRemaining: Int = 6,
    val resetTimeUrdu: String = "روزانہ آدھی رات (PST) خودکار ری سیٹ"
)

data class PostingHealthState(
    val channels: List<ChannelAuthInfo> = emptyList(),
    val quota: QuotaDisplayInfo = QuotaDisplayInfo(),
    val lastSuccessfulUpload: QueueEntity? = null,
    val lastFailedUpload: QueueEntity? = null,
    val approvalQueue: List<QueueEntity> = emptyList(),
    val autoPostApprovedTemplates: Boolean = false,
    val reviewMode: String = SecurePrefs.REVIEW_DRY_RUN,
    val statusMessage: String? = null
)

class PostingHealthViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AppDatabase.getDatabase(application).appDao()
    val securePrefs = SecurePrefs(application)
    private val quotaManager = QuotaManager(application)
    val channelAuthManager = ChannelAuthManager(application, dao, securePrefs)
    val pipelineRunner = PipelineRunner(application, dao, securePrefs, quotaManager)

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _refreshTrigger = MutableStateFlow(0)

    val healthState: StateFlow<PostingHealthState> = combine(
        dao.getAllChannels(),
        dao.getAllQueue(),
        _refreshTrigger
    ) { channels, queueJobs, _ ->
        buildHealthState(channels, queueJobs)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = buildHealthState(emptyList(), emptyList())
    )

    private fun buildHealthState(channels: List<ChannelEntity>, queueJobs: List<QueueEntity>): PostingHealthState {
        val channelInfos = channels.map { channelAuthManager.getChannelAuthInfo(it) }

        val usedUnits = quotaManager.getUsedUnits()
        val totalLimit = 10000
        val remaining = (totalLimit - usedUnits).coerceAtLeast(0)
        val possibleUploads = remaining / 1600
        val quotaInfo = QuotaDisplayInfo(
            usedUnits = usedUnits,
            totalLimit = totalLimit,
            remainingUnits = remaining,
            possibleUploadsRemaining = possibleUploads
        )

        // Find last successful upload
        val lastSuccess = queueJobs
            .filter { it.status == "LIVE" || (it.uploadStatus.equals("processed", ignoreCase = true) && it.videoId.isNotBlank()) }
            .maxByOrNull { it.updatedAt }

        // Find last failed or locked upload
        val lastFailed = queueJobs
            .filter {
                it.status == "FAILED" ||
                it.status == "LOCKED_PRIVATE" ||
                it.errorMessage.contains("Private پر لاک", ignoreCase = true) ||
                it.errorMessage.contains("ناکام", ignoreCase = true)
            }
            .maxByOrNull { it.updatedAt }

        // Pending approval queue (jobs waiting for publishing authorization)
        val pendingApproval = queueJobs
            .filter { it.status == "PENDING_APPROVAL" || it.status == "APPROVED" }
            .sortedByDescending { it.updatedAt }

        return PostingHealthState(
            channels = channelInfos,
            quota = quotaInfo,
            lastSuccessfulUpload = lastSuccess,
            lastFailedUpload = lastFailed,
            approvalQueue = pendingApproval,
            autoPostApprovedTemplates = securePrefs.autoPostApprovedTemplates,
            reviewMode = securePrefs.reviewMode,
            statusMessage = _statusMessage.value
        )
    }

    fun setAutoPostApprovedTemplates(enabled: Boolean) {
        securePrefs.autoPostApprovedTemplates = enabled
        _refreshTrigger.value += 1
        _statusMessage.value = if (enabled) {
            "خودکار پوسٹنگ فعال: منظور شدہ ویڈیوز خودکار اپلوڈ ہوں گی۔"
        } else {
            "محفوظ موڈ: ہر ویڈیو کی پوسٹنگ سے پہلے آپ کی منظوری درکار ہوگی۔"
        }
    }

    fun setReviewMode(mode: String) {
        securePrefs.reviewMode = mode
        _refreshTrigger.value += 1
    }

    fun approveJob(jobId: Long) {
        viewModelScope.launch {
            try {
                pipelineRunner.approveJob(jobId)
                _statusMessage.value = "ویڈیو #${jobId} منظور کر لی گئی۔ اپلوڈ پائپ لائن اب جاری ہوگی۔"
                _refreshTrigger.value += 1
            } catch (e: Exception) {
                _statusMessage.value = "منظوری میں خرابی: ${e.localizedMessage}"
            }
        }
    }

    fun rejectJob(jobId: Long, reason: String = "صارف نے مسترد کیا") {
        viewModelScope.launch {
            try {
                pipelineRunner.rejectJob(jobId, reason)
                _statusMessage.value = "ویڈیو #${jobId} مسترد کر دی گئی۔"
                _refreshTrigger.value += 1
            } catch (e: Exception) {
                _statusMessage.value = "مسترد کرنے میں خرابی: ${e.localizedMessage}"
            }
        }
    }

    fun markFallbackPosted(jobId: Long, note: String = "YouTube Studio / ایپ کے ذریعے پوسٹ کیا گیا") {
        viewModelScope.launch {
            try {
                pipelineRunner.markJobFallbackPosted(jobId, note)
                _statusMessage.value = "ویڈیو #${jobId} کو فال بیک پوسٹ کے طور پر نشان زد کر دیا گیا۔"
                _refreshTrigger.value += 1
            } catch (e: Exception) {
                _statusMessage.value = "فال بیک اپڈیٹ میں خرابی: ${e.localizedMessage}"
            }
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun refresh() {
        _refreshTrigger.value += 1
    }
}
