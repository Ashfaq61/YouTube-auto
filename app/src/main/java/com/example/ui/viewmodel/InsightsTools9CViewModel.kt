package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppDatabase
import com.example.data.local.ChannelEntity
import com.example.data.local.SavedMarketplaceToolEntity
import com.example.data.network.CouncilService
import com.example.data.network.QuotaManager
import com.example.data.secure.KeyTestResult
import com.example.data.secure.SecurePrefs
import com.example.domain.diagnostics.ApiDiagnosticsEngine
import com.example.domain.diagnostics.DiagnosticCheckResult
import com.example.domain.diagnostics.ProviderStatusCard
import com.example.domain.marketplace.AiToolsMarketplaceRepository
import com.example.domain.marketplace.MarketplaceToolCandidate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class InsightsTools9CViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AppDatabase.getDatabase(application).appDao()
    private val securePrefs = SecurePrefs(application)
    private val quotaManager = QuotaManager(application)
    private val diagnosticsEngine = ApiDiagnosticsEngine(application, securePrefs, quotaManager)
    private val marketplaceRepo = AiToolsMarketplaceRepository(
        application, dao, securePrefs, CouncilService(application)
    )

    private val _activeChannelId = MutableStateFlow(securePrefs.activeChannelId)
    val activeChannelId: StateFlow<Long> = _activeChannelId.asStateFlow()

    val savedTools: StateFlow<List<SavedMarketplaceToolEntity>> = _activeChannelId
        .flatMapLatest { dao.getSavedMarketplaceTools(it) }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val _activeChannel = MutableStateFlow<ChannelEntity?>(null)
    val activeChannel: StateFlow<ChannelEntity?> = _activeChannel.asStateFlow()

    private val _providerCards = MutableStateFlow<List<ProviderStatusCard>>(emptyList())
    val providerCards: StateFlow<List<ProviderStatusCard>> = _providerCards.asStateFlow()

    private val _latestTests = MutableStateFlow<Map<String, KeyTestResult>>(emptyMap())
    val latestTests: StateFlow<Map<String, KeyTestResult>> = _latestTests.asStateFlow()

    private val _diagnosticsChecks = MutableStateFlow<List<DiagnosticCheckResult>>(emptyList())
    val diagnosticsChecks: StateFlow<List<DiagnosticCheckResult>> = _diagnosticsChecks.asStateFlow()

    private val _searchResults = MutableStateFlow<List<MarketplaceToolCandidate>>(emptyList())
    val searchResults: StateFlow<List<MarketplaceToolCandidate>> = _searchResults.asStateFlow()

    private val _aiSummariesByTool = MutableStateFlow<Map<String, String>>(emptyMap())
    val aiSummariesByTool: StateFlow<Map<String, String>> = _aiSummariesByTool.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    fun refreshActiveChannelAndStatus() {
        val cid = securePrefs.activeChannelId
        _activeChannelId.value = cid
        viewModelScope.launch {
            val ch = try {
                dao.getChannelById(cid) ?: dao.getAllChannelsOnce().firstOrNull()
            } catch (_: Exception) {
                null
            }
            _activeChannel.value = ch
            _providerCards.value = diagnosticsEngine.buildApiStatusCards(ch, _latestTests.value)
        }
    }

    fun testSingleProvider(providerId: String) {
        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            try {
                val res = diagnosticsEngine.testProviderConnection(providerId, _activeChannel.value)
                _latestTests.value = _latestTests.value + (providerId to res)
                _providerCards.value = diagnosticsEngine.buildApiStatusCards(_activeChannel.value, _latestTests.value)
                _statusMessage.value = "${res.provider.uppercase()}: ${res.status} — ${res.detail} (${res.quotaHint})"
            } catch (e: Exception) {
                _errorMessage.value = securePrefs.redactSecrets(e.localizedMessage ?: "Test failed")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun runFullDiagnostics() {
        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            _statusMessage.value = "نیٹ ورک، DNS، TLS، کلاک اور OAuth Scopes کی جانچ جاری ہے..."
            try {
                val ch = dao.getChannelById(_activeChannelId.value) ?: dao.getAllChannelsOnce().firstOrNull()
                _activeChannel.value = ch
                val checks = diagnosticsEngine.runConnectionDiagnostics(ch)
                _diagnosticsChecks.value = checks
                _providerCards.value = diagnosticsEngine.buildApiStatusCards(ch, _latestTests.value)
                _statusMessage.value = "Diagnostics مکمل: ${checks.size} نکات جانچے گئے۔"
            } catch (e: Exception) {
                _errorMessage.value = securePrefs.redactSecrets(e.localizedMessage ?: "Diagnostics failed")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun buildRedactedDiagnosticsText(): String {
        return ApiDiagnosticsEngine.formatDiagnosticsReport(
            checks = _diagnosticsChecks.value,
            cards = _providerCards.value,
            redactFn = { securePrefs.redactSecrets(it) }
        )
    }

    fun searchMarketplace(query: String, source: String) {
        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            _statusMessage.value = "$source پر ٹولز تلاش کیے جا رہے ہیں..."
            val res = if (source == "HUGGINGFACE") {
                marketplaceRepo.searchHuggingFaceModels(query)
            } else {
                marketplaceRepo.searchGitHubRepos(query)
            }
            res.onSuccess { list ->
                _searchResults.value = list
                _statusMessage.value = if (list.isEmpty()) {
                    "کوئی نتیجہ نہیں ملا — مختلف الفاظ آزمائیں۔"
                } else {
                    "${list.size} ٹولز ملے (صرف محفوظ جائزہ؛ آٹو انسٹال بند ہے)۔"
                }
            }.onFailure { err ->
                _errorMessage.value = securePrefs.redactSecrets(err.localizedMessage ?: "Search failed")
            }
            _isBusy.value = false
        }
    }

    fun summarizeCandidateReadme(candidate: MarketplaceToolCandidate) {
        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            _statusMessage.value = "${candidate.name} کے README کا AI خلاصہ تیار ہو رہا ہے..."
            marketplaceRepo.summarizeToolReadmeReadOnly(candidate)
                .onSuccess { summary ->
                    _aiSummariesByTool.value = _aiSummariesByTool.value + (candidate.toolId to summary)
                    _statusMessage.value = "${candidate.name} کا محفوظ خلاصہ تیار ہے۔"
                }
                .onFailure { err ->
                    _errorMessage.value = securePrefs.redactSecrets(err.localizedMessage ?: "Summary unavailable")
                }
            _isBusy.value = false
        }
    }

    fun saveToolToReview(candidate: MarketplaceToolCandidate) {
        viewModelScope.launch {
            val summary = _aiSummariesByTool.value[candidate.toolId].orEmpty()
            marketplaceRepo.saveToolToReview(_activeChannelId.value, candidate, summary)
            _statusMessage.value = "'${candidate.name}' کو Tools to Review فہرست میں محفوظ کر دیا گیا۔"
        }
    }

    fun removeSavedTool(tool: SavedMarketplaceToolEntity) {
        viewModelScope.launch {
            marketplaceRepo.removeSavedTool(tool)
            _statusMessage.value = "'${tool.name}' کو جائزہ فہرست سے ہٹا دیا گیا۔"
        }
    }
}
