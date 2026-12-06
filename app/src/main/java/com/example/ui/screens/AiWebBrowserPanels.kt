package com.example.ui.screens

import android.net.Uri
import android.view.ViewGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.data.local.BrowserDownloadEntity
import com.example.data.local.QueueEntity
import com.example.data.local.VideoWebsiteDirectoryEntity
import com.example.data.local.WebLibraryVideoEntity
import com.example.data.local.WebOperatorAuditEntity
import com.example.data.local.WebOperatorTaskEntity
import com.example.data.secure.SecurePrefs
import com.example.data.secure.WebsiteCredentialEntry
import com.example.domain.weboperator.WebVideoProductionAgent
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun AgentActivityAndDownloadsSection(
    tasks: List<WebOperatorTaskEntity>,
    sites: List<VideoWebsiteDirectoryEntity>,
    downloads: List<BrowserDownloadEntity>,
    auditLogs: List<WebOperatorAuditEntity>,
    ytQueue: List<QueueEntity>,
    isWorkflowRunning: Boolean,
    taskPrompt: String,
    onPromptChange: (String) -> Unit,
    onStartWorkflow: (String) -> Unit,
    onResumeTask: (Long, Boolean) -> Unit,
    onRecoverInterrupted: () -> Unit,
    onOpenPostingHealth: () -> Unit
) {
    val latestTask = tasks.firstOrNull()
    val freeReadySitesCount = sites.count {
        it.freeTierAvailable && it.isUserPermitted && it.verificationStatus != VideoWebsiteDirectoryEntity.VERIFY_PAID_ONLY
    }
    val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Autonomous Video Generation ($0.00)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    OutlinedTextField(
                        value = taskPrompt,
                        onValueChange = onPromptChange,
                        label = { Text("Cartoon Idea / Video Prompt") },
                        modifier = Modifier.fillMaxWidth().testTag("webop_task_prompt_input")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onStartWorkflow(taskPrompt) },
                            enabled = !isWorkflowRunning,
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("webop_start_workflow_button")
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(if (isWorkflowRunning) "Agent Running..." else "Start AI Agent")
                        }
                        OutlinedButton(
                            onClick = onRecoverInterrupted,
                            enabled = !isWorkflowRunning,
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text("Recover")
                        }
                    }
                }
            }
        }

        // Video Generation Status Panel
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Video Generation Status", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        AssistChip(
                            onClick = {},
                            label = { Text(latestTask?.status ?: "IDLE") }
                        )
                    }
                    val stepIdx = latestTask?.currentStepIndex ?: 0
                    LinearProgressIndicator(
                        progress = { (stepIdx / 15f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Website: ${latestTask?.selectedWebsiteDomain?.ifBlank { "Auto-selecting free provider" } ?: "None"}")
                    Text("Step $stepIdx/15: ${latestTask?.currentStepName ?: "Waiting for prompt"}")
                    Text("Last Action: ${latestTask?.lastActionSummary?.ifBlank { "—" } ?: "—"}", style = MaterialTheme.typography.bodySmall)
                    Text("Eligible Free Providers: $freeReadySitesCount / ${sites.size} • Spend Cap: $0.00 • YT Queue: ${ytQueue.size}", style = MaterialTheme.typography.labelSmall)
                    OutlinedButton(onClick = onOpenPostingHealth, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.CloudUpload, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Open Posting Health Approval Queue")
                    }
                }
            }
        }

        // Live Activity Panel
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Live Agent Activity Panel", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    if (auditLogs.isEmpty()) {
                        Text("No agent activity recorded yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        auditLogs.take(8).forEach { log ->
                            Text(
                                "${fmt.format(Date(log.createdAt))} • [${log.actionType}] ${log.detail}",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // Download Manager Panel
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Download Manager (${downloads.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    if (downloads.isEmpty()) {
                        Text("No internal browser downloads yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        downloads.take(8).forEach { dl ->
                            val exists = dl.localPath.isNotBlank() && File(dl.localPath).exists()
                            Text(
                                "• ${dl.filename} [${dl.status}] • ${dl.bytesDownloaded / 1024} KB • verifiedFile=$exists",
                                style = MaterialTheme.typography.bodySmall
                            )
                            if (dl.errorMessage.isNotBlank()) {
                                Text("  Error: ${dl.errorMessage}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }

        // Task History
        items(tasks, key = { it.id }) { task ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Task #${task.id} (${task.autonomyMode})", fontWeight = FontWeight.Bold)
                        AssistChip(onClick = {}, label = { Text(task.status) })
                    }
                    Text(task.taskPrompt, style = MaterialTheme.typography.bodySmall)
                    Text("Step ${task.currentStepIndex}/15: ${task.currentStepName}", style = MaterialTheme.typography.labelMedium)
                    if (task.lastError.isNotBlank()) {
                        Text(task.lastError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    if (task.status == WebOperatorTaskEntity.STATUS_PAUSED || task.status == WebOperatorTaskEntity.STATUS_NEEDS_USER_APPROVAL) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { onResumeTask(task.id, false) }) {
                                Text("Resume")
                            }
                            if (task.status == WebOperatorTaskEntity.STATUS_NEEDS_USER_APPROVAL) {
                                OutlinedButton(onClick = { onResumeTask(task.id, true) }) {
                                    Text("Authorize Session & Resume")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun WebsiteDiscoveryAndDirectorySection(
    sites: List<VideoWebsiteDirectoryEntity>,
    isDiscovering: Boolean,
    onDiscover: (String) -> Unit,
    onOpenSiteInBrowser: (VideoWebsiteDirectoryEntity) -> Unit,
    onTogglePermitted: (VideoWebsiteDirectoryEntity) -> Unit
) {
    var searchQuery by remember { mutableStateOf("free AI cartoon animation video generator no watermark") }
    var selectedCategory by remember { mutableStateOf("ALL") }
    val categories = listOf("ALL", "T2V", "I2V", "AI_CARTOON", "CHARACTER_ANIMATION", "VIDEO_EDITING")
    val filteredSites = remember(sites, selectedCategory) {
        if (selectedCategory == "ALL") sites else sites.filter { it.category.equals(selectedCategory, ignoreCase = true) }
    }
    val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("AI Website Research & Provider Directory", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        label = { Text("Website Research Query") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = { onDiscover(searchQuery) },
                        enabled = !isDiscovering,
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("webop_discover_button")
                    ) {
                        Icon(Icons.Default.TravelExplore, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (isDiscovering) "Scanning Web..." else "Search & Verify Free Video Websites")
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        categories.forEach { cat ->
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = { selectedCategory = cat },
                                label = { Text(cat) }
                            )
                        }
                    }
                }
            }
        }

        items(filteredSites, key = { it.id }) { site ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(site.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                "${site.domain} • ${site.category} • ${site.verificationStatus} • ${site.qualityScore}/100",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Switch(
                            checked = site.isUserPermitted,
                            onCheckedChange = { onTogglePermitted(site) }
                        )
                    }
                    Text(
                        "Free Tier: ${site.freeTierAvailable} (${site.freeTierLimitSummary})",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (site.freeExportOptions.isNotBlank()) {
                        Text(
                            "Free Export Options: ${site.freeExportOptions}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                    Text(
                        "Resolution: ${site.maxResolution} • Watermark: ${site.hasWatermark} • Download: ${site.downloadAvailable} • Login Req: ${site.loginRequired}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text("Rights: ${site.commercialRightsNote}", style = MaterialTheme.typography.labelSmall)
                    Text("TOS: ${site.tosSummary}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (site.lastCheckedAt > 0L) {
                        Text("Last Verified: ${fmt.format(Date(site.lastCheckedAt))}", style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedButton(onClick = { onOpenSiteInBrowser(site) }) {
                        Text("Open Internally")
                    }
                }
            }
        }
    }
}

@Composable
internal fun VideoLibraryAndPreviewSection(
    videos: List<WebLibraryVideoEntity>,
    onApproveForYoutube: (Long) -> Unit,
    onRejectForYoutube: (Long) -> Unit
) {
    var selectedVideoId by remember(videos) { mutableStateOf(videos.firstOrNull()?.id) }
    val selectedVideo = videos.firstOrNull { it.id == selectedVideoId } ?: videos.firstOrNull()
    var expandedLogId by remember { mutableStateOf<Long?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Real Media3 ExoPlayer Video Preview Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth().testTag("webbrowser_video_preview_card")
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Video Preview (Media3 ExoPlayer)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    if (selectedVideo == null) {
                        Text(
                            "No generated videos saved yet. Run the AI Agent on an eligible website to create and preview MP4 videos here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        val mp4File = File(selectedVideo.mp4FilePath)
                        Text(selectedVideo.gagTitle, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Provider: ${selectedVideo.modelOrProvider} (${selectedVideo.websiteDomain}) • Job: ${selectedVideo.generationJobId}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (mp4File.exists() && mp4File.length() > 0L) {
                            VideoPlayerBox(file = mp4File)
                        } else {
                            Text(
                                "Local MP4 missing at ${selectedVideo.mp4FilePath}. Re-download or run task again.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }

        items(videos, key = { it.id }) { vid ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(vid.gagTitle, fontWeight = FontWeight.Bold)
                            Text(
                                "${vid.websiteDomain} • ${vid.modelOrProvider}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        AssistChip(onClick = {}, label = { Text(vid.youtubeApprovalState) })
                    }
                    Text("Generation Job ID: ${vid.generationJobId}", style = MaterialTheme.typography.bodySmall)
                    val resLabel = if (vid.width > 0 && vid.height > 0) "${vid.width}x${vid.height}" else "Unknown res"
                    val durLabel = if (vid.durationMs > 0L) "${vid.durationMs / 1000.0}s" else "Unknown duration"
                    Text("MP4: ${File(vid.mp4FilePath).name} • $resLabel • $durLabel • ${vid.fileSizeBytes / 1024} KB", style = MaterialTheme.typography.bodySmall)
                    Text("Path: ${vid.mp4FilePath}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("License: ${vid.licenseInfo}", style = MaterialTheme.typography.labelSmall)

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { selectedVideoId = vid.id }) {
                            Icon(Icons.Default.PlayCircle, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Preview")
                        }
                        TextButton(onClick = { expandedLogId = if (expandedLogId == vid.id) null else vid.id }) {
                            Text(if (expandedLogId == vid.id) "Hide Logs" else "Job Logs")
                        }
                        if (vid.queueJobId > 0L && vid.youtubeApprovalState == "PENDING_APPROVAL") {
                            Button(onClick = { onApproveForYoutube(vid.queueJobId) }) {
                                Text("Approve YT")
                            }
                            OutlinedButton(onClick = { onRejectForYoutube(vid.queueJobId) }) {
                                Text("Reject")
                            }
                        }
                    }

                    if (expandedLogId == vid.id) {
                        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.small) {
                            Text(
                                vid.jobLogs.ifBlank { "No detailed logs saved." },
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.fillMaxWidth().padding(8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoPlayerBox(file: File) {
    val context = LocalContext.current
    val player = remember(file.absolutePath) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            prepare()
            playWhenReady = false
        }
    }
    DisposableEffect(player) {
        onDispose {
            player.release()
        }
    }
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                this.player = player
                useController = true
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
        },
        update = { pv -> pv.player = player },
        modifier = Modifier.fillMaxWidth().height(220.dp)
    )
}

@Composable
internal fun YoutubeAndSecuritySection(
    channelAuthSummary: String,
    ytQueue: List<QueueEntity>,
    savedCredentials: List<WebsiteCredentialEntry>,
    auditLogs: List<WebOperatorAuditEntity>,
    accessibilityConsent: Boolean,
    accessibilitySystemEnabled: Boolean,
    onApproveYoutubeJob: (Long) -> Unit,
    onRejectYoutubeJob: (Long) -> Unit,
    onOpenPostingHealth: () -> Unit,
    onSaveCredential: (String, String, String, Boolean) -> Unit,
    onDeleteCredential: (String) -> Unit,
    onRequestEnableAccessibility: () -> Unit,
    onDisableAccessibilityConsent: () -> Unit,
    onClearCookies: () -> Unit
) {
    var domainInput by remember { mutableStateOf("") }
    var userInput by remember { mutableStateOf("") }
    var secretInput by remember { mutableStateOf("") }
    var allowAutoUse by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // YouTube OAuth + Approval Queue Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("YouTube Connection & Approval Queue", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(channelAuthSummary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    Text(
                        "Safety Rule: AI Web Browser never uploads or publishes to YouTube automatically. Explicit owner approval is required for every video.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(onClick = onOpenPostingHealth, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.CloudUpload, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Open Full Posting Health Screen")
                    }
                }
            }
        }

        items(ytQueue, key = { it.id }) { job ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(job.title, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        AssistChip(onClick = {}, label = { Text(job.status) })
                    }
                    Text("Provider: ${job.providerName} • Mode: ${job.renderModeUsed}", style = MaterialTheme.typography.labelSmall)
                    if (job.status == "PENDING_APPROVAL") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onApproveYoutubeJob(job.id) },
                                modifier = Modifier.testTag("webop_approve_yt_${job.id}")
                            ) {
                                Text("Approve & Queue Upload")
                            }
                            OutlinedButton(
                                onClick = { onRejectYoutubeJob(job.id) },
                                modifier = Modifier.testTag("webop_reject_yt_${job.id}")
                            ) {
                                Text("Reject")
                            }
                        }
                    }
                }
            }
        }

        // Optional Accessibility Service Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Accessibility Tree & Gesture Assist", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "System Enabled: $accessibilitySystemEnabled • Consent Granted: $accessibilityConsent (Off by default)",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onRequestEnableAccessibility) {
                            Text("Review Disclosure & Enable")
                        }
                        if (accessibilityConsent) {
                            OutlinedButton(onClick = onDisableAccessibilityConsent) {
                                Text("Revoke Consent")
                            }
                        }
                    }
                }
            }
        }

        // Encrypted Credential Vault
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Encrypted Session Vault (Zero Plaintext)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = domainInput,
                        onValueChange = { domainInput = it },
                        label = { Text("Website Domain (e.g. huggingface.co)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = userInput,
                        onValueChange = { userInput = it },
                        label = { Text("Username / Email") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = secretInput,
                        onValueChange = { secretInput = it },
                        label = { Text("Password / Session Token") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = allowAutoUse, onCheckedChange = { allowAutoUse = it })
                        Text("Allow Web Browser Agent to fill this authorized login", style = MaterialTheme.typography.bodySmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                if (domainInput.isNotBlank() && secretInput.isNotBlank()) {
                                    onSaveCredential(domainInput, userInput, secretInput, allowAutoUse)
                                    domainInput = ""
                                    userInput = ""
                                    secretInput = ""
                                }
                            }
                        ) {
                            Text("Save Encrypted")
                        }
                        OutlinedButton(onClick = onClearCookies) {
                            Text("Clear Web Cookies")
                        }
                    }

                    savedCredentials.forEach { cred ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "• ${cred.domain} (${cred.username}) • ${SecurePrefs.maskKey(cred.secretValue)}",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { onDeleteCredential(cred.domain) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete saved credential")
                            }
                        }
                    }
                }
            }
        }

        // Security & Browser Action Audit Log
        item {
            Text("Firewall & Action Audit Log (${auditLogs.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        }
        items(auditLogs.take(40), key = { it.id }) { log ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text(
                        "${log.actionType} [${log.policyDecision}] — ${log.domain.ifBlank { "browser" }}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(log.detail, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
