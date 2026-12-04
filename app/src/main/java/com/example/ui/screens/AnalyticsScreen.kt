package com.example.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.data.local.ChannelEntity
import com.example.data.local.VideoStatEntity
import com.example.domain.diagnostics.PreflightEngine
import com.example.ui.viewmodel.AnalyticsViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalyticsScreen(viewModel: AnalyticsViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val channels by viewModel.channels.collectAsState()
    val allSnapshots by viewModel.allSnapshots.collectAsState()
    val selectedChannelId by viewModel.selectedChannelId.collectAsState()
    val snapshots by viewModel.snapshots.collectAsState()
    val videos by viewModel.videos.collectAsState()
    val insights by viewModel.insights.collectAsState()
    val reports by viewModel.reports.collectAsState()
    val dateRangeDays by viewModel.dateRangeDays.collectAsState()
    val isSyncing by viewModel.isSyncing.collectAsState()
    val syncMessage by viewModel.syncMessage.collectAsState()
    val retentionStatus by viewModel.retentionStatus.collectAsState()

    val activeChannel: ChannelEntity? = channels.firstOrNull { it.id == selectedChannelId } ?: channels.firstOrNull()
    LaunchedEffect(activeChannel?.id) {
        if (activeChannel != null && activeChannel.id != selectedChannelId) {
            viewModel.selectChannel(activeChannel.id)
        }
    }

    var selectedTab by remember { mutableIntStateOf(0) } // 0=Overview, 1=Videos, 2=Audience, 3=Compare & Export
    var showWatchHoursChart by remember { mutableStateOf(false) }
    var videoTypeFilter by remember { mutableStateOf("ALL") } // ALL, SHORTS, LONG
    var inspectedVideo by remember { mutableStateOf<VideoStatEntity?>(null) }

    val rangedSnapshots = remember(snapshots, dateRangeDays) {
        viewModel.filterSnapshotsByRange(snapshots, dateRangeDays)
    }
    val ypp = remember(snapshots, videos) {
        viewModel.computeYpp(snapshots, videos)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Channel Analytics (اینالیٹکس)") },
                actions = {
                    IconButton(
                        onClick = { viewModel.syncChannel(activeChannel) },
                        enabled = !isSyncing && activeChannel != null,
                        modifier = Modifier.testTag("sync_analytics_button")
                    ) {
                        if (isSyncing) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Sync, contentDescription = "Sync Channel Analytics")
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // Channel selector chips
            if (channels.isNotEmpty()) {
                LazyRow(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(channels) { ch ->
                        FilterChip(
                            selected = activeChannel?.id == ch.id,
                            onClick = { viewModel.selectChannel(ch.id) },
                            label = { Text(ch.name) }
                        )
                    }
                }
            }

            // Section Tabs
            TabRow(selectedTabIndex = selectedTab) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Overview") })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Videos") })
                Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Audience") })
                Tab(selected = selectedTab == 3, onClick = { selectedTab = 3 }, text = { Text("Compare") })
            }

            if (activeChannel == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Icon(Icons.Default.Analytics, contentDescription = null, modifier = Modifier.size(44.dp))
                        Text("Not connected: کوئی چینل موجود نہیں", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "پہلے Channels اسکرین میں اپنا YouTube Channel ID (UC... یا @handle) شامل کریں، پھر Sync کریں۔",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (!syncMessage.isNullOrBlank()) {
                        item {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    syncMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }

                    when (selectedTab) {
                        0 -> {
                            // Date Range & Sync Controls
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        listOf(7, 28, 90).forEach { days ->
                                            FilterChip(
                                                selected = dateRangeDays == days,
                                                onClick = { viewModel.setDateRangeDays(days) },
                                                label = { Text("${days}D") }
                                            )
                                        }
                                    }
                                    FilledTonalButton(
                                        onClick = { viewModel.syncChannel(activeChannel) },
                                        enabled = !isSyncing
                                    ) {
                                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Sync Now")
                                    }
                                }
                            }

                            // KPI Grid
                            item {
                                val latest = snapshots.lastOrNull()
                                if (latest == null) {
                                    Card(
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text("Not connected / ابھی کوئی ڈیٹا Sync نہیں ہوا", style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                "چینل '${activeChannel.name}' (${activeChannel.youtubeChannelId}) کا اصل ڈیٹا لانے کے لیے 'Sync Now' دبائیں۔",
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                    }
                                } else {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            KpiCard("Subscribers", latest.subscribers.toString(), Modifier.weight(1f))
                                            KpiCard("Total Views", latest.totalViews.toString(), Modifier.weight(1f))
                                        }
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            KpiCard("Watch Hours", "${"%.1f".format(latest.watchHoursEstimate)} h", Modifier.weight(1f))
                                            KpiCard("Avg Duration", "${"%.0f".format(latest.avgViewDurationSec)} s", Modifier.weight(1f))
                                        }
                                        Text(
                                            "آخری Sync: ${PreflightEngine.formatTime(latest.capturedAt)} (${latest.source})",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            // Growth Trend Chart
                            item {
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("Growth Trend (${dateRangeDays}D)", style = MaterialTheme.typography.titleSmall)
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                FilterChip(
                                                    selected = !showWatchHoursChart,
                                                    onClick = { showWatchHoursChart = false },
                                                    label = { Text("Views") }
                                                )
                                                FilterChip(
                                                    selected = showWatchHoursChart,
                                                    onClick = { showWatchHoursChart = true },
                                                    label = { Text("Hours") }
                                                )
                                            }
                                        }
                                        ViewsTrendLineChart(snapshots = rangedSnapshots, showWatchHours = showWatchHoursChart)
                                    }
                                }
                            }

                            // Shorts vs Long Split
                            item {
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("Shorts بمقابلہ Long تقسیم", style = MaterialTheme.typography.titleSmall)
                                        ShortsVsLongSplitChart(videos = videos)
                                    }
                                }
                            }

                            // Real YPP Progress + ETA
                            item {
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("YPP Monetization Progress & ETA", style = MaterialTheme.typography.titleSmall)
                                        Text("Subscribers: ${ypp.subscribers} / 1,000", style = MaterialTheme.typography.bodySmall)
                                        LinearProgressIndicator(
                                            progress = { (ypp.subscribers / 1000f).coerceIn(0f, 1f) },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Text("Watch Hours: ${"%.1f".format(ypp.watchHours)} / 4,000", style = MaterialTheme.typography.bodySmall)
                                        LinearProgressIndicator(
                                            progress = { (ypp.watchHours / 4000.0).toFloat().coerceIn(0f, 1f) },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Text("Shorts Views (90d): ${ypp.shortsViews90d} / 10,000,000", style = MaterialTheme.typography.bodySmall)
                                        LinearProgressIndicator(
                                            progress = { (ypp.shortsViews90d / 10_000_000f).coerceIn(0f, 1f) },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Text(
                                            ypp.etaUrdu,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }

                            // Latest Analyst Report (Urdu)
                            item {
                                val report = reports.firstOrNull()
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text("AnalystAgent روزانہ اردو رپورٹ", style = MaterialTheme.typography.titleSmall)
                                        if (report == null) {
                                            Text(
                                                "ابھی کوئی رپورٹ تیار نہیں ہوئی — Sync Now دبانے پر اصل ڈیٹا سے رپورٹ بنے گی۔",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        } else {
                                            Text(report.summaryUrdu, style = MaterialTheme.typography.bodySmall)
                                            Text("کیا کامیاب رہا: ${report.whatWorked}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                            Text("کہاں بہتری چاہیے: ${report.whatFailed}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                            Text("اگلا تجربہ: ${report.nextExperiment}", style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            }
                        }

                        1 -> {
                            // Top Videos + Filter
                            item {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf("ALL", "SHORTS", "LONG").forEach { filter ->
                                        FilterChip(
                                            selected = videoTypeFilter == filter,
                                            onClick = { videoTypeFilter = filter },
                                            label = { Text(filter) }
                                        )
                                    }
                                }
                            }

                            val visibleVideos = when (videoTypeFilter) {
                                "SHORTS" -> videos.filter { it.isShort }
                                "LONG" -> videos.filter { !it.isShort }
                                else -> videos
                            }

                            if (visibleVideos.isEmpty()) {
                                item {
                                    Card(modifier = Modifier.fillMaxWidth()) {
                                        Text(
                                            "کوئی ویڈیو ڈیٹا موجود نہیں۔ Overview ٹیب سے 'Sync Now' دبائیں۔",
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.padding(16.dp)
                                        )
                                    }
                                }
                            } else {
                                items(visibleVideos, key = { it.id }) { vid ->
                                    Card(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { inspectedVideo = vid }
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(vid.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                                Badge { Text(if (vid.isShort) "Short" else "Long") }
                                            }
                                            Text(
                                                "Views: ${vid.views} • Likes: ${vid.likes} • Comments: ${vid.comments} • Eng: ${"%.2f".format(vid.engagementRatePct)}%",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Text(
                                                "Duration: ${vid.durationSeconds}s • Retention دیکھنے کے لیے ٹیپ کریں",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        2 -> {
                            // Audience, Traffic, Geography (from YouTube Analytics API v2)
                            val traffic = insights.filter { it.category == "TRAFFIC" }
                            val demo = insights.filter { it.category == "DEMOGRAPHICS" }
                            val countries = insights.filter { it.category == "COUNTRY" }
                            val retention = insights.filter { it.category == "RETENTION" }

                            item {
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("Traffic Sources (ٹریفک کے ذرائع)", style = MaterialTheme.typography.titleSmall)
                                        HorizontalInsightBars(
                                            items = traffic,
                                            emptyMessageUrdu = "OAuth (yt-analytics.readonly) ٹوکن کے بعد Sync کرنے پر یہاں ٹریفک ذرائع دکھائی دیں گے۔"
                                        )
                                    }
                                }
                            }
                            item {
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("Demographics (عمر اور جنس)", style = MaterialTheme.typography.titleSmall)
                                        HorizontalInsightBars(
                                            items = demo,
                                            emptyMessageUrdu = "Analytics API سے ناظرین کی عمر/جنس کا ڈیٹا ابھی دستیاب نہیں۔"
                                        )
                                    }
                                }
                            }
                            item {
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("Top Countries (ممالک)", style = MaterialTheme.typography.titleSmall)
                                        HorizontalInsightBars(
                                            items = countries,
                                            emptyMessageUrdu = "ملک وار ویوز ابھی دستیاب نہیں۔"
                                        )
                                    }
                                }
                            }
                            if (retention.isNotEmpty()) {
                                item {
                                    Card(modifier = Modifier.fillMaxWidth()) {
                                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text("آخری منتخب ویڈیو کی Retention Curve", style = MaterialTheme.typography.titleSmall)
                                            RetentionCurveCanvas(points = retention)
                                        }
                                    }
                                }
                            }
                        }

                        3 -> {
                            // All-Channels Comparison + CSV/JSON/Image Export
                            item {
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("تمام چینلز کا موازنہ", style = MaterialTheme.typography.titleSmall)
                                            TextButton(
                                                onClick = { viewModel.syncAllChannels(channels) },
                                                enabled = !isSyncing
                                            ) {
                                                Text("Sync All")
                                            }
                                        }
                                        Text(
                                            viewModel.summarizePortfolio(channels, allSnapshots),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        HorizontalDivider()
                                        channels.forEach { ch ->
                                            val latest = allSnapshots.filter { it.channelId == ch.id }.maxByOrNull { it.dateIso }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(ch.name, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                                Text(
                                                    if (latest != null) {
                                                        "Subs: ${latest.subscribers} | Views: ${latest.totalViews}"
                                                    } else {
                                                        "Not synced"
                                                    },
                                                    style = MaterialTheme.typography.labelSmall
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            item {
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("Export & Share (بغیر کسی API Key کے)", style = MaterialTheme.typography.titleSmall)
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedButton(
                                                onClick = {
                                                    scope.launch {
                                                        val f = viewModel.writeCsvExport(activeChannel, snapshots, videos)
                                                        shareExportFile(context, f, "text/csv", "Share Analytics CSV")
                                                    }
                                                },
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text("Export CSV")
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    scope.launch {
                                                        val f = viewModel.writeJsonExport(activeChannel, snapshots, videos, insights)
                                                        shareExportFile(context, f, "application/json", "Share Analytics JSON")
                                                    }
                                                },
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text("Export JSON")
                                            }
                                        }
                                        Button(
                                            onClick = {
                                                scope.launch {
                                                    val png = viewModel.renderChartPng(activeChannel, rangedSnapshots)
                                                    shareExportFile(context, png, "image/png", "Share Chart Image")
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Share Chart as Image (PNG)")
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

    val vid = inspectedVideo
    if (vid != null && activeChannel != null) {
        val retention = insights.filter { it.category == "RETENTION" }
        AlertDialog(
            onDismissRequest = { inspectedVideo = null },
            title = { Text(vid.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Video ID: ${vid.videoId} (${if (vid.isShort) "Short" else "Long"}, ${vid.durationSeconds}s)", style = MaterialTheme.typography.labelSmall)
                    Text("Views: ${vid.views} | Likes: ${vid.likes} | Comments: ${vid.comments}", style = MaterialTheme.typography.bodySmall)
                    Text("Engagement: ${"%.2f".format(vid.engagementRatePct)}%", style = MaterialTheme.typography.bodySmall)
                    if (!retentionStatus.isNullOrBlank()) {
                        Text(retentionStatus.orEmpty(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    if (retention.isNotEmpty()) {
                        RetentionCurveCanvas(points = retention)
                    }
                    OutlinedButton(
                        onClick = { viewModel.fetchRetentionForVideo(activeChannel, vid) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Retention Curve لائیں (Analytics API)")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { inspectedVideo = null }) {
                    Text("بند کریں")
                }
            }
        )
    }
}

@Composable
private fun KpiCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium)
        }
    }
}

private fun shareExportFile(
    context: android.content.Context,
    file: java.io.File,
    mimeType: String,
    chooserTitle: String
) {
    try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, chooserTitle))
    } catch (e: Exception) {
        Toast.makeText(context, "Share failed: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
    }
}
