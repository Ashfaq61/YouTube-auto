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
import com.example.domain.freeai.AiProductionExecutionResult
import com.example.domain.freeai.AutonomousDispatchSummary
import com.example.domain.freeai.AutonomousJobManager
import com.example.domain.freeai.FreeAiModelCatalog
import com.example.domain.freeai.FreeQuotaStatus
import com.example.domain.freeai.HybridAiCartoonEngine
import com.example.domain.freeai.HybridProductionPlan
import com.example.domain.freeai.buildKaggleOrColabNotebookJson
import com.example.data.local.FreeAiJobEntity
import com.example.data.local.FreeAiModelCacheEntity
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
    private val freeAiJobManager = AutonomousJobManager(
        dao = dao,
        securePrefs = securePrefs,
        cacheRootDir = File(application.filesDir, "free_ai_cache")
    )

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

    val freeAiJobs: StateFlow<List<FreeAiJobEntity>> = dao.getAllFreeAiJobs().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val modelCacheEntries: StateFlow<List<FreeAiModelCacheEntity>> = dao.getAllModelCacheEntries().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val _hybridPlan = MutableStateFlow<HybridProductionPlan?>(null)
    val hybridPlan: StateFlow<HybridProductionPlan?> = _hybridPlan.asStateFlow()

    private val _gpuStatuses = MutableStateFlow<List<FreeQuotaStatus>>(emptyList())
    val gpuStatuses: StateFlow<List<FreeQuotaStatus>> = _gpuStatuses.asStateFlow()

    private val _lastDispatchSummary = MutableStateFlow<AutonomousDispatchSummary?>(null)
    val lastDispatchSummary: StateFlow<AutonomousDispatchSummary?> = _lastDispatchSummary.asStateFlow()

    private val _exportedNotebookPath = MutableStateFlow<String?>(null)
    val exportedNotebookPath: StateFlow<String?> = _exportedNotebookPath.asStateFlow()

    private val _selectedEngineMode = MutableStateFlow(securePrefs.selectedProductionEngineMode)
    val selectedEngineMode: StateFlow<String> = _selectedEngineMode.asStateFlow()

    private val _aiExecutionResult = MutableStateFlow<AiProductionExecutionResult?>(null)
    val aiExecutionResult: StateFlow<AiProductionExecutionResult?> = _aiExecutionResult.asStateFlow()

    private val _renderExecutionLogs = MutableStateFlow<List<String>>(emptyList())
    val renderExecutionLogs: StateFlow<List<String>> = _renderExecutionLogs.asStateFlow()

    private val _modeUsedLabel = MutableStateFlow("AI_ILLUSTRATED")
    val modeUsedLabel: StateFlow<String> = _modeUsedLabel.asStateFlow()

    private val _fallbackReasonLabel = MutableStateFlow("")
    val fallbackReasonLabel: StateFlow<String> = _fallbackReasonLabel.asStateFlow()

    private val _isSilentComedyMode = MutableStateFlow(securePrefs.selectedProductionEngineMode != "LEGACY_URDU_TTS")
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
        probeFreeGpuProviders()
    }

    fun probeFreeGpuProviders() {
        viewModelScope.launch {
            try {
                val statuses = freeAiJobManager.detectAllGpuProviders()
                _gpuStatuses.value = statuses
            } catch (_: Exception) {}
        }
    }

    fun exportFreeColabOrComfyNotebook(isKaggle: Boolean = false) {
        viewModelScope.launch {
            try {
                val script = _silentGagScript.value
                val leadPrompt = _hybridPlan.value?.shotPlans?.firstOrNull()?.prompt
                    ?: "Hand-painted 2D cartoon illustration of funny banana peel street mishap, expressive big-head character, zero text"
                val modelId = securePrefs.preferredFreeImageModelId
                val notebook = buildKaggleOrColabNotebookJson(
                    modelId = modelId,
                    prompt = leadPrompt,
                    negativePrompt = "text, watermark, blurry, deformed",
                    width = script?.targetWidth() ?: 1080,
                    height = script?.targetHeight() ?: 1920,
                    seed = 2026L,
                    isKaggle = isKaggle
                )
                val cachedNotebook = freeAiJobManager.cacheWorkflowOrNotebookArtifact(
                    modelId = modelId,
                    artifactKey = if (isKaggle) "kaggle_free_render_v1" else "colab_free_render_v1",
                    artifactType = "NOTEBOOK_IPYNB",
                    content = notebook,
                    licenseSpdx = FreeAiModelCatalog.findModel(modelId)?.licenseSpdx ?: "Apache-2.0"
                )
                val workflowJson = FreeAiModelCatalog.buildComfyUiWorkflowJson(
                    modelId = modelId,
                    positivePrompt = leadPrompt,
                    negativePrompt = "text, watermark, blurry, deformed",
                    width = script?.targetWidth() ?: 1080,
                    height = script?.targetHeight() ?: 1920,
                    seed = 2026L
                )
                freeAiJobManager.cacheWorkflowOrNotebookArtifact(
                    modelId = modelId,
                    artifactKey = "comfyui_${modelId.substringAfterLast('/')}",
                    artifactType = "WORKFLOW_JSON",
                    content = workflowJson,
                    licenseSpdx = FreeAiModelCatalog.findModel(modelId)?.licenseSpdx ?: "Apache-2.0"
                )
                _exportedNotebookPath.value = cachedNotebook.localPath
                _statusMessage.value = "✅ Free GPU Notebook (.ipynb) & ComfyUI workflow JSON cached ($0.00): ${File(cachedNotebook.localPath).name}"
            } catch (e: Exception) {
                _statusMessage.value = "Notebook export error: ${e.localizedMessage}"
            }
        }
    }

    fun retryPendingFreeAiJobs(channelId: Long = 1L) {
        viewModelScope.launch {
            try {
                val recovered = freeAiJobManager.recoverStalledJobs()
                val summary = freeAiJobManager.processPendingQueue(channelId = channelId.coerceAtLeast(1L))
                _lastDispatchSummary.value = summary
                _modeUsedLabel.value = summary.modeUsed
                _fallbackReasonLabel.value = summary.fallbackReason
                _statusMessage.value = "Free AI Queue: recovered=$recovered, dispatched=${summary.jobsSucceeded}, fallback=${summary.jobsFallback} (${summary.modeUsed})"
            } catch (e: Exception) {
                _statusMessage.value = "Free AI Queue retry failed: ${e.localizedMessage}"
            }
        }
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

    fun setProductionEngineMode(mode: String, channelId: Long = 0L) {
        val normalized = when (mode) {
            "LEGACY_VECTOR_RIG", "LEGACY_URDU_TTS", "AI_ILLUSTRATED" -> mode
            else -> "AI_ILLUSTRATED"
        }
        _selectedEngineMode.value = normalized
        securePrefs.selectedProductionEngineMode = normalized
        val silent = normalized != "LEGACY_URDU_TTS"
        _isSilentComedyMode.value = silent
        securePrefs.silentComedyDefaultEnabled = silent
        if (channelId > 0L) {
            securePrefs.setSilentComedyEnabledForChannel(channelId, silent)
        }
        if (normalized == "AI_ILLUSTRATED") {
            // Clear stale vector preview contact sheet when entering AI Illustrated mode
            _contactSheetFile.value = null
            _silentRenderResult.value = null
            _modeUsedLabel.value = "AI_ILLUSTRATED"
            _fallbackReasonLabel.value = ""
            _statusMessage.value = "AI Illustrated Mode فعال ہے (Zero-Spend $0 — Old Vector Renderer بند کر دیا گیا ہے، کوئی silent fallback نہیں)۔"
        } else if (normalized == "LEGACY_VECTOR_RIG") {
            _modeUsedLabel.value = "LEGACY_VECTOR_RIG"
            _fallbackReasonLabel.value = "Explicitly selected by user"
            _statusMessage.value = "⚠️ Legacy Vector Rig Mode فعال کیا گیا (صرف دستی انتخاب پر پرانا کینوس رینڈرر چلے گا)۔"
        } else {
            _modeUsedLabel.value = "LEGACY_URDU_TTS"
            _fallbackReasonLabel.value = "Explicitly selected by user"
            _statusMessage.value = "Legacy Urdu TTS + Lip-Sync Mode منتخب کیا گیا۔"
        }
    }

    fun setSilentComedyMode(enabled: Boolean, channelId: Long = 0L) {
        setProductionEngineMode(if (enabled) "AI_ILLUSTRATED" else "LEGACY_URDU_TTS", channelId)
    }

    fun syncChannelMode(channelId: Long) {
        if (channelId > 0L && _selectedEngineMode.value == "LEGACY_URDU_TTS") {
            _isSilentComedyMode.value = securePrefs.isSilentComedyEnabledForChannel(channelId)
        }
    }

    fun runNewOriginalBoyParkBananaTest(channelId: Long = 0L, videoType: String = "Short") {
        viewModelScope.launch {
            _isProducing.value = true
            _progressPercent.value = 5
            val nonce = System.currentTimeMillis().toString()
            setProductionEngineMode("AI_ILLUSTRATED", channelId)
            _selectedCharacterKeys.value = listOf("original_boy_hero")
            _contactSheetFile.value = null
            _silentRenderResult.value = null
            _aiExecutionResult.value = null
            _renderExecutionLogs.value = listOf("[$nonce] Starting NEW Boy Park Banana Test (original_boy_hero, park theme, fresh frames)")
            _statusMessage.value = "نیا AI ٹیسٹ شروع: اصل لڑکا کردار + پارک + کیلے کا چھلکا (Z-Image-Turbo + Wan 2.2)..."

            try {
                val targetChannelId = if (channelId > 0L) channelId else channels.value.firstOrNull()?.id ?: 1L
                val pastStories = try {
                    dao.getStoriesForChannel(targetChannelId).first()
                } catch (_: Exception) {
                    emptyList()
                }
                val freshScript = SilentGagEngine.buildNewOriginalBoyParkBananaGagScript(
                    jobNonce = nonce,
                    videoType = videoType
                )
                applySilentScriptAndPreview(freshScript, pastStories)
                executeAiIllustratedPipeline(freshScript, targetChannelId, nonce)
            } catch (e: Exception) {
                _statusMessage.value = "AI ٹیسٹ ناکام: ${securePrefs.redactSecrets(e.localizedMessage ?: "Error")}"
            } finally {
                _isProducing.value = false
            }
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

        val gpuAvailability = freeAiJobManager.detectAllGpuProviders()
        _gpuStatuses.value = gpuAvailability
        val plan = HybridAiCartoonEngine.buildPlan(
            script = script,
            preferredImageModelId = securePrefs.preferredFreeImageModelId,
            preferredVideoModelId = securePrefs.preferredFreeVideoModelId,
            gpuAvailability = gpuAvailability,
            freeAiModeEnabled = securePrefs.freeAiModeEnabled
        )
        _hybridPlan.value = plan

        if (_selectedEngineMode.value == "AI_ILLUSTRATED") {
            // CRITICAL: Do NOT invoke SilentComedyRasterizer in AI mode — zero fake/vector preview!
            _contactSheetFile.value = null
            val audioMix = ComedyAudioMixer.synthesizeAndMix(script).getOrNull()
            val preGate = CartoonQualityGate.evaluateSilentComedyPreRender(script, audioMix, pastStories)
            _qualityReport.value = preGate

            val anyRemoteReady = gpuAvailability.any {
                it.provider != com.example.domain.freeai.FreeGpuProviderType.LOCAL_RIG_SILENT &&
                    it.available && !it.quotaExhausted
            }
            if (anyRemoteReady) {
                _modeUsedLabel.value = "AI_ILLUSTRATED"
                _fallbackReasonLabel.value = ""
                _statusMessage.value = "✅ AI Director Plan تیار (${plan.imageModelId} + ${plan.videoModelId})۔ اب نیچے 'Generate AI Illustrated MP4' دبائیں۔"
            } else {
                _modeUsedLabel.value = "FREE_AI_FAILED"
                _fallbackReasonLabel.value = plan.fallbackReason
                _statusMessage.value = "🚫 AI Preview بند: ${plan.fallbackReason} (Old Vector Renderer غیر فعال ہے — کوئی fallback نہیں چلایا گیا)۔"
            }
            return
        }

        // Explicit Legacy Vector Rig Mode preview
        _modeUsedLabel.value = "LEGACY_VECTOR_RIG"
        _fallbackReasonLabel.value = "Explicitly selected Legacy Vector Rig Mode"
        val renderDir = File(getApplication<Application>().filesDir, "renders").apply { mkdirs() }
        val previewSheet = File(renderDir, "legacy_preview_contact_sheet_${System.currentTimeMillis()}.png")

        val headlessRes = withContext(Dispatchers.Default) {
            SilentComedyRasterizer.renderSampleAndContactSheet(
                script = script,
                contactSheetFile = previewSheet,
                fps = 12,
                modeUsed = "LEGACY_VECTOR_RIG",
                fallbackReason = "Explicitly selected by user"
            )
        }
        if (headlessRes.isSuccess) {
            val rendered = headlessRes.getOrThrow()
            _contactSheetFile.value = rendered.contactSheetPng
            val gate = CartoonQualityGate.evaluateSilentComedyHeadlessRender(script, rendered, pastStories)
            _qualityReport.value = gate
            _statusMessage.value = "⚠️ Legacy Vector Contact Sheet تیار (${rendered.width}x${rendered.height}) — صرف Explicit Legacy Mode۔"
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
        if (_selectedEngineMode.value != "LEGACY_URDU_TTS" && _silentGagScript.value != null) {
            val gScript = _silentGagScript.value!!
            if (_selectedEngineMode.value == "LEGACY_VECTOR_RIG") {
                renderLegacyVectorAndQueue(gScript, channelId)
            } else {
                renderAiIllustratedAndQueue(gScript, channelId)
            }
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
                        renderModeUsed = "LEGACY_URDU_TTS",
                        inferenceStatus = "EXPLICIT_LEGACY_TTS",
                        generationTimestampMs = System.currentTimeMillis(),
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

    private fun renderAiIllustratedAndQueue(script: SilentGagScriptJson, channelId: Long) {
        viewModelScope.launch {
            _isProducing.value = true
            _progressPercent.value = 5
            _statusMessage.value = "AI Illustrated Engine (Z-Image-Turbo + Wan 2.2 • $0.00 Cap) شروع ہو رہا ہے..."
            try {
                val targetChannelId = if (channelId > 0L) channelId else channels.value.firstOrNull()?.id ?: 1L
                val nonce = System.currentTimeMillis().toString()
                executeAiIllustratedPipeline(script, targetChannelId, nonce)
            } catch (e: Exception) {
                _statusMessage.value = "AI رینڈرنگ میں خرابی: ${securePrefs.redactSecrets(e.localizedMessage ?: "Error")}"
            } finally {
                _isProducing.value = false
            }
        }
    }

    private suspend fun executeAiIllustratedPipeline(
        script: SilentGagScriptJson,
        targetChannelId: Long,
        jobNonce: String
    ) {
        CharacterSpriteLibrary.silentComedyAssetLicenses(targetChannelId).forEach { lic ->
            if (dao.getAssetLicenseByKey(lic.assetKey) == null) {
                dao.insertAssetLicense(lic)
            }
        }

        val queueJobId = dao.insertQueueReturnId(
            QueueEntity(
                channelId = targetChannelId,
                videoType = script.videoType,
                title = script.titleMetadata,
                script = SilentGagEngine.toJsonString(script),
                status = "RENDERING",
                renderModeUsed = "AI_ILLUSTRATED",
                inferenceStatus = "RUNNING",
                generationTimestampMs = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
        )

        val gpuStatuses = freeAiJobManager.detectAllGpuProviders()
        _gpuStatuses.value = gpuStatuses
        val plan = HybridAiCartoonEngine.buildPlan(
            script = script,
            preferredImageModelId = securePrefs.preferredFreeImageModelId,
            preferredVideoModelId = securePrefs.preferredFreeVideoModelId,
            gpuAvailability = gpuStatuses,
            freeAiModeEnabled = securePrefs.freeAiModeEnabled
        )
        _hybridPlan.value = plan
        _progressPercent.value = 20

        val aiAssetRoot = File(getApplication<Application>().filesDir, "free_ai_renders").apply { mkdirs() }
        val execRes = freeAiJobManager.runFullAiProduction(
            channelId = targetChannelId,
            queueJobId = queueJobId,
            script = script,
            plan = plan,
            assetOutputDir = aiAssetRoot,
            jobNonce = jobNonce
        )
        _aiExecutionResult.value = execRes
        _gpuStatuses.value = execRes.providerStatuses
        _renderExecutionLogs.value = execRes.executionLogs
        _modeUsedLabel.value = execRes.modeUsed
        _fallbackReasonLabel.value = execRes.errorReason

        val imgFilenames = (listOfNotNull(execRes.characterSheetFile) +
            execRes.backgroundPlateFiles +
            execRes.sceneKeyframeFiles).joinToString(", ") { it.name }
        val vidFilenames = execRes.generatedVideoFiles.joinToString(", ") { it.name }
        val logsText = execRes.executionLogs.joinToString("\n")

        if (!execRes.success) {
            // CRITICAL: NEVER invoke legacy vector renderer when AI fails! Keep FAILED with zero MP4!
            _silentRenderResult.value = null
            _contactSheetFile.value = null
            _progressPercent.value = 100
            val failMsg = "❌ AI Generation Failed (${execRes.inferenceStatus}): ${execRes.errorReason}. Old Vector Renderer disabled — NO placeholder MP4 produced."
            dao.getQueueJobById(queueJobId)?.let { existing ->
                dao.updateQueue(
                    existing.copy(
                        status = "FAILED",
                        outputFilePath = "",
                        errorMessage = failMsg,
                        failureReason = execRes.errorReason,
                        renderModeUsed = "FREE_AI_FAILED",
                        fallbackReason = execRes.errorReason,
                        actualImageModelId = execRes.actualImageModelId,
                        actualVideoModelId = execRes.actualVideoModelId,
                        providerName = execRes.providerName,
                        gpuExecutionProvider = execRes.gpuExecutionProvider,
                        imageOutputFilenames = imgFilenames,
                        videoOutputFilenames = vidFilenames,
                        generationTimestampMs = execRes.generationTimestampMs,
                        inferenceStatus = execRes.inferenceStatus,
                        renderLogs = logsText,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
            dao.appendAuditLog(
                AuditLogEntity(
                    channelId = targetChannelId,
                    actor = "FREE_AI_PIPELINE",
                    action = execRes.inferenceStatus,
                    targetRef = "job:$queueJobId",
                    policyDecision = "BLOCKED_NO_FALLBACK",
                    details = execRes.errorReason
                )
            )
            _statusMessage.value = failMsg
            return
        }

        val renderDir = File(getApplication<Application>().filesDir, "renders").apply { mkdirs() }
        val sheetFile = File(renderDir, "job_${queueJobId}_ai_contact_sheet.png")
        val finalMp4 = File(renderDir, "job_${queueJobId}_ai.mp4")

        val result = cartoonRenderer.renderAiIllustratedMp4(
            script = script,
            aiExecution = execRes,
            outputMp4File = finalMp4,
            contactSheetFile = sheetFile,
            workDir = renderDir,
            fps = 18
        ) { pct, stageUrdu ->
            _progressPercent.value = pct
            _statusMessage.value = "$stageUrdu ($pct%)"
        }

        _silentRenderResult.value = result
        if (result.contactSheetFile.exists()) {
            _contactSheetFile.value = result.contactSheetFile
        }
        _qualityReport.value = result.qualityGate

        val queueStatus = if (result.qualityGate.passed) "PENDING_APPROVAL" else "FAILED"
        val msg = if (result.qualityGate.passed) {
            "✅ AI Illustrated MP4 تیار! Image=${execRes.actualImageModelId} • Video=${execRes.actualVideoModelId} • Provider=${execRes.providerName} • Quality ${result.qualityGate.scoreOutOf100}/100"
        } else {
            "❌ AI Quality Gate ناکام: ${result.qualityGate.blockingReasonsUrdu.joinToString(" | ")}"
        }

        dao.getQueueJobById(queueJobId)?.let { existing ->
            dao.updateQueue(
                existing.copy(
                    status = queueStatus,
                    outputFilePath = if (result.qualityGate.passed) result.mp4File.absolutePath else "",
                    errorMessage = msg,
                    failureReason = if (result.qualityGate.passed) "" else result.qualityGate.blockingReasonsUrdu.joinToString(" | "),
                    renderModeUsed = result.modeUsed,
                    fallbackReason = result.fallbackReason,
                    actualImageModelId = execRes.actualImageModelId,
                    actualVideoModelId = execRes.actualVideoModelId,
                    providerName = execRes.providerName,
                    gpuExecutionProvider = execRes.gpuExecutionProvider,
                    imageOutputFilenames = imgFilenames,
                    videoOutputFilenames = vidFilenames,
                    generationTimestampMs = execRes.generationTimestampMs,
                    inferenceStatus = if (result.qualityGate.passed) "SUCCEEDED" else "FAILED_QUALITY_GATE",
                    renderLogs = logsText,
                    updatedAt = System.currentTimeMillis()
                )
            )
            pipelineRunner.ensureStepsExist(dao.getQueueJobById(queueJobId)!!)
        }

        dao.appendAuditLog(
            AuditLogEntity(
                channelId = targetChannelId,
                actor = "FREE_AI_PIPELINE",
                action = if (result.qualityGate.passed) "AI_QUALITY_GATE_PASS" else "AI_QUALITY_GATE_BLOCKED",
                targetRef = "job:$queueJobId",
                policyDecision = if (result.qualityGate.passed) "REQUIRES_APPROVAL" else "BLOCKED",
                details = "Image=${execRes.actualImageModelId}, Video=${execRes.actualVideoModelId}, Provider=${execRes.providerName}, Score=${result.qualityGate.scoreOutOf100}"
            )
        )
        _statusMessage.value = msg
    }

    private fun renderLegacyVectorAndQueue(script: SilentGagScriptJson, channelId: Long) {
        viewModelScope.launch {
            _isProducing.value = true
            _progressPercent.value = 5
            _statusMessage.value = "⚠️ Explicit Legacy Vector Rig رینڈرنگ (${script.targetWidth()}x${script.targetHeight()}) جاری ہے..."
            try {
                val targetChannelId = if (channelId > 0L) channelId else channels.value.firstOrNull()?.id ?: 1L
                val pastStories = try {
                    dao.getStoriesForChannel(targetChannelId).first()
                } catch (_: Exception) {
                    emptyList()
                }
                val renderDir = File(getApplication<Application>().filesDir, "renders").apply { mkdirs() }

                CharacterSpriteLibrary.silentComedyAssetLicenses(targetChannelId).forEach { lic ->
                    if (dao.getAssetLicenseByKey(lic.assetKey) == null) {
                        dao.insertAssetLicense(lic)
                    }
                }

                val placeholderJobId = dao.insertQueueReturnId(
                    QueueEntity(
                        channelId = targetChannelId,
                        videoType = script.videoType,
                        title = script.titleMetadata,
                        script = SilentGagEngine.toJsonString(script),
                        status = "RENDERING",
                        renderModeUsed = "LEGACY_VECTOR_RIG",
                        inferenceStatus = "EXPLICIT_LEGACY_RIG",
                        generationTimestampMs = System.currentTimeMillis(),
                        updatedAt = System.currentTimeMillis()
                    )
                )

                val sheetFile = File(renderDir, "job_${placeholderJobId}_legacy_contact_sheet.png")
                val finalMp4 = File(renderDir, "job_${placeholderJobId}_legacy.mp4")

                val result = cartoonRenderer.renderSilentComedyMp4(
                    script = script,
                    pastStories = pastStories,
                    outputMp4File = finalMp4,
                    contactSheetFile = sheetFile,
                    workDir = renderDir,
                    fps = 15,
                    modeUsed = "LEGACY_VECTOR_RIG",
                    fallbackReason = "Explicitly selected by user (Legacy Vector Mode)"
                ) { pct, stageUrdu ->
                    _progressPercent.value = pct
                    _statusMessage.value = "$stageUrdu ($pct%)"
                }

                _silentRenderResult.value = result
                _contactSheetFile.value = result.contactSheetFile
                _qualityReport.value = result.qualityGate
                _modeUsedLabel.value = "LEGACY_VECTOR_RIG"
                _fallbackReasonLabel.value = "Explicitly selected by user"

                val queueStatus = if (result.qualityGate.passed) "PENDING_APPROVAL" else "FAILED"
                val queueMsg = if (result.qualityGate.passed) {
                    "⚠️ Legacy Vector MP4 تیار (صرف Explicit Legacy Mode • Quality ${result.qualityGate.scoreOutOf100}/100)"
                } else {
                    "Quality Gate ناکام: ${result.qualityGate.blockingReasonsUrdu.joinToString(" | ")}"
                }

                dao.getQueueJobById(placeholderJobId)?.let { existingJob ->
                    dao.updateQueue(
                        existingJob.copy(
                            status = queueStatus,
                            outputFilePath = result.mp4File.absolutePath,
                            errorMessage = queueMsg,
                            renderModeUsed = "LEGACY_VECTOR_RIG",
                            fallbackReason = "Explicitly selected by user",
                            providerName = "LOCAL_CANVAS_RIG",
                            gpuExecutionProvider = "CPU Canvas (Explicit Legacy)",
                            inferenceStatus = "EXPLICIT_LEGACY_RIG",
                            generationTimestampMs = System.currentTimeMillis(),
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    pipelineRunner.ensureStepsExist(dao.getQueueJobById(placeholderJobId)!!)
                }

                dao.appendAuditLog(
                    AuditLogEntity(
                        channelId = targetChannelId,
                        actor = "LEGACY_VECTOR_ENGINE",
                        action = if (result.qualityGate.passed) "LEGACY_QUALITY_GATE_PASS" else "LEGACY_QUALITY_GATE_BLOCKED",
                        targetRef = "job:$placeholderJobId",
                        policyDecision = if (result.qualityGate.passed) "REQUIRES_APPROVAL" else "BLOCKED",
                        details = "Explicit Legacy Vector ${result.width}x${result.height} • Score ${result.qualityGate.scoreOutOf100}/100"
                    )
                )
                _statusMessage.value = queueMsg
            } catch (e: Exception) {
                _statusMessage.value = "Legacy رینڈرنگ میں خرابی: ${securePrefs.redactSecrets(e.localizedMessage ?: "Error")}"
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
