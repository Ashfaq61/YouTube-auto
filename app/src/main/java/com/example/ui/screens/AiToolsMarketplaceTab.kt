package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.viewmodel.InsightsTools9CViewModel

@Composable
fun AiToolsMarketplaceTab(
    viewModel: InsightsTools9CViewModel,
    onOpenUrl: (String) -> Unit
) {
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val savedTools by viewModel.savedTools.collectAsStateWithLifecycle()
    val aiSummaries by viewModel.aiSummariesByTool.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    var query by remember { mutableStateOf("urdu text to speech") }
    var selectedSource by remember { mutableStateOf("GITHUB") } // GITHUB or HUGGINGFACE

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Security, contentDescription = "Safety Notice")
                        Text("محفوظ AI ٹولز مارکیٹ پلیس (صرف جائزہ)", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        "حفاظتی پالیسی: یہاں سے کوئی بھی بیرونی کوڈ، APK، ماڈل یا اسکل خودکار ڈاؤن لوڈ، انسٹال یا رن نہیں ہوتا۔ صرف SPDX لائسنس، کمرشل سیفٹی، اور Desktop-Only تنبیہ چیک کر کے محفوظ جائزہ فہرست میں رکھیں یا براؤزر میں کھولیں۔",
                        style = MaterialTheme.typography.bodySmall
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = selectedSource == "GITHUB",
                            onClick = { selectedSource = "GITHUB" },
                            label = { Text("GitHub REST") },
                            modifier = Modifier.testTag("market_source_github")
                        )
                        FilterChip(
                            selected = selectedSource == "HUGGINGFACE",
                            onClick = { selectedSource = "HUGGINGFACE" },
                            label = { Text("Hugging Face Hub") },
                            modifier = Modifier.testTag("market_source_hf")
                        )
                    }

                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("ٹول یا ماڈل تلاش کریں") },
                        placeholder = { Text("urdu tts / youtube seo / 2d animation") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("marketplace_query_input")
                    )

                    Button(
                        onClick = { viewModel.searchMarketplace(query, selectedSource) },
                        enabled = !isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("marketplace_search_btn")
                    ) {
                        Icon(Icons.Default.Search, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("$selectedSource پر تلاش کریں")
                    }
                }
            }
        }

        if (searchResults.isNotEmpty()) {
            item {
                Text("تلاش کے نتائج (${searchResults.size})", style = MaterialTheme.typography.titleSmall)
            }
            items(searchResults, key = { "${it.source}:${it.toolId}" }) { item ->
                val safetyColor = when (item.commercialSafety.status) {
                    "SAFE" -> MaterialTheme.colorScheme.primary
                    "CAUTION" -> MaterialTheme.colorScheme.tertiary
                    else -> MaterialTheme.colorScheme.error
                }
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.name, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${item.source} • ${item.author} • ★/DL: ${item.starsOrDownloads}",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            Badge(containerColor = safetyColor) {
                                Text("${item.licenseSpdx} (${item.commercialSafety.status})")
                            }
                        }

                        if (item.description.isNotBlank()) {
                            Text(item.description, style = MaterialTheme.typography.bodySmall)
                        }

                        Text(item.commercialSafety.summaryUrdu, style = MaterialTheme.typography.labelSmall)

                        if (item.desktopAssessment.isDesktopOnly) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    "⚠️ ${item.desktopAssessment.reasonUrdu}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(8.dp)
                                )
                            }
                        }

                        aiSummaries[item.toolId]?.let { summary ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(8.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { viewModel.saveToolToReview(item) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Save")
                            }
                            OutlinedButton(
                                onClick = { viewModel.summarizeCandidateReadme(item) },
                                enabled = !isBusy,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Summarize, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("AI Summary")
                            }
                            IconButton(onClick = { onOpenUrl(item.url) }) {
                                Icon(Icons.Default.OpenInBrowser, contentDescription = "Open in Browser")
                            }
                        }
                    }
                }
            }
        }

        item {
            Text("Tools to Review (محفوظ کردہ فہرست • ${savedTools.size})", style = MaterialTheme.typography.titleSmall)
        }

        if (savedTools.isEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "ابھی کوئی ٹول 'Tools to Review' میں محفوظ نہیں۔ اوپر GitHub یا Hugging Face سے تلاش کر کے محفوظ کریں۔",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        } else {
            items(savedTools, key = { it.id }) { saved ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(saved.name, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${saved.source} • License: ${saved.licenseSpdx} (${saved.commercialSafe})",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            Row {
                                IconButton(onClick = { onOpenUrl(saved.url) }) {
                                    Icon(Icons.Default.OpenInBrowser, contentDescription = "Open Link")
                                }
                                IconButton(onClick = { viewModel.removeSavedTool(saved) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Remove", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                        if (saved.desktopOnlyFlag) {
                            Text(
                                "⚠️ ${saved.desktopOnlyReason}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        if (saved.aiSummary.isNotBlank()) {
                            Text(saved.aiSummary, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}
