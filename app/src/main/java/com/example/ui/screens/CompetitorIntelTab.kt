package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.insights.YouTubeInsightsParser
import com.example.ui.viewmodel.InsightsToolsViewModel

@Composable
fun CompetitorIntelTab(
    viewModel: InsightsToolsViewModel,
    onCopyText: (String) -> Unit,
    onShareText: (String) -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val watchlist by viewModel.watchlist.collectAsStateWithLifecycle()
    val competitors = remember(watchlist) { watchlist.filter { it.isCompetitor } }
    val latestOutput by viewModel.latestCompetitorOutput.collectAsStateWithLifecycle()
    val savedReports by viewModel.competitorReports.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    var regionCode by remember { mutableStateOf("PK") }
    var categoryId by remember { mutableStateOf("") }
    var topicQuery by remember { mutableStateOf("") }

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
                        "Competitor & Trending Intelligence",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "واچ لسٹ سے حریف چینلز منتخب کریں (صرف پیٹرن سیکھیں، کبھی ٹائٹل یا اسکرپٹ کاپی نہ کریں):",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (watchlist.isEmpty()) {
                        Text(
                            "پہلے Channel Analyzer ٹیب میں 1 یا زیادہ چینلز شامل کریں۔",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            watchlist.forEach { item ->
                                FilterChip(
                                    selected = item.isCompetitor,
                                    onClick = { viewModel.toggleCompetitorFlag(item) },
                                    label = { Text(item.title) }
                                )
                            }
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = regionCode,
                            onValueChange = { regionCode = it.uppercase().take(2) },
                            label = { Text("Region (PK, US, IN)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = categoryId,
                            onValueChange = { categoryId = it.filter { c -> c.isDigit() } },
                            label = { Text("Category ID (e.g. 1)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    OutlinedTextField(
                        value = topicQuery,
                        onValueChange = { topicQuery = it },
                        label = { Text("Optional Topic Discovery Query (100u)") },
                        placeholder = { Text("urdu moral cartoon story") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Button(
                        onClick = { viewModel.runCompetitorAnalysis(regionCode, categoryId, topicQuery) },
                        enabled = !isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("run_competitor_analysis_button")
                    ) {
                        Icon(Icons.Default.CompareArrows, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("موازنہ، ٹرینڈنگ اور مواقع کی رپورٹ بنائیں (${competitors.size} حریف)")
                    }
                }
            }
        }

        // Render latest output OR latest saved Room report
        val displayReport = latestOutput?.report ?: savedReports.firstOrNull()
        if (displayReport == null) {
            item {
                Text(
                    "ابھی کوئی Competitor رپورٹ محفوظ نہیں۔ اوپر بٹن دبا کر YouTube API سے اصل ٹرینڈنگ اور حریف موازنہ حاصل کریں۔",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            val comparisons = latestOutput?.comparisons
                ?: YouTubeInsightsParser.deserializeComparisonRows(displayReport.comparisonSummaryJson)
            val opportunities = latestOutput?.opportunities
                ?: YouTubeInsightsParser.deserializeOpportunities(displayReport.opportunitiesJson)
            val trending = latestOutput?.trendingVideos
                ?: YouTubeInsightsParser.deserializeVideos(displayReport.trendingSummaryJson)

            if (comparisons.isNotEmpty()) {
                item {
                    Text("Side-by-Side Competitor Comparison", style = MaterialTheme.typography.titleSmall)
                }
                items(comparisons) { row ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(row.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                "Subs: ${row.subscribers} • Avg Views: ${row.avgViewsPerVideo.toLong()} • Freq: ${"%.1f".format(row.uploadFrequencyPerWeek)}/wk",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                "Title Patterns → Question: ${row.questionTitlePct}% • Number: ${row.numberTitlePct}% • Curiosity: ${row.curiosityTitlePct}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                "Best Publish Velocity Window: ${row.bestPublishHourWindow}",
                                style = MaterialTheme.typography.labelSmall
                            )
                            if (row.topTags.isNotEmpty()) {
                                Text(
                                    "Top Tags: ${row.topTags.joinToString(", ")}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Content Opportunities (${opportunities.size})", style = MaterialTheme.typography.titleSmall)
                        if (opportunities.isEmpty()) {
                            Text(
                                "کافی outlier ویڈیوز نہ ملنے کی وجہ سے کوئی واضح opportunity gap نہیں نکلا۔ مزید حریف چینلز یا topic query شامل کریں۔",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            opportunities.forEach { opp ->
                                OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            "${opp.keyword} (${opp.outlierVideoCount} outliers • avg ${opp.avgViews} views)",
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                        Text(opp.patternNoteUrdu, style = MaterialTheme.typography.bodySmall)
                                        opp.sourceVideoUrls.forEach { url ->
                                            TextButton(
                                                onClick = { onOpenUrl(url) },
                                                contentPadding = PaddingValues(0.dp)
                                            ) {
                                                Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text(url, style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { onCopyText(displayReport.reportMarkdown) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Copy Report")
                            }
                            OutlinedButton(
                                onClick = { onShareText(displayReport.reportMarkdown) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Share Report")
                            }
                        }
                    }
                }
            }

            if (trending.isNotEmpty()) {
                item {
                    Text(
                        "YouTube Most Popular (${displayReport.regionCode}) & Topic Videos (${trending.size})",
                        style = MaterialTheme.typography.titleSmall
                    )
                }
                items(trending.take(15)) { vid ->
                    OutlinedCard(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { viewModel.openVideoInIntelligence(vid.videoId) }
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(vid.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                            Text(
                                "${vid.channelTitle} • ${vid.views} views • ${"%.1f".format(vid.viewsPerHour)}/hr",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}
