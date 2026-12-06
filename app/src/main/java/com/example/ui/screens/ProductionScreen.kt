package com.example.ui.screens

import android.content.Intent
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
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
import androidx.core.content.FileProvider
import com.example.domain.cartoon.CharacterSpriteLibrary
import com.example.ui.viewmodel.ProductionViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProductionScreen(viewModel: ProductionViewModel) {
    val context = LocalContext.current
    val channels by viewModel.channels.collectAsState()
    val characters by viewModel.characters.collectAsState()
    val assetLicenses by viewModel.assetLicenses.collectAsState()
    val selectedKeys by viewModel.selectedCharacterKeys.collectAsState()
    val isSilentMode by viewModel.isSilentComedyMode.collectAsState()
    val silentScript by viewModel.silentGagScript.collectAsState()
    val silentRenderResult by viewModel.silentRenderResult.collectAsState()
    val contactSheetFile by viewModel.contactSheetFile.collectAsState()
    val story by viewModel.storyJson.collectAsState()
    val rawJson by viewModel.rawStoryJsonText.collectAsState()
    val qualityReport by viewModel.qualityReport.collectAsState()
    val renderResult by viewModel.renderResult.collectAsState()
    val isProducing by viewModel.isProducing.collectAsState()
    val progressPct by viewModel.progressPercent.collectAsState()
    val statusMessage by viewModel.statusMessage.collectAsState()
    val hybridPlan by viewModel.hybridPlan.collectAsState()
    val gpuStatuses by viewModel.gpuStatuses.collectAsState()
    val freeAiJobs by viewModel.freeAiJobs.collectAsState()
    val modelCacheEntries by viewModel.modelCacheEntries.collectAsState()
    val lastDispatchSummary by viewModel.lastDispatchSummary.collectAsState()
    val exportedNotebookPath by viewModel.exportedNotebookPath.collectAsState()
    val modeUsedLabel by viewModel.modeUsedLabel.collectAsState()
    val fallbackReasonLabel by viewModel.fallbackReasonLabel.collectAsState()

    var titleInput by remember(isSilentMode) {
        mutableStateOf(if (isSilentMode) "Funny Banana Peel Street Mishap" else "سچائی کی جیت")
    }
    var scriptInput by remember(isSilentMode) {
        mutableStateOf(
            if (isSilentMode) {
                "Silent slapstick street & park mishaps compilation — zero dialogue"
            } else {
                "ایک گاؤں میں ننھا علی اور چچا میاں رہتے تھے۔ علی نے ہمیشہ سچ بولنے کا وعدہ کیا۔ سچائی سے ہر مشکل آسان ہو جاتی ہے۔"
            }
        )
    }
    var videoType by remember { mutableStateOf("Short") }
    var selectedTheme by remember { mutableStateOf("street") }
    var showRawJsonEditor by remember { mutableStateOf(false) }
    var editableJson by remember(rawJson) { mutableStateOf(rawJson) }
    var selectedChannelId by remember(channels) { mutableLongStateOf(channels.firstOrNull()?.id ?: 0L) }

    LaunchedEffect(selectedChannelId) {
        if (selectedChannelId > 0L) {
            viewModel.syncChannelMode(selectedChannelId)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (isSilentMode) "Silent 2D Comedy Studio" else "2D Cartoon Studio (کارٹون اسٹوڈیو)") },
                actions = {
                    IconButton(
                        onClick = { showRawJsonEditor = !showRawJsonEditor },
                        modifier = Modifier.testTag("toggle_story_json_button")
                    ) {
                        Icon(Icons.Default.Code, contentDescription = "Toggle Script JSON")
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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!statusMessage.isNullOrBlank()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                        modifier = Modifier.fillMaxWidth().testTag("production_status_card")
                    ) {
                        Text(
                            statusMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            // 0. Mode Switch Banner (Silent 2D Comedy Default ON vs Legacy Urdu TTS)
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isSilentMode) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        }
                    )
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("اینیمیشن موڈ (Default: Silent 2D Comedy)", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = isSilentMode,
                                onClick = { viewModel.setSilentComedyMode(true, selectedChannelId) },
                                leadingIcon = { Icon(Icons.Default.VolumeOff, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                label = { Text("Silent 2D Comedy (Default)") },
                                modifier = Modifier.testTag("mode_silent_comedy_chip")
                            )
                            FilterChip(
                                selected = !isSilentMode,
                                onClick = { viewModel.setSilentComedyMode(false, selectedChannelId) },
                                leadingIcon = { Icon(Icons.Default.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                label = { Text("Urdu TTS + Subtitles") },
                                modifier = Modifier.testTag("mode_legacy_tts_chip")
                            )
                        }
                        Text(
                            if (isSilentMode) {
                                "Urdu TTS، لِپ سنک اور آن اسکرین سب ٹائٹلز بند ہیں — صرف بصری گیگز، 9 چہرے کے تاثرات، -18 LUFS میوزک + لائسنس یافتہ SFX۔"
                            } else {
                                "کلاسک اردو آواز (TTS + Lip-Sync) اور جلے ہوئے نستعلیق سب ٹائٹلز فعال ہیں۔"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 0B. Zero Paid API / Hybrid Free AI Engine ($0.00 Guard) + Mode Used Card
            item {
                val activeMode = silentRenderResult?.modeUsed ?: hybridPlan?.modeUsed ?: modeUsedLabel
                val activeReason = silentRenderResult?.fallbackReason
                    ?: hybridPlan?.fallbackReason
                    ?: fallbackReasonLabel
                Card(
                    modifier = Modifier.fillMaxWidth().testTag("hybrid_free_ai_card"),
                    colors = CardDefaults.cardColors(
                        containerColor = if (activeMode == "FREE_AI_KEYFRAME") {
                            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        }
                    )
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Hybrid Free AI Engine ($0.00 Guard)", style = MaterialTheme.typography.titleSmall)
                            Badge(
                                containerColor = if (activeMode == "FREE_AI_KEYFRAME") {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.secondary
                                },
                                modifier = Modifier.testTag("mode_used_badge")
                            ) {
                                Text("Mode used: $activeMode")
                            }
                        }

                        if (activeReason.isNotBlank()) {
                            Text(
                                "Fallback reason: $activeReason",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.testTag("fallback_reason_text")
                            )
                        }

                        val imgModel = hybridPlan?.imageModelId ?: "Tongyi-MAI/Z-Image-Turbo"
                        val vidModel = hybridPlan?.videoModelId ?: "Wan-AI/Wan2.2-TI2V-5B"
                        Text(
                            "Image: $imgModel • Video: $vidModel • Spend Cap: $0.00",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        hybridPlan?.let { plan ->
                            Text(
                                "Artist Plan: ${plan.characterSheets.size} Character Sheets (Front/Side/3-4 + 9 expr) • ${plan.backgroundPlates.size} Painterly Plates • ${plan.shotPlans.size} Camera Shots",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }

                        if (gpuStatuses.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(gpuStatuses) { gpu ->
                                    AssistChip(
                                        onClick = {},
                                        label = {
                                            val stateStr = when {
                                                gpu.available -> "READY"
                                                gpu.quotaExhausted -> "QUOTA_429"
                                                else -> "OFFLINE"
                                            }
                                            Text("${gpu.provider.id}: $stateStr")
                                        }
                                    )
                                }
                            }
                        }

                        Text(
                            "Free AI Queue: ${freeAiJobs.size} jobs • Cache: ${modelCacheEntries.size} workflows/notebooks" +
                                (lastDispatchSummary?.let { " • Last: ${it.jobsSucceeded} AI / ${it.jobsFallback} Fallback" } ?: ""),
                            style = MaterialTheme.typography.labelSmall
                        )

                        exportedNotebookPath?.let { path ->
                            Text(
                                "Saved Notebook: $path",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item {
                                OutlinedButton(
                                    onClick = { viewModel.probeFreeGpuProviders() },
                                    modifier = Modifier.testTag("probe_free_gpus_button")
                                ) {
                                    Icon(Icons.Default.Memory, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Probe Free GPUs ($0)")
                                }
                            }
                            item {
                                OutlinedButton(
                                    onClick = { viewModel.exportFreeColabOrComfyNotebook(isKaggle = false) },
                                    modifier = Modifier.testTag("export_colab_notebook_button")
                                ) {
                                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Export Colab .ipynb")
                                }
                            }
                            item {
                                OutlinedButton(
                                    onClick = { viewModel.exportFreeColabOrComfyNotebook(isKaggle = true) },
                                    modifier = Modifier.testTag("export_kaggle_notebook_button")
                                ) {
                                    Text("Export Kaggle .ipynb")
                                }
                            }
                            item {
                                OutlinedButton(
                                    onClick = { viewModel.retryPendingFreeAiJobs(selectedChannelId) },
                                    modifier = Modifier.testTag("retry_free_ai_queue_button")
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Retry Free Queue")
                                }
                            }
                        }
                    }
                }
            }

            // 1. Input & Character Rig Selection
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            if (isSilentMode) "1. سائلنٹ کامیڈی گیگ اسکرپٹ اور کردار" else "1. اردو RTL کہانی اور کردار منتخب کریں",
                            style = MaterialTheme.typography.titleMedium
                        )

                        if (channels.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(channels) { ch ->
                                    FilterChip(
                                        selected = selectedChannelId == ch.id,
                                        onClick = {
                                            selectedChannelId = ch.id
                                            viewModel.syncChannelMode(ch.id)
                                        },
                                        label = { Text(ch.name) }
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = titleInput,
                            onValueChange = { titleInput = it },
                            label = {
                                Text(
                                    if (isSilentMode) "YouTube میٹاڈیٹا عنوان (ویڈیو پر نظر نہیں آئے گا)"
                                    else "کہانی کا عنوان (Urdu Title)"
                                )
                            },
                            modifier = Modifier.fillMaxWidth().testTag("story_title_field")
                        )

                        OutlinedTextField(
                            value = scriptInput,
                            onValueChange = { scriptInput = it },
                            label = {
                                Text(
                                    if (isSilentMode) "گیگ تھیم / پرامپٹ (Visual Slapstick Brief)"
                                    else "اردو اسکرپٹ یا موضوع (Urdu Script / Topic)"
                                )
                            },
                            minLines = 3,
                            modifier = Modifier.fillMaxWidth().testTag("story_script_field")
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = videoType == "Short",
                                onClick = { videoType = "Short" },
                                label = {
                                    Text(if (isSilentMode) "Short (1080x1920 • 4-6 gags)" else "Short (9:16)")
                                }
                            )
                            FilterChip(
                                selected = videoType == "Long",
                                onClick = { videoType = "Long" },
                                label = {
                                    Text(if (isSilentMode) "Long (1920x1080 • 15-25 gags)" else "Long (16:9)")
                                }
                            )
                        }

                        if (isSilentMode) {
                            Text("تھیم اور بیک گراؤنڈ (Desaturated Painterly Palette):", style = MaterialTheme.typography.labelMedium)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(listOf("street", "home", "office", "park")) { th ->
                                    FilterChip(
                                        selected = selectedTheme == th,
                                        onClick = { selectedTheme = th },
                                        label = { Text(th.replaceFirstChar { it.uppercase() }) }
                                    )
                                }
                            }
                        }

                        Text("کردار لائبریری (Big-Head Comic / Layered Sprite Rigs):", style = MaterialTheme.typography.labelMedium)
                        val rigList = characters.map { it.characterKey to it.displayNameUrdu }
                            .ifEmpty { CharacterSpriteLibrary.builtInRigs.map { it.characterKey to it.displayNameUrdu } }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(rigList) { (key, labelUrdu) ->
                                FilterChip(
                                    selected = selectedKeys.contains(key),
                                    onClick = { viewModel.toggleCharacterSelection(key) },
                                    label = { Text(labelUrdu) }
                                )
                            }
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    if (isSilentMode) {
                                        viewModel.generateSilentGagCompilation(
                                            titleMetadata = titleInput,
                                            topicHint = scriptInput,
                                            videoType = videoType,
                                            theme = selectedTheme,
                                            channelId = selectedChannelId
                                        )
                                    } else {
                                        viewModel.generateStoryFromScript(titleInput, scriptInput, videoType)
                                    }
                                },
                                enabled = !isProducing,
                                modifier = Modifier.weight(1f).testTag("build_story_json_button")
                            ) {
                                Icon(Icons.Default.MovieCreation, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (isSilentMode) "Gag Script + Contact Sheet" else "Story JSON بنائیں")
                            }
                            OutlinedButton(
                                onClick = {
                                    if (isSilentMode) {
                                        viewModel.generateSilentGagWithAiCouncil(
                                            topic = titleInput.ifBlank { scriptInput },
                                            videoType = videoType,
                                            theme = selectedTheme,
                                            channelId = selectedChannelId
                                        )
                                    } else {
                                        viewModel.generateStoryWithAiCouncil(titleInput.ifBlank { scriptInput }, videoType)
                                    }
                                },
                                enabled = !isProducing,
                                modifier = Modifier.weight(1f).testTag("ai_story_json_button")
                            ) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (isSilentMode) "AI اصل Gags" else "AI کہانی لکھیں")
                            }
                        }
                    }
                }
            }

            if (isProducing) {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("رینڈرنگ جاری ہے: $progressPct%", style = MaterialTheme.typography.titleSmall)
                            LinearProgressIndicator(
                                progress = { (progressPct / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            if (showRawJsonEditor && rawJson.isNotBlank()) {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(if (isSilentMode) "Silent Gag Script JSON Editor" else "RTL Urdu Story JSON Editor", style = MaterialTheme.typography.titleSmall)
                            OutlinedTextField(
                                value = editableJson,
                                onValueChange = { editableJson = it },
                                minLines = 8,
                                maxLines = 16,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(onClick = { viewModel.applyRawJsonEdit(editableJson) }) {
                                Text("JSON محفوظ اور لاگو کریں")
                            }
                        }
                    }
                }
            }

            // 2. Quality Gate Card
            if (qualityReport != null) {
                val report = qualityReport!!
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth().testTag("quality_gate_card"),
                        colors = CardDefaults.cardColors(
                            containerColor = if (report.passed) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f) else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f)
                        )
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Quality Gate (${report.scoreOutOf100}/100)", style = MaterialTheme.typography.titleMedium)
                                Badge(containerColor = if (report.passed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error) {
                                    Text(if (report.passed) "PASS" else "FAIL")
                                }
                            }
                            report.checks.forEach { chk ->
                                Text(
                                    "${if (chk.passed) "✅" else "❌"} ${chk.labelUrdu}: ${chk.detailUrdu}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }

            // 2B. Inline Contact Sheet PNG Preview
            val sheet = contactSheetFile
            if (sheet != null && sheet.exists() && sheet.length() > 0L) {
                item {
                    val bmp = remember(sheet.absolutePath, sheet.lastModified()) {
                        BitmapFactory.decodeFile(sheet.absolutePath)
                    }
                    if (bmp != null) {
                        Card(
                            modifier = Modifier.fillMaxWidth().testTag("contact_sheet_preview_card"),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("پری ویو کانٹیکٹ شیٹ (4x3 Keyframe Grid PNG)", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${sheet.name} • ${sheet.length() / 1024} KB (${bmp.width}x${bmp.height})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Silent 2D Comedy Preview Contact Sheet",
                                    modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                                    contentScale = ContentScale.Fit
                                )
                            }
                        }
                    }
                }
            }

            // 3A. Rendered Silent Comedy MP4 Card
            if (silentRenderResult != null && silentRenderResult!!.mp4File.exists()) {
                val res = silentRenderResult!!
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth().testTag("silent_render_output_card"),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f))
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("تیار Silent Comedy MP4 (${res.width}x${res.height} @ ${res.fps}fps)", style = MaterialTheme.typography.titleMedium)
                            Text("Mode used: ${res.modeUsed}" + if (res.fallbackReason.isNotBlank()) " • Fallback: ${res.fallbackReason}" else "", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text("فائل: ${res.mp4File.name} (${res.mp4File.length() / 1024} KB • ${res.durationMs / 1000.0}s)", style = MaterialTheme.typography.bodySmall)
                            res.audioSummary?.let { aud ->
                                Text(
                                    "آڈیو مکس: Music ${"%.1f".format(aud.musicRmsDbfs)} dBFS (~-18 LUFS) • SFX Peak ${"%.1f".format(aud.sfxPeakDbfs)} dBFS (${aud.sfxCuesMixedCount} cues) • Clipping=${aud.clippingDetected}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    try {
                                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", res.mp4File)
                                        val intent = Intent(Intent.ACTION_VIEW).apply {
                                            setDataAndType(uri, "video/mp4")
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(intent, "کارٹون ویڈیو چلائیں"))
                                    } catch (_: Exception) {}
                                }
                            ) {
                                Icon(Icons.Default.PlayCircle, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("ویڈیو چلائیں (Preview MP4)")
                            }
                        }
                    }
                }
            }

            // 3B. Legacy Rendered MP4 Action Card
            if (renderResult != null && !isSilentMode) {
                val res = renderResult!!
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth().testTag("render_output_card"),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f))
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("تیار MP4 ویڈیو (${res.width}x${res.height} @ ${res.fps}fps)", style = MaterialTheme.typography.titleMedium)
                            Text("فائل: ${res.mp4File.name} (${res.mp4File.length() / 1024} KB • ${res.durationMs / 1000.0}s)", style = MaterialTheme.typography.bodySmall)
                            Text("آڈیو انجن: ${res.audioProviderLabel}", style = MaterialTheme.typography.labelSmall)
                            OutlinedButton(
                                onClick = {
                                    try {
                                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", res.mp4File)
                                        val intent = Intent(Intent.ACTION_VIEW).apply {
                                            setDataAndType(uri, "video/mp4")
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(intent, "کارٹون ویڈیو چلائیں"))
                                    } catch (_: Exception) {}
                                }
                            ) {
                                Icon(Icons.Default.PlayCircle, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("ویڈیو چلائیں (Preview MP4)")
                            }
                        }
                    }
                }
            }

            // 4A. Silent Comedy Gag Breakdown & Render Trigger
            if (silentScript != null && isSilentMode) {
                val gScript = silentScript!!
                item {
                    Button(
                        onClick = { viewModel.renderOnDeviceAndQueue(selectedChannelId) },
                        enabled = !isProducing,
                        modifier = Modifier.fillMaxWidth().testTag("render_cartoon_mp4_button")
                    ) {
                        Icon(Icons.Default.VideoCall, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Silent 2D MP4 (${gScript.targetWidth()}x${gScript.targetHeight()}) رینڈر کریں اور منظوری کی قطار میں بھیجیں")
                    }
                }

                item {
                    Text(
                        "بصری گیگز (${gScript.gags.size}) • کل دورانیہ ~${gScript.totalDurationSeconds()}s • لائسنس: ${gScript.musicLicense.licenseType}",
                        style = MaterialTheme.typography.titleMedium
                    )
                }

                items(gScript.gags) { gag ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                "Gag #${gag.gagNumber} • ${gag.backgroundSetting} • ${gag.durationSeconds}s • ${gag.musicMood.name}",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text("Setup: ${gag.setupSummary}", style = MaterialTheme.typography.bodySmall)
                            Text("Build-up: ${gag.buildUpSummary}", style = MaterialTheme.typography.bodySmall)
                            Text("Twist: ${gag.twistSummary}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            Text("Reaction: ${gag.reactionSummary}", style = MaterialTheme.typography.bodySmall)
                            Text(
                                "SFX: ${gag.sfxCues.joinToString(", ") { "${it.sfx.name}@${it.offsetSec}s" }}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                            Text(
                                "Expressions: ${gag.actors.joinToString(" | ") { "${it.characterKey}: ${it.startExpression}->${it.twistExpression}->${it.reactionExpression} ${it.reactionBubble}" }}",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }

            // 4B. Legacy Story Scenes Breakdown & Render Trigger
            if (story != null && !isSilentMode) {
                val activeStory = story!!
                item {
                    Button(
                        onClick = { viewModel.renderOnDeviceAndQueue(selectedChannelId) },
                        enabled = !isProducing,
                        modifier = Modifier.fillMaxWidth().testTag("render_cartoon_mp4_button")
                    ) {
                        Icon(Icons.Default.VideoCall, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("2D کارٹون MP4 رینڈر کریں اور منظوری کی قطار میں بھیجیں")
                    }
                }

                item {
                    Text(
                        "سینز (${activeStory.scenes.size}) • کل دورانیہ ~${activeStory.totalDurationSeconds()}s",
                        style = MaterialTheme.typography.titleMedium
                    )
                }

                items(activeStory.scenes) { scene ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                "Scene ${scene.sceneNumber} • ${scene.setting} (${scene.timeOfDay}) • ${scene.durationSeconds}s",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                "کردار: ${scene.actors.joinToString(", ") { "${it.characterKey} (${it.pose.name})" }}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            scene.dialogues.forEach { d ->
                                Text("${d.speakerNameUrdu}: ${d.textUrdu}", style = MaterialTheme.typography.bodyMedium)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = {
                                    val nextSetting = when (scene.setting) {
                                        "village" -> "forest"
                                        "forest" -> "school"
                                        "school" -> "home"
                                        else -> "village"
                                    }
                                    viewModel.repairSceneSetting(scene.sceneNumber, nextSetting, scene.timeOfDay)
                                }) {
                                    Text("منظر بدلیں (${scene.setting})")
                                }
                                OutlinedButton(onClick = {
                                    val nextTime = when (scene.timeOfDay) {
                                        "day" -> "sunset"
                                        "sunset" -> "night"
                                        else -> "day"
                                    }
                                    viewModel.repairSceneSetting(scene.sceneNumber, scene.setting, nextTime)
                                }) {
                                    Text("وقت (${scene.timeOfDay})")
                                }
                            }
                        }
                    }
                }
            }

            // 5. Verified Asset & Music Licenses Card
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("تصدیق شدہ میوزک و اثاثہ جات لائسنس (NOTICE.md + Room)", style = MaterialTheme.typography.titleSmall)
                        if (assetLicenses.isEmpty()) {
                            Text("کوئی ریکارڈ نہیں", style = MaterialTheme.typography.bodySmall)
                        } else {
                            assetLicenses.take(10).forEach { lic ->
                                Text(
                                    "• ${lic.assetKey} [${lic.assetType}] — ${lic.licenseType} (${if (lic.ownerVerified) "Verified" else "Unverified"})",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

