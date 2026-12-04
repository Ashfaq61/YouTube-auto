package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.diagnostics.TrafficLight
import com.example.ui.viewmodel.InsightsTools9CViewModel

@Composable
fun ApiHealthDiagnosticsTab(
    viewModel: InsightsTools9CViewModel,
    onOpenSettings: () -> Unit,
    onCopyText: (String) -> Unit
) {
    val activeChannel by viewModel.activeChannel.collectAsStateWithLifecycle()
    val providerCards by viewModel.providerCards.collectAsStateWithLifecycle()
    val diagnosticsChecks by viewModel.diagnosticsChecks.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.refreshActiveChannelAndStatus()
    }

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
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("API اسٹیٹس ڈیش بورڈ اور کنکشن تشخیص", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "فعال چینل: ${activeChannel?.name ?: "None"} • بغیر کسی کلید کے پبلک فیچرز: YouTube Autocomplete کی ورڈز، محفوظ ڈیٹا پر SEO آڈٹ اسکور، CSV/PDF رپورٹس اور لوکل Dry-Run ویڈیو رینڈر۔ صرف YouTube API Key سے چینل/ویڈیو/حریف تجزیہ چلتا ہے۔",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { viewModel.runFullDiagnostics() },
                            enabled = !isBusy,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("run_full_diagnostics_btn")
                        ) {
                            Icon(Icons.Default.NetworkCheck, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Diagnostics چلائیں")
                        }
                        OutlinedButton(
                            onClick = { onCopyText(viewModel.buildRedactedDiagnosticsText()) },
                            modifier = Modifier.testTag("copy_diagnostics_btn")
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy Redacted Diagnostics")
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Copy Redacted")
                        }
                    }
                    TextButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Settings میں API کلیدیں / Hugging Face / OAuth شامل کریں")
                    }
                }
            }
        }

        if (diagnosticsChecks.isNotEmpty()) {
            item {
                Text("Connection Diagnostics (انٹرنیٹ، DNS، TLS، کلاک، Scopes)", style = MaterialTheme.typography.titleSmall)
            }
            items(diagnosticsChecks) { chk ->
                val container = when (chk.light) {
                    TrafficLight.GREEN -> MaterialTheme.colorScheme.secondaryContainer
                    TrafficLight.AMBER -> MaterialTheme.colorScheme.tertiaryContainer
                    TrafficLight.RED -> MaterialTheme.colorScheme.errorContainer
                }
                Card(
                    colors = CardDefaults.cardColors(containerColor = container),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(chk.title, style = MaterialTheme.typography.titleSmall)
                            Text(chk.detail, style = MaterialTheme.typography.bodySmall)
                        }
                        Badge { Text(chk.light.name) }
                    }
                }
            }
        }

        item {
            Text("پرووائیڈر اسٹیٹس لائٹس (Green / Amber / Red)", style = MaterialTheme.typography.titleSmall)
        }

        items(providerCards, key = { it.providerId }) { card ->
            val badgeColor = when (card.light) {
                TrafficLight.GREEN -> MaterialTheme.colorScheme.primary
                TrafficLight.AMBER -> MaterialTheme.colorScheme.tertiary
                TrafficLight.RED -> MaterialTheme.colorScheme.error
            }
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(card.displayName, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${card.statusLabelUrdu} • کلیدیں: ${card.usableKeyCount}/${card.keyCount}",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        Badge(containerColor = badgeColor) {
                            Text(card.light.name)
                        }
                    }
                    Text(card.detailUrdu, style = MaterialTheme.typography.bodySmall)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.testSingleProvider(card.providerId) },
                            enabled = !isBusy,
                            modifier = Modifier.testTag("test_provider_${card.providerId}")
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Test Connection")
                        }
                    }
                }
            }
        }
    }
}
