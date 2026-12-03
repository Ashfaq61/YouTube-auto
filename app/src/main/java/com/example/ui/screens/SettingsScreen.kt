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
    var youtubeApiKey by remember { mutableStateOf(securePrefs.getApiKey("youtube")) }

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
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (securePrefs.isEncrypted) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.errorContainer
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = if (securePrefs.isEncrypted) {
                                "Secure Storage: Encrypted (AES-256)"
                            } else {
                                "Secure Storage: Fallback Mode (Keystore Warning)"
                            },
                            style = MaterialTheme.typography.titleSmall
                        )
                        if (!securePrefs.isEncrypted && securePrefs.initError != null) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(securePrefs.initError ?: "", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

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
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("API Keys (Encrypted)", style = MaterialTheme.typography.titleMedium)

                        OutlinedTextField(
                            value = openRouterKey,
                            onValueChange = {
                                openRouterKey = it
                                securePrefs.setApiKey("openrouter", it)
                            },
                            label = { Text("OpenRouter API Key") },
                            supportingText = {
                                if (openRouterKey.isBlank()) {
                                    Text("Key missing (کلید موجود نہیں)", color = MaterialTheme.colorScheme.error)
                                } else {
                                    Text("Key configured")
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = youtubeApiKey,
                            onValueChange = {
                                youtubeApiKey = it
                                securePrefs.setApiKey("youtube", it)
                            },
                            label = { Text("YouTube Data API Key") },
                            supportingText = {
                                if (youtubeApiKey.isBlank()) {
                                    Text("Key missing (کلید موجود نہیں)", color = MaterialTheme.colorScheme.error)
                                } else {
                                    Text("Key configured")
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}
