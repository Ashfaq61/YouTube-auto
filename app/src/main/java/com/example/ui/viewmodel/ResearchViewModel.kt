package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppDatabase
import com.example.data.local.ChannelEntity
import com.example.data.local.QueueEntity
import com.example.data.network.CouncilService
import com.example.data.network.QuotaManager
import com.example.data.repository.ResearchRepository
import com.example.data.repository.YouTubeApiException
import com.example.data.secure.ApiKeyEntry
import com.example.data.secure.ApiProvider
import com.example.data.secure.SecurePrefs
import com.example.domain.cartoon.SilentGagEngine
import com.example.domain.cartoon.UrduStoryEngine
import com.example.domain.pipeline.PipelineRunner
import com.example.domain.research.ViralOutlierInsight
import com.example.domain.research.ViralResearchAgent
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.JsonEncodingException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.IOException

class ResearchViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AppDatabase.getDatabase(application).appDao()
    private val quotaManager = QuotaManager(application)
    private val securePrefs = SecurePrefs(application)
    private val repository = ResearchRepository(quotaManager)
    private val councilService = CouncilService(application)
    private val viralAgent = ViralResearchAgent(dao, repository, councilService)
    private val pipelineRunner = PipelineRunner(application, dao, securePrefs, quotaManager)

    val channels: StateFlow<List<ChannelEntity>> = dao.getAllChannels().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val _outliers = MutableStateFlow<List<ViralOutlierInsight>>(emptyList())
    val outliers: StateFlow<List<ViralOutlierInsight>> = _outliers.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _actionMessage = MutableStateFlow<String?>(null)
    val actionMessage: StateFlow<String?> = _actionMessage.asStateFlow()

    val usedQuota: Int
        get() = quotaManager.getUsedUnits()

    fun searchTrends(query: String, channelId: Long = 0L) {
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            _actionMessage.value = null
            try {
                val usableKeys = securePrefs.getKeysForProvider(ApiProvider.YOUTUBE.id)
                    .filter { it.isUsable() }

                if (usableKeys.isEmpty()) {
                    _errorMessage.value = "Not connected: یوٹیوب Data API کلید موجود نہیں یا غیر فعال ہے۔ Settings میں درست کلید درج کریں۔"
                    _isLoading.value = false
                    return@launch
                }

                var lastError: Exception? = null
                for (attempt in usableKeys.indices) {
                    val keyEntry = securePrefs.getNextActiveKey(ApiProvider.YOUTUBE.id) ?: break
                    try {
                        val results = viralAgent.discoverViralCartoonOpportunities(
                            channelId = channelId,
                            query = query,
                            youtubeApiKey = keyEntry.key
                        )
                        securePrefs.reportKeyResult(ApiProvider.YOUTUBE.id, keyEntry.id, ApiKeyEntry.STATUS_OK)
                        _outliers.value = results
                        lastError = null
                        break
                    } catch (e: YouTubeApiException) {
                        lastError = e
                        val msgLower = e.apiMessage.orEmpty().lowercase()
                        val reasonLower = e.reason.orEmpty().lowercase()
                        val isQuota = reasonLower.contains("quota") ||
                            reasonLower.contains("ratelimit") ||
                            msgLower.contains("quota") ||
                            e.httpCode == 429
                        val isKeyInvalid = reasonLower == "keyinvalid" ||
                            msgLower.contains("api key not valid") ||
                            msgLower.contains("keyinvalid") ||
                            e.httpCode == 401

                        if (isQuota) {
                            securePrefs.reportKeyResult(
                                ApiProvider.YOUTUBE.id,
                                keyEntry.id,
                                ApiKeyEntry.STATUS_QUOTA,
                                e.apiMessage.orEmpty()
                            )
                        } else if (isKeyInvalid) {
                            securePrefs.reportKeyResult(
                                ApiProvider.YOUTUBE.id,
                                keyEntry.id,
                                ApiKeyEntry.STATUS_INVALID,
                                e.apiMessage.orEmpty()
                            )
                        } else {
                            break
                        }
                    }
                }

                if (lastError != null) {
                    throw lastError
                }
            } catch (e: YouTubeApiException) {
                _errorMessage.value = formatYouTubeErrorUrdu(e)
            } catch (e: IOException) {
                _errorMessage.value = "نیٹ ورک کی خرابی (Network Error): انٹرنیٹ کنکشن چیک کریں۔\n(${securePrefs.redactSecrets(e.localizedMessage.orEmpty())})"
            } catch (e: JsonDataException) {
                _errorMessage.value = "ڈیٹا پڑھنے میں خرابی (Parse Error): API جواب درست فارمیٹ میں نہیں ہے۔"
            } catch (e: JsonEncodingException) {
                _errorMessage.value = "ڈیٹا فارمیٹ کی خرابی (JSON Parse Error)۔"
            } catch (e: Exception) {
                val safeMsg = securePrefs.redactSecrets(e.localizedMessage ?: "Unknown error")
                _errorMessage.value = "ریسرچ میں خرابی واقع ہوئی:\n$safeMsg"
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun sendOutlierToProductionQueue(channelId: Long, insight: ViralOutlierInsight, videoType: String = "Short") {
        viewModelScope.launch {
            _isLoading.value = true
            val targetChannelId = if (channelId > 0L) channelId else channels.value.firstOrNull()?.id ?: 1L
            val silentMode = securePrefs.isSilentComedyEnabledForChannel(targetChannelId)
            _actionMessage.value = if (silentMode) {
                "وائرل آئیڈیا سے اصل Silent 2D Comedy Gag Script تیار ہو رہا ہے..."
            } else {
                "وائرل آئیڈیا سے RTL اردو Story JSON تیار ہو رہا ہے..."
            }
            try {
                if (silentMode) {
                    val gagRes = viralAgent.convertInsightToSilentGagScript(targetChannelId, insight, videoType)
                    if (gagRes.isSuccess) {
                        val gScript = gagRes.getOrThrow()
                        val jobId = dao.insertQueueReturnId(
                            QueueEntity(
                                channelId = targetChannelId,
                                videoType = videoType,
                                title = gScript.titleMetadata,
                                script = SilentGagEngine.toJsonString(gScript),
                                status = "PLANNED",
                                errorMessage = "Silent Comedy وائرل ریسرچ سے شامل: ${insight.title.take(40)}"
                            )
                        )
                        pipelineRunner.ensureStepsExist(dao.getQueueJobById(jobId)!!)
                        _actionMessage.value = "✅ نیا سائلنٹ کامیڈی اسکرپٹ '${gScript.titleMetadata}' (${gScript.gags.size} گگز، Voice/Subtitles OFF) قطار میں شامل ہو گیا (Job #$jobId)۔"
                    } else {
                        _actionMessage.value = "AI کونسل کلید دستیاب نہیں: ${gagRes.exceptionOrNull()?.localizedMessage}"
                    }
                } else {
                    val aiStoryRes = viralAgent.convertInsightToStoryJson(targetChannelId, insight, videoType)
                    if (aiStoryRes.isSuccess) {
                        val story = aiStoryRes.getOrThrow()
                        val jobId = dao.insertQueueReturnId(
                            QueueEntity(
                                channelId = targetChannelId,
                                videoType = videoType,
                                title = story.title,
                                script = UrduStoryEngine.toJsonString(story),
                                status = "PLANNED",
                                errorMessage = "وائرل ریسرچ سے شامل: ${insight.title.take(40)}"
                            )
                        )
                        pipelineRunner.ensureStepsExist(dao.getQueueJobById(jobId)!!)
                        _actionMessage.value = "✅ نئی کہانی '${story.title}' (${story.scenes.size} سینز) پائپ لائن قطار میں شامل ہو گئی (Job #$jobId)۔"
                    } else {
                        _actionMessage.value = "AI کونسل کلید دستیاب نہیں: ${aiStoryRes.exceptionOrNull()?.localizedMessage}"
                    }
                }
            } catch (e: Exception) {
                _actionMessage.value = "قطار میں شامل کرنے میں خرابی: ${securePrefs.redactSecrets(e.localizedMessage ?: "Error")}"
            } finally {
                _isLoading.value = false
            }
        }
    }

    private fun formatYouTubeErrorUrdu(e: YouTubeApiException): String {
        val codeText = e.httpCode?.let { "HTTP $it" } ?: "API Error"
        val cleanApiMsg = securePrefs.redactSecrets(e.apiMessage.orEmpty())
        val reasonLower = e.reason.orEmpty().lowercase()
        val msgLower = cleanApiMsg.lowercase()

        val urduReason = when {
            reasonLower.contains("quota") || reasonLower.contains("ratelimit") || msgLower.contains("quotaexceeded") || msgLower.contains("quota") || e.httpCode == 429 ->
                "یوٹیوب API کا کوٹہ ختم ہو گیا ہے (Quota Exceeded)۔ Settings میں دوسری کلید شامل کریں یا کل تک انتظار کریں۔"
            reasonLower == "keyinvalid" || msgLower.contains("api key not valid") || msgLower.contains("keyinvalid") || e.httpCode == 400 || e.httpCode == 401 || e.httpCode == 403 ->
                "یوٹیوب API کلید غلط یا غیر مجاز ہے (Invalid API Key)۔ Settings میں کلید چیک کریں۔"
            else ->
                "یوٹیوب API سے ڈیٹا حاصل کرنے میں خرابی پیش آئی۔"
        }

        return buildString {
            appendLine(urduReason)
            appendLine("کوڈ: $codeText${if (!e.reason.isNullOrBlank()) " (${e.reason})" else ""}")
            if (cleanApiMsg.isNotBlank()) {
                append("تفصیل: $cleanApiMsg")
            }
        }.trim()
    }
}
