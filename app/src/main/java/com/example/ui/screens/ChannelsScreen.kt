package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.data.local.AppDatabase
import com.example.data.local.ChannelEntity
import com.example.data.network.QuotaManager
import com.example.data.secure.KeyHealthTester
import com.example.data.secure.SecurePrefs
import com.example.domain.diagnostics.PreflightEngine
import com.example.domain.pipeline.HealerService
import com.example.ui.viewmodel.ChannelViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelsScreen(viewModel: ChannelViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val securePrefs = remember { SecurePrefs(context) }
    val dao = remember { AppDatabase.getDatabase(context).appDao() }
    val quotaManager = remember { QuotaManager(context) }
    val preflightEngine = remember { PreflightEngine(context, dao, securePrefs, quotaManager) }
    val healerService = remember { HealerService(context, dao, securePrefs, quotaManager) }

    val channels by viewModel.channels.collectAsState(initial = emptyList())
    var showAddDialog by remember { mutableStateOf(false) }
    var refreshAuthTick by remember { mutableIntStateOf(0) }
    var authStatusMessage by remember { mutableStateOf<String?>(null) }

    var tokenDialogChannel by remember { mutableStateOf<ChannelEntity?>(null) }
    var oauthTokenInput by remember { mutableStateOf("") }

    var channelName by remember { mutableStateOf("") }
    var ytChannelId by remember { mutableStateOf("") }
    var niche by remember { mutableStateOf("Urdu Moral Stories") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Multi-Channel Manager (چینلز)") },
                actions = {
                    IconButton(onClick = {
                        scope.launch {
                            authStatusMessage = "Healer & پوسٹ ویریفیکیشن جاری ہے..."
                            val summary = healerService.verifyAndHealChannel(null)
                            authStatusMessage = "Healer: Verified=${summary.verifiedLiveCount}, Recovered=${summary.recoveredStalledCount}, PrivateWarnings=${summary.privateAuditWarnings}"
                        }
                    }) {
                        Icon(Icons.Default.HealthAndSafety, contentDescription = "Verify & Heal Posts")
                    }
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
            if (!authStatusMessage.isNullOrBlank()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            authStatusMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            items(channels) { channel ->
                val hasValidToken = remember(channel.id, refreshAuthTick) {
                    securePrefs.hasValidChannelOAuthToken(channel.id, channel.accessToken, channel.tokenExpiry)
                }
                val scopes = remember(channel.id, refreshAuthTick) {
                    securePrefs.getChannelOAuthScopes(channel.id)
                }

                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(channel.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            Badge(
                                containerColor = if (hasValidToken) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            ) {
                                Text(if (hasValidToken) "Auth OK" else "Token Missing")
                            }
                        }
                        Text("Niche: ${channel.niche} • Status: ${channel.status}", style = MaterialTheme.typography.bodyMedium)
                        Text("YouTube ID: ${channel.youtubeChannelId}", style = MaterialTheme.typography.bodySmall)
                        if (scopes.isNotBlank()) {
                            Text(
                                "OAuth Scopes: $scopes",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            Text(
                                "Scopes ابھی تصدیق نہیں ہوئے (youtube.upload, yt-analytics.readonly, youtube.force-ssl)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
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
                            OutlinedButton(
                                onClick = {
                                    oauthTokenInput = ""
                                    tokenDialogChannel = channel
                                }
                            ) {
                                Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Token")
                            }
                            IconButton(onClick = { viewModel.deleteChannel(channel) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TextButton(onClick = {
                                scope.launch {
                                    authStatusMessage = "${channel.name}: Google Re-Login شروع ہو رہا ہے..."
                                    val res = KeyHealthTester.testGoogleSignIn(context, securePrefs.googleWebClientId)
                                    authStatusMessage = "${channel.name} Re-Login: ${res.message}"
                                    refreshAuthTick++
                                }
                            }) {
                                Text("Re-Login")
                            }
                            TextButton(onClick = {
                                scope.launch {
                                    authStatusMessage = "${channel.name}: Scopes چیک ہو رہے ہیں..."
                                    authStatusMessage = "${channel.name}: ${preflightEngine.inspectOAuthTokenScopes(channel.id)}"
                                    refreshAuthTick++
                                }
                            }) {
                                Text("Verify Scopes")
                            }
                            TextButton(onClick = {
                                scope.launch {
                                    val res = healerService.verifyAndHealChannel(channel)
                                    authStatusMessage = "${channel.name} Verify/Heal: Verified=${res.verifiedLiveCount}, Recovered=${res.recoveredStalledCount}"
                                }
                            }) {
                                Text("Verify Posts")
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
                            label = { Text("YouTube Channel ID (UC... or @handle)") }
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
                                viewModel.addChannel(channelName.trim(), ytChannelId.trim(), niche.trim(), "Urdu Cartoon Male", 2, 3)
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

        val targetCh = tokenDialogChannel
        if (targetCh != null) {
            AlertDialog(
                onDismissRequest = { tokenDialogChannel = null },
                title = { Text("OAuth Token: ${targetCh.name}") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "youtube.upload / yt-analytics.readonly / youtube.force-ssl کے لیے OAuth Access Token درج کریں (EncryptedSharedPreferences میں محفوظ ہوگا)۔",
                            style = MaterialTheme.typography.bodySmall
                        )
                        OutlinedTextField(
                            value = oauthTokenInput,
                            onValueChange = { oauthTokenInput = it.replace("\n", "").replace("\r", "").trim() },
                            label = { Text("OAuth Access Token") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        if (oauthTokenInput.isNotBlank()) {
                            securePrefs.setChannelOAuthToken(targetCh.id, oauthTokenInput)
                            tokenDialogChannel = null
                            refreshAuthTick++
                            scope.launch {
                                authStatusMessage = "${targetCh.name}: ${preflightEngine.inspectOAuthTokenScopes(targetCh.id)}"
                                refreshAuthTick++
                            }
                        }
                    }) {
                        Text("Save & Verify")
                    }
                },
                dismissButton = {
                    Row {
                        if (securePrefs.hasValidChannelOAuthToken(targetCh.id, targetCh.accessToken, targetCh.tokenExpiry)) {
                            TextButton(onClick = {
                                securePrefs.clearChannelOAuthToken(targetCh.id)
                                tokenDialogChannel = null
                                refreshAuthTick++
                            }) {
                                Text("Clear", color = MaterialTheme.colorScheme.error)
                            }
                        }
                        TextButton(onClick = { tokenDialogChannel = null }) {
                            Text("Cancel")
                        }
                    }
                }
            )
        }
    }
}
