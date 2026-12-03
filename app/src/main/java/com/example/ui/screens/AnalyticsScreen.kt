package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalyticsScreen() {
    Scaffold(
        topBar = { TopAppBar(title = { Text("Monetization & YPP Tracker (مونیٹائزیشن)") }) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("YouTube Partner Program (YPP) Progress", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("Subscribers: 0 / 1,000", style = MaterialTheme.typography.bodyMedium)
                        LinearProgressIndicator(progress = { 0.0f }, modifier = Modifier.fillMaxWidth())
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Public Watch Hours: 0 / 4,000", style = MaterialTheme.typography.bodyMedium)
                        LinearProgressIndicator(progress = { 0.0f }, modifier = Modifier.fillMaxWidth())
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Shorts Views (90 days): 0 / 10M", style = MaterialTheme.typography.bodyMedium)
                        LinearProgressIndicator(progress = { 0.0f }, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}
