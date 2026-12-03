package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.data.secure.SecurePrefs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(securePrefs: SecurePrefs) {
    var globalKillSwitch by remember { mutableStateOf(securePrefs.globalKillSwitch) }
    var openRouterKey by remember { mutableStateOf(securePrefs.getApiKey("openrouter")) }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Settings & Keys (سیٹنگز)") }) }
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Global Kill Switch (ہنگامی بندش)", style = MaterialTheme.typography.titleMedium)
                            Switch(
                                checked = globalKillSwitch,
                                onCheckedChange = {
                                    globalKillSwitch = it
                                    securePrefs.globalKillSwitch = it
                                }
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("Stops all autonomous publishing and AI agent loops instantly.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("API Keys (Encrypted)", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = openRouterKey,
                            onValueChange = {
                                openRouterKey = it
                                securePrefs.setApiKey("openrouter", it)
                            },
                            label = { Text("OpenRouter API Key") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}
