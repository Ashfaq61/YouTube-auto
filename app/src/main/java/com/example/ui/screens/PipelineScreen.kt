package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.data.local.PipelineStepEntity
import com.example.data.local.QueueEntity
import com.example.domain.diagnostics.PreflightEngine
import com.example.domain.pipeline.PipelineSteps
import com.example.ui.viewmodel.PipelineViewModel
import kotlinx.coroutines.launch
import java.io.File
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PipelineScreen(
    viewModel: PipelineViewModel,
    initialFilter: String = "ALL",
    onOpenTruthTable: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val allJobs by viewModel.allJobs.collectAsState()
    val channels by viewModel.channels.collectAsState()
    val selectedJobId by viewModel.selectedJobId.collectAsState()
    val selectedFilter by viewModel.selectedFilter.collectAsState()
    val busyJobId by viewModel.busyJobId.collectAsState()
    val liveBanner by viewModel.liveStepBanner.collectAsState()

    LaunchedEffect(initialFilter) {
        if (initialFilter.isNotBlank()) {
            viewModel.setFilter(initialFilter)
        }
    }

    val selectedJob = remember(allJobs, selectedJobId) {
        allJobs.firstOrNull { it.id == selectedJobId }
    }

    if (selectedJob != null) {
        BackHandler {
            viewModel.selectJob(null)
        }
        val jobSteps by viewModel.stepsForJobFlow(selectedJob.id).collectAsState(initial = emptyList())
        PipelineJobDetailScreen(
            job = selectedJob,
            steps = jobSteps,
            isBusy = busyJobId == selectedJob.id,
            liveBanner = liveBanner,
            redact = { viewModel.redact(it) },
            onBack = { viewModel.selectJob(null) },
            onRetryFromStep = { stepName, bypassDryRun ->
                viewModel.runOrRetryFromStep(selectedJob.id, stepName, bypassDryRun)
            },
            onCopyDiagnostics = {
                scope.launch {
                    val text = viewModel.buildDiagnosticsText(selectedJob)
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("Toon Pilot Diagnostics", text))
                    Toast.makeText(context, "Diagnostics کاپی ہو گئیں (keys redacted)", Toast.LENGTH_SHORT).show()
                }
            }
        )
        return
    }

    var showNewShortDialog by remember { mutableStateOf(false) }
    var draftTitle by remember { mutableStateOf("نیکی کا صلہ - کارٹون شارٹ") }
    var draftScript by remember { mutableStateOf("ایک پیاری چڑیا نے سب دوستوں کو سچائی اور محبت سے رہنے کا سبق دیا۔") }
    var bypassDryRun by remember { mutableStateOf(false) }

    val filteredJobs = remember(allJobs, selectedFilter) {
        val todayStart = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        when (selectedFilter) {
            "ALL" -> allJobs
            "TODAY" -> allJobs.filter {
                val ts = it.updatedAt.takeIf { u -> u > 0L } ?: it.scheduledTime
                ts >= todayStart
            }
            else -> allJobs.filter { PreflightEngine.normalizeStatus(it.status) == selectedFilter }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Pipeline Tracker (پائپ لائن)") },
                actions = {
                    IconButton(
                        onClick = onOpenTruthTable,
                        modifier = Modifier.testTag("open_truth_table_button")
                    ) {
                        Icon(Icons.Default.VerifiedUser, contentDescription = "Feature Truth Table")
                    }
                    FilledTonalButton(
                        onClick = { showNewShortDialog = true },
                        enabled = busyJobId == null,
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("15s Short")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val filters = listOf("ALL", "TODAY", "PLANNED", "RENDERING", "UPLOADING", "LIVE", "FAILED")
                items(filters) { f ->
                    FilterChip(
                        selected = selectedFilter == f,
                        onClick = { viewModel.setFilter(f) },
                        label = { Text(f) }
                    )
                }
            }

            if (liveBanner.isNotBlank()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(liveBanner, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            if (filteredJobs.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.MovieFilter, contentDescription = null, modifier = Modifier.size(44.dp))
                        Text("اس فلٹر ($selectedFilter) میں کوئی جاب موجود نہیں۔", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "اوپر '15s Short' بٹن یا Pre-flight اسکرین سے نیا ویڈیو جاب چلائیں۔",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(filteredJobs, key = { it.id }) { job ->
                        val normalized = PreflightEngine.normalizeStatus(job.status)
                        val ts = job.updatedAt.takeIf { it > 0L } ?: job.scheduledTime
                        val hasFile = job.outputFilePath.isNotBlank() && File(job.outputFilePath).exists()

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.selectJob(job.id) }
                                .testTag("pipeline_job_card_${job.id}")
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "#${job.id} • ${job.title}",
                                        style = MaterialTheme.typography.titleSmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Badge(
                                        containerColor = when (normalized) {
                                            "LIVE" -> MaterialTheme.colorScheme.primary
                                            "FAILED" -> MaterialTheme.colorScheme.error
                                            "RENDERING", "UPLOADING" -> MaterialTheme.colorScheme.tertiary
                                            else -> MaterialTheme.colorScheme.secondaryContainer
                                        }
                                    ) {
                                        Text(normalized)
                                    }
                                }

                                Text(
                                    "${job.videoType} • Channel ${job.channelId} • ${PreflightEngine.formatTime(ts)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                if (job.uploadBytesTotal > 0L) {
                                    val pct = ((job.uploadBytesSent * 100L) / job.uploadBytesTotal).toInt().coerceIn(0, 100)
                                    Text(
                                        "Upload: $pct% (${job.uploadBytesSent / 1024}/${job.uploadBytesTotal / 1024} KB)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (hasFile) {
                                        Text("MP4 Ready", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                    }
                                    if (job.videoId.isNotBlank()) {
                                        Text(
                                            "YT: ${job.videoId} (${job.privacyStatus.ifBlank { job.requestedPrivacy }})",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }

                                if (job.errorMessage.isNotBlank()) {
                                    Text(
                                        viewModel.redact(job.errorMessage),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (normalized == "FAILED") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewShortDialog) {
        val targetChannelId = channels.firstOrNull { it.id == viewModel.securePrefs.activeChannelId }?.id
            ?: channels.firstOrNull()?.id ?: 0L
        AlertDialog(
            onDismissRequest = { showNewShortDialog = false },
            title = { Text("نیا 15 سیکنڈ Short چلائیں") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = draftTitle,
                        onValueChange = { draftTitle = it },
                        label = { Text("عنوان (Title)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = draftScript,
                        onValueChange = { draftScript = it },
                        label = { Text("اردو اسکرپٹ (Script)") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = bypassDryRun, onCheckedChange = { bypassDryRun = it })
                        Text("Dry-Run بائی پاس کر کے Unlisted اپلوڈ کریں", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    showNewShortDialog = false
                    viewModel.createAndRunShortJob(
                        channelId = targetChannelId,
                        title = draftTitle,
                        script = draftScript,
                        requestedPrivacy = "unlisted",
                        bypassDryRun = bypassDryRun
                    )
                }) {
                    Text("پائپ لائن شروع کریں")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewShortDialog = false }) {
                    Text("منسوخ")
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PipelineJobDetailScreen(
    job: QueueEntity,
    steps: List<PipelineStepEntity>,
    isBusy: Boolean,
    liveBanner: String,
    redact: (String) -> String,
    onBack: () -> Unit,
    onRetryFromStep: (stepName: String?, bypassDryRun: Boolean) -> Unit,
    onCopyDiagnostics: () -> Unit
) {
    val context = LocalContext.current
    val videoFile = remember(job.outputFilePath) {
        if (job.outputFilePath.isNotBlank()) File(job.outputFilePath) else null
    }
    val hasValidFile = videoFile != null && videoFile.exists() && videoFile.length() > 0L
    val contactSheetFile = remember(job.id) {
        File(File(context.filesDir, "renders"), "job_${job.id}_contact_sheet.png")
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Job #${job.id} Timeline") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Pipeline List")
                    }
                },
                actions = {
                    IconButton(
                        onClick = onCopyDiagnostics,
                        modifier = Modifier.testTag("copy_diagnostics_button")
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy diagnostics")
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Private-by-YouTube API audit warning banner
            if (job.requestedPrivacy.equals("public", ignoreCase = true) &&
                job.privacyStatus.equals("private", ignoreCase = true)
            ) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            Text(
                                "YouTube ne private rakha (API audit chahiye) — پبلک پوسٹ کرنے کے لیے Google Cloud YouTube API Compliance Audit درکار ہے۔",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }

            // Job Summary & Actions
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(job.title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Status: ${job.status} • Type: ${job.videoType} • Requested: ${job.requestedPrivacy}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (job.uploadBytesTotal > 0L) {
                            val pct = ((job.uploadBytesSent * 100L) / job.uploadBytesTotal).toInt().coerceIn(0, 100)
                            LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth())
                            Text(
                                "اپلوڈ پیشرفت: $pct% (${job.uploadBytesSent / 1024}/${job.uploadBytesTotal / 1024} KB)",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        if (job.uploadStatus.isNotBlank() || job.privacyStatus.isNotBlank()) {
                            Text(
                                "YouTube: uploadStatus=${job.uploadStatus.ifBlank { "-" }}, privacyStatus=${job.privacyStatus.ifBlank { "-" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (job.rejectionReason.isNotBlank() || job.failureReason.isNotBlank()) {
                            Text(
                                "Rejection/Failure: ${job.rejectionReason} ${job.failureReason}".trim(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        if (job.errorMessage.isNotBlank()) {
                            Text(
                                "ایرر: ${redact(job.errorMessage)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        if (isBusy && liveBanner.isNotBlank()) {
                            Text(liveBanner, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }

                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onCopyDiagnostics,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Copy diagnostics")
                            }
                            Button(
                                onClick = { onRetryFromStep(null, false) },
                                enabled = !isBusy,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("چلائیں / Resume")
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (hasValidFile && videoFile != null) {
                                FilledTonalButton(
                                    onClick = {
                                        try {
                                            val uri = FileProvider.getUriForFile(
                                                context,
                                                "${context.packageName}.fileprovider",
                                                videoFile
                                            )
                                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "video/mp4"
                                                putExtra(Intent.EXTRA_STREAM, uri)
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(Intent.createChooser(shareIntent, "Share MP4"))
                                        } catch (e: Exception) {
                                            Toast.makeText(context, "Share error: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Share file")
                                }
                            }
                            if (job.videoId.isNotBlank()) {
                                FilledTonalButton(
                                    onClick = {
                                        try {
                                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://youtu.be/${job.videoId}"))
                                            context.startActivity(intent)
                                        } catch (e: Exception) {
                                            Toast.makeText(context, "Unable to open YouTube: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Open on YouTube")
                                }
                            }
                        }
                    }
                }
            }

            // Built-in Media3 ExoPlayer Preview
            if (hasValidFile && videoFile != null) {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("ویڈیو پری ویو (Media3 ExoPlayer)", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${videoFile.name} • ${(videoFile.length() / 1024L).coerceAtLeast(1L)} KB",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            RenderedMp4Player(file = videoFile)
                        }
                    }
                }
            }

            // 4x3 PNG Contact Sheet Preview (if Silent Comedy rendered)
            if (contactSheetFile.exists() && contactSheetFile.length() > 0L) {
                item {
                    val sheetBmp = remember(contactSheetFile.absolutePath, contactSheetFile.lastModified()) {
                        BitmapFactory.decodeFile(contactSheetFile.absolutePath)
                    }
                    if (sheetBmp != null) {
                        Card(modifier = Modifier.fillMaxWidth().testTag("pipeline_contact_sheet_card")) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("کانٹیکٹ شیٹ پری ویو (4x3 Contact Sheet PNG)", style = MaterialTheme.typography.titleSmall)
                                Image(
                                    bitmap = sheetBmp.asImageBitmap(),
                                    contentDescription = "Job Contact Sheet Preview",
                                    modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp),
                                    contentScale = ContentScale.Fit
                                )
                            }
                        }
                    }
                }
            }

            // 12 Pipeline Steps Timeline
            item {
                Text("12 مراحل کی ٹائم لائن (Pipeline Steps)", style = MaterialTheme.typography.titleMedium)
            }

            items(steps, key = { it.id }) { step ->
                val badgeColor = when (step.status) {
                    PipelineStepEntity.STATUS_SUCCESS -> MaterialTheme.colorScheme.primary
                    PipelineStepEntity.STATUS_FAILED -> MaterialTheme.colorScheme.error
                    PipelineStepEntity.STATUS_RUNNING -> MaterialTheme.colorScheme.tertiary
                    PipelineStepEntity.STATUS_SKIPPED -> MaterialTheme.colorScheme.secondary
                    else -> MaterialTheme.colorScheme.outline
                }
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                PipelineSteps.urduLabel(step.step),
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f)
                            )
                            Badge(containerColor = badgeColor) {
                                Text(step.status)
                            }
                        }

                        if (step.startedAt > 0L) {
                            Text(
                                "وقت: ${PreflightEngine.formatTime(step.startedAt)} • دورانیہ: ${step.durationMs} ms • Retries: ${step.retryCount}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (step.providerUsed.isNotBlank()) {
                            Text(
                                "پرووائیڈر: ${step.providerUsed}",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        if (step.outputRef.isNotBlank()) {
                            Text(
                                "نتیجہ: ${redact(step.outputRef)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (step.errorMessage.isNotBlank()) {
                            Text(
                                "خرابی: ${redact(step.errorMessage)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(
                                onClick = { onRetryFromStep(step.step, step.step == PipelineSteps.UPLOAD) },
                                enabled = !isBusy
                            ) {
                                Icon(Icons.Default.Replay, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("اس مرحلے سے دوبارہ چلائیں")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RenderedMp4Player(file: File) {
    val context = LocalContext.current
    val exoPlayer = remember(file.absolutePath) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            prepare()
            playWhenReady = false
        }
    }

    DisposableEffect(exoPlayer) {
        onDispose {
            exoPlayer.release()
        }
    }

    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                player = exoPlayer
                useController = true
            }
        },
        update = { view ->
            if (view.player !== exoPlayer) {
                view.player = exoPlayer
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .height(240.dp)
            .testTag("exo_player_view")
    )
}
