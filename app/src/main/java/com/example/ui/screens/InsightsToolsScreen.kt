package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Assistant
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.reports.ReportType
import com.example.ui.viewmodel.InsightsTools9BViewModel
import com.example.ui.viewmodel.InsightsTools9CViewModel
import com.example.ui.viewmodel.InsightsToolsViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InsightsToolsScreen(
    viewModel: InsightsToolsViewModel,
    viewModel9B: InsightsTools9BViewModel,
    viewModel9C: InsightsTools9CViewModel,
    onOpenSettings: () -> Unit = {}
) {
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val isBusyA by viewModel.isBusy.collectAsStateWithLifecycle()
    val isBusyB by viewModel9B.isBusy.collectAsStateWithLifecycle()
    val isBusyC by viewModel9C.isBusy.collectAsStateWithLifecycle()
    val statusA by viewModel.statusMessage.collectAsStateWithLifecycle()
    val statusB by viewModel9B.statusMessage.collectAsStateWithLifecycle()
    val statusC by viewModel9C.statusMessage.collectAsStateWithLifecycle()
    val errA by viewModel.errorMessage.collectAsStateWithLifecycle()
    val errB by viewModel9B.errorMessage.collectAsStateWithLifecycle()
    val errC by viewModel9C.errorMessage.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        viewModel.refreshActiveChannel()
        viewModel9B.refreshActiveChannel()
        viewModel9C.refreshActiveChannelAndStatus()
    }

    val isBusy = isBusyA || isBusyB || isBusyC
    val activeError = when {
        selectedTab <= 2 -> errA
        selectedTab <= 5 -> errB
        else -> errC
    }
    val activeStatus = when {
        selectedTab <= 2 -> statusA
        selectedTab <= 5 -> statusB
        else -> statusC
    }

    Column(modifier = Modifier.fillMaxSize()) {
        val tabs = listOf(
            "Channel Analyzer" to Icons.Default.Analytics,
            "Video Intel" to Icons.Default.SmartDisplay,
            "Competitors" to Icons.Default.CompareArrows,
            "SEO Engine" to Icons.Default.AutoFixHigh,
            "AI Assistant" to Icons.Default.Assistant,
            "Reports" to Icons.Default.Description,
            "API & Diagnostics" to Icons.Default.HealthAndSafety,
            "Tools Market" to Icons.Default.Storefront
        )

        PrimaryScrollableTabRow(
            selectedTabIndex = selectedTab.coerceIn(0, tabs.lastIndex),
            edgePadding = 12.dp
        ) {
            tabs.forEachIndexed { idx, (label, icon) ->
                Tab(
                    selected = selectedTab == idx,
                    onClick = { viewModel.selectTab(idx) },
                    modifier = Modifier.testTag("insights_tab_$idx"),
                    text = { Text(label) },
                    icon = { Icon(icon, contentDescription = label) }
                )
            }
        }

        if (isBusy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        if (selectedTab <= 2 && !viewModel.hasYoutubeKey()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "Not connected: پبلک تجزیہ کے لیے Settings میں YouTube Data API Key شامل کریں۔",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onOpenSettings) {
                        Text("Settings")
                    }
                }
            }
        }

        activeError?.let { err ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Text(
                    err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        activeStatus?.let { msg ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Text(
                    msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        when (selectedTab) {
            0 -> ChannelAnalyzerTab(
                viewModel = viewModel,
                onCopyText = { copyToClipboard(context, it) }
            )
            1 -> VideoIntelligenceTab(
                viewModel = viewModel,
                onCopyText = { copyToClipboard(context, it) },
                onShareText = { sharePlainText(context, "Video SEO Suggestions", it) }
            )
            2 -> CompetitorIntelTab(
                viewModel = viewModel,
                onCopyText = { copyToClipboard(context, it) },
                onShareText = { sharePlainText(context, "Competitor & Opportunity Report", it) },
                onOpenUrl = { url -> openExternalUrl(context, url) }
            )
            3 -> SeoEngineTab(
                viewModel = viewModel9B,
                onCopyText = { copyToClipboard(context, it) },
                onShareText = { sharePlainText(context, "Toon Pilot SEO Package", it) }
            )
            4 -> AiAssistantTab(
                viewModel = viewModel9B,
                onConfirmAnalyzeChannel = { channelQuery ->
                    viewModel.selectTab(0)
                    if (channelQuery.isNotBlank()) viewModel.analyzeChannel(channelQuery)
                },
                onConfirmGenerateTitles = { topic ->
                    viewModel9B.prefillSeoTopic(topic)
                    viewModel.selectTab(3)
                },
                onConfirmCreateReport = {
                    viewModel9B.generateReport(ReportType.WEEKLY)
                    viewModel.selectTab(5)
                }
            )
            5 -> ReportsTab(
                viewModel = viewModel9B,
                onCopyText = { copyToClipboard(context, it) }
            )
            6 -> ApiHealthDiagnosticsTab(
                viewModel = viewModel9C,
                onOpenSettings = onOpenSettings,
                onCopyText = { copyToClipboard(context, it) }
            )
            else -> AiToolsMarketplaceTab(
                viewModel = viewModel9C,
                onOpenUrl = { url -> openExternalUrl(context, url) }
            )
        }
    }
}

private fun copyToClipboard(context: Context, text: String) {
    try {
        val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cb.setPrimaryClip(ClipData.newPlainText("Toon Pilot", text))
        Toast.makeText(context, "کاپی ہو گیا!", Toast.LENGTH_SHORT).show()
    } catch (_: Exception) {}
}

private fun sharePlainText(context: Context, subject: String, body: String) {
    try {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
        }
        context.startActivity(Intent.createChooser(intent, "شیئر کریں"))
    } catch (_: Exception) {}
}

private fun openExternalUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: Exception) {}
}
