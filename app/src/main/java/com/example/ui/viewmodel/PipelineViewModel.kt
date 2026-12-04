package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppDatabase
import com.example.data.local.ChannelEntity
import com.example.data.local.PipelineStepEntity
import com.example.data.local.QueueEntity
import com.example.data.network.QuotaManager
import com.example.data.secure.SecurePrefs
import com.example.domain.diagnostics.FeatureTruthAudit
import com.example.domain.diagnostics.FeatureTruthItem
import com.example.domain.pipeline.PipelineRunner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PipelineViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AppDatabase.getDatabase(application).appDao()
    val securePrefs = SecurePrefs(application)
    private val quotaManager = QuotaManager(application)
    private val pipelineRunner = PipelineRunner(application, dao, securePrefs, quotaManager)

    val allJobs: StateFlow<List<QueueEntity>> = dao.getAllQueue().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val allSteps: StateFlow<List<PipelineStepEntity>> = dao.getAllPipelineSteps().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val channels: StateFlow<List<ChannelEntity>> = dao.getAllChannels().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val _selectedJobId = MutableStateFlow<Long?>(null)
    val selectedJobId: StateFlow<Long?> = _selectedJobId.asStateFlow()

    private val _selectedFilter = MutableStateFlow("ALL")
    val selectedFilter: StateFlow<String> = _selectedFilter.asStateFlow()

    private val _busyJobId = MutableStateFlow<Long?>(null)
    val busyJobId: StateFlow<Long?> = _busyJobId.asStateFlow()

    private val _liveStepBanner = MutableStateFlow("")
    val liveStepBanner: StateFlow<String> = _liveStepBanner.asStateFlow()

    val truthFeatures: List<FeatureTruthItem> = FeatureTruthAudit.getAllFeatures()

    fun selectJob(jobId: Long?) {
        _selectedJobId.value = jobId
        if (jobId != null) {
            viewModelScope.launch(Dispatchers.IO) {
                val job = dao.getQueueJobById(jobId) ?: return@launch
                pipelineRunner.ensureStepsExist(job)
            }
        }
    }

    fun setFilter(filter: String) {
        _selectedFilter.value = filter.uppercase()
    }

    fun stepsForJobFlow(jobId: Long): Flow<List<PipelineStepEntity>> {
        return dao.getStepsForJob(jobId)
    }

    fun runOrRetryFromStep(
        jobId: Long,
        startFromStep: String? = null,
        bypassDryRun: Boolean = false
    ) {
        if (_busyJobId.value != null) return
        viewModelScope.launch {
            _busyJobId.value = jobId
            _liveStepBanner.value = "پائپ لائن شروع ہو رہی ہے..."
            try {
                pipelineRunner.runJob(
                    jobId = jobId,
                    startFromStep = startFromStep,
                    bypassDryRun = bypassDryRun
                ) { step, msg ->
                    _liveStepBanner.value = "$step: $msg"
                }
            } finally {
                _busyJobId.value = null
                _liveStepBanner.value = ""
            }
        }
    }

    fun createAndRunShortJob(
        channelId: Long,
        title: String,
        script: String,
        requestedPrivacy: String = "unlisted",
        bypassDryRun: Boolean = false
    ) {
        if (_busyJobId.value != null) return
        viewModelScope.launch {
            val cleanTitle = title.trim().ifBlank { "Toon Pilot Short #${System.currentTimeMillis() % 10000}" }
            val cleanScript = script.trim().ifBlank {
                "ایک ننھے خرگوش نے محنت اور سچائی سے جنگل کے سب جانوروں کا دل جیت لیا۔"
            }
            val jobId = dao.insertQueueReturnId(
                QueueEntity(
                    channelId = channelId,
                    videoType = "Short",
                    title = cleanTitle,
                    script = cleanScript,
                    status = "PLANNED",
                    requestedPrivacy = requestedPrivacy,
                    scheduledTime = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis()
                )
            )
            _selectedJobId.value = jobId
            runOrRetryFromStep(jobId, startFromStep = null, bypassDryRun = bypassDryRun)
        }
    }

    suspend fun buildDiagnosticsText(job: QueueEntity): String = withContext(Dispatchers.IO) {
        val steps = dao.getStepsForJobOnce(job.id)
        val logs = dao.getRecentLogsOnce()
        pipelineRunner.buildJobDiagnostics(job, steps, logs)
    }

    fun redact(text: String): String = securePrefs.redactSecrets(text)
}
