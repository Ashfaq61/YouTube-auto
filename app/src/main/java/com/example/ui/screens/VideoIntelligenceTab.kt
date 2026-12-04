package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.data.insights.YouTubeInsightsParser
import com.example.ui.viewmodel.InsightsToolsViewModel

@Composable
fun VideoIntelligenceTab(
    viewModel: InsightsToolsViewModel,
    onCopyText: (String) -> Unit,
    onShareText: (String) -> Unit
) {
    val analyzedVideos by viewModel.analyzedVideos.collectAsStateWithLifecycle()
    val selected by viewModel.selectedVideo.collectAsStateWithLifecycle()
    val prefill by viewModel.videoPrefillQuery.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    var videoInput by remember { mutableStateOf("") }
    LaunchedEffect(prefill) {
        if (prefill.isNotBlank()) videoInput = prefill
    }

    var showApplyConfirmDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Video Intelligence & SEO Audit",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    OutlinedTextField(
                        value = videoInput,
                        onValueChange = { videoInput = it },
                        label = { Text("Video URL (watch / youtu.be / shorts) or ID") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("video_intel_input")
                    )
                    Button(
                        onClick = { viewModel.analyzeVideo(videoInput) },
                        enabled = !isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("analyze_video_button")
                    ) {
                        Icon(Icons.Default.Search, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("ویڈیو کا تجزیہ اور SEO آڈٹ کریں")
                    }
                }
            }
        }

        if (analyzedVideos.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    analyzedVideos.forEach { item ->
                        FilterChip(
                            selected = selected?.videoId == item.videoId,
                            onClick = { viewModel.selectAnalyzedVideo(item.videoId) },
                            label = { Text("${item.title.take(22)} (${item.seoScore}/100)") }
                        )
                    }
                }
            }
        }

        val current = selected
        if (current == null) {
            item {
                Text(
                    "ابھی کوئی ویڈیو تجزیہ نہیں کی گئی — اوپر کوئی یوٹیوب ویڈیو لنک درج کریں یا Channel Analyzer سے کسی ویڈیو پر ٹیپ کریں۔",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            val checks = YouTubeInsightsParser.deserializeSeoChecks(current.seoAuditJson)
            val tags = YouTubeInsightsParser.deserializeStrings(current.tagsJson)
            val aiSuggestions = viewModel.parseAiSuggestions(current)

            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (current.thumbnailUrl.isNotBlank()) {
                            AsyncImage(
                                model = current.thumbnailUrl,
                                contentDescription = current.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(170.dp)
                            )
                        }
                        Text(current.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "Published: ${current.publishedAt.take(10)} • Duration: ${current.durationSeconds}s • Cat: ${current.categoryId.ifBlank { "N/A" }}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Views: ${current.views}", style = MaterialTheme.typography.bodySmall)
                            Text("Likes: ${current.likes}", style = MaterialTheme.typography.bodySmall)
                            Text("Comments: ${current.comments}", style = MaterialTheme.typography.bodySmall)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                "Engagement: ${"%.2f".format(current.engagementRatePct)}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                "Velocity: ${"%.1f".format(current.viewsPerHour)} views/hr",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                        if (tags.isNotEmpty()) {
                            Text(
                                "Tags (${tags.size}): ${tags.take(12).joinToString(", ")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Real SEO Rubric Breakdown
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("SEO Audit Score", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Badge(
                                containerColor = if (current.seoScore >= 75) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.errorContainer
                                }
                            ) {
                                Text("${current.seoScore} / 100")
                            }
                        }

                        checks.forEach { chk ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = if (chk.passed) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                                    contentDescription = chk.criterion,
                                    tint = if (chk.passed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "${chk.criterion} (${chk.score}/${chk.maxScore})",
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    Text(chk.findingUrdu, style = MaterialTheme.typography.bodySmall)
                                    Text(
                                        "اصلاح: ${chk.fixUrdu}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }

            // AI Suggestions + Copy/Share + Confirmable videos.update
            item {
                var editTitle by remember(current.videoId, aiSuggestions) {
                    mutableStateOf(aiSuggestions?.titles?.firstOrNull() ?: current.title)
                }
                var editDesc by remember(current.videoId, aiSuggestions) {
                    mutableStateOf(aiSuggestions?.improvedDescription?.takeIf { it.isNotBlank() } ?: current.description)
                }
                var editTags by remember(current.videoId, aiSuggestions) {
                    val combined = if (aiSuggestions != null) {
                        (aiSuggestions.keywordsEnglish + aiSuggestions.keywordsRomanUrdu + aiSuggestions.keywordsUrdu).distinct()
                    } else tags
                    mutableStateOf(combined.joinToString(", "))
                }

                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("AI SEO تجاویز (اردو / English / Roman Urdu)", style = MaterialTheme.typography.titleMedium)

                        Button(
                            onClick = { viewModel.generateAiSuggestions(current) },
                            enabled = !isBusy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("generate_video_ai_suggestions_button")
                        ) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("AI سے 5 بہتر عنوانات اور SEO پیکج بنائیں")
                        }

                        if (aiSuggestions != null) {
                            Text(
                                "Provider: ${aiSuggestions.providerUsed}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text("5 Improved Titles:", style = MaterialTheme.typography.labelLarge)
                            aiSuggestions.titles.forEachIndexed { i, t ->
                                OutlinedCard(
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = { editTitle = t }
                                ) {
                                    Text(
                                        "${i + 1}. $t",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(8.dp)
                                    )
                                }
                            }
                            Text("Urdu Keywords: ${aiSuggestions.keywordsUrdu.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
                            Text("English Keywords: ${aiSuggestions.keywordsEnglish.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
                            Text("Roman Urdu Keywords: ${aiSuggestions.keywordsRomanUrdu.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
                            Text("Hashtags: ${aiSuggestions.hashtags.joinToString(" ")}", style = MaterialTheme.typography.bodySmall)
                            Text("Thumbnail Concept: ${aiSuggestions.thumbnailConcept}", style = MaterialTheme.typography.bodySmall)

                            val exportBlock = buildString {
                                appendLine("Titles:")
                                aiSuggestions.titles.forEachIndexed { idx, t -> appendLine("${idx + 1}. $t") }
                                appendLine("\nDescription:\n${aiSuggestions.improvedDescription}")
                                appendLine("\nUrdu: ${aiSuggestions.keywordsUrdu.joinToString(", ")}")
                                appendLine("English: ${aiSuggestions.keywordsEnglish.joinToString(", ")}")
                                appendLine("Roman Urdu: ${aiSuggestions.keywordsRomanUrdu.joinToString(", ")}")
                                appendLine("Hashtags: ${aiSuggestions.hashtags.joinToString(" ")}")
                                appendLine("Thumbnail: ${aiSuggestions.thumbnailConcept}")
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { onCopyText(exportBlock) }, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Copy")
                                }
                                OutlinedButton(onClick = { onShareText(exportBlock) }, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Share")
                                }
                            }
                        }

                        HorizontalDivider()
                        Text("اپنی ویڈیو پر براہِ راست اپلائی کریں (OAuth force-ssl):", style = MaterialTheme.typography.labelLarge)
                        OutlinedTextField(
                            value = editTitle,
                            onValueChange = { editTitle = it },
                            label = { Text("Title to Apply") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = editDesc,
                            onValueChange = { editDesc = it },
                            label = { Text("Description to Apply") },
                            minLines = 3,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = editTags,
                            onValueChange = { editTags = it },
                            label = { Text("Tags (comma separated)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = { showApplyConfirmDialog = true },
                            enabled = !isBusy && editTitle.isNotBlank(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("apply_video_update_button")
                        ) {
                            Icon(Icons.Default.CloudUpload, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Apply to YouTube (videos.update)")
                        }

                        if (showApplyConfirmDialog) {
                            AlertDialog(
                                onDismissRequest = { showApplyConfirmDialog = false },
                                title = { Text("YouTube ویڈیو اپڈیٹ کی تصدیق") },
                                text = {
                                    Text("کیا آپ واقعی ویڈیو '${current.videoId}' کا عنوان، تفصیل اور ٹیگز اپنے منسلک YouTube چینل پر تبدیل کرنا چاہتے ہیں؟ (لاگت: 50 API یونٹس)")
                                },
                                confirmButton = {
                                    Button(onClick = {
                                        showApplyConfirmDialog = false
                                        viewModel.applyVideoUpdate(current, editTitle, editDesc, editTags)
                                    }) {
                                        Text("ہاں، اپلائی کریں")
                                    }
                                },
                                dismissButton = {
                                    TextButton(onClick = { showApplyConfirmDialog = false }) {
                                        Text("منسوخ")
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
