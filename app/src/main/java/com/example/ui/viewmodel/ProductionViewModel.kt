package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppDatabase
import com.example.data.local.AssetLicenseEntity
import com.example.data.local.AuditLogEntity
import com.example.data.local.CartoonCharacterEntity
import com.example.data.local.ChannelEntity
import com.example.data.local.QueueEntity
import com.example.data.network.CouncilService
import com.example.data.network.QuotaManager
import com.example.data.secure.SecurePrefs
import com.example.domain.cartoon.CartoonQualityGate
import com.example.domain.cartoon.CartoonRenderResult
import com.example.domain.cartoon.CartoonRenderer
import com.example.domain.cartoon.CharacterSpriteLibrary
import com.example.domain.cartoon.ComedyAudioMixer
import com.example.domain.cartoon.QualityGateReport
import com.example.domain.cartoon.SilentComedyRasterizer
import com.example.domain.cartoon.SilentComedyRenderResult
import com.example.domain.cartoon.SilentGagEngine
import com.example.domain.cartoon.SilentGagScriptJson
import com.example.domain.cartoon.UrduStoryEngine
import com.example.domain.cartoon.UrduStoryJson
import com.example.domain.pipeline.PipelineRunner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class ProductionViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AppDatabase.getDatabase(application).appDao()
    private val securePrefs = SecurePrefs(application)
    private val quotaManager = QuotaManager(application)
    private val councilService = CouncilService(application)
    private val cartoonRenderer = CartoonRenderer(application)
    private val pipelineRunner = PipelineRunner(application, dao, securePrefs, quotaManager)

    val channels: StateFlow<List<ChannelEntity>> = dao.getAllChannels().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val characters: StateFlow<List<CartoonCharacterEntity>> = dao.getCartoonCharacters(0L).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val assetLicenses: StateFlow<List<AssetLicenseEntity>> = dao.getAssetLicenses(0L).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val _isSilentComedyMode = MutableStateFlow(securePrefs.silentComedyDefaultEnabled)
    val isSilentComedyMode: StateFlow<Boolean> = _isSilentComedyMode.asStateFlow()

    private val _silentGagScript = MutableStateFlow<SilentGagScriptJson?>(null)
    val silentGagScript: StateFlow<SilentGagScriptJson?> = _silentGagScript.asStateFlow()

    private val _silentRenderResult = MutableStateFlow<SilentComedyRenderResult?>(null)
    val silentRenderResult: StateFlow<SilentComedyRenderResult?> = _silentRenderResult.asStateFlow()

    private val _contactSheetFile = MutableStateFlow<File?>(null)
    val contactSheetFile: StateFlow<File?> = _contactSheetFile.asStateFlow()

    private val _storyJson = MutableStateFlow<UrduStoryJson?>(null)
    val storyJson: StateFlow<UrduStoryJson?> = _storyJson.asStateFlow()

    private val _rawStoryJsonText = MutableStateFlow("")
    val rawStoryJsonText: StateFlow<String> = _rawStoryJsonText.asStateFlow()

    private val _selectedCharacterKeys = MutableStateFlow(CharacterSpriteLibrary.silentComedyDefaultTrio)
    val selectedCharacterKeys: StateFlow<List<String>> = _selectedCharacterKeys.asStateFlow()

    private val _qualityReport = MutableStateFlow<QualityGateReport?>(null)
    val qualityReport: StateFlow<QualityGateReport?> = _qualityReport.asStateFlow()

    private val _renderResult = MutableStateFlow<CartoonRenderResult?>(null)
    val renderResult: StateFlow<CartoonRenderResult?> = _renderResult.asStateFlow()

    private val _isProducing = MutableStateFlow(false)
    val isProducing: StateFlow<Boolean> = _isProducing.asStateFlow()

    private val _progressPercent = MutableStateFlow(0)
    val progressPercent: StateFlow<Int> = _progressPercent.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    init {
        seedDefaultCharactersAndLicenses()
    }

    private fun seedDefaultCharactersAndLicenses() {
        viewModelScope.launch {
            try {
                if (dao.getCartoonCharactersOnce(0L).isEmpty()) {
                    CharacterSpriteLibrary.defaultEntities(0L).forEach { dao.insertCartoonCharacter(it) }
                }
                (CharacterSpriteLibrary.defaultAssetLicenses(0L) + CharacterSpriteLibrary.silentComedyAssetLicenses(0L)).forEach { lic ->
                    if (dao.getAssetLicenseByKey(lic.assetKey) == null) {
                        dao.insertAssetLicense(lic)
                    }
                }
            } catch (_: Exception) {}
        }
    }

    fun setSilentComedyMode(enabled: Boolean, channelId: Long = 0L) {
        _isSilentComedyMode.value = enabled
        securePrefs.silentComedyDefaultEnabled = enabled
        if (channelId > 0L) {
            securePrefs.setSilentComedyEnabledForChannel(channelId, enabled)
        }
        _statusMessage.value = if (enabled) {
            "Silent 2D Comedy Mode فعال ہے (Urdu TTS و Subtitles بند — صرف بصری گیگز، -18 LUFS میوزک + SFX)۔"
        } else {
            "Legacy Urdu TTS + Lip-Sync Mode منتخب کیا گیا۔"
        }
    }

    fun syncChannelMode(channelId: Long) {
        if (channelId > 0L) {
            _isSilentComedyMode.value = securePrefs.isSilentComedyEnabledForChannel(channelId)
        }
    }

    fun toggleCharacterSelection(characterKey: String) {
        val cur = _selectedCharacterKeys.value.toMutableList()
        if (cur.contains(characterKey)) {
            if (cur.size > 1) cur.remove(characterKey)
        } else {
            cur.add(characterKey)
        }
        _selectedCharacterKeys.value = cur
    }

    fun generateSilentGagCompilation(
        titleMetadata: String,
        topicHint: String,
        videoType: String,
        theme: String,
        channelId: Long = 0L
    ) {
        viewModelScope.launch {
            _isProducing.value = true
            _progressPercent.value = 10
            _statusMessage.value = "اصل Silent 2D Comedy گیگ اسکرپٹ + کانٹیکٹ شیٹ تیار ہو رہی ہے..."
            try {
                val pastStories = try {
                    if (channelId > 0L) dao.getStoriesForChannel(channelId).first() else emptyList()
                } catch (_: Exception) {
                    emptyList()
                }
                val built = SilentGagEngine.buildOriginalDeterministicGagScript(
                    titleMetadata = titleMetadata,
                    topicHint = topicHint,
                    videoType = videoType,
                    theme = theme,
                    preferredCharacterKeys = _selectedCharacterKeys.value
                )
                applySilentScriptAndPreview(built, pastStories)
            } catch (e: Exception) {
                _statusMessage.value = "Gag Script بنانے میں خرابی: ${e.localizedMessage}"
            } finally {
                _isProducing.value = false
            }
        }
    }

    fun generateSilentGagWithAiCouncil(
        topic: String,
        videoType: String,
        theme: String,
        channelId: Long = 0L
    ) {
        viewModelScope.launch {
            _isProducing.value = true
            _progressPercent.value = 10
            _statusMessage.value = "AI کونسل سے 100% اصل Silent 2D Comedy گیگز بن رہے ہیں..."
            try {
                val pastStories = try {
                    if (channelId > 0L) dao.getStoriesForChannel(channelId).first() else emptyList()
                } catch (_: Exception) {
                    emptyList()
                }
                val res = SilentGagEngine.generateGagScriptWithCouncil(
                    councilService = councilService,
                    topic = topic,
                    videoType = videoType,
                    theme = theme,
                    characterKeys = _selectedCharacterKeys.value,
                    pastStories = pastStories
                )
                if (res.isSuccess) {
                    applySilentScriptAndPreview(res.getOrThrow(), pastStories)
                } else {
                    _statusMessage.value = "Not connected / مسترد: ${res.exceptionOrNull()?.localizedMessage}"
                }
            } finally {
                _isProducing.value = false
            }
        }
    }

    private suspend fun applySilentScriptAndPreview(
        script: SilentGagScriptJson,
        pastStories: List<com.example.data.local.StoryBankEntity>
    ) {
        _silentGagScript.value = script
        _storyJson.value = null
        _rawStoryJsonText.value = SilentGagEngine.toJsonString(script)

        val renderDir = File(getApplication<Application>().filesDir, "renders").apply { mkdirs() }
        val previewSheet = File(renderDir, "preview_contact_sheet_${System.currentTimeMillis()}.png")

        val headlessRes = withContext(Dispatchers.Default) {
            SilentComedyRasterizer.renderSampleAndContactSheet(script, previewSheet, fps = 12)
        }
        if (headlessRes.isSuccess) {
            val rendered = headlessRes.getOrThrow()
            _contactSheetFile.value = rendered.contactSheetPng
            val gate = CartoonQualityGate.evaluateSilentComedyHeadlessRender(script, rendered, pastStories)
            _qualityReport.value = gate
            _statusMessage.value = if (gate.passed) {
                "✅ Silent Gag Script (${script.gags.size} گگز، ${script.totalDurationSeconds()}s، ${rendered.width}x${rendered.height}) اور 4x3 Contact Sheet تیار! (Voice/Subtitles OFF)"
            } else {
                "⚠️ Quality Gate وارننگ: ${gate.blockingReasonsUrdu.joinToString(" | ")}"
            }
        } else {
            _qualityReport.value = CartoonQualityGate.evaluateSilentComedyPreRender(script, null, pastStories)
            _statusMessage.value = "❌ لائسنس/آڈیو چیک نے بلاک کیا: ${headlessRes.exceptionOrNull()?.localizedMessage}"
        }
    }

    fun generateStoryFromScript(title: String, script: String, videoType: String) {
        viewModelScope.launch {
            _isProducing.value = true
            _statusMessage.value = null
            try {
                val built = UrduStoryEngine.buildFromScriptDeterministic(
                    title = title,
                    scriptUrdu = script,
                    videoType = videoType,
                    preferredCharacterKeys = _selectedCharacterKeys.value
                )
                applyStory(built)
                _statusMessage.value = "RTL اردو Story JSON (${built.scenes.size} سینز) تیار ہو گیا!"
            } catch (e: Exception) {
                _statusMessage.value = "JSON بنانے میں خرابی: ${e.localizedMessage}"
            } finally {
                _isProducing.value = false
            }
        }
    }

    fun generateStoryWithAiCouncil(topic: String, videoType: String) {
        viewModelScope.launch {
            _isProducing.value = true
            _statusMessage.value = "AI کونسل سے RTL اردو کہانی بن رہی ہے..."
            try {
                val res = UrduStoryEngine.generateStructuredStoryWithCouncil(
                    councilService = councilService,
                    topic = topic,
                    videoType = videoType,
                    characterKeys = _selectedCharacterKeys.value
                )
                if (res.isSuccess) {
                    val story = res.getOrThrow()
                    applyStory(story)
                    _statusMessage.value = "AI کونسل نے ${story.scenes.size} سینز کی کہانی تیار کر دی!"
                } else {
                    _statusMessage.value = "Not connected: ${res.exceptionOrNull()?.localizedMessage}"
                }
            } finally {
                _isProducing.value = false
            }
        }
    }

    fun loadExternalStory(story: UrduStoryJson) {
        _isSilentComedyMode.value = false
        applyStory(story)
        _statusMessage.value = "ریسرچ سے کہانی '${story.title}' لوڈ ہو گئی!"
    }

    fun applyRawJsonEdit(rawJson: String) {
        _rawStoryJsonText.value = rawJson
        if (_isSilentComedyMode.value) {
            val gRes = SilentGagEngine.parseGagScriptJson(rawJson)
            if (gRes.isSuccess) {
                val script = gRes.getOrThrow()
                _silentGagScript.value = script
                val mix = ComedyAudioMixer.synthesizeAndMix(script).getOrNull()
                _qualityReport.value = CartoonQualityGate.evaluateSilentComedyPreRender(script, mix)
                _statusMessage.value = "Silent Gag JSON محفوظ اور تصدیق ہو گیا (${script.gags.size} گگز)۔"
            } else {
                _statusMessage.value = gRes.exceptionOrNull()?.localizedMessage ?: "غلط Gag JSON فارمیٹ"
            }
            return
        }

        val res = UrduStoryEngine.parseStoryJson(rawJson)
        if (res.isSuccess) {
            val story = res.getOrThrow()
            _storyJson.value = story
            _qualityReport.value = CartoonQualityGate.evaluatePreRenderOrAudio(story, null, null, null)
            _statusMessage.value = "JSON محفوظ اور تصدیق ہو گیا (${story.scenes.size} سینز)۔"
        } else {
            _statusMessage.value = res.exceptionOrNull()?.localizedMessage ?: "غلط JSON فارمیٹ"
        }
    }

    fun repairSceneSetting(sceneNumber: Int, setting: String, timeOfDay: String) {
        val current = _storyJson.value ?: return
        val updatedScenes = current.scenes.map { s ->
            if (s.sceneNumber == sceneNumber) s.copy(setting = setting, timeOfDay = timeOfDay) else s
        }
        applyStory(current.copy(scenes = updatedScenes))
        _statusMessage.value = "سین #$sceneNumber اپڈیٹ ہو گیا ($setting / $timeOfDay)۔"
    }

    fun renderOnDeviceAndQueue(channelId: Long) {
        if (_isSilentComedyMode.value && _silentGagScript.value != null) {
            renderSilentComedyAndQueue(_silentGagScript.value!!, channelId)
            return
        }
        val story = _storyJson.value ?: run {
            _statusMessage.value = if (_isSilentComedyMode.value) {
                "پہلے Gag Script بنائیں۔"
            } else {
                "پہلے Story JSON بنائیں۔"
            }
            return
        }
        viewModelScope.launch {
            _isProducing.value = true
            _progressPercent.value = 5
            _statusMessage.value = "2D کارٹون MP4 رینڈرنگ شروع ہو رہی ہے..."
            try {
                val targetChannelId = if (channelId > 0L) channelId else channels.value.firstOrNull()?.id ?: 1L
                val renderDir = File(getApplication<Application>().filesDir, "renders").apply { mkdirs() }
                val outMp4 = File(renderDir, "studio_${System.currentTimeMillis()}.mp4")
                val result = cartoonRenderer.renderCartoonMp4(
                    story = story,
                    outputMp4File = outMp4,
                    workDir = renderDir,
                    fps = 15
                ) { pct, stageUrdu ->
                    _progressPercent.value = pct
                    _statusMessage.value = "$stageUrdu ($pct%)"
                }

                _renderResult.value = result
                _qualityReport.value = result.qualityGate

                val queueStatus = if (result.qualityGate.passed) "PENDING_APPROVAL" else "FAILED"
                val queueMsg = if (result.qualityGate.passed) {
                    "منظوری کے منتظر: 2D کارٹون تیار ہے (Quality ${result.qualityGate.scoreOutOf100}/100)۔ Posting Health سے پوسٹ کریں۔"
                } else {
                    "Quality Gate ناکام: ${result.qualityGate.blockingReasonsUrdu.joinToString(" | ")}"
                }

                val jobId = dao.insertQueueReturnId(
                    QueueEntity(
                        channelId = targetChannelId,
                        videoType = story.videoType,
                        title = story.title,
                        script = UrduStoryEngine.toJsonString(story),
                        status = queueStatus,
                        outputFilePath = result.mp4File.absolutePath,
                        errorMessage = queueMsg,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                pipelineRunner.ensureStepsExist(dao.getQueueJobById(jobId)!!)

                dao.appendAuditLog(
                    AuditLogEntity(
                        channelId = targetChannelId,
                        actor = "CARTOON_ENGINE",
                        action = if (result.qualityGate.passed) "QUALITY_GATE_PASS" else "QUALITY_GATE_BLOCKED",
                        targetRef = "job:$jobId",
                        policyDecision = if (result.qualityGate.passed) "REQUIRES_APPROVAL" else "BLOCKED",
                        details = "Rendered ${result.width}x${result.height} (${result.totalFrames} frames) • Score ${result.qualityGate.scoreOutOf100}/100"
                    )
                )

                _statusMessage.value = queueMsg
            } catch (e: Exception) {
                _statusMessage.value = "رینڈرنگ میں خرابی: ${securePrefs.redactSecrets(e.localizedMessage ?: "Error")}"
            } finally {
                _isProducing.value = false
            }
        }
    }

    private fun renderSilentComedyAndQueue(script: SilentGagScriptJson, channelId: Long) {
        viewModelScope.launch {
            _isProducing.value = true
            _progressPercent.value = 5
            _statusMessage.value = "Silent 2D Comedy MP4 (${script.targetWidth()}x${script.targetHeight()}) رینڈرنگ شروع ہو رہی ہے..."
            try {
                val targetChannelId = if (channelId > 0L) channelId else channels.value.firstOrNull()?.id ?: 1L
                val pastStories = try {
                    dao.getStoriesForChannel(targetChannelId).first()
                } catch (_: Exception) {
                    emptyList()
                }
                val renderDir = File(getApplication<Application>().filesDir, "renders").apply { mkdirs() }
                val ts = System.currentTimeMillis()
                val outMp4 = File(renderDir, "silent_comedy_$ts.mp4")

                // First persist licenses
                CharacterSpriteLibrary.silentComedyAssetLicenses(targetChannelId).forEach { lic ->
                    if (dao.getAssetLicenseByKey(lic.assetKey) == null) {
                        dao.insertAssetLicense(lic)
                    }
                }

                // Allocate Queue ID so contact sheet aligns with job_${jobId}_contact_sheet.png cleanly
                val placeholderJobId = dao.insertQueueReturnId(
                    QueueEntity(
                        channelId = targetChannelId,
                        videoType = script.videoType,
                        title = script.titleMetadata,
                        script = SilentGagEngine.toJsonString(script),
                        status = "RENDERING",
                        updatedAt = System.currentTimeMillis()
                    )
                )
                val sheetFile = File(renderDir, "job_${placeholderJobId}_contact_sheet.png")
                val finalMp4 = File(renderDir, "job_${placeholderJobId}.mp4")

                val result = cartoonRenderer.renderSilentComedyMp4(
                    script = script,
                    pastStories = pastStories,
                    outputMp4File = finalMp4,
                    contactSheetFile = sheetFile,
                    workDir = renderDir,
                    fps = 15
                ) { pct, stageUrdu ->
                    _progressPercent.value = pct
                    _statusMessage.value = "$stageUrdu ($pct%)"
                }

                _silentRenderResult.value = result
                _contactSheetFile.value = result.contactSheetFile
                _qualityReport.value = result.qualityGate

                val queueStatus = if (result.qualityGate.passed) "PENDING_APPROVAL" else "FAILED"
                val queueMsg = if (result.qualityGate.passed) {
                    "منظوری کے منتظر: Silent Comedy MP4 (${result.width}x${result.height}, -18 LUFS Music + SFX) تیار ہے (Quality ${result.qualityGate.scoreOutOf100}/100)۔"
                } else {
                    "Quality Gate ناکام: ${result.qualityGate.blockingReasonsUrdu.joinToString(" | ")}"
                }

                val existingJob = dao.getQueueJobById(placeholderJobId)
                if (existingJob != null) {
                    dao.updateQueue(
                        existingJob.copy(
                            status = queueStatus,
                            outputFilePath = result.mp4File.absolutePath,
                            errorMessage = queueMsg,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    pipelineRunner.ensureStepsExist(dao.getQueueJobById(placeholderJobId)!!)
                }

                dao.appendAuditLog(
                    AuditLogEntity(
                        channelId = targetChannelId,
                        actor = "SILENT_COMEDY_ENGINE",
                        action = if (result.qualityGate.passed) "SILENT_QUALITY_GATE_PASS" else "SILENT_QUALITY_GATE_BLOCKED",
                        targetRef = "job:$placeholderJobId",
                        policyDecision = if (result.qualityGate.passed) "REQUIRES_APPROVAL" else "BLOCKED",
                        details = "Silent 2D Comedy ${result.width}x${result.height} (${result.totalFrames} frames) • Score ${result.qualityGate.scoreOutOf100}/100"
                    )
                )

                outMp4.delete()
                _statusMessage.value = queueMsg
            } catch (e: Exception) {
                _statusMessage.value = "Silent رینڈرنگ میں خرابی: ${securePrefs.redactSecrets(e.localizedMessage ?: "Error")}"
            } finally {
                _isProducing.value = false
            }
        }
    }

    private fun applyStory(story: UrduStoryJson) {
        _silentGagScript.value = null
        _storyJson.value = story
        _rawStoryJsonText.value = UrduStoryEngine.toJsonString(story)
        _qualityReport.value = CartoonQualityGate.evaluatePreRenderOrAudio(story, null, null, null)
    }
}
