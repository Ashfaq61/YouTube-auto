package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.insights.AiVideoSuggestions
import com.example.data.insights.AnalyzedVideoDetail
import com.example.data.insights.CompetitorAnalysisOutput
import com.example.data.insights.InsightsRepository
import com.example.data.insights.YouTubeInsightsParser
import com.example.data.local.AppDatabase
import com.example.data.local.ChannelEntity
import com.example.data.local.CompetitorReportEntity
import com.example.data.local.VideoIntelligenceEntity
import com.example.data.local.WatchlistChannelEntity
import com.example.data.local.WatchlistSnapshotEntity
import com.example.data.network.CouncilService
import com.example.data.network.QuotaManager
import com.example.data.secure.ApiProvider
import com.example.data.secure.SecurePrefs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class InsightsToolsViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AppDatabase.getDatabase(application).appDao()
    private val securePrefs = SecurePrefs(application)
    private val quotaManager = QuotaManager(application)
    private val councilService = CouncilService(application)
    private val repository = InsightsRepository(application, dao, securePrefs, quotaManager, councilService)

    private val _activeChannelId = MutableStateFlow(securePrefs.activeChannelId)
    val activeChannelId: StateFlow<Long> = _activeChannelId.asStateFlow()

    val channels: StateFlow<List<ChannelEntity>> = dao.getAllChannels()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val watchlist: StateFlow<List<WatchlistChannelEntity>> = _activeChannelId
        .flatMapLatest { chId -> dao.getWatchlistForChannel(chId) }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val _selectedWatchlistId = MutableStateFlow<Long?>(null)
    val selectedWatchlist: StateFlow<WatchlistChannelEntity?> = combine(watchlist, _selectedWatchlistId) { list, selId ->
        list.firstOrNull { it.id == selId } ?: list.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.Lazily, null)

    val selectedWatchlistSnapshots: StateFlow<List<WatchlistSnapshotEntity>> = selectedWatchlist
        .flatMapLatest { item ->
            if (item == null) flowOf(emptyList())
            else dao.getWatchlistSnapshots(item.channelId, item.youtubeChannelId)
        }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val analyzedVideos: StateFlow<List<VideoIntelligenceEntity>> = _activeChannelId
        .flatMapLatest { chId -> dao.getVideoIntelligenceForChannel(chId) }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val _selectedVideoId = MutableStateFlow<String?>(null)
    val selectedVideo: StateFlow<VideoIntelligenceEntity?> = combine(analyzedVideos, _selectedVideoId) { list, vid ->
        list.firstOrNull { it.videoId == vid } ?: list.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.Lazily, null)

    val competitorReports: StateFlow<List<CompetitorReportEntity>> = _activeChannelId
        .flatMapLatest { chId -> dao.getCompetitorReportsForChannel(chId) }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val _selectedTab = MutableStateFlow(0)
    val selectedTab: StateFlow<Int> = _selectedTab.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _latestCompetitorOutput = MutableStateFlow<CompetitorAnalysisOutput?>(null)
    val latestCompetitorOutput: StateFlow<CompetitorAnalysisOutput?> = _latestCompetitorOutput.asStateFlow()

    private val _videoPrefillQuery = MutableStateFlow("")
    val videoPrefillQuery: StateFlow<String> = _videoPrefillQuery.asStateFlow()

    fun refreshActiveChannel() {
        _activeChannelId.value = securePrefs.activeChannelId
    }

    fun selectTab(tabIndex: Int) {
        _selectedTab.value = tabIndex
        _errorMessage.value = null
    }

    fun selectWatchlistChannel(id: Long) {
        _selectedWatchlistId.value = id
    }

    fun selectAnalyzedVideo(videoId: String) {
        _selectedVideoId.value = videoId
    }

    fun openVideoInIntelligence(videoId: String) {
        _videoPrefillQuery.value = "https://www.youtube.com/watch?v=$videoId"
        _selectedTab.value = 1
        analyzeVideo("https://www.youtube.com/watch?v=$videoId")
    }

    fun hasYoutubeKey(): Boolean = securePrefs.getKeysForProvider(ApiProvider.YOUTUBE.id).any { it.isUsable() }

    fun getQuotaUsed(): Int = quotaManager.getUsedUnits()

    fun analyzeChannel(input: String) {
        if (input.isBlank()) {
            _errorMessage.value = "براہِ کرم چینل URL، @handle یا UC... ID درج کریں۔"
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            _statusMessage.value = "YouTube API سے چینل کی تفصیلات حاصل کی جا رہی ہیں..."
            val res = repository.analyzeChannelAndSave(
                workspaceChannelId = _activeChannelId.value,
                rawInput = input,
                saveToWatchlist = true
            )
            res.fold(
                onSuccess = { saved ->
                    _selectedWatchlistId.value = saved.id
                    _statusMessage.value = "چینل '${saved.title}' محفوظ ہو گیا اور آج کا اسنیپ شاٹ ریکارڈ کر لیا گیا (Quota: ${quotaManager.getUsedUnits()}/${QuotaManager.DAILY_LIMIT})۔"
                },
                onFailure = { err ->
                    _errorMessage.value = securePrefs.redactSecrets(err.localizedMessage ?: "چینل تجزیہ ناکام")
                    _statusMessage.value = null
                }
            )
            _isBusy.value = false
        }
    }

    fun refreshWatchlistChannel(item: WatchlistChannelEntity) {
        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            val res = repository.analyzeChannelAndSave(
                workspaceChannelId = item.channelId,
                rawInput = item.youtubeChannelId,
                saveToWatchlist = true,
                markCompetitor = item.isCompetitor
            )
            res.fold(
                onSuccess = { saved ->
                    _selectedWatchlistId.value = saved.id
                    _statusMessage.value = "اسنیپ شاٹ اپڈیٹ ہو گیا: ${saved.title} (${saved.subscriberCount} subs)"
                },
                onFailure = { err ->
                    _errorMessage.value = securePrefs.redactSecrets(err.localizedMessage ?: "ریفریش ناکام")
                }
            )
            _isBusy.value = false
        }
    }

    fun toggleCompetitorFlag(item: WatchlistChannelEntity) {
        viewModelScope.launch {
            dao.updateWatchlistChannel(item.copy(isCompetitor = !item.isCompetitor))
            _statusMessage.value = if (!item.isCompetitor) {
                "'${item.title}' کو Competitor فہرست میں شامل کر دیا گیا۔"
            } else {
                "'${item.title}' کو Competitor فہرست سے ہٹا دیا گیا۔"
            }
        }
    }

    fun removeFromWatchlist(item: WatchlistChannelEntity) {
        viewModelScope.launch {
            dao.deleteWatchlistChannel(item)
            if (_selectedWatchlistId.value == item.id) _selectedWatchlistId.value = null
            _statusMessage.value = "'${item.title}' واچ لسٹ سے حذف کر دیا گیا۔"
        }
    }

    fun analyzeVideo(input: String) {
        if (input.isBlank()) {
            _errorMessage.value = "براہِ کرم ویڈیو URL یا ID درج کریں۔"
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            _statusMessage.value = "ویڈیو کا ڈیٹا اور SEO اسکور جانچا جا رہا ہے..."
            val res = repository.analyzeVideoAndSave(_activeChannelId.value, input)
            res.fold(
                onSuccess = { item ->
                    _selectedVideoId.value = item.videoId
                    _statusMessage.value = "ویڈیو '${item.title.take(40)}' کا SEO اسکور: ${item.seoScore}/100"
                },
                onFailure = { err ->
                    _errorMessage.value = securePrefs.redactSecrets(err.localizedMessage ?: "ویڈیو تجزیہ ناکام")
                    _statusMessage.value = null
                }
            )
            _isBusy.value = false
        }
    }

    fun generateAiSuggestions(item: VideoIntelligenceEntity) {
        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            _statusMessage.value = "AI کونسل سے بہتر عنوانات، تفصیل اور کی ورڈز تیار ہو رہے ہیں..."
            val res = repository.generateAiSuggestionsForVideo(item)
            res.fold(
                onSuccess = { sug ->
                    _statusMessage.value = "AI تجاویز تیار (${sug.providerUsed})!"
                },
                onFailure = { err ->
                    _errorMessage.value = securePrefs.redactSecrets(err.localizedMessage ?: "AI تجاویز ناکام")
                    _statusMessage.value = null
                }
            )
            _isBusy.value = false
        }
    }

    fun applyVideoUpdate(
        item: VideoIntelligenceEntity,
        newTitle: String,
        newDescription: String,
        newTagsCsv: String
    ) {
        val tags = newTagsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }
        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            val res = repository.applyVideoMetadataUpdate(
                workspaceChannelId = _activeChannelId.value,
                video = item,
                newTitle = newTitle,
                newDescription = newDescription,
                newTags = tags
            )
            res.fold(
                onSuccess = { msg -> _statusMessage.value = msg },
                onFailure = { err -> _errorMessage.value = securePrefs.redactSecrets(err.localizedMessage ?: "اپڈیٹ ناکام") }
            )
            _isBusy.value = false
        }
    }

    fun runCompetitorAnalysis(regionCode: String, categoryId: String, topicQuery: String) {
        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            val comps = watchlist.value.filter { it.isCompetitor }
            _statusMessage.value = "حریفوں (${comps.size}) اور علاقائی ٹرینڈنگ ($regionCode) کا تجزیہ جاری ہے..."
            val res = repository.runCompetitorAnalysis(
                workspaceChannelId = _activeChannelId.value,
                competitors = comps,
                regionCode = regionCode,
                categoryId = categoryId,
                topicQuery = topicQuery
            )
            res.fold(
                onSuccess = { out ->
                    _latestCompetitorOutput.value = out
                    _statusMessage.value = "رپورٹ تیار و محفوظ (#${out.report.id}): ${out.trendingVideos.size} ٹرینڈنگ، ${out.opportunities.size} مواقع۔"
                },
                onFailure = { err ->
                    _errorMessage.value = securePrefs.redactSecrets(err.localizedMessage ?: "حریف تجزیہ ناکام")
                    _statusMessage.value = null
                }
            )
            _isBusy.value = false
        }
    }

    fun parseWatchlistVideos(item: WatchlistChannelEntity): List<AnalyzedVideoDetail> =
        YouTubeInsightsParser.deserializeVideos(item.recentVideosJson)

    fun parseAiSuggestions(item: VideoIntelligenceEntity): AiVideoSuggestions? =
        YouTubeInsightsParser.deserializeAiSuggestions(item.aiSuggestionsJson)
}
