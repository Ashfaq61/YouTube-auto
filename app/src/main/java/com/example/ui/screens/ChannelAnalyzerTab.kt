package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.data.local.WatchlistSnapshotEntity
import com.example.ui.viewmodel.InsightsToolsViewModel

@Composable
fun ChannelAnalyzerTab(
    viewModel: InsightsToolsViewModel,
    onCopyText: (String) -> Unit
) {
    val watchlist by viewModel.watchlist.collectAsStateWithLifecycle()
    val selected by viewModel.selectedWatchlist.collectAsStateWithLifecycle()
    val snapshots by viewModel.selectedWatchlistSnapshots.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    var channelInput by remember { mutableStateOf("") }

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
                        "Channel Analyzer (واچ لسٹ تجزیہ)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "چینل URL (@handle, /channel/UC..., /c/..., /user/...) یا UC... ID درج کریں:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = channelInput,
                        onValueChange = { channelInput = it },
                        label = { Text("Channel URL / @handle / UC...") },
                        placeholder = { Text("https://youtube.com/@handle") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("channel_analyzer_input")
                    )
                    Button(
                        onClick = { viewModel.analyzeChannel(channelInput) },
                        enabled = !isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("analyze_channel_button")
                    ) {
                        Icon(Icons.Default.Search, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("تجزیہ کریں اور واچ لسٹ میں محفوظ کریں")
                    }
                }
            }
        }

        // Watchlist switcher
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "Watchlist Channels (${watchlist.size})",
                    style = MaterialTheme.typography.titleSmall
                )
                if (watchlist.isEmpty()) {
                    Text(
                        "واچ لسٹ خالی ہے — اوپر کسی بھی پبلک یوٹیوب چینل کا لنک یا @handle شامل کریں۔",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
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
                                selected = selected?.id == item.id,
                                onClick = { viewModel.selectWatchlistChannel(item.id) },
                                label = {
                                    Text(if (item.isCompetitor) "⚔️ ${item.title}" else item.title)
                                }
                            )
                        }
                    }
                }
            }
        }

        selected?.let { ch ->
            val recentVideos = viewModel.parseWatchlistVideos(ch)
            val bestVideos = recentVideos.sortedByDescending { it.views }.take(5)

            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (ch.thumbnailUrl.isNotBlank()) {
                                AsyncImage(
                                    model = ch.thumbnailUrl,
                                    contentDescription = ch.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(CircleShape)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(ch.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    "${ch.handle.ifBlank { ch.youtubeChannelId }} • ${ch.country.ifBlank { "Global" }} • Created: ${ch.publishedAt.take(10)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (ch.description.isNotBlank()) {
                            Text(
                                ch.description.take(220),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        HorizontalDivider()

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            StatCol("Subscribers", ch.subscriberCount.toString())
                            StatCol("Total Views", ch.viewCount.toString())
                            StatCol("Videos", ch.videoCount.toString())
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            StatCol("Avg Views", ch.avgViewsPerVideo.toLong().toString())
                            StatCol("Median Views", ch.medianViews.toLong().toString())
                            StatCol("Freq / Week", "%.1f".format(ch.uploadFrequencyPerWeek))
                        }

                        Text(
                            "Shorts بمقابلہ Long (تازہ ${recentVideos.size} ویڈیوز): Shorts = ${ch.shortsCount} • Long = ${ch.longCount}",
                            style = MaterialTheme.typography.bodySmall
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { viewModel.refreshWatchlistChannel(ch) },
                                enabled = !isBusy,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Refresh")
                            }
                            OutlinedButton(
                                onClick = { viewModel.toggleCompetitorFlag(ch) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.CompareArrows, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (ch.isCompetitor) "Competitor ✓" else "Add Competitor")
                            }
                            IconButton(onClick = { viewModel.removeFromWatchlist(ch) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete from Watchlist")
                            }
                        }
                    }
                }
            }

            // Watchlist Daily Growth History (NO invented history; >= 2 snapshots required)
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("چینل گروتھ ہسٹری (Room Daily Snapshots)", style = MaterialTheme.typography.titleSmall)
                        if (snapshots.size < 2) {
                            Text(
                                "گروتھ گراف کے لیے کم از کم 2 مختلف دنوں کے اسنیپ شاٹس درکار ہیں (موجودہ: ${snapshots.size})۔ روزانہ خودکار اسنیپ شاٹ یا Refresh سے تاریخ جمع ہوگی — کوئی فرضی ہسٹری نہیں بنائی گئی۔",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            snapshots.firstOrNull()?.let { first ->
                                Text(
                                    "پہلا اسنیپ شاٹ (${first.dateIso}): ${first.subscriberCount} subs • ${first.viewCount} views",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        } else {
                            WatchlistGrowthChart(snapshots = snapshots)
                        }
                    }
                }
            }

            if (bestVideos.isNotEmpty()) {
                item {
                    Text(
                        "Best Performing & Recent Uploads (${recentVideos.size}) — ویڈیو تجزیہ کے لیے ٹیپ کریں:",
                        style = MaterialTheme.typography.titleSmall
                    )
                }
                items(recentVideos) { vid ->
                    val isOutlier = vid.outlierScore >= 1.5
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.openVideoInIntelligence(vid.videoId) },
                        colors = CardDefaults.cardColors(
                            containerColor = if (isOutlier) {
                                MaterialTheme.colorScheme.tertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLowest
                            }
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (vid.thumbnailUrl.isNotBlank()) {
                                AsyncImage(
                                    model = vid.thumbnailUrl,
                                    contentDescription = vid.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(width = 88.dp, height = 52.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(vid.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                                Text(
                                    "Views: ${vid.views} • Likes: ${vid.likes} • Comments: ${vid.comments} • ${if (vid.isShort) "Short" else "Long"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    "Outlier Score: ${"%.2fx".format(vid.outlierScore)} (${vid.publishedAt.take(10)})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isOutlier) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatCol(label: String, value: String) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun WatchlistGrowthChart(snapshots: List<WatchlistSnapshotEntity>) {
    val lineColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val minViews = snapshots.minOf { it.viewCount }.toFloat()
    val maxViews = snapshots.maxOf { it.viewCount }.toFloat().coerceAtLeast(minViews + 1f)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                "${snapshots.first().dateIso} → ${snapshots.last().dateIso}",
                style = MaterialTheme.typography.labelSmall
            )
            Text(
                "Subs: ${snapshots.first().subscriberCount} → ${snapshots.last().subscriberCount}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
        ) {
            val w = size.width
            val h = size.height
            val pad = 12f
            val usableW = (w - pad * 2).coerceAtLeast(1f)
            val usableH = (h - pad * 2).coerceAtLeast(1f)
            drawLine(gridColor, Offset(pad, pad), Offset(w - pad, pad), 1f)
            drawLine(gridColor, Offset(pad, h - pad), Offset(w - pad, h - pad), 1f)

            val points = snapshots.mapIndexed { idx, s ->
                val x = pad + usableW * (idx.toFloat() / (snapshots.size - 1))
                val norm = ((s.viewCount.toFloat() - minViews) / (maxViews - minViews)).coerceIn(0f, 1f)
                Offset(x, pad + usableH * (1f - norm))
            }
            val fillPath = Path().apply {
                moveTo(points.first().x, h - pad)
                points.forEach { lineTo(it.x, it.y) }
                lineTo(points.last().x, h - pad)
                close()
            }
            drawPath(
                fillPath,
                brush = Brush.verticalGradient(listOf(lineColor.copy(alpha = 0.25f), Color.Transparent))
            )
            val strokePath = Path().apply {
                points.forEachIndexed { idx, p -> if (idx == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }
            }
            drawPath(strokePath, color = lineColor, style = Stroke(width = 5f, cap = StrokeCap.Round))
            points.forEach { drawCircle(color = lineColor, radius = 5f, center = it) }
        }
    }
}
