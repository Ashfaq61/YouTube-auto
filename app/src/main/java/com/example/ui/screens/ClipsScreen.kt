package com.example.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.ClipEntity
import com.example.data.local.ClipJobEntity
import com.example.ui.viewmodel.ClipsViewModel
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClipsScreen(
    viewModel: ClipsViewModel,
    onOpenSettings: () -> Unit = {}
) {
    val context = LocalContext.current
    val channels by viewModel.channels.collectAsStateWithLifecycle()
    val selectedChannelId by viewModel.selectedChannelId.collectAsStateWithLifecycle()
    val clipJobs by viewModel.clipJobs.collectAsStateWithLifecycle()
    val clips by viewModel.clips.collectAsStateWithLifecycle()
    val ownedVideos by viewModel.ownedRenderedVideos.collectAsStateWithLifecycle()
    val isWorking by viewModel.isWorking.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val pickedTitle by viewModel.pickedLocalTitle.collectAsStateWithLifecycle()
    val pickedPath by viewModel.pickedLocalPath.collectAsStateWithLifecycle()

    val blockedReason = viewModel.getBlockedReasonOrNull()

    var sourceTitleInput by remember(pickedTitle) { mutableStateOf(pickedTitle) }
    var clipLengthPreset by remember { mutableStateOf("short") }
    var instructionsInput by remember { mutableStateOf("Urdu comedy cartoon highlight, strong 2-second hook") }
    var rightsConfirmed by remember { mutableStateOf(false) }

    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.importOwnedVideoFromPicker(uri)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Clips Engine — SupoClip REST (Part C)") }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Channel Selector
            item {
                if (channels.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        channels.forEach { ch ->
                            FilterChip(
                                selected = ch.id == selectedChannelId,
                                onClick = { viewModel.selectChannel(ch.id) },
                                label = { Text(ch.name) }
                            )
                        }
                    }
                } else {
                    Text(
                        "کوئی چینل موجود نہیں — Channels اسکرین میں اپنا چینل شامل کریں۔",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            // BLOCKED Banner if Server URL or Key missing
            if (blockedReason != null) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("supoclip_blocked_banner")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Block, contentDescription = "Blocked", tint = MaterialTheme.colorScheme.error)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("SupoClip BLOCKED", style = MaterialTheme.typography.titleMedium)
                            }
                            Text(blockedReason, style = MaterialTheme.typography.bodySmall)
                            Text(
                                "نوٹ: SupoClip ایک self-hosted REST سرور ہے۔ AssemblyAI/LLM کلیدیں سرور پر رہتی ہیں؛ صرف ذاتی چینلز کے لیے استعمال کریں (Noncommercial / Own Channels Only)۔",
                                style = MaterialTheme.typography.labelSmall
                            )
                            Button(
                                onClick = onOpenSettings,
                                modifier = Modifier.testTag("open_settings_for_supoclip_button")
                            ) {
                                Text("Settings میں Server URL و Key شامل کریں")
                            }
                        }
                    }
                }
            }

            if (!statusMessage.isNullOrBlank()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            statusMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            // Create New Clip Task Card
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("نیا Clip Task بنائیں (صرف اپنی ملکیتی ویڈیو)", style = MaterialTheme.typography.titleMedium)

                        if (ownedVideos.isNotEmpty()) {
                            Text("Toon Pilot کی رینڈر شدہ ویڈیوز میں سے منتخب کریں:", style = MaterialTheme.typography.labelMedium)
                            ownedVideos.take(5).forEach { q ->
                                val isSel = pickedPath == q.outputFilePath
                                OutlinedButton(
                                    onClick = { viewModel.selectOwnedQueueVideo(q) },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(
                                        if (isSel) Icons.Default.CheckCircle else Icons.Default.Movie,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("${q.title} (${q.videoType})", modifier = Modifier.weight(1f))
                                }
                            }
                        } else {
                            Text(
                                "No data: ابھی کوئی مقامی رینڈر شدہ Toon Pilot ویڈیو نہیں ملی۔",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        FilledTonalButton(
                            onClick = {
                                videoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pick_owned_video_button")
                        ) {
                            Icon(Icons.Default.VideoFile, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("ڈیوائس سے اپنی MP4 ویڈیو منتخب کریں")
                        }

                        if (pickedPath.isNotBlank()) {
                            Text(
                                "منتخب فائل: ${File(pickedPath).name}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        OutlinedTextField(
                            value = sourceTitleInput,
                            onValueChange = { sourceTitleInput = it },
                            label = { Text("ویڈیو کا عنوان") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("auto", "short", "medium").forEach { preset ->
                                FilterChip(
                                    selected = clipLengthPreset == preset,
                                    onClick = { clipLengthPreset = preset },
                                    label = { Text(preset.uppercase()) }
                                )
                            }
                        }

                        OutlinedTextField(
                            value = instructionsInput,
                            onValueChange = { instructionsInput = it },
                            label = { Text("Instructions (اختیاری)") },
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Checkbox(
                                checked = rightsConfirmed,
                                onCheckedChange = { rightsConfirmed = it },
                                modifier = Modifier.testTag("rights_confirmed_checkbox")
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                "میں تصدیق کرتا/کرتی ہوں کہ اس ویڈیو کے مکمل حقوق میرے پاس ہیں (I own/have rights to this video)",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }

                        Button(
                            onClick = {
                                val chId = selectedChannelId.takeIf { it > 0L } ?: (channels.firstOrNull()?.id ?: 1L)
                                viewModel.createAndStartClipTask(
                                    channelId = chId,
                                    sourceTitle = sourceTitleInput,
                                    sourceFilePath = pickedPath,
                                    rightsConfirmed = rightsConfirmed,
                                    clipLengthPreset = clipLengthPreset,
                                    instructions = instructionsInput
                                )
                            },
                            enabled = !isWorking && pickedPath.isNotBlank() && rightsConfirmed && blockedReason == null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("create_clip_task_button")
                        ) {
                            if (isWorking) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text("SupoClip پر کلپس بنائیں")
                        }
                    }
                }
            }

            // Clip Jobs Section
            item {
                Text("Clip Jobs (Checkpoints & Resume)", style = MaterialTheme.typography.titleMedium)
            }
            if (clipJobs.isEmpty()) {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "No data: ابھی کوئی Clip Job موجود نہیں۔",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            } else {
                items(clipJobs, key = { it.id }) { job ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(job.sourceTitle, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                Badge { Text(job.state) }
                            }
                            Text(
                                "Checkpoint: ${job.checkpointStep} | Retries: ${job.retryCount}/${job.maxRetries} | Rights: ${if (job.rightsConfirmed) "Confirmed" else "Missing"}",
                                style = MaterialTheme.typography.labelSmall
                            )
                            if (job.progressPercent > 0 || job.progressStage.isNotBlank()) {
                                LinearProgressIndicator(
                                    progress = { (job.progressPercent / 100f).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    "${job.progressPercent}% — ${job.progressStage}",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            if (job.lastError.isNotBlank()) {
                                Text(
                                    job.lastError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            if (job.state != ClipJobEntity.STATE_CLIPS_READY || job.checkpointStep != ClipJobEntity.CHECKPOINT_COMPLETED) {
                                OutlinedButton(
                                    onClick = { viewModel.runJobNow(job.id) },
                                    enabled = !isWorking && blockedReason == null
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Poll / Resume Task")
                                }
                            }
                        }
                    }
                }
            }

            // Generated Clips List
            item {
                Text("تیار کلپس (Virality Score & Part A Upload)", style = MaterialTheme.typography.titleMedium)
            }
            if (clips.isEmpty()) {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "No data: ابھی کوئی کلپ تیار نہیں ہوا۔",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            } else {
                items(clips, key = { it.id }) { clip ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(clip.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                Badge(
                                    containerColor = if (clip.viralityScore >= 75) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    }
                                ) {
                                    Text("Score: ${clip.viralityScore}/100")
                                }
                            }
                            if (clip.viralityReason.isNotBlank()) {
                                Text("وجہ (Reason): ${clip.viralityReason}", style = MaterialTheme.typography.bodySmall)
                            }
                            Text(
                                "Duration: ${"%.1f".format(clip.durationSeconds)}s | Download: ${clip.downloadState} | Publish: ${clip.publishState}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (clip.youtubeVideoId.isNotBlank()) {
                                Text(
                                    "YouTube: https://youtu.be/${clip.youtubeVideoId}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (clip.lastError.isNotBlank()) {
                                Text(
                                    clip.lastError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (clip.downloadState != ClipEntity.DOWNLOAD_DOWNLOADED) {
                                    FilledTonalButton(
                                        onClick = { viewModel.downloadClip(clip.id) },
                                        enabled = !isWorking && blockedReason == null,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Download")
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = { playClipExternally(context, File(clip.localFilePath)) },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Play")
                                    }

                                    when (clip.publishState) {
                                        ClipEntity.PUBLISH_NOT_QUEUED -> {
                                            Button(
                                                onClick = { viewModel.sendClipToApprovalQueue(clip.id) },
                                                modifier = Modifier.weight(1.4f)
                                            ) {
                                                Text("Queue for Approval")
                                            }
                                        }
                                        ClipEntity.PUBLISH_PENDING_APPROVAL,
                                        ClipEntity.PUBLISH_FAILED_RETRY_QUEUED,
                                        ClipEntity.PUBLISH_APPROVED -> {
                                            Button(
                                                onClick = { viewModel.approveAndUploadClip(clip.id) },
                                                enabled = !isWorking,
                                                modifier = Modifier.weight(1.4f)
                                            ) {
                                                Text("Approve & Upload (YouTube)")
                                            }
                                        }
                                        ClipEntity.PUBLISH_LIVE -> {
                                            OutlinedButton(
                                                onClick = {},
                                                enabled = false,
                                                modifier = Modifier.weight(1.4f)
                                            ) {
                                                Text("LIVE ✓")
                                            }
                                        }
                                        else -> {
                                            OutlinedButton(
                                                onClick = { viewModel.approveAndUploadClip(clip.id) },
                                                enabled = !isWorking,
                                                modifier = Modifier.weight(1.4f)
                                            ) {
                                                Text("Retry Upload")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun playClipExternally(context: android.content.Context, file: File) {
    try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "video/mp4")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "کلپ چلائیں"))
    } catch (e: Exception) {
        Toast.makeText(context, "پلے ناکام: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
    }
}
