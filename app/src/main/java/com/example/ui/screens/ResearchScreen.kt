package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddToQueue
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.viewmodel.ResearchViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResearchScreen(viewModel: ResearchViewModel) {
    val channels by viewModel.channels.collectAsState()
    var selectedChannelId by remember(channels) { mutableLongStateOf(channels.firstOrNull()?.id ?: 0L) }
    var searchQuery by remember { mutableStateOf("Urdu moral stories cartoon") }
    val outliers by viewModel.outliers.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()
    val actionMessage by viewModel.actionMessage.collectAsState()

    Scaffold(
        topBar = { TopAppBar(title = { Text("Viral Research Agent (وائرل ریسرچ)") }) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "YouTube Public Read API Quota: ${viewModel.usedQuota} / 10,000 units",
                            style = MaterialTheme.typography.titleSmall
                        )
                        if (channels.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(channels) { ch ->
                                    FilterChip(
                                        selected = selectedChannelId == ch.id,
                                        onClick = { selectedChannelId = ch.id },
                                        label = { Text(ch.name) }
                                    )
                                }
                            }
                        }
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            label = { Text("اردو موضوع / کی ورڈ (Search Topic)") },
                            modifier = Modifier.fillMaxWidth().testTag("research_query_field")
                        )
                        Button(
                            onClick = { viewModel.searchTrends(searchQuery, selectedChannelId) },
                            enabled = !isLoading,
                            modifier = Modifier.fillMaxWidth().testTag("research_search_button")
                        ) {
                            Icon(Icons.Default.Search, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("وائرل آؤٹ لائرز اور موضوعات تلاش کریں")
                        }
                    }
                }
            }

            if (isLoading) {
                item {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            }

            if (!actionMessage.isNullOrBlank()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            actionMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            if (errorMessage != null) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = errorMessage ?: "",
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }

            if (!isLoading && errorMessage == null && outliers.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.fillMaxWidth().testTag("research_empty_card")
                    ) {
                        Text(
                            "کوئی ڈیٹا نہیں (No data) — یوٹیوب کے حقیقی آؤٹ لائرز دیکھنے کے لیے اوپر سرچ کریں۔",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }

            items(outliers) { item ->
                Card(modifier = Modifier.fillMaxWidth().testTag("outlier_card_${item.videoId}")) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(item.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            Badge(
                                containerColor = if (item.isNovelTopic) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                            ) {
                                Text(if (item.isNovelTopic) "Novel Topic" else "Similar")
                            }
                        }
                        Text("چینل: ${item.channelTitle}", style = MaterialTheme.typography.bodySmall)
                        Text(
                            "Views: ${item.views} • رفتار: ${"%.1f".format(item.viewsPerHour)} views/hr • Engagement: ${"%.2f".format(item.engagementPct)}%",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            item.recommendedAngleUrdu,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { viewModel.sendOutlierToProductionQueue(selectedChannelId, item, "Short") },
                                enabled = !isLoading
                            ) {
                                Icon(Icons.Default.AddToQueue, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Short کہانی بنائیں")
                            }
                            OutlinedButton(
                                onClick = { viewModel.sendOutlierToProductionQueue(selectedChannelId, item, "Long") },
                                enabled = !isLoading
                            ) {
                                Text("Long کہانی بنائیں")
                            }
                        }
                    }
                }
            }
        }
    }
}
