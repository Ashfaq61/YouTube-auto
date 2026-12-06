package com.example.ui.screens

import android.net.Uri
import android.webkit.WebView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.BrowserBookmarkEntity
import com.example.data.local.BrowserDownloadEntity
import com.example.domain.weboperator.AutonomyLevel
import com.example.domain.weboperator.BrowserTabState
import com.example.domain.weboperator.ScreenUnderstandingSnapshot
import com.example.domain.weboperator.ToonPilotAccessibilityService
import com.example.domain.weboperator.WebVideoProductionAgent
import com.example.ui.theme.ToonPilotWebBrowserDarkTheme
import com.example.ui.viewmodel.AiWebOperatorViewModel

@Composable
fun AiWebOperatorScreen(
    viewModel: AiWebOperatorViewModel,
    onOpenPostingHealth: () -> Unit = {}
) {
    val context = LocalContext.current
    val tabs by viewModel.tabs.collectAsStateWithLifecycle()
    val activeTabId by viewModel.activeTabId.collectAsStateWithLifecycle()
    val lastSnapshot by viewModel.lastSnapshot.collectAsStateWithLifecycle()
    val cookieSummary by viewModel.cookieStatusSummary.collectAsStateWithLifecycle()
    val bookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val sites by viewModel.directorySites.collectAsStateWithLifecycle()
    val tasks by viewModel.tasks.collectAsStateWithLifecycle()
    val auditLogs by viewModel.auditLogs.collectAsStateWithLifecycle()
    val videoLibrary by viewModel.videoLibrary.collectAsStateWithLifecycle()
    val ytQueue by viewModel.youtubeApprovalQueue.collectAsStateWithLifecycle()
    val channelAuthSummary by viewModel.channelAuthSummary.collectAsStateWithLifecycle()
    val autonomyLevel by viewModel.autonomyLevel.collectAsStateWithLifecycle()
    val savedCredentials by viewModel.savedCredentials.collectAsStateWithLifecycle()
    val accessibilityConsent by viewModel.accessibilityConsent.collectAsStateWithLifecycle()
    val accessibilitySystemEnabled by viewModel.accessibilitySystemEnabled.collectAsStateWithLifecycle()
    val isDiscovering by viewModel.isDiscovering.collectAsStateWithLifecycle()
    val isWorkflowRunning by viewModel.isWorkflowRunning.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()

    val activeTab = tabs.firstOrNull { it.tabId == activeTabId } ?: tabs.firstOrNull()
    var selectedSection by remember { mutableIntStateOf(0) } // 0=Browser, 1=Agent, 2=Sites, 3=Library, 4=YT & Sec
    var taskPrompt by remember { mutableStateOf(WebVideoProductionAgent.DEFAULT_BANANA_PEEL_PROMPT) }
    var showAccessibilityDisclosureDialog by remember { mutableStateOf(false) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        viewModel.browserHost.deliverManualFilePickerResult(uri)
    }

    LaunchedEffect(viewModel) {
        viewModel.browserHost.onManualFilePickerRequested = { _ ->
            filePickerLauncher.launch(arrayOf("image/*", "video/*"))
        }
        viewModel.refreshAccessibilitySystemStatus()
    }

    ToonPilotWebBrowserDarkTheme {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Top Studio Control Card: AI Web Browser + Quick Start/Pause/Stop + Autonomy
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "AI Web Browser",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    autonomyLevel.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(
                                    onClick = { viewModel.startVideoCreationTask(taskPrompt) },
                                    enabled = !isWorkflowRunning,
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("webop_quick_start_button")
                                ) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = "Start AI Agent", modifier = Modifier.size(18.dp))
                                }
                                OutlinedButton(
                                    onClick = { viewModel.pauseWorkflow() },
                                    enabled = isWorkflowRunning,
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("webop_pause_button")
                                ) {
                                    Icon(Icons.Default.Pause, contentDescription = "Pause", modifier = Modifier.size(18.dp))
                                }
                                Button(
                                    onClick = { viewModel.stopWorkflow() },
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("webop_stop_button")
                                ) {
                                    Icon(Icons.Default.Stop, contentDescription = "Stop", modifier = Modifier.size(18.dp))
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AutonomyLevel.entries.forEach { level ->
                                FilterChip(
                                    selected = autonomyLevel == level,
                                    onClick = { viewModel.setAutonomyLevel(level) },
                                    label = { Text(level.label) },
                                    modifier = Modifier.testTag("autonomy_chip_${level.name.lowercase()}")
                                )
                            }
                        }
                    }
                }

                if (!statusMessage.isNullOrBlank()) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                statusMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { viewModel.clearStatusMessage() }) {
                                Icon(Icons.Default.Close, contentDescription = "Dismiss status")
                            }
                        }
                    }
                }

                val sectionTitles = listOf(
                    "Browser",
                    "Agent (${tasks.size})",
                    "Sites (${sites.size})",
                    "Library (${videoLibrary.size})",
                    "YT (${ytQueue.size}) & Sec"
                )
                ScrollableTabRow(
                    selectedTabIndex = selectedSection,
                    containerColor = MaterialTheme.colorScheme.surface,
                    edgePadding = 4.dp
                ) {
                    sectionTitles.forEachIndexed { idx, title ->
                        Tab(
                            selected = selectedSection == idx,
                            onClick = { selectedSection = idx },
                            text = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            modifier = Modifier.testTag("webop_section_tab_$idx")
                        )
                    }
                }

                when (selectedSection) {
                    0 -> BrowserWorkspaceSection(
                        tabs = tabs,
                        activeTab = activeTab,
                        lastSnapshot = lastSnapshot,
                        bookmarks = bookmarks,
                        historyCount = history.size,
                        downloads = downloads,
                        cookieSummary = cookieSummary,
                        onAttachWebView = { viewModel.attachWebView(it) },
                        onNavigate = { viewModel.navigate(it) },
                        onNewTab = { viewModel.openNewTab() },
                        onSwitchTab = { viewModel.switchTab(it) },
                        onCloseTab = { viewModel.closeTab(it) },
                        onBack = { viewModel.goBack() },
                        onForward = { viewModel.goForward() },
                        onRefresh = { viewModel.refresh() },
                        onToggleDesktopMode = { viewModel.toggleDesktopMode() },
                        onBookmark = { viewModel.toggleCurrentBookmark() },
                        onDeleteBookmark = { viewModel.deleteBookmark(it) },
                        onInspectScreen = { forceOcr -> viewModel.inspectScreen(forceOcr) },
                        onClearHistory = { viewModel.clearHistory() },
                        onClearCookies = { viewModel.clearCookies() }
                    )

                    1 -> AgentActivityAndDownloadsSection(
                        tasks = tasks,
                        sites = sites,
                        downloads = downloads,
                        auditLogs = auditLogs,
                        ytQueue = ytQueue,
                        isWorkflowRunning = isWorkflowRunning,
                        taskPrompt = taskPrompt,
                        onPromptChange = { taskPrompt = it },
                        onStartWorkflow = { viewModel.startVideoCreationTask(it) },
                        onResumeTask = { id, approve -> viewModel.resumeTask(id, approve) },
                        onRecoverInterrupted = { viewModel.recoverInterruptedTasks() },
                        onOpenPostingHealth = onOpenPostingHealth
                    )

                    2 -> WebsiteDiscoveryAndDirectorySection(
                        sites = sites,
                        isDiscovering = isDiscovering,
                        onDiscover = { viewModel.runWebsiteDiscovery(it) },
                        onOpenSiteInBrowser = { site ->
                            viewModel.navigate(site.url)
                            selectedSection = 0
                        },
                        onTogglePermitted = { viewModel.toggleSitePermitted(it) }
                    )

                    3 -> VideoLibraryAndPreviewSection(
                        videos = videoLibrary,
                        onApproveForYoutube = { queueId -> viewModel.approveYoutubeJob(queueId) },
                        onRejectForYoutube = { queueId -> viewModel.rejectYoutubeJob(queueId) }
                    )

                    4 -> YoutubeAndSecuritySection(
                        channelAuthSummary = channelAuthSummary,
                        ytQueue = ytQueue,
                        savedCredentials = savedCredentials,
                        auditLogs = auditLogs,
                        accessibilityConsent = accessibilityConsent,
                        accessibilitySystemEnabled = accessibilitySystemEnabled,
                        onApproveYoutubeJob = { viewModel.approveYoutubeJob(it) },
                        onRejectYoutubeJob = { viewModel.rejectYoutubeJob(it) },
                        onOpenPostingHealth = onOpenPostingHealth,
                        onSaveCredential = { d, u, p, auto -> viewModel.saveEncryptedCredential(d, u, p, auto) },
                        onDeleteCredential = { viewModel.deleteEncryptedCredential(it) },
                        onRequestEnableAccessibility = { showAccessibilityDisclosureDialog = true },
                        onDisableAccessibilityConsent = { viewModel.setAccessibilityConsent(false) },
                        onClearCookies = { viewModel.clearCookies() }
                    )
                }
            }

            if (showAccessibilityDisclosureDialog) {
                AlertDialog(
                    onDismissRequest = { showAccessibilityDisclosureDialog = false },
                    title = { Text("Optional Accessibility Assistant Disclosure") },
                    text = {
                        Text(
                            "Toon Pilot can optionally use Android Accessibility Service ONLY when you press Start to read screen labels and perform touch gestures. " +
                                "Toon Pilot never reads password fields, Android Settings, or secrets, and stops immediately when you press Stop or Kill Switch."
                        )
                    },
                    confirmButton = {
                        Button(onClick = {
                            showAccessibilityDisclosureDialog = false
                            viewModel.setAccessibilityConsent(true)
                            context.startActivity(ToonPilotAccessibilityService.openAccessibilitySettingsIntent())
                        }) {
                            Text("Agree & Open Settings")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showAccessibilityDisclosureDialog = false }) {
                            Text("Cancel")
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun BrowserWorkspaceSection(
    tabs: List<BrowserTabState>,
    activeTab: BrowserTabState?,
    lastSnapshot: ScreenUnderstandingSnapshot?,
    bookmarks: List<BrowserBookmarkEntity>,
    historyCount: Int,
    downloads: List<BrowserDownloadEntity>,
    cookieSummary: String,
    onAttachWebView: (WebView) -> Unit,
    onNavigate: (String) -> Unit,
    onNewTab: () -> Unit,
    onSwitchTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onRefresh: () -> Unit,
    onToggleDesktopMode: () -> Unit,
    onBookmark: () -> Unit,
    onDeleteBookmark: (BrowserBookmarkEntity) -> Unit,
    onInspectScreen: (Boolean) -> Unit,
    onClearHistory: () -> Unit,
    onClearCookies: () -> Unit
) {
    var addressInput by remember(activeTab?.tabId, activeTab?.url) {
        mutableStateOf(activeTab?.url ?: "https://duckduckgo.com")
    }
    var showDrawerInfo by remember { mutableStateOf(false) }
    val isDesktop = activeTab?.isDesktopMode == true

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Multi-tab bar
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEachIndexed { idx, tab ->
                InputChip(
                    selected = tab.tabId == activeTab?.tabId,
                    onClick = { onSwitchTab(tab.tabId) },
                    label = { Text(tab.title.take(14).ifBlank { "Tab ${idx + 1}" }, maxLines = 1) },
                    trailingIcon = if (tabs.size > 1) {
                        {
                            IconButton(
                                onClick = { onCloseTab(tab.tabId) },
                                modifier = Modifier.size(18.dp)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Close tab", modifier = Modifier.size(14.dp))
                            }
                        }
                    } else null
                )
            }
            AssistChip(
                onClick = onNewTab,
                label = { Text("+ Tab") },
                modifier = Modifier.testTag("webop_new_tab_button")
            )
        }

        // Address bar & controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            OutlinedTextField(
                value = addressInput,
                onValueChange = { addressInput = it },
                singleLine = true,
                placeholder = { Text("Enter URL or search...") },
                modifier = Modifier.weight(1f).testTag("webop_address_input")
            )
            IconButton(
                onClick = { onNavigate(addressInput) },
                modifier = Modifier.size(48.dp).testTag("webop_go_button")
            ) {
                Icon(Icons.Default.Search, contentDescription = "Go or Search")
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, enabled = activeTab?.canGoBack == true) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            IconButton(onClick = onForward, enabled = activeTab?.canGoForward == true) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Forward")
            }
            IconButton(onClick = onRefresh) {
                Icon(Icons.Default.Refresh, contentDescription = "Refresh")
            }
            FilterChip(
                selected = isDesktop,
                onClick = onToggleDesktopMode,
                leadingIcon = {
                    Icon(
                        if (isDesktop) Icons.Default.DesktopWindows else Icons.Default.PhoneAndroid,
                        contentDescription = "Toggle Desktop or Mobile view",
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = { Text(if (isDesktop) "Desktop" else "Mobile") },
                modifier = Modifier.testTag("webop_desktop_toggle_button")
            )
            IconButton(onClick = onBookmark) {
                Icon(Icons.Default.BookmarkAdd, contentDescription = "Bookmark")
            }
            OutlinedButton(onClick = { onInspectScreen(false) }, modifier = Modifier.testTag("webop_inspect_dom_button")) {
                Text("Inspect DOM")
            }
            OutlinedButton(onClick = { onInspectScreen(true) }, modifier = Modifier.testTag("webop_inspect_ocr_button")) {
                Text("OCR Snap")
            }
            TextButton(onClick = { showDrawerInfo = !showDrawerInfo }) {
                Text(if (showDrawerInfo) "Hide Info" else "Bookmarks/DL (${downloads.size})")
            }
        }

        if (activeTab?.isLoading == true) {
            LinearProgressIndicator(
                progress = { (activeTab.progressPercent / 100f).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (showDrawerInfo) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(cookieSummary, style = MaterialTheme.typography.bodySmall)
                    Text("History entries: $historyCount • Downloads: ${downloads.size}", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onClearHistory) { Text("Clear History") }
                        TextButton(onClick = onClearCookies) { Text("Clear Cookies") }
                    }
                    if (bookmarks.isNotEmpty()) {
                        Text("Bookmarks:", style = MaterialTheme.typography.labelMedium)
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            bookmarks.forEach { bm ->
                                AssistChip(
                                    onClick = { onNavigate(bm.url) },
                                    label = { Text(bm.title.take(18)) },
                                    trailingIcon = {
                                        IconButton(onClick = { onDeleteBookmark(bm) }, modifier = Modifier.size(16.dp)) {
                                            Icon(Icons.Default.Close, contentDescription = "Remove bookmark", modifier = Modifier.size(12.dp))
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        if (lastSnapshot != null) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "Vision (${lastSnapshot.extractionSource}): ${lastSnapshot.buttons.size} btns • ${lastSnapshot.textInputs.size} inputs • ${lastSnapshot.uploadControls.size} uploads • ${lastSnapshot.downloadControls.size} downloads",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (lastSnapshot.captchaDetected || lastSnapshot.paywallDetected || lastSnapshot.injectionSignalsDetected.isNotEmpty()) {
                        Text(
                            "Alerts: CAPTCHA=${lastSnapshot.captchaDetected}, Paywall=${lastSnapshot.paywallDetected}, Injection=${lastSnapshot.injectionSignalsDetected.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        // Live Internal WebView Surface
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .testTag("webop_webview_card")
        ) {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).also { onAttachWebView(it) }
                },
                update = { wv -> onAttachWebView(wv) },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
