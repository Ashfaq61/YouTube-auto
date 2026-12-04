package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.viewmodel.InsightsTools9BViewModel

@Composable
fun SeoEngineTab(
    viewModel: InsightsTools9BViewModel,
    onCopyText: (String) -> Unit,
    onShareText: (String) -> Unit
) {
    val packages by viewModel.seoPackages.collectAsStateWithLifecycle()
    val prefillTopic by viewModel.seoPrefillTopic.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    var topic by remember { mutableStateOf("") }
    LaunchedEffect(prefillTopic) {
        if (prefillTopic.isNotBlank()) topic = prefillTopic
    }
    var variantCount by remember { mutableIntStateOf(5) }
    var languageMode by remember { mutableStateOf("Urdu + English + Roman Urdu") }
    var useSearchApi by remember { mutableStateOf(false) }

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
                        "AI SEO Engine (SEOAgent)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "اصل YouTube Autocomplete، حریف کی ورڈ گیپ اور AI سے 3–10 عنوانات، تفصیل، ہیش ٹیگز اور تھمب نیل آئیڈیا (کوئی فرضی سرچ والیوم نہیں)۔",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = topic,
                        onValueChange = { topic = it },
                        label = { Text("Topic / Story Idea (Urdu, English, Roman Urdu)") },
                        placeholder = { Text("Imandar Lakarhara / Honest Woodcutter Cartoon") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("seo_engine_topic_input")
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            "Urdu + English + Roman Urdu",
                            "Urdu",
                            "English",
                            "Roman Urdu"
                        ).forEach { lang ->
                            FilterChip(
                                selected = languageMode == lang,
                                onClick = { languageMode = lang },
                                label = { Text(lang) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("عنوانات کی تعداد: $variantCount", style = MaterialTheme.typography.bodySmall)
                        Slider(
                            value = variantCount.toFloat(),
                            onValueChange = { variantCount = it.toInt().coerceIn(3, 10) },
                            valueRange = 3f..10f,
                            steps = 6,
                            modifier = Modifier.width(180.dp)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "YouTube search.list API بھی شامل کریں (100 units)",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(checked = useSearchApi, onCheckedChange = { useSearchApi = it })
                    }

                    Button(
                        onClick = { viewModel.generateSeoPackage(topic, variantCount, languageMode, useSearchApi) },
                        enabled = !isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("generate_seo_package_button")
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("SEO پیکج تیار کریں")
                    }
                }
            }
        }

        if (packages.isEmpty()) {
            item {
                Text(
                    "ابھی کوئی SEO پیکج محفوظ نہیں — اوپر موضوع لکھ کر SEO پیکج تیار کریں۔",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(packages) { pkg ->
                val variants = viewModel.parseVariants(pkg)
                val keywords = viewModel.parseStringList(pkg.keywordsJson)
                val gaps = viewModel.parseStringList(pkg.competitorGapJson)
                val hashtags = viewModel.parseStringList(pkg.hashtagsJson)

                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(pkg.topic, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "Provider: ${pkg.providerUsed} • Mode: ${pkg.languageMode}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )

                        if (gaps.isNotEmpty()) {
                            Text(
                                "Competitor Keyword Gap (حریفوں کے کی ورڈز جو آپ کے پاس نہیں):",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                            Text(gaps.joinToString(", "), style = MaterialTheme.typography.bodySmall)
                        }

                        Text("Title Variants (${variants.size}) — Pipeline پر بھیجنے کے لیے منتخب کریں:", style = MaterialTheme.typography.labelLarge)
                        variants.forEachIndexed { idx, v ->
                            OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("${idx + 1}. ${v.title}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    if (v.reasoningUrdu.isNotBlank()) {
                                        Text(
                                            "وجہ: ${v.reasoningUrdu}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    TextButton(
                                        onClick = { viewModel.sendToNextPipelineJob(v.title, pkg) },
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                                    ) {
                                        Icon(Icons.Default.PlaylistAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Send to next video job")
                                    }
                                }
                            }
                        }

                        if (pkg.improvedDescription.isNotBlank()) {
                            Text("Description:", style = MaterialTheme.typography.labelMedium)
                            Text(pkg.improvedDescription, style = MaterialTheme.typography.bodySmall)
                        }
                        if (keywords.isNotEmpty()) {
                            Text("Keywords (Real Autocomplete + AI, No Fake Volumes):", style = MaterialTheme.typography.labelMedium)
                            Text(keywords.joinToString(", "), style = MaterialTheme.typography.bodySmall)
                        }
                        if (hashtags.isNotEmpty()) {
                            Text("Hashtags: ${hashtags.joinToString(" ")}", style = MaterialTheme.typography.bodySmall)
                        }
                        if (pkg.thumbnailConcept.isNotBlank()) {
                            Text("Thumbnail Concept: ${pkg.thumbnailConcept}", style = MaterialTheme.typography.bodySmall)
                        }

                        val fullExport = buildString {
                            appendLine("Topic: ${pkg.topic}")
                            variants.forEachIndexed { i, v -> appendLine("${i + 1}. ${v.title} (${v.reasoningUrdu})") }
                            appendLine("\nDescription:\n${pkg.improvedDescription}")
                            appendLine("\nKeywords: ${keywords.joinToString(", ")}")
                            appendLine("Competitor Gap: ${gaps.joinToString(", ")}")
                            appendLine("Hashtags: ${hashtags.joinToString(" ")}")
                            appendLine("Thumbnail: ${pkg.thumbnailConcept}")
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onCopyText(fullExport) }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Copy")
                            }
                            OutlinedButton(onClick = { onShareText(fullExport) }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Share")
                            }
                        }
                    }
                }
            }
        }
    }
}
