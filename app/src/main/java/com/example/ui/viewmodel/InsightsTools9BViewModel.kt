package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.data.insights.YouTubeInsightsParser
import com.example.data.local.AppDatabase
import com.example.data.local.AssistantMessageEntity
import com.example.data.local.SavedReportEntity
import com.example.data.local.SeoPackageEntity
import com.example.data.network.CouncilService
import com.example.data.network.QuotaManager
import com.example.data.secure.SecurePrefs
import com.example.data.worker.ScheduledReportWorker
import com.example.domain.assistant.AssistantAgent
import com.example.domain.reports.PdfReportExporter
import com.example.domain.reports.ReportBuilder
import com.example.domain.reports.ReportType
import com.example.domain.seo.SEOAgent
import com.example.domain.seo.SeoTitleVariant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class InsightsTools9BViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val dao = AppDatabase.getDatabase(application).appDao()
    private val securePrefs = SecurePrefs(application)
    private val quotaManager = QuotaManager(application)
    private val councilService = CouncilService(application)
    private val seoAgent = SEOAgent(application, dao, securePrefs, quotaManager, councilService)
    private val assistantAgent = AssistantAgent(application, dao, securePrefs, councilService)

    private val _activeChannelId = MutableStateFlow(securePrefs.activeChannelId)
    val activeChannelId: StateFlow<Long> = _activeChannelId.asStateFlow()

    val seoPackages: StateFlow<List<SeoPackageEntity>> = _activeChannelId
        .flatMapLatest { dao.getSeoPackagesForChannel(it) }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val assistantMessages: StateFlow<List<AssistantMessageEntity>> = _activeChannelId
        .flatMapLatest { dao.getAssistantMessages(it) }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val savedReports: StateFlow<List<SavedReportEntity>> = _activeChannelId
        .flatMapLatest { dao.getSavedReportsForChannel(it) }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _scheduledEnabled = MutableStateFlow(securePrefs.scheduledReportsEnabled)
    val scheduledEnabled: StateFlow<Boolean> = _scheduledEnabled.asStateFlow()

    private val _telegramToken = MutableStateFlow(securePrefs.telegramBotToken)
    val telegramToken: StateFlow<String> = _telegramToken.asStateFlow()

    private val _telegramChatId = MutableStateFlow(securePrefs.telegramChatId)
    val telegramChatId: StateFlow<String> = _telegramChatId.asStateFlow()

    private val _seoPrefillTopic = MutableStateFlow("")
    val seoPrefillTopic: StateFlow<String> = _seoPrefillTopic.asStateFlow()

    fun refreshActiveChannel() {
        _activeChannelId.value = securePrefs.activeChannelId
        _scheduledEnabled.value = securePrefs.scheduledReportsEnabled
    }

    fun clearBannerMessages() {
        _errorMessage.value = null
        _statusMessage.value = null
    }

    // --- SEO Engine ---
    fun generateSeoPackage(
        topic: String,
        variantCount: Int,
        languageMode: String,
        includeYouTubeSearchApi: Boolean
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            _statusMessage.value = "YouTube تجاویز، حریف کی ورڈ گیپ اور AI SEO پیکج تیار ہو رہا ہے..."
            val res = seoAgent.generateSeoPackage(
                channelId = _activeChannelId.value,
                topic = topic,
                variantCount = variantCount,
                languageMode = languageMode,
                includeYouTubeSearchApi = includeYouTubeSearchApi
            )
            res.fold(
                onSuccess = { pkg ->
                    val count = SEOAgent.deserializeVariants(pkg.variantsJson).size
                    _statusMessage.value = "SEO پیکج تیار ($count عنوانات • Provider: ${pkg.providerUsed})!"
                },
                onFailure = { err ->
                    _errorMessage.value = securePrefs.redactSecrets(err.localizedMessage ?: "SEO ناکام")
                    _statusMessage.value = null
                }
            )
            _isBusy.value = false
        }
    }

    fun sendToNextPipelineJob(title: String, pkg: SeoPackageEntity) {
        viewModelScope.launch {
            _isBusy.value = true
            val tags = YouTubeInsightsParser.deserializeStrings(pkg.hashtagsJson)
            val msg = seoAgent.sendSeoToNextPipelineJob(
                channelId = _activeChannelId.value,
                selectedTitle = title,
                description = pkg.improvedDescription,
                hashtags = tags
            )
            _statusMessage.value = msg
            _isBusy.value = false
        }
    }

    fun prefillSeoTopic(topic: String) {
        _seoPrefillTopic.value = topic
    }

    fun parseVariants(pkg: SeoPackageEntity): List<SeoTitleVariant> = SEOAgent.deserializeVariants(pkg.variantsJson)
    fun parseStringList(json: String): List<String> = YouTubeInsightsParser.deserializeStrings(json)

    // --- AI Assistant ---
    fun sendAssistantMessage(query: String) {
        if (query.isBlank()) {
            _errorMessage.value = "براہِ کرم اپنا سوال درج کریں۔"
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            val reply = assistantAgent.askAssistant(_activeChannelId.value, query)
            if (reply.errorMessage.isNotBlank()) {
                _errorMessage.value = reply.errorMessage
            } else {
                _statusMessage.value = "جواب موصول (${reply.providerUsed})۔"
            }
            _isBusy.value = false
        }
    }

    fun clearAssistantChat() {
        viewModelScope.launch {
            dao.clearAssistantMessages(_activeChannelId.value)
            _statusMessage.value = "چیٹ ہسٹری صاف کر دی گئی۔"
        }
    }

    // --- Reports ---
    fun generateReport(type: ReportType) {
        viewModelScope.launch(Dispatchers.IO) {
            _isBusy.value = true
            _errorMessage.value = null
            val chId = _activeChannelId.value
            val allChannels = dao.getAllChannelsOnce()
            val activeChannel = allChannels.firstOrNull { it.id == chId } ?: allChannels.firstOrNull()
            val snapsMap = allChannels.associate { it.id to dao.getSnapshotsForChannelOnce(it.id) }

            val report = ReportBuilder.buildReport(
                type = type,
                channel = activeChannel,
                allChannels = allChannels,
                snapshotsByChannel = snapsMap,
                videos = dao.getVideoStatsForChannelOnce(chId),
                videoIntel = dao.getVideoIntelligenceOnce(chId),
                compReports = dao.getCompetitorReportsOnce(chId),
                jobs = dao.getAllQueueOnce().filter { it.channelId == chId },
                analystReports = dao.getAnalystReportsOnce(chId)
            )
            val id = dao.insertSavedReport(report)
            _statusMessage.value = "رپورٹ تیار و محفوظ (#$id): ${report.title}"
            _isBusy.value = false
        }
    }

    fun exportReportPdf(report: SavedReportEntity, onReady: (File) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = PdfReportExporter.exportReportToPdf(appContext, report)
            res.fold(
                onSuccess = { file ->
                    _statusMessage.value = "PDF تیار ہے: ${file.name}"
                    launch(Dispatchers.Main) { onReady(file) }
                },
                onFailure = { err ->
                    _errorMessage.value = "PDF ایکسپورٹ ایرر: ${err.localizedMessage}"
                }
            )
        }
    }

    fun exportReportCsv(report: SavedReportEntity, onReady: (File) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val res = PdfReportExporter.exportReportToCsvFile(appContext, report)
            res.fold(
                onSuccess = { file ->
                    _statusMessage.value = "CSV تیار ہے: ${file.name}"
                    launch(Dispatchers.Main) { onReady(file) }
                },
                onFailure = { err ->
                    _errorMessage.value = "CSV ایکسپورٹ ایرر: ${err.localizedMessage}"
                }
            )
        }
    }

    fun toggleScheduledReports(enabled: Boolean) {
        securePrefs.scheduledReportsEnabled = enabled
        _scheduledEnabled.value = enabled
        try {
            val wm = WorkManager.getInstance(appContext)
            if (enabled) {
                val req = PeriodicWorkRequestBuilder<ScheduledReportWorker>(24, TimeUnit.HOURS).build()
                wm.enqueueUniquePeriodicWork(
                    "toon_pilot_scheduled_reports",
                    ExistingPeriodicWorkPolicy.UPDATE,
                    req
                )
                _statusMessage.value = "شیڈولڈ رپورٹس فعال (ہر 24 گھنٹے بعد Notification + Telegram)۔"
            } else {
                wm.cancelUniqueWork("toon_pilot_scheduled_reports")
                _statusMessage.value = "شیڈولڈ رپورٹس بند کر دی گئیں۔"
            }
        } catch (e: Exception) {
            _errorMessage.value = "WorkManager شیڈول ایرر: ${e.localizedMessage}"
        }
    }

    fun saveTelegramConfig(botToken: String, chatId: String) {
        securePrefs.telegramBotToken = botToken
        securePrefs.telegramChatId = chatId
        _telegramToken.value = botToken.trim()
        _telegramChatId.value = chatId.trim()
        _statusMessage.value = "Telegram الرٹ سیٹنگز محفوظ ہو گئیں (خفیہ ٹوکن انکرپٹڈ ہے)۔"
    }
}
