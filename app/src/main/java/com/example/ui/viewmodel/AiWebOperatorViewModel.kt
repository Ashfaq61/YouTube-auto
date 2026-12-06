package com.example.ui.viewmodel

import android.app.Application
import android.webkit.WebView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppDatabase
import com.example.data.local.BrowserBookmarkEntity
import com.example.data.local.BrowserDownloadEntity
import com.example.data.local.BrowserHistoryEntity
import com.example.data.local.QueueEntity
import com.example.data.local.VideoWebsiteDirectoryEntity
import com.example.data.local.WebLibraryVideoEntity
import com.example.data.local.WebOperatorAuditEntity
import com.example.data.local.WebOperatorTaskEntity
import com.example.data.network.QuotaManager
import com.example.data.secure.SecurePrefs
import com.example.data.secure.WebsiteCredentialEntry
import com.example.domain.auth.ChannelAuthManager
import com.example.domain.auth.TokenHealthState
import com.example.domain.pipeline.PipelineRunner
import com.example.domain.weboperator.AutonomyLevel
import com.example.domain.weboperator.BrowserHostAutomationDriver
import com.example.domain.weboperator.BrowserTabState
import com.example.domain.weboperator.ScreenUnderstandingSnapshot
import com.example.domain.weboperator.ToonPilotAccessibilityService
import com.example.domain.weboperator.VideoWebsiteDiscoveryAgent
import com.example.domain.weboperator.WebActionCommand
import com.example.domain.weboperator.WebOperatorBrowserHost
import com.example.domain.weboperator.WebVideoProductionAgent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class AiWebOperatorViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AppDatabase.getDatabase(application).appDao()
    val securePrefs = SecurePrefs(application)
    private val quotaManager = QuotaManager(application)
    private val channelAuthManager = ChannelAuthManager(application, dao, securePrefs)
    private val pipelineRunner = PipelineRunner(application, dao, securePrefs, quotaManager)
    val browserHost = WebOperatorBrowserHost(application, dao)
    private val discoveryAgent = VideoWebsiteDiscoveryAgent(dao)
    private val productionAgent = WebVideoProductionAgent(
        context = application,
        dao = dao,
        securePrefs = securePrefs,
        discoveryAgent = discoveryAgent,
        driver = BrowserHostAutomationDriver(browserHost)
    )

    val tabs: StateFlow<List<BrowserTabState>> = browserHost.tabs
    val activeTabId: StateFlow<String> = browserHost.activeTabId
    val lastSnapshot: StateFlow<ScreenUnderstandingSnapshot?> = browserHost.lastSnapshot
    val cookieStatusSummary: StateFlow<String> = browserHost.cookieStatusSummary

    val bookmarks: StateFlow<List<BrowserBookmarkEntity>> = dao.getAllBrowserBookmarks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val history: StateFlow<List<BrowserHistoryEntity>> = dao.getBrowserHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val downloads: StateFlow<List<BrowserDownloadEntity>> = dao.getAllBrowserDownloads()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val directorySites: StateFlow<List<VideoWebsiteDirectoryEntity>> = dao.getAllVideoWebsites()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val tasks: StateFlow<List<WebOperatorTaskEntity>> = dao.getAllWebOperatorTasks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val auditLogs: StateFlow<List<WebOperatorAuditEntity>> = dao.getWebOperatorAuditLogs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val videoLibrary: StateFlow<List<WebLibraryVideoEntity>> = dao.getAllWebLibraryVideos()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val youtubeApprovalQueue: StateFlow<List<QueueEntity>> = dao.getAllQueue()
        .map { list ->
            list.filter {
                it.renderModeUsed == "WEB_BROWSER_FREE" || it.renderModeUsed == "WEB_OPERATOR_FREE"
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val channelAuthSummary: StateFlow<String> = dao.getAllChannels()
        .map { channels ->
            if (channels.isEmpty()) {
                "No YouTube channel configured yet (connect in Channels / Settings)."
            } else {
                val connected = channels.count { channelAuthManager.getChannelAuthInfo(it).state == TokenHealthState.ACTIVE }
                if (connected > 0) {
                    "$connected / ${channels.size} YouTube channel(s) OAuth-connected (owner approval always required)"
                } else {
                    "${channels.size} channel(s) configured • YouTube OAuth not yet authorized"
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "Checking YouTube OAuth...")

    private val _autonomyLevel = MutableStateFlow(AutonomyLevel.fromString(securePrefs.webOperatorAutonomyLevel))
    val autonomyLevel: StateFlow<AutonomyLevel> = _autonomyLevel.asStateFlow()

    private val _savedCredentials = MutableStateFlow(securePrefs.listWebsiteCredentials())
    val savedCredentials: StateFlow<List<WebsiteCredentialEntry>> = _savedCredentials.asStateFlow()

    private val _accessibilityConsent = MutableStateFlow(securePrefs.webOperatorAccessibilityConsent)
    val accessibilityConsent: StateFlow<Boolean> = _accessibilityConsent.asStateFlow()

    private val _accessibilitySystemEnabled = MutableStateFlow(
        ToonPilotAccessibilityService.isServiceEnabledInSystem(application)
    )
    val accessibilitySystemEnabled: StateFlow<Boolean> = _accessibilitySystemEnabled.asStateFlow()

    private val _isDiscovering = MutableStateFlow(false)
    val isDiscovering: StateFlow<Boolean> = _isDiscovering.asStateFlow()

    private val _isWorkflowRunning = MutableStateFlow(false)
    val isWorkflowRunning: StateFlow<Boolean> = _isWorkflowRunning.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    init {
        viewModelScope.launch {
            discoveryAgent.ensureDirectorySeeded()
        }
    }

    fun attachWebView(webView: WebView) {
        browserHost.attachWebView(webView)
    }

    fun navigate(urlOrQuery: String) {
        viewModelScope.launch {
            val res = browserHost.executeCommandWithFirewall(
                command = WebActionCommand.Navigate(urlOrQuery),
                autonomyLevel = _autonomyLevel.value
            )
            if (!res.success) {
                _statusMessage.value = res.message
            }
        }
    }

    fun openNewTab(url: String = "https://duckduckgo.com") {
        browserHost.openNewTab(url)
    }

    fun switchTab(tabId: String) {
        browserHost.switchTab(tabId)
    }

    fun closeTab(tabId: String) {
        browserHost.closeTab(tabId)
    }

    fun goBack() = browserHost.goBack()
    fun goForward() = browserHost.goForward()
    fun refresh() = browserHost.refresh()

    fun toggleDesktopMode() {
        val enabled = browserHost.toggleDesktopMode()
        _statusMessage.value = if (enabled) {
            "Switched tab to Desktop View."
        } else {
            "Switched tab to Mobile View."
        }
    }

    fun toggleCurrentBookmark() {
        val tab = browserHost.currentTab()
        viewModelScope.launch {
            val existing = dao.getBrowserBookmarkByUrl(tab.url)
            if (existing != null) {
                dao.deleteBrowserBookmark(existing)
                _statusMessage.value = "Bookmark removed: ${tab.title}"
            } else {
                dao.insertBrowserBookmark(
                    BrowserBookmarkEntity(
                        title = tab.title.ifBlank { tab.url },
                        url = tab.url
                    )
                )
                _statusMessage.value = "Bookmarked: ${tab.title}"
            }
        }
    }

    fun deleteBookmark(item: BrowserBookmarkEntity) {
        viewModelScope.launch {
            dao.deleteBrowserBookmark(item)
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            dao.clearBrowserHistory()
            _statusMessage.value = "Browser history cleared."
        }
    }

    fun clearCookies() {
        browserHost.clearAllCookies()
        _statusMessage.value = "Browser cookies cleared."
    }

    fun inspectScreen(forceOcr: Boolean = false) {
        viewModelScope.launch {
            val snap = browserHost.inspectCurrentScreen(forceOcr = forceOcr)
            _statusMessage.value = if (snap != null) {
                "Screen inspected (${snap.extractionSource}): ${snap.buttons.size} buttons, ${snap.textInputs.size} inputs, ${snap.downloadControls.size} downloads"
            } else {
                "Attach browser tab first to capture screen DOM/OCR."
            }
        }
    }

    fun setAutonomyLevel(level: AutonomyLevel) {
        securePrefs.webOperatorAutonomyLevel = level.name
        _autonomyLevel.value = level
        _statusMessage.value = "Autonomy level set to ${level.label}."
    }

    fun runWebsiteDiscovery(query: String) {
        if (_isDiscovering.value) return
        viewModelScope.launch {
            _isDiscovering.value = true
            try {
                val res = discoveryAgent.discoverAndEvaluateWebsites(
                    query = query.trim().ifBlank { "free AI cartoon video generator no watermark" }
                )
                _statusMessage.value = res.summary
            } catch (e: Exception) {
                _statusMessage.value = "Discovery error: ${e.localizedMessage}"
            } finally {
                _isDiscovering.value = false
            }
        }
    }

    fun toggleSitePermitted(site: VideoWebsiteDirectoryEntity) {
        viewModelScope.launch {
            dao.updateVideoWebsite(site.copy(isUserPermitted = !site.isUserPermitted))
        }
    }

    fun startVideoCreationTask(prompt: String) {
        if (_isWorkflowRunning.value) return
        viewModelScope.launch {
            _isWorkflowRunning.value = true
            try {
                ToonPilotAccessibilityService.emergencyStopRequested = false
                val result = productionAgent.createAndStartTask(
                    channelId = securePrefs.activeChannelId,
                    taskPrompt = prompt,
                    autonomyLevel = _autonomyLevel.value
                )
                _statusMessage.value = if (result.lastError.isNotBlank()) {
                    "Task #${result.id} [${result.status}]: ${result.lastError}"
                } else {
                    "Task #${result.id} [${result.status}]: ${result.lastActionSummary}"
                }
            } finally {
                _isWorkflowRunning.value = false
            }
        }
    }

    fun pauseWorkflow() {
        productionAgent.requestPause()
        _statusMessage.value = "Pause requested — stopping safely after current step."
    }

    fun stopWorkflow() {
        ToonPilotAccessibilityService.emergencyStopRequested = true
        productionAgent.requestStop()
        _statusMessage.value = "Emergency Stop signaled to Web Operator and Accessibility Service."
    }

    fun resumeTask(taskId: Long, approveSensitive: Boolean = false) {
        if (_isWorkflowRunning.value) return
        viewModelScope.launch {
            _isWorkflowRunning.value = true
            try {
                ToonPilotAccessibilityService.emergencyStopRequested = false
                val result = if (approveSensitive) {
                    productionAgent.runTaskFromCheckpoint(taskId, ownerApprovedLoginOrTerms = true)
                } else {
                    productionAgent.resumeTask(taskId)
                }
                _statusMessage.value = "Task #${result.id} -> ${result.status}: ${result.lastActionSummary.ifBlank { result.lastError }}"
            } finally {
                _isWorkflowRunning.value = false
            }
        }
    }

    fun recoverInterruptedTasks() {
        if (_isWorkflowRunning.value) return
        viewModelScope.launch {
            _isWorkflowRunning.value = true
            try {
                val recovered = productionAgent.recoverInterruptedTasks()
                _statusMessage.value = if (recovered.isEmpty()) {
                    "No interrupted Web Operator tasks needed recovery."
                } else {
                    "Recovered ${recovered.size} interrupted task(s)."
                }
            } finally {
                _isWorkflowRunning.value = false
            }
        }
    }

    fun saveEncryptedCredential(domain: String, username: String, secret: String, userAuthorizedAutoUse: Boolean) {
        securePrefs.saveWebsiteCredential(
            WebsiteCredentialEntry(
                domain = domain,
                username = username,
                secretValue = secret,
                userAuthorizedAutoUse = userAuthorizedAutoUse
            )
        )
        _savedCredentials.value = securePrefs.listWebsiteCredentials()
        _statusMessage.value = "Encrypted credential saved in Keystore vault for $domain."
    }

    fun deleteEncryptedCredential(domain: String) {
        securePrefs.deleteWebsiteCredential(domain)
        _savedCredentials.value = securePrefs.listWebsiteCredentials()
    }

    fun setAccessibilityConsent(accepted: Boolean) {
        securePrefs.webOperatorAccessibilityConsent = accepted
        _accessibilityConsent.value = accepted
    }

    fun refreshAccessibilitySystemStatus() {
        _accessibilitySystemEnabled.value = ToonPilotAccessibilityService.isServiceEnabledInSystem(getApplication())
    }

    fun approveYoutubeJob(queueJobId: Long) {
        viewModelScope.launch {
            try {
                dao.getWebLibraryVideoByQueueJobId(queueJobId)?.let { lib ->
                    dao.updateWebLibraryVideo(lib.copy(youtubeApprovalState = "APPROVED"))
                }
                pipelineRunner.approveJob(queueJobId)
                _statusMessage.value = "Owner approved QueueJob #$queueJobId for YouTube upload pipeline."
            } catch (e: Exception) {
                _statusMessage.value = "Approval error: ${e.localizedMessage}"
            }
        }
    }

    fun rejectYoutubeJob(queueJobId: Long, reason: String = "Rejected by owner in AI Web Browser") {
        viewModelScope.launch {
            try {
                dao.getWebLibraryVideoByQueueJobId(queueJobId)?.let { lib ->
                    dao.updateWebLibraryVideo(lib.copy(youtubeApprovalState = "REJECTED"))
                }
                pipelineRunner.rejectJob(queueJobId, reason)
                _statusMessage.value = "Rejected QueueJob #$queueJobId."
            } catch (e: Exception) {
                _statusMessage.value = "Reject error: ${e.localizedMessage}"
            }
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }
}
