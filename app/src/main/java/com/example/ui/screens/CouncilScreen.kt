package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.ui.viewmodel.CouncilViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CouncilScreen(viewModel: CouncilViewModel) {
    var topicInput by remember { mutableStateOf("") }
    val sessions by viewModel.sessions.collectAsState(initial = emptyList())

    Scaffold(
        topBar = { TopAppBar(title = { Text("AI Council & Strategy (اے آئی کونسل)") }) }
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
                        Text("Consult AI Council", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = topicInput,
                            onValueChange = { topicInput = it },
                            label = { Text("Enter strategic question / dilemma") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = {
                                if (topicInput.isNotBlank()) {
                                    viewModel.consult(topicInput)
                                    topicInput = ""
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Groups, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Consult Council Experts")
                        }
                    }
                }
            }

            item {
                Text("Council Session History", style = MaterialTheme.typography.titleMedium)
            }

            items(sessions) { session ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Topic: ${session.topic}", style = MaterialTheme.typography.titleSmall)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("Verdict: ${session.judgeVerdict}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(session.actionTaken, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
