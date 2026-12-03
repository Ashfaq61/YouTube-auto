package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogsScreen() {
    Scaffold(
        topBar = { TopAppBar(title = { Text("System Logs (لاگز)") }) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("[INFO] YT AutoPilot 2 initialized successfully.", style = MaterialTheme.typography.bodyMedium)
                        Text("[INFO] Room Database ready with channelId partitioning.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
