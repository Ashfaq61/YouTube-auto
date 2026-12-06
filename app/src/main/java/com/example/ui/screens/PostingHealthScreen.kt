package com.example.ui.screens

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.QueueEntity
import com.example.data.secure.SecurePrefs
import com.example.domain.auth.ChannelAuthInfo
import com.example.domain.auth.ChannelAuthResult
import com.example.domain.auth.TokenHealthState
import com.example.ui.viewmodel.PostingHealthViewModel
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun Context.findActivity(): Activity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PostingHealthScreen(
    viewModel: PostingHealthViewModel,
    onBack: () -> Unit,
    onOpenPipelineJob: (Long) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by viewModel.healthState.collectAsState()
    val statusMessage by viewModel.statusMessage.collectAsState()

    var pendingAuthChannelId by remember { mutableLongStateOf(-1L) }

    val resolutionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val targetId = pendingAuthChannelId
        if (targetId > 0L) {
            scope.launch {
                when (val r = viewModel.channelAuthManager.handleResolutionResult(result.data, targetId)) {
                    is ChannelAuthResult.Success -> {
                        Toast.makeText(context, r.messageUrdu, Toast.LENGTH_SHORT).show()
                        viewModel.refresh()
                    }
                    is ChannelAuthResult.Failure -> {
                        Toast.makeText(context, r.errorUrdu, Toast.LENGTH_LONG).show()
                        viewModel.refresh()
                    }
                    is ChannelAuthResult.ResolutionRequired -> {}
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Posting Health (پوسٹنگ مانیٹر)") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("posting_health_back_button")) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.refresh() }, modifier = Modifier.testTag("posting_health_refresh_button")) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Status Toast/Banner
            if (!statusMessage.isNullOrBlank()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                        modifier = Modifier.fillMaxWidth().testTag("posting_health_status_card")
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                statusMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { viewModel.clearStatusMessage() }) {
                                Icon(Icons.Default.Close, contentDescription = "Dismiss", modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }

            // Quota Meter Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().testTag("quota_meter_card"),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Default.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Text("YouTube Data API Quota (کوٹہ)", style = MaterialTheme.typography.titleMedium)
                            }
                            Text(
                                "${state.quota.usedUnits} / ${state.quota.totalLimit} units",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }

                        val progress = (state.quota.usedUnits.toFloat() / state.quota.totalLimit.toFloat()).coerceIn(0f, 1f)
                        LinearProgressIndicator(
                            progress = progress,
                            modifier = Modifier.fillMaxWidth().height(8.dp),
                            color = if (progress > 0.85f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "باقی ماندہ گنجائش: ~${state.quota.possibleUploadsRemaining} ویڈیوز (${state.quota.remainingUnits} یونٹس)",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                "لاگت: 1600 یونٹ فی اپلوڈ",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Text(
                            state.quota.resetTimeUrdu,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }
            }

            // Approval Queue Settings & Guard
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().testTag("approval_guard_card"),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("پوسٹنگ منظوری (Publishing Guard)", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "خودکار پوسٹنگ یا دستی منظوری کا انتخاب کریں",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = state.autoPostApprovedTemplates,
                                onCheckedChange = { viewModel.setAutoPostApprovedTemplates(it) },
                                modifier = Modifier.testTag("auto_post_switch")
                            )
                        }

                        Text(
                            if (state.autoPostApprovedTemplates) {
                                "✅ خودکار پوسٹنگ آن ہے: ویڈیوز رینڈر ہونے کے بعد خودکار اپلوڈ ہو جائیں گی۔"
                            } else {
                                "🛡️ محفوظ موڈ آن ہے (Default): ویڈیوز رینڈر ہونے کے بعد نیچے 'منظوری کی قطار' میں رکیں گی جب تک آپ خود 'منظور کریں' نہ دبائیں۔"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (state.autoPostApprovedTemplates) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Approval Queue Section
            item {
                Text(
                    "منظوری کی قطار (Approval Queue): ${state.approvalQueue.size} ویڈیوز",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            if (state.approvalQueue.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth().testTag("approval_queue_empty_card"),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp).fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                "کوئی ویڈیو منظوری کی منتظر نہیں ہے (No pending approvals)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(state.approvalQueue) { job ->
                    ApprovalJobCard(
                        job = job,
                        onApprove = { viewModel.approveJob(job.id) },
                        onReject = { viewModel.rejectJob(job.id) },
                        onFallbackPost = {
                            handleFallbackPosting(context, job) {
                                viewModel.markFallbackPosted(job.id)
                            }
                        },
                        onOpenJob = { onOpenPipelineJob(job.id) }
                    )
                }
            }

            // Channel Token Status Section
            item {
                Text(
                    "منسلک چینلز اور Google OAuth ٹوکنز",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            if (state.channels.isEmpty()) {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "کوئی چینل شامل نہیں ہے — برائے مہربانی Channels اسکرین سے چینل شامل کریں۔",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(state.channels) { chInfo ->
                    Card(
                        modifier = Modifier.fillMaxWidth().testTag("posting_channel_${chInfo.channelId}"),
                        colors = CardDefaults.cardColors(
                            containerColor = if (chInfo.state == TokenHealthState.NEEDS_RELOGIN) {
                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f)
                            } else {
                                MaterialTheme.colorScheme.surface
                            }
                        )
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(chInfo.channelName, style = MaterialTheme.typography.titleMedium)
                                Badge(
                                    containerColor = when (chInfo.state) {
                                        TokenHealthState.ACTIVE -> MaterialTheme.colorScheme.primary
                                        TokenHealthState.NEEDS_RELOGIN -> MaterialTheme.colorScheme.error
                                        TokenHealthState.EXPIRED -> MaterialTheme.colorScheme.tertiary
                                        TokenHealthState.UNCONFIGURED -> MaterialTheme.colorScheme.outline
                                    }
                                ) {
                                    Text(chInfo.state.labelUrdu)
                                }
                            }

                            Text(
                                if (chInfo.accountEmail.isNotBlank()) "Google اکاؤنٹ: ${chInfo.accountEmail}" else "Google اکاؤنٹ منسلک نہیں ہے",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                chInfo.detailUrdu,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (chInfo.state == TokenHealthState.NEEDS_RELOGIN) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                when (chInfo.state) {
                                    TokenHealthState.UNCONFIGURED -> {
                                        Button(
                                            onClick = {
                                                val activity = context.findActivity()
                                                if (activity != null) {
                                                    pendingAuthChannelId = chInfo.channelId
                                                    scope.launch {
                                                        when (val r = viewModel.channelAuthManager.startSignInFlow(activity, chInfo.channelId)) {
                                                            is ChannelAuthResult.Success -> {
                                                                Toast.makeText(context, r.messageUrdu, Toast.LENGTH_SHORT).show()
                                                                viewModel.refresh()
                                                            }
                                                            is ChannelAuthResult.ResolutionRequired -> {
                                                                resolutionLauncher.launch(r.intentSenderRequest)
                                                            }
                                                            is ChannelAuthResult.Failure -> {
                                                                Toast.makeText(context, r.errorUrdu, Toast.LENGTH_LONG).show()
                                                                viewModel.refresh()
                                                            }
                                                        }
                                                    }
                                                }
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Default.Login, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Sign in with Google")
                                        }
                                    }
                                    TokenHealthState.NEEDS_RELOGIN, TokenHealthState.EXPIRED -> {
                                        Button(
                                            onClick = {
                                                val activity = context.findActivity()
                                                if (activity != null) {
                                                    pendingAuthChannelId = chInfo.channelId
                                                    scope.launch {
                                                        when (val r = viewModel.channelAuthManager.startSignInFlow(activity, chInfo.channelId)) {
                                                            is ChannelAuthResult.Success -> {
                                                                Toast.makeText(context, r.messageUrdu, Toast.LENGTH_SHORT).show()
                                                                viewModel.refresh()
                                                            }
                                                            is ChannelAuthResult.ResolutionRequired -> {
                                                                resolutionLauncher.launch(r.intentSenderRequest)
                                                            }
                                                            is ChannelAuthResult.Failure -> {
                                                                Toast.makeText(context, r.errorUrdu, Toast.LENGTH_LONG).show()
                                                                viewModel.refresh()
                                                            }
                                                        }
                                                    }
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Re-login کریں")
                                        }
                                    }
                                    TokenHealthState.ACTIVE -> {
                                        OutlinedButton(
                                            onClick = {
                                                val activity = context.findActivity()
                                                if (activity != null) {
                                                    pendingAuthChannelId = chInfo.channelId
                                                    scope.launch {
                                                        val r = viewModel.channelAuthManager.startSignInFlow(activity, chInfo.channelId)
                                                        if (r is ChannelAuthResult.ResolutionRequired) {
                                                            resolutionLauncher.launch(r.intentSenderRequest)
                                                        } else {
                                                            Toast.makeText(context, "OAuth ٹوکن درست اور فعال ہے۔", Toast.LENGTH_SHORT).show()
                                                        }
                                                    }
                                                }
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("تصدیق شدہ (Active)")
                                        }
                                    }
                                }

                                if (chInfo.state != TokenHealthState.UNCONFIGURED) {
                                    OutlinedButton(
                                        onClick = {
                                            viewModel.securePrefs.clearChannelOAuthToken(chInfo.channelId)
                                            viewModel.refresh()
                                            Toast.makeText(context, "${chInfo.channelName} کا سیشن لاگ آؤٹ ہو گیا", Toast.LENGTH_SHORT).show()
                                        }
                                    ) {
                                        Text("لاگ آؤٹ", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Last Successful Upload Card
            item {
                Text("آخری کامیاب اپلوڈ (Last Successful Upload)", style = MaterialTheme.typography.titleMedium)
            }
            item {
                val lastSuccess = state.lastSuccessfulUpload
                Card(
                    modifier = Modifier.fillMaxWidth().testTag("last_success_card"),
                    colors = CardDefaults.cardColors(
                        containerColor = if (lastSuccess != null) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f) else MaterialTheme.colorScheme.surface
                    )
                ) {
                    if (lastSuccess == null) {
                        Text(
                            "ابھی تک کوئی ویڈیو لائیو پوسٹ نہیں ہوئی (No live uploads recorded)",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(16.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(lastSuccess.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                Badge(containerColor = MaterialTheme.colorScheme.primary) {
                                    Text("LIVE")
                                }
                            }
                            Text("YouTube Video ID: ${lastSuccess.videoId}", style = MaterialTheme.typography.bodySmall)
                            Text("Privacy: ${lastSuccess.privacyStatus.ifBlank { "unlisted" }}", style = MaterialTheme.typography.bodySmall)
                            val timeStr = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(lastSuccess.updatedAt))
                            Text("وقت: $timeStr", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                            if (lastSuccess.videoId.isNotBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://youtu.be/${lastSuccess.videoId}"))
                                        context.startActivity(intent)
                                    }
                                ) {
                                    Icon(Icons.Default.PlayCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("یوٹیوب پر دیکھیں")
                                }
                            }
                        }
                    }
                }
            }

            // Last Failed / Locked Upload Card
            item {
                Text("آخری اپلوڈ خرابی یا لاک (Last Upload Error)", style = MaterialTheme.typography.titleMedium)
            }
            item {
                val lastFailed = state.lastFailedUpload
                Card(
                    modifier = Modifier.fillMaxWidth().testTag("last_failed_card"),
                    colors = CardDefaults.cardColors(
                        containerColor = if (lastFailed != null) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f) else MaterialTheme.colorScheme.surface
                    )
                ) {
                    if (lastFailed == null) {
                        Text(
                            "کوئی اپلوڈ خرابی درج نہیں ہے (No errors recorded)",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(16.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(lastFailed.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                Badge(
                                    containerColor = if (lastFailed.status == "LOCKED_PRIVATE") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.error
                                ) {
                                    Text(lastFailed.status)
                                }
                            }

                            if (lastFailed.status == "LOCKED_PRIVATE" || lastFailed.errorMessage.contains("Private پر لاک", ignoreCase = true)) {
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        "🚨 یوٹیوب نے ویڈیو کو خودکار Private پر لاک کر دیا ہے (API Project Compliance / Audit درکار ہے)۔ ویڈیو کو کامیابی تصور نہیں کیا گیا۔ فال بیک موڈ کے ذریعے پوسٹ کریں۔",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onError,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            } else {
                                Text(
                                    lastFailed.errorMessage.ifBlank { "نامعلوم خرابی" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }

                            if (lastFailed.actualImageModelId.isNotBlank() || lastFailed.renderModeUsed.isNotBlank()) {
                                Text(
                                    "Engine: ${lastFailed.renderModeUsed} • Status: ${lastFailed.inferenceStatus.ifBlank { lastFailed.status }} • Provider: ${lastFailed.providerName.ifBlank { "NONE" }}",
                                    style = MaterialTheme.typography.labelSmall
                                )
                                if (lastFailed.actualImageModelId.isNotBlank() || lastFailed.actualVideoModelId.isNotBlank()) {
                                    Text(
                                        "Models: ${lastFailed.actualImageModelId} / ${lastFailed.actualVideoModelId}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        handleFallbackPosting(context, lastFailed) {
                                            viewModel.markFallbackPosted(lastFailed.id)
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("فال بیک: YouTube Studio")
                                }

                                OutlinedButton(onClick = { onOpenPipelineJob(lastFailed.id) }) {
                                    Text("پائپ لائن میں دیکھیں")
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
private fun ApprovalJobCard(
    job: QueueEntity,
    onApprove: () -> Unit,
    onReject: () -> Unit,
    onFallbackPost: () -> Unit,
    onOpenJob: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth().testTag("approval_job_${job.id}"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(job.title, style = MaterialTheme.typography.titleMedium)
                    Text("نوعیت: ${job.videoType} • اسٹیٹس: ${job.status}", style = MaterialTheme.typography.bodySmall)
                }
                Badge(containerColor = MaterialTheme.colorScheme.secondary) {
                    Text(job.status)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Badge(
                    containerColor = when (job.renderModeUsed) {
                        "FREE_AI_VIDEO", "FREE_AI_KEYFRAME", "AI_ILLUSTRATED" -> MaterialTheme.colorScheme.primary
                        "FREE_AI_FAILED" -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.tertiary
                    },
                    modifier = Modifier.testTag("approval_mode_badge_${job.id}")
                ) {
                    Text("Mode used: ${job.renderModeUsed.ifBlank { "AI_ILLUSTRATED" }}")
                }
            }
            if (job.actualImageModelId.isNotBlank() || job.actualVideoModelId.isNotBlank() || job.providerName.isNotBlank()) {
                val tsText = if (job.generationTimestampMs > 0L) {
                    SimpleDateFormat("dd MMM HH:mm:ss", Locale.getDefault()).format(Date(job.generationTimestampMs))
                } else {
                    "N/A"
                }
                Text(
                    "Job #${job.id} • Status=${job.inferenceStatus.ifBlank { job.status }} • Provider=${job.providerName} (${job.gpuExecutionProvider})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    "Models: ${job.actualImageModelId} + ${job.actualVideoModelId} • Time: $tsText",
                    style = MaterialTheme.typography.labelSmall
                )
                if (job.imageOutputFilenames.isNotBlank()) {
                    Text("Images: ${job.imageOutputFilenames}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (job.videoOutputFilenames.isNotBlank()) {
                    Text("Videos: ${job.videoOutputFilenames}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (job.fallbackReason.isNotBlank()) {
                Text(
                    "Detail / Failure reason: ${job.fallbackReason}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("approval_fallback_reason_${job.id}")
                )
            }

            if (job.outputFilePath.isNotBlank()) {
                val f = File(job.outputFilePath)
                val sizeMb = if (f.exists()) f.length() / (1024 * 1024) else 0
                Text("لوکل MP4 فائل: ${f.name} (${sizeMb} MB)", style = MaterialTheme.typography.labelSmall)
            }

            Text(
                job.script.take(150) + if (job.script.length > 150) "..." else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Divider(modifier = Modifier.padding(vertical = 4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onApprove,
                    modifier = Modifier.weight(1f).testTag("approve_button_${job.id}")
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("منظور کریں")
                }

                OutlinedButton(
                    onClick = onFallbackPost,
                    modifier = Modifier.weight(1f).testTag("fallback_post_button_${job.id}")
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("فال بیک موڈ")
                }

                IconButton(
                    onClick = onReject,
                    modifier = Modifier.testTag("reject_button_${job.id}")
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Reject", tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

private fun handleFallbackPosting(
    context: Context,
    job: QueueEntity,
    onMarkFallback: () -> Unit
) {
    try {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText(
            "YouTube Video Info",
            "عنوان: ${job.title}\n\nتفصیل:\n${job.script}\n\n#ToonPilot #UrduCartoon"
        )
        clipboard.setPrimaryClip(clip)
        Toast.makeText(context, "ویڈیو کی تفصیل کلپ بورڈ پر کاپی ہو گئی!", Toast.LENGTH_SHORT).show()

        val videoFile = File(job.outputFilePath)
        if (videoFile.exists() && videoFile.length() > 0) {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "video/*"
                putExtra(Intent.EXTRA_TITLE, job.title)
                putExtra(Intent.EXTRA_TEXT, "${job.title}\n\n${job.script}")
                putExtra(Intent.EXTRA_SUBJECT, job.title)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(Intent.createChooser(sendIntent, "YouTube Studio یا YouTube کے ذریعے پوسٹ کریں (فال بیک موڈ)"))
        } else {
            // Open YouTube Studio in browser or app
            val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://studio.youtube.com/")).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(browserIntent)
        }

        onMarkFallback()
    } catch (e: Exception) {
        Toast.makeText(context, "فال بیک شروع کرنے میں خرابی: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
    }
}
