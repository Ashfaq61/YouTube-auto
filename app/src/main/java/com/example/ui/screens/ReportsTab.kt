package com.example.ui.screens

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.reports.ReportType
import com.example.ui.viewmodel.InsightsTools9BViewModel
import java.io.File

@Composable
fun ReportsTab(
    viewModel: InsightsTools9BViewModel,
    onCopyText: (String) -> Unit
) {
    val reports by viewModel.savedReports.collectAsStateWithLifecycle()
    val scheduledEnabled by viewModel.scheduledEnabled.collectAsStateWithLifecycle()
    val savedToken by viewModel.telegramToken.collectAsStateWithLifecycle()
    val savedChatId by viewModel.telegramChatId.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    val context = LocalContext.current
    var selectedType by remember { mutableStateOf(ReportType.WEEKLY) }
    var showTelegramConfig by remember { mutableStateOf(false) }
    var botTokenInput by remember(savedToken) { mutableStateOf(savedToken) }
    var chatIdInput by remember(savedChatId) { mutableStateOf(savedChatId) }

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
                        "Reports Center (PDF / CSV / Scheduled)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "تمام رپورٹس صرف Room کے اصل محفوظ ڈیٹا سے بنتی ہیں۔ PDF میں Noto Nastaliq Urdu RTL فونٹ استعمال ہوتا ہے۔",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ReportType.entries.forEach { rt ->
                            FilterChip(
                                selected = selectedType == rt,
                                onClick = { selectedType = rt },
                                label = { Text(rt.labelUrdu) }
                            )
                        }
                    }

                    Button(
                        onClick = { viewModel.generateReport(selectedType) },
                        enabled = !isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("generate_report_button")
                    ) {
                        Icon(Icons.Default.Description, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("${selectedType.labelUrdu} تیار کریں")
                    }

                    HorizontalDivider()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Scheduled Daily Reports (WorkManager)", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "روزانہ خودکار رپورٹ + Notification / Telegram",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = scheduledEnabled,
                            onCheckedChange = { viewModel.toggleScheduledReports(it) }
                        )
                    }

                    TextButton(onClick = { showTelegramConfig = !showTelegramConfig }) {
                        Text(if (showTelegramConfig) "Telegram سیٹنگز چھپائیں" else "Telegram الرٹ سیٹنگز (اختیاری)")
                    }

                    if (showTelegramConfig) {
                        OutlinedTextField(
                            value = botTokenInput,
                            onValueChange = { botTokenInput = it },
                            label = { Text("Telegram Bot Token (Encrypted)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = chatIdInput,
                            onValueChange = { chatIdInput = it },
                            label = { Text("Telegram Chat ID") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedButton(
                            onClick = { viewModel.saveTelegramConfig(botTokenInput, chatIdInput) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Telegram سیٹنگز محفوظ کریں")
                        }
                    }
                }
            }
        }

        item {
            Text("Reports History (${reports.size})", style = MaterialTheme.typography.titleSmall)
        }

        if (reports.isEmpty()) {
            item {
                Text(
                    "ابھی کوئی رپورٹ محفوظ نہیں — اوپر سے کسی بھی قسم کی رپورٹ تیار کریں۔",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(reports) { report ->
                val reportEnum = ReportType.entries.firstOrNull { it.id == report.reportType } ?: ReportType.DAILY
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(report.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        if (report.summaryUrdu.isNotBlank()) {
                            Text(report.summaryUrdu, style = MaterialTheme.typography.bodySmall)
                        }
                        Text(
                            report.bodyMarkdown.take(500),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = {
                                    viewModel.exportReportPdf(report) { file ->
                                        shareViaFileProvider(context, file, "application/pdf", report.title)
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("PDF")
                            }
                            OutlinedButton(
                                onClick = {
                                    viewModel.exportReportCsv(report) { file ->
                                        shareViaFileProvider(context, file, "text/csv", report.title)
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.TableChart, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("CSV")
                            }
                            OutlinedButton(
                                onClick = { viewModel.generateReport(reportEnum) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Regen")
                            }
                            IconButton(onClick = { onCopyText(report.bodyMarkdown) }) {
                                Icon(Icons.Default.ContentCopy, contentDescription = "Copy Report")
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun shareViaFileProvider(context: Context, file: File, mimeType: String, title: String) {
    try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "رپورٹ شیئر کریں"))
    } catch (_: Exception) {}
}
