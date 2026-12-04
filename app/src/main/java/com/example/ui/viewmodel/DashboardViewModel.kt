package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppDatabase
import com.example.data.local.ChannelEntity
import com.example.data.local.ComplianceAuditEntity
import com.example.data.local.PipelineStepEntity
import com.example.data.local.QueueEntity
import com.example.data.network.QuotaManager
import com.example.data.secure.SecurePrefs
import com.example.domain.diagnostics.PreflightCheckItem
import com.example.domain.diagnostics.PreflightEngine
import com.example.domain.diagnostics.TestUploadStep
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class QueueBucketCounts(
    val planned: Int = 0,
    val rendering: Int = 0,
    val uploading: Int = 0,
    val live: Int = 0,
    val failed: Int = 0,
    val totalToday: Int = 0,
    val lastUpdatedAt: Long = 0L
)

class DashboardViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AppDatabase.getDatabase(application).appDao()
    val securePrefs = SecurePrefs(application)
    private val quotaManager = QuotaManager(application)
    private val preflightEngine = PreflightEngine(application, dao, securePrefs, quotaManager)

    val channels: StateFlow<List<ChannelEntity>> = dao.getAllChannels().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val allQueueJobs: StateFlow<List<QueueEntity>> = dao.getAllQueue().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val allPipelineSteps: StateFlow<List<PipelineStepEntity>> = dao.getAllPipelineSteps().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val complianceAudits: StateFlow<List<ComplianceAuditEntity>> = dao.getAllComplianceAudits().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val _quotaUsed = MutableStateFlow(quotaManager.getUsedUnits())
    val quotaUsed: StateFlow<Int> = _quotaUsed.asStateFlow()

    private val _quotaUpdatedAt = MutableStateFlow(quotaManager.getLastUpdatedAt())
    val quotaUpdatedAt: StateFlow<Long> = _quotaUpdatedAt.asStateFlow()

    private val _selectedChannelId = MutableStateFlow(securePrefs.activeChannelId)
    val selectedChannelId: StateFlow<Long> = _selectedChannelId.asStateFlow()

    private val _refreshTick = MutableStateFlow(0)

    private val _testUploadSteps = MutableStateFlow<List<TestUploadStep>>(emptyList())
    val testUploadSteps: StateFlow<List<TestUploadStep>> = _testUploadSteps.asStateFlow()

    private val _isRunningTestUpload = MutableStateFlow(false)
    val isRunningTestUpload: StateFlow<Boolean> = _isRunningTestUpload.asStateFlow()

    private val _lastTestJobId = MutableStateFlow<Long?>(null)
    val lastTestJobId: StateFlow<Long?> = _lastTestJobId.asStateFlow()

    val preflightChecks: StateFlow<List<PreflightCheckItem>> = combine(
        channels,
        allQueueJobs,
        allPipelineSteps,
        selectedChannelId,
        _refreshTick
    ) { channelList, jobs, steps, chosenId, _ ->
        val channel = channelList.firstOrNull { it.id == chosenId } ?: channelList.firstOrNull()
        val latestFailedStep = steps.firstOrNull {
            it.status == PipelineStepEntity.STATUS_FAILED && (channel == null || it.channelId == channel.id)
        }
        preflightEngine.evaluateChannel(channel, jobs, latestFailedStep)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    fun refreshDashboard() {
        _quotaUsed.value = quotaManager.getUsedUnits()
        _quotaUpdatedAt.value = quotaManager.getLastUpdatedAt()
        _refreshTick.value++
    }

    fun selectChannel(channelId: Long) {
        _selectedChannelId.value = channelId
        securePrefs.activeChannelId = channelId
        refreshDashboard()
    }

    fun setReviewMode(mode: String) {
        securePrefs.reviewMode = mode
        refreshDashboard()
    }

    fun toggleReviewMode(enabled: Boolean) {
        securePrefs.reviewModeEnabled = enabled
        refreshDashboard()
    }

    fun saveChannelOAuthToken(channelId: Long, token: String) {
        securePrefs.setChannelOAuthToken(channelId, token)
        refreshDashboard()
    }

    fun clearChannelOAuthToken(channelId: Long) {
        securePrefs.clearChannelOAuthToken(channelId)
        refreshDashboard()
    }

    suspend fun verifyChannelScopes(channelId: Long): String {
        val result = preflightEngine.inspectOAuthTokenScopes(channelId)
        refreshDashboard()
        return result
    }

    fun runTestVideoAndUnlistedUpload(channel: ChannelEntity?) {
        if (_isRunningTestUpload.value) return
        viewModelScope.launch {
            _isRunningTestUpload.value = true
            try {
                val jobId = preflightEngine.runTestVideoAndUnlistedUpload(channel) { steps ->
                    _testUploadSteps.value = steps
                }
                _lastTestJobId.value = jobId
            } finally {
                _isRunningTestUpload.value = false
                refreshDashboard()
            }
        }
    }

    fun computeTodayQueueCounts(jobs: List<QueueEntity>): QueueBucketCounts {
        val todayStart = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis

        val todaysJobs = jobs.filter { job ->
            val ts = if (job.updatedAt > 0L) job.updatedAt else job.scheduledTime
            ts >= todayStart
        }

        var planned = 0
        var rendering = 0
        var uploading = 0
        var live = 0
        var failed = 0
        var latestTs = 0L

        todaysJobs.forEach { job ->
            val ts = if (job.updatedAt > 0L) job.updatedAt else job.scheduledTime
            if (ts > latestTs) latestTs = ts
            when (PreflightEngine.normalizeStatus(job.status)) {
                "PLANNED" -> planned++
                "RENDERING" -> rendering++
                "UPLOADING" -> uploading++
                "LIVE" -> live++
                "FAILED" -> failed++
            }
        }
        if (latestTs == 0L && jobs.isNotEmpty()) {
            latestTs = jobs.maxOf { if (it.updatedAt > 0L) it.updatedAt else it.scheduledTime }
        }

        return QueueBucketCounts(
            planned = planned,
            rendering = rendering,
            uploading = uploading,
            live = live,
            failed = failed,
            totalToday = todaysJobs.size,
            lastUpdatedAt = latestTs
        )
    }

    fun redact(text: String): String = securePrefs.redactSecrets(text)
}
