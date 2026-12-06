package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.AppDatabase
import com.example.data.local.ChannelEntity
import com.example.data.network.QuotaManager
import com.example.data.secure.SecurePrefs
import com.example.domain.auth.ChannelAuthManager
import com.example.domain.auth.ChannelAuthResult
import com.example.domain.auth.TokenHealthState
import com.example.domain.diagnostics.PreflightEngine
import com.example.domain.pipeline.HealerService
import com.example.ui.viewmodel.ChannelViewModel
import kotlinx.coroutines.launch

private fun Context.findActivity(): Activity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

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
    val channelAuthManager = remember { ChannelAuthManager(context, dao, securePrefs) }

    val channels by viewModel.channels.collectAsState(initial = emptyList())
    var showAddDialog by remember { mutableStateOf(false) }
    var refreshAuthTick by remember { mutableIntStateOf(0) }
    var authStatusMessage by remember { mutableStateOf<String?>(null) }
    var pendingAuthChannelId by remember { mutableLongStateOf(-1L) }

    val resolutionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val targetId = pendingAuthChannelId
        if (targetId > 0L) {
            scope.launch {
                authStatusMessage = "Google اجازت کی توثیق ہو رہی ہے..."
                when (val r = channelAuthManager.handleResolutionResult(result.data, targetId)) {
                    is ChannelAuthResult.Success -> {
                        authStatusMessage = r.messageUrdu
                        refreshAuthTick++
                    }
                    is ChannelAuthResult.Failure -> {
                        authStatusMessage = r.errorUrdu
                        refreshAuthTick++
                    }
                    is ChannelAuthResult.ResolutionRequired -> {
                        authStatusMessage = "اضافی منظوری درکار ہے۔"
                    }
                }
            }
        }
    }

    var channelName by remember { mutableStateOf("") }
    var ytChannelId by remember { mutableStateOf("") }
    var niche by remember { mutableStateOf("Urdu Moral Stories") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Multi-Channel Manager (چینلز)") },
                actions = {
                    IconButton(
                        onClick = {
                            scope.launch {
                                authStatusMessage = "Healer & پوسٹ ویریفیکیشن جاری ہے..."
                                val summary = healerService.verifyAndHealChannel(null)
                                authStatusMessage = "Healer: Verified=${summary.verifiedLiveCount}, Recovered=${summary.recoveredStalledCount}, PrivateWarnings=${summary.privateAuditWarnings}"
                            }
                        },
                        modifier = Modifier.testTag("verify_heal_button")
                    ) {
                        Icon(Icons.Default.HealthAndSafety, contentDescription = "Verify & Heal Posts")
                    }
                    IconButton(
                        onClick = { showAddDialog = true },
                        modifier = Modifier.testTag("add_channel_top_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Add Channel")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                modifier = Modifier.testTag("add_channel_fab")
            ) {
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
                        modifier = Modifier.fillMaxWidth().testTag("auth_status_message_card")
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                authStatusMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { authStatusMessage = null }) {
                                Icon(Icons.Default.Close, contentDescription = "Dismiss", modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }

            if (channels.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.fillMaxWidth().padding(top = 24.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp).fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.TvOff, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.outline)
                            Text("کوئی چینل شامل نہیں ہے", style = MaterialTheme.typography.titleMedium)
                            Text("اپنا پہلا YouTube چینل شامل کرنے کے لیے نیچے بٹن دبائیں۔", style = MaterialTheme.typography.bodySmall)
                            Button(onClick = { showAddDialog = true }) {
                                Icon(Icons.Default.Add, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("چینل شامل کریں")
                            }
                        }
                    }
                }
            }

            items(channels) { channel ->
                val authInfo = remember(channel.id, refreshAuthTick) {
                    channelAuthManager.getChannelAuthInfo(channel)
                }

                Card(
                    modifier = Modifier.fillMaxWidth().testTag("channel_card_${channel.id}"),
                    colors = CardDefaults.cardColors(
                        containerColor = if (authInfo.state == TokenHealthState.NEEDS_RELOGIN) {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f)
                        } else {
                            MaterialTheme.colorScheme.surface
                        }
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(channel.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "YouTube ID: ${channel.youtubeChannelId} • Niche: ${channel.niche}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Badge(
                                containerColor = when (authInfo.state) {
                                    TokenHealthState.ACTIVE -> MaterialTheme.colorScheme.primary
                                    TokenHealthState.NEEDS_RELOGIN -> MaterialTheme.colorScheme.error
                                    TokenHealthState.EXPIRED -> MaterialTheme.colorScheme.tertiary
                                    TokenHealthState.UNCONFIGURED -> MaterialTheme.colorScheme.outline
                                }
                            ) {
                                Text(authInfo.state.labelUrdu)
                            }
                        }

                        // Google Account Details
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Default.AccountCircle,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = if (authInfo.accountEmail.isNotBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                            )
                            Text(
                                if (authInfo.accountEmail.isNotBlank()) {
                                    "Google اکاؤنٹ: ${authInfo.accountEmail}"
                                } else {
                                    "کوئی Google اکاؤنٹ منسلک نہیں (One-Tap لاگ اِن درکار ہے)"
                                },
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }

                        Text(
                            authInfo.detailUrdu,
                            style = MaterialTheme.typography.bodySmall,
                            color = when (authInfo.state) {
                                TokenHealthState.ACTIVE -> MaterialTheme.colorScheme.primary
                                TokenHealthState.NEEDS_RELOGIN -> MaterialTheme.colorScheme.error
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )

                        // Scopes & Silent 2D Comedy default mode toggle
                        Text(
                            "مطلوبہ Scopes: youtube.upload (ویڈیو پوسٹنگ), youtube.readonly (پبلک ڈیٹا)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        val silentEnabled = remember(channel.id, refreshAuthTick) {
                            securePrefs.isSilentComedyEnabledForChannel(channel.id)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = silentEnabled,
                                onClick = {
                                    securePrefs.setSilentComedyEnabledForChannel(channel.id, !silentEnabled)
                                    refreshAuthTick++
                                    authStatusMessage = if (!silentEnabled) {
                                        "${channel.name}: Silent 2D Comedy Mode فعال (Voice/Subtitles بند)۔"
                                    } else {
                                        "${channel.name}: Legacy Urdu TTS Mode منتخب۔"
                                    }
                                },
                                leadingIcon = {
                                    Icon(
                                        if (silentEnabled) Icons.Default.VolumeOff else Icons.Default.RecordVoiceOver,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = {
                                    Text(if (silentEnabled) "Silent 2D Comedy (Default ON)" else "Legacy Urdu TTS Mode")
                                },
                                modifier = Modifier.testTag("toggle_silent_comedy_${channel.id}")
                            )
                        }

                        Divider(modifier = Modifier.padding(vertical = 4.dp))

                        // Actions
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            when (authInfo.state) {
                                TokenHealthState.UNCONFIGURED -> {
                                    Button(
                                        onClick = {
                                            val activity = context.findActivity()
                                            if (activity == null) {
                                                authStatusMessage = "Activity دستیاب نہیں ہے۔"
                                                return@Button
                                            }
                                            pendingAuthChannelId = channel.id
                                            scope.launch {
                                                authStatusMessage = "${channel.name}: Google Sign-in شروع ہو رہا ہے..."
                                                when (val res = channelAuthManager.startSignInFlow(activity, channel.id)) {
                                                    is ChannelAuthResult.Success -> {
                                                        authStatusMessage = "${channel.name}: ${res.messageUrdu}"
                                                        refreshAuthTick++
                                                    }
                                                    is ChannelAuthResult.ResolutionRequired -> {
                                                        authStatusMessage = "${channel.name}: تصدیق کی منظوری درکار ہے..."
                                                        resolutionLauncher.launch(res.intentSenderRequest)
                                                    }
                                                    is ChannelAuthResult.Failure -> {
                                                        authStatusMessage = "${channel.name}: ${res.errorUrdu}"
                                                        refreshAuthTick++
                                                    }
                                                }
                                            }
                                        },
                                        modifier = Modifier.weight(1f).testTag("signin_google_button_${channel.id}")
                                    ) {
                                        Icon(Icons.Default.Login, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Sign in with Google")
                                    }
                                }
                                TokenHealthState.NEEDS_RELOGIN, TokenHealthState.EXPIRED -> {
                                    Button(
                                        onClick = {
                                            val activity = context.findActivity()
                                            if (activity == null) {
                                                authStatusMessage = "Activity دستیاب نہیں ہے۔"
                                                return@Button
                                            }
                                            pendingAuthChannelId = channel.id
                                            scope.launch {
                                                authStatusMessage = "${channel.name}: Re-login شروع ہو رہا ہے..."
                                                when (val res = channelAuthManager.startSignInFlow(activity, channel.id)) {
                                                    is ChannelAuthResult.Success -> {
                                                        authStatusMessage = "${channel.name}: ${res.messageUrdu}"
                                                        refreshAuthTick++
                                                    }
                                                    is ChannelAuthResult.ResolutionRequired -> {
                                                        resolutionLauncher.launch(res.intentSenderRequest)
                                                    }
                                                    is ChannelAuthResult.Failure -> {
                                                        authStatusMessage = "${channel.name}: ${res.errorUrdu}"
                                                        refreshAuthTick++
                                                    }
                                                }
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                        modifier = Modifier.weight(1f).testTag("relogin_button_${channel.id}")
                                    ) {
                                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Re-login کریں")
                                    }
                                }
                                TokenHealthState.ACTIVE -> {
                                    OutlinedButton(
                                        onClick = {
                                            val activity = context.findActivity()
                                            if (activity != null) {
                                                pendingAuthChannelId = channel.id
                                                scope.launch {
                                                    val res = channelAuthManager.startSignInFlow(activity, channel.id)
                                                    if (res is ChannelAuthResult.ResolutionRequired) {
                                                        resolutionLauncher.launch(res.intentSenderRequest)
                                                    } else if (res is ChannelAuthResult.Success) {
                                                        authStatusMessage = "${channel.name}: تصدیق تازہ ہو گئی۔"
                                                        refreshAuthTick++
                                                    }
                                                }
                                            }
                                        },
                                        modifier = Modifier.weight(1f).testTag("reauth_button_${channel.id}")
                                    ) {
                                        Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("لاگ اِن درست ہے")
                                    }
                                }
                            }

                            OutlinedButton(
                                onClick = {
                                    val newStatus = if (channel.status == "Active") "Paused" else "Active"
                                    viewModel.updateChannelStatus(channel, newStatus)
                                }
                            ) {
                                Icon(
                                    if (channel.status == "Active") Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(if (channel.status == "Active") "Pause" else "Resume")
                            }

                            if (authInfo.state != TokenHealthState.UNCONFIGURED) {
                                IconButton(
                                    onClick = {
                                        securePrefs.clearChannelOAuthToken(channel.id)
                                        refreshAuthTick++
                                        authStatusMessage = "${channel.name}: Google لاگ آؤٹ کر دیا گیا۔"
                                    },
                                    modifier = Modifier.testTag("logout_channel_${channel.id}")
                                ) {
                                    Icon(Icons.Default.Logout, contentDescription = "Logout Google", tint = MaterialTheme.colorScheme.error)
                                }
                            }

                            IconButton(
                                onClick = { viewModel.deleteChannel(channel) },
                                modifier = Modifier.testTag("delete_channel_${channel.id}")
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete Channel", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }

        if (showAddDialog) {
            AlertDialog(
                onDismissRequest = { showAddDialog = false },
                title = { Text("نیا یوٹیوب چینل شامل کریں") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = channelName,
                            onValueChange = { channelName = it },
                            label = { Text("چینل کا نام (Channel Name)") },
                            modifier = Modifier.fillMaxWidth().testTag("add_channel_name_field")
                        )
                        OutlinedTextField(
                            value = ytChannelId,
                            onValueChange = { ytChannelId = it },
                            label = { Text("YouTube ID (UC... یا @handle)") },
                            modifier = Modifier.fillMaxWidth().testTag("add_channel_ytid_field")
                        )
                        OutlinedTextField(
                            value = niche,
                            onValueChange = { niche = it },
                            label = { Text("موضوع / Niche (مثلاً Urdu Moral Stories)") },
                            modifier = Modifier.fillMaxWidth().testTag("add_channel_niche_field")
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            if (channelName.isNotBlank() && ytChannelId.isNotBlank()) {
                                viewModel.addChannel(channelName.trim(), ytChannelId.trim(), niche.trim(), "Urdu Cartoon Male", 2, 3)
                                channelName = ""
                                ytChannelId = ""
                                showAddDialog = false
                            }
                        },
                        modifier = Modifier.testTag("confirm_add_channel_button")
                    ) {
                        Text("شامل کریں")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showAddDialog = false }) {
                        Text("منسوخ")
                    }
                }
            )
        }
    }
}
