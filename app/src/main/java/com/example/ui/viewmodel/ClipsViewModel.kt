package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppDatabase
import com.example.data.local.ChannelEntity
import com.example.data.local.ClipEntity
import com.example.data.local.ClipJobEntity
import com.example.data.local.QueueEntity
import com.example.data.network.QuotaManager
import com.example.data.scheduler.UploadManager
import com.example.data.secure.SecurePrefs
import com.example.data.worker.ClipEngineWorker
import com.example.domain.auth.ChannelAuthManager
import com.example.domain.clips.ClipEngineOrchestrator
import com.example.domain.clips.CreateClipJobOutcome
import com.example.domain.clips.RoomClipPersistence
import com.example.domain.clips.SupoClipConfig
import com.example.domain.clips.SupoClipRestClient
import com.example.domain.clips.SupoClipResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

@OptIn(ExperimentalCoroutinesApi::class)
class ClipsViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application
    private val dao = AppDatabase.getDatabase(application).appDao()
    val securePrefs = SecurePrefs(application)
    private val quotaManager = QuotaManager(application)
    private val uploadManager = UploadManager(application, quotaManager, securePrefs)
    private val channelAuthManager = ChannelAuthManager(application, dao, securePrefs)

    private val clipsDir = File(application.filesDir, "clips").apply { mkdirs() }
    private val ownedSourcesDir = File(application.filesDir, "owned_sources").apply { mkdirs() }
    private val restClient = SupoClipRestClient(redactor = { securePrefs.redactSecrets(it) })
    private val orchestrator = ClipEngineOrchestrator(
        persistence = RoomClipPersistence(dao),
        restClient = restClient,
        clipsDir = clipsDir,
        redactor = { securePrefs.redactSecrets(it) }
    )

    val channels: StateFlow<List<ChannelEntity>> = dao.getAllChannels().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val _selectedChannelId = MutableStateFlow(securePrefs.activeChannelId)
    val selectedChannelId: StateFlow<Long> = _selectedChannelId.asStateFlow()

    val clipJobs: StateFlow<List<ClipJobEntity>> = _selectedChannelId.flatMapLatest { chId ->
        if (chId > 0L) dao.getClipJobsForChannel(chId) else dao.getAllClipJobs()
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val clips: StateFlow<List<ClipEntity>> = _selectedChannelId.flatMapLatest { chId ->
        if (chId > 0L) dao.getClipsForChannel(chId) else dao.getAllClips()
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val ownedRenderedVideos: StateFlow<List<QueueEntity>> = _selectedChannelId.flatMapLatest { chId ->
        val flow = if (chId > 0L) dao.getQueueForChannel(chId) else dao.getAllQueue()
        flow.map { list ->
            list.filter { q ->
                q.outputFilePath.isNotBlank() && File(q.outputFilePath).let { it.exists() && it.length() > 0L }
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val _isWorking = MutableStateFlow(false)
    val isWorking: StateFlow<Boolean> = _isWorking.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _pickedLocalTitle = MutableStateFlow("")
    val pickedLocalTitle: StateFlow<String> = _pickedLocalTitle.asStateFlow()

    private val _pickedLocalPath = MutableStateFlow("")
    val pickedLocalPath: StateFlow<String> = _pickedLocalPath.asStateFlow()

    fun selectChannel(channelId: Long) {
        _selectedChannelId.value = channelId
        securePrefs.activeChannelId = channelId
    }

    fun getSupoClipConfig(): SupoClipConfig {
        return SupoClipConfig(
            serverUrl = securePrefs.supoclipServerUrl,
            apiKey = securePrefs.supoclipApiKey
        )
    }

    fun getBlockedReasonOrNull(): String? {
        return restClient.validateConfig(getSupoClipConfig())?.reasonUrdu
    }

    fun selectOwnedQueueVideo(job: QueueEntity) {
        _pickedLocalTitle.value = job.title
        _pickedLocalPath.value = job.outputFilePath
    }

    fun importOwnedVideoFromPicker(uri: Uri) {
        viewModelScope.launch {
            _isWorking.value = true
            _statusMessage.value = "منتخب ویڈیو کاپی ہو رہی ہے..."
            try {
                val copied = withContext(Dispatchers.IO) {
                    val name = queryDisplayName(uri) ?: "owned_${System.currentTimeMillis()}.mp4"
                    val safeName = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
                    val dest = File(ownedSourcesDir, "${System.currentTimeMillis()}_$safeName")
                    appContext.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(dest).use { output ->
                            input.copyTo(output)
                        }
                    } ?: throw IllegalStateException("فائل پڑھنے میں ناکامی")
                    dest to name.substringBeforeLast('.')
                }
                _pickedLocalPath.value = copied.first.absolutePath
                _pickedLocalTitle.value = copied.second
                _statusMessage.value = "فائل منتخب ہو گئی: ${copied.second} (${copied.first.length() / 1024} KB)"
            } catch (e: Exception) {
                _statusMessage.value = "فائل لوڈ ناکام: ${e.localizedMessage}"
            } finally {
                _isWorking.value = false
            }
        }
    }

    fun createAndStartClipTask(
        channelId: Long,
        sourceTitle: String,
        sourceFilePath: String,
        rightsConfirmed: Boolean,
        clipLengthPreset: String,
        instructions: String
    ) {
        viewModelScope.launch {
            val config = getSupoClipConfig()
            val outcome = orchestrator.enqueueOwnedClipJob(
                channelId = channelId,
                sourceTitle = sourceTitle,
                sourceFilePath = sourceFilePath,
                rightsConfirmed = rightsConfirmed,
                clipLengthPreset = clipLengthPreset,
                instructions = instructions,
                config = config
            )
            when (outcome) {
                is CreateClipJobOutcome.Blocked -> {
                    _statusMessage.value = outcome.reasonUrdu
                }
                is CreateClipJobOutcome.Created -> {
                    _statusMessage.value = "Clip Task #${outcome.jobId} شروع کیا جا رہا ہے..."
                    ClipEngineWorker.enqueueNow(appContext)
                    runJobNow(outcome.jobId)
                }
            }
        }
    }

    fun runJobNow(jobId: Long) {
        viewModelScope.launch {
            _isWorking.value = true
            try {
                val config = getSupoClipConfig()
                val updated = orchestrator.processClipJob(jobId, config)
                if (updated != null) {
                    _statusMessage.value = when (updated.state) {
                        ClipJobEntity.STATE_CLIPS_READY -> "کلپس تیار ہیں: ${updated.progressStage}"
                        ClipJobEntity.STATE_BLOCKED -> updated.lastError
                        ClipJobEntity.STATE_FAILED -> "ناکام (Checkpoint: ${updated.checkpointStep}): ${updated.lastError}"
                        else -> "${updated.state} (${updated.progressPercent}%): ${updated.progressStage}"
                    }
                    if (updated.state in listOf(
                            ClipJobEntity.STATE_QUEUED,
                            ClipJobEntity.STATE_UPLOADING_SOURCE,
                            ClipJobEntity.STATE_TASK_CREATED,
                            ClipJobEntity.STATE_PROCESSING
                        )
                    ) {
                        ClipEngineWorker.enqueueNow(appContext)
                    }
                }
            } finally {
                _isWorking.value = false
            }
        }
    }

    fun downloadClip(clipId: Long) {
        viewModelScope.launch {
            _isWorking.value = true
            _statusMessage.value = "Clip ڈاؤن لوڈ ہو رہا ہے..."
            try {
                when (val res = orchestrator.downloadSingleClip(clipId, getSupoClipConfig())) {
                    is SupoClipResult.Success -> {
                        _statusMessage.value = "Clip ڈاؤن لوڈ مکمل: ${res.data.title}"
                    }
                    is SupoClipResult.Blocked -> _statusMessage.value = res.reasonUrdu
                    is SupoClipResult.Error -> _statusMessage.value = "ڈاؤن لوڈ ناکام: ${res.message}"
                }
            } finally {
                _isWorking.value = false
            }
        }
    }

    fun sendClipToApprovalQueue(clipId: Long) {
        viewModelScope.launch {
            val res = orchestrator.sendClipToApprovalQueue(clipId)
            _statusMessage.value = res.fold(
                onSuccess = { qId -> "کلپ Approval Queue (#$qId) میں بھیج دیا گیا — اب آپ اسے منظور کر کے اپلوڈ کر سکتے ہیں۔" },
                onFailure = { e -> e.localizedMessage ?: "Approval Queue میں بھیجنے میں ناکامی" }
            )
        }
    }

    fun approveAndUploadClip(clipId: Long) {
        viewModelScope.launch {
            if (securePrefs.globalKillSwitch) {
                _statusMessage.value = "Global Kill Switch آن ہے — اپلوڈ معطل ہے۔"
                return@launch
            }
            _isWorking.value = true
            try {
                val approved = orchestrator.approveClipForPublish(clipId)
                val clip = approved.getOrNull() ?: run {
                    _statusMessage.value = approved.exceptionOrNull()?.localizedMessage ?: "منظوری ناکام"
                    return@launch
                }

                val updated = orchestrator.publishApprovedOrFailedClip(clip) { channelId, file, c ->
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
                            title = c.title,
                            description = "${c.viralityReason}\n\n#Shorts #UrduCartoon #ToonPilot",
                            tags = listOf("Urdu", "Shorts", "Cartoon", "ToonPilot"),
                            oauthAccessToken = token,
                            privacyStatus = "public"
                        )
                    }
                }

                _statusMessage.value = when (updated.publishState) {
                    ClipEntity.PUBLISH_LIVE -> "کلپ یوٹیوب پر اپلوڈ ہو گیا: https://youtu.be/${updated.youtubeVideoId}"
                    ClipEntity.PUBLISH_LOCKED_PRIVATE -> "🚨 یوٹیوب نے کلپ کو Private پر لاک کر دیا (Audit درکار) — کامیابی رپورٹ نہیں کی گئی"
                    else -> {
                        ClipEngineWorker.enqueueNow(appContext)
                        "اپلوڈ ناکام (خودکار Retry شیڈول ہو گیا): ${updated.lastError}"
                    }
                }
            } finally {
                _isWorking.value = false
            }
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            appContext.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
            }
        } catch (_: Exception) {
            null
        }
    }
}
