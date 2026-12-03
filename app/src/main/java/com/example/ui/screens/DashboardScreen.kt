package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.data.local.ChannelEntity
import com.example.data.secure.SecurePrefs

@Composable
fun DashboardScreen(
    channels: List<ChannelEntity>,
    securePrefs: SecurePrefs? = null,
    onOpenSettings: () -> Unit = {}
) {
    val activeChannel = channels.firstOrNull()
    val brokenProviders = remember(securePrefs) {
        securePrefs?.getBrokenProvidersWarning().orEmpty()
    }
    val hasAnyKey = remember(securePrefs) {
        securePrefs?.getAllKeys()?.any { it.isUsable() } ?: true
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Toon Pilot - CEO Brain", style = MaterialTheme.typography.titleLarge)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Autonomous Urdu 2D-Cartoon Channel Manager", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        if (brokenProviders.isNotEmpty() || !hasAnyKey) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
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
                            Text(
                                text = "⚠️ Key Health Warning",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = if (brokenProviders.isNotEmpty()) {
                                    "کوئی فعال key کام نہیں کر رہی: ${brokenProviders.joinToString(", ")}"
                                } else {
                                    "کوئی API key سیٹ نہیں ہے؛ Settings میں key شامل کریں۔"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        TextButton(onClick = onOpenSettings) {
                            Text("Settings")
                        }
                    }
                }
            }
        }

        item {
            Text("Active Channel: ${activeChannel?.name ?: "No Channel Added"}", style = MaterialTheme.typography.titleMedium)
            if (activeChannel != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Niche: ${activeChannel.niche}", style = MaterialTheme.typography.bodyLarge)
                        Text("Posting Plan: ${activeChannel.postingPlanShorts} Shorts/day, ${activeChannel.postingPlanLong} Long/week", style = MaterialTheme.typography.bodyMedium)
                        Text("Status: ${activeChannel.status}", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Card(modifier = Modifier.weight(1.0f)) {
                    Column(modifier = Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Videocam, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Today's Queue", style = MaterialTheme.typography.titleSmall)
                        Text("2 Shorts / 0 Long", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Card(modifier = Modifier.weight(1.0f)) {
                    Column(modifier = Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("API Quota", style = MaterialTheme.typography.titleSmall)
                        Text("1,240 / 10,000", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Verified, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Variety & Compliance Engine", style = MaterialTheme.typography.titleMedium)
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("All scripts checked against StoryBank similarity threshold. Zero template penalty protection active.", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
