package com.example.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.secure.KeyHealthTester
import com.example.data.secure.SecurePrefs
import com.example.domain.diagnostics.PreflightAction
import com.example.domain.diagnostics.StepState
import com.example.ui.viewmodel.DashboardViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreflightScreen(
    viewModel: DashboardViewModel,
    onBack: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenChannels: () -> Unit = {},
    onOpenJobInPipeline: (Long) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val channels by viewModel.channels.collectAsState()
    val selectedChannelId by viewModel.selectedChannelId.collectAsState()
    val checks by viewModel.preflightChecks.collectAsState()
    val uploadSteps by viewModel.testUploadSteps.collectAsState()
    val isRunningUpload by viewModel.isRunningTestUpload.collectAsState()
    val lastTestJobId by viewModel.lastTestJobId.collectAsState()

    val activeChannel = channels.firstOrNull { it.id == selectedChannelId } ?: channels.firstOrNull()
    var showTokenDialog by remember { mutableStateOf(false) }
    var oauthTokenInput by remember { mutableStateOf("") }
    var signInFeedback by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        viewModel.refreshDashboard()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("کیوں پوسٹ نہیں ہوئی؟ (Pre-flight)") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.refreshDashboard() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Re-check")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Channel Selector
            item {
                Text("چینل منتخب کریں:", style = MaterialTheme.typography.titleSmall)
                Spacer(modifier = Modifier.height(6.dp))
                if (channels.isEmpty()) {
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
                            Text(
                                "ابھی کوئی چینل شامل نہیں ہے۔",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            TextButton(onClick = onOpenChannels) {
                                Text("چینل شامل کریں")
                            }
                        }
                    }
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(channels) { ch ->
                            FilterChip(
                                selected = activeChannel?.id == ch.id,
                                onClick = { viewModel.selectChannel(ch.id) },
                                label = { Text("${ch.name} (${ch.status})") }
                            )
                        }
                    }
                }
            }

            // Summary Score Card
            item {
                val passCount = checks.count { it.passed }
                val failCount = checks.size - passCount
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (failCount == 0) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "چیک لسٹ خلاصہ: $passCount PASS • $failCount FAIL",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            if (failCount == 0) {
                                "یہ چینل پوسٹنگ کے لیے مکمل تیار ہے!"
                            } else {
                                "نیچے سرخ (FAIL) آئٹمز درست کریں تاکہ خودکار پوسٹنگ شروع ہو سکے۔"
                            },
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            // 15-Second Test Short & Unlisted Upload Runner Card
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("لائیو 15s Short اینڈ-ٹو-اینڈ ٹیسٹ", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "یہ ٹیسٹ Dry-Run کو صرف اس ٹیسٹ کے لیے بائی پاس کر کے 15 سیکنڈ کی 2D کارٹون Short (H.264 + AAC) بنائے گا، FILE_CHECK کرے گا اور YouTube پر Unlisted اپلوڈ کر کے تمام 12 مراحل دکھائے گا۔",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Button(
                            onClick = { viewModel.runTestVideoAndUnlistedUpload(activeChannel) },
                            enabled = !isRunningUpload,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("run_test_upload_button")
                        ) {
                            if (isRunningUpload) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("15s ٹیسٹ Short پائپ لائن جاری ہے...")
                            } else {
                                Icon(Icons.Default.CloudUpload, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Test video banao aur Unlisted upload karo")
                            }
                        }

                        if (lastTestJobId != null) {
                            OutlinedButton(
                                onClick = { onOpenJobInPipeline(lastTestJobId!!) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Timeline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Pipeline اسکرین میں ویڈیو اور ٹائم لائن دیکھیں (#$lastTestJobId)")
                            }
                        }

                        if (uploadSteps.isNotEmpty()) {
                            HorizontalDivider()
                            uploadSteps.forEach { step ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    when (step.state) {
                                        StepState.PENDING -> Icon(Icons.Default.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.outline)
                                        StepState.RUNNING -> CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                        StepState.PASS -> Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        StepState.FAIL -> Icon(Icons.Default.Error, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(step.titleUrdu, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            step.detailUrdu,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (step.state == StepState.FAIL) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 9 PASS / FAIL Checklist Items
            items(checks) { item ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (item.passed) {
                            MaterialTheme.colorScheme.surface
                        } else {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                item.titleUrdu,
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f)
                            )
                            Badge(
                                containerColor = if (item.passed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            ) {
                                Text(item.statusLabel)
                            }
                        }
                        Text(item.detailUrdu, style = MaterialTheme.typography.bodySmall)

                        if (item.id == "google_token" && signInFeedback != null) {
                            Text(
                                signInFeedback.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        when (item.actionType) {
                            PreflightAction.CONFIGURE_TOKEN -> {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    item {
                                        OutlinedButton(onClick = { showTokenDialog = true }) {
                                            Text("OAuth Token سیٹ کریں")
                                        }
                                    }
                                    item {
                                        OutlinedButton(onClick = {
                                            if (activeChannel != null) {
                                                scope.launch {
                                                    signInFeedback = "Scopes چیک ہو رہے ہیں..."
                                                    signInFeedback = viewModel.verifyChannelScopes(activeChannel.id)
                                                }
                                            }
                                        }) {
                                            Text("Scopes چیک")
                                        }
                                    }
                                    item {
                                        OutlinedButton(onClick = {
                                            scope.launch {
                                                val res = KeyHealthTester.testGoogleSignIn(
                                                    context,
                                                    viewModel.securePrefs.googleWebClientId
                                                )
                                                signInFeedback = res.message
                                            }
                                        }) {
                                            Text("Sign-In ٹیسٹ")
                                        }
                                    }
                                }
                            }
                            PreflightAction.OPEN_SETTINGS -> {
                                OutlinedButton(onClick = onOpenSettings) {
                                    Text("Settings کھولیں")
                                }
                            }
                            PreflightAction.OPEN_CHANNELS -> {
                                OutlinedButton(onClick = onOpenChannels) {
                                    Text("Channels کھولیں")
                                }
                            }
                            PreflightAction.TOGGLE_REVIEW_MODE -> {
                                val currentMode = viewModel.securePrefs.reviewMode
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(
                                        listOf(
                                            SecurePrefs.REVIEW_DRY_RUN,
                                            SecurePrefs.REVIEW_SEMI_AUTO,
                                            SecurePrefs.REVIEW_FULL_AUTO
                                        )
                                    ) { mode ->
                                        FilterChip(
                                            selected = currentMode == mode,
                                            onClick = { viewModel.setReviewMode(mode) },
                                            label = { Text(mode) }
                                        )
                                    }
                                }
                            }
                            PreflightAction.OPEN_BATTERY_SETTINGS -> {
                                if (!item.passed) {
                                    OutlinedButton(onClick = {
                                        try {
                                            context.startActivity(
                                                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                            )
                                        } catch (_: Exception) {}
                                    }) {
                                        Text("Battery Settings کھولیں")
                                    }
                                }
                            }
                            PreflightAction.NONE -> {}
                        }
                    }
                }
            }
        }
    }

    if (showTokenDialog && activeChannel != null) {
        AlertDialog(
            onDismissRequest = { showTokenDialog = false },
            title = { Text("OAuth Access Token (${activeChannel.name})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "یوٹیوب اپلوڈ (youtube.upload scope) کے لیے OAuth2 Access Token درج کریں۔ یہ EncryptedSharedPreferences میں محفوظ ہوگا اور کسی لاگ میں ظاہر نہیں ہوگا۔",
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
                        viewModel.saveChannelOAuthToken(activeChannel.id, oauthTokenInput)
                        oauthTokenInput = ""
                        showTokenDialog = false
                    }
                }) {
                    Text("محفوظ کریں")
                }
            },
            dismissButton = {
                Row {
                    if (viewModel.securePrefs.hasValidChannelOAuthToken(activeChannel.id, activeChannel.accessToken, activeChannel.tokenExpiry)) {
                        TextButton(onClick = {
                            viewModel.clearChannelOAuthToken(activeChannel.id)
                            showTokenDialog = false
                        }) {
                            Text("حذف کریں", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    TextButton(onClick = { showTokenDialog = false }) {
                        Text("منسوخ")
                    }
                }
            }
        )
    }
}
