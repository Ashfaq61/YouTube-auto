package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.data.local.ChannelEntity
import com.example.ui.viewmodel.ChannelViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelsScreen(viewModel: ChannelViewModel) {
    val channels by viewModel.channels.collectAsState(initial = emptyList())
    var showAddDialog by remember { mutableStateOf(false) }

    var channelName by remember { mutableStateOf("") }
    var ytChannelId by remember { mutableStateOf("") }
    var niche by remember { mutableStateOf("Urdu Moral Stories") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Multi-Channel Manager (چینلز)") },
                actions = {
                    IconButton(onClick = { showAddDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = "Add Channel")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAddDialog = true }) {
                Icon(Icons.Default.Add, contentDescription = "Add Channel")
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(channels) { channel ->
                Card(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(channel.name, style = MaterialTheme.typography.titleMedium)
                            Badge { Text(channel.status) }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("Niche: ${channel.niche}", style = MaterialTheme.typography.bodyMedium)
                        Text("YouTube ID: ${channel.youtubeChannelId}", style = MaterialTheme.typography.bodySmall)
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val newStatus = if (channel.status == "Active") "Paused" else "Active"
                                    viewModel.updateChannelStatus(channel, newStatus)
                                }
                            ) {
                                Icon(
                                    if (channel.status == "Active") Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = null
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (channel.status == "Active") "Pause" else "Resume")
                            }
                            IconButton(onClick = { viewModel.deleteChannel(channel) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }

        if (showAddDialog) {
            AlertDialog(
                onDismissRequest = { showAddDialog = false },
                title = { Text("Add YouTube Channel") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = channelName,
                            onValueChange = { channelName = it },
                            label = { Text("Channel Name") }
                        )
                        OutlinedTextField(
                            value = ytChannelId,
                            onValueChange = { ytChannelId = it },
                            label = { Text("YouTube Channel ID") }
                        )
                        OutlinedTextField(
                            value = niche,
                            onValueChange = { niche = it },
                            label = { Text("Niche (e.g. Urdu Moral Stories)") }
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            if (channelName.isNotBlank() && ytChannelId.isNotBlank()) {
                                viewModel.addChannel(channelName, ytChannelId, niche, "Urdu Cartoon Male", 2, 3)
                                channelName = ""
                                ytChannelId = ""
                                showAddDialog = false
                            }
                        }
                    ) {
                        Text("Add")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showAddDialog = false }) {
                        Text("Cancel")
                    }
                }
            )
        }
    }
}
