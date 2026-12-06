package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.view.WindowManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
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
import com.example.data.secure.*
import com.example.domain.clips.SupoClipConfig
import com.example.domain.clips.SupoClipRestClient
import com.example.domain.clips.SupoClipResult
import com.example.domain.freeai.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    securePrefs: SecurePrefs,
    onOpenApiDiagnostics: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var globalKillSwitch by remember { mutableStateOf(securePrefs.globalKillSwitch) }
    var flagSecureEnabled by remember { mutableStateOf(securePrefs.flagSecureEnabled) }
    var excludeSecretsOnExport by remember { mutableStateOf(securePrefs.excludeSecretsOnExport) }

    // Google Web Client ID & Sign-In test
    var webClientId by remember { mutableStateOf(securePrefs.googleWebClientId) }
    val webClientIdError = SecurePrefs.validateWebClientId(webClientId)
    var isTestingSignIn by remember { mutableStateOf(false) }
    var signInResult by remember { mutableStateOf<SignInTestResult?>(null) }

    // Provider order & Gemini rotation
    var providerOrder by remember { mutableStateOf(securePrefs.getProviderOrder()) }
    var geminiRotationMode by remember { mutableStateOf(securePrefs.geminiRotationMode) }

    // Keys per provider state
    var refreshTrigger by remember { mutableIntStateOf(0) }
    val keysByProvider = remember(refreshTrigger) {
        ApiProvider.entries.associate { it.id to securePrefs.getKeysForProvider(it.id) }
    }

    // Track revealed keys by keyId
    val revealedKeys = remember { mutableStateMapOf<String, Boolean>() }

    // Test all keys state
    var isTestingAll by remember { mutableStateOf(false) }
    var allTestResults by remember { mutableStateOf<List<KeyTestResult>>(emptyList()) }
    var singleTestMessage by remember { mutableStateOf<String?>(null) }

    // Add Key Dialog state
    var addKeyProvider by remember { mutableStateOf<ApiProvider?>(null) }
    var newKeyLabel by remember { mutableStateOf("") }
    var newKeyValue by remember { mutableStateOf("") }
    var newCustomBaseUrl by remember { mutableStateOf("https://api.openai.com/v1") }
    var newCustomModel by remember { mutableStateOf("gpt-4o-mini") }

    // SupoClip Self-Hosted REST Server (Part C)
    var supoclipServerUrl by remember { mutableStateOf(securePrefs.supoclipServerUrl) }
    var supoclipApiKey by remember { mutableStateOf(securePrefs.supoclipApiKey) }
    var revealSupoclipKey by remember { mutableStateOf(false) }
    var isTestingSupoclip by remember { mutableStateOf(false) }
    var supoclipTestResult by remember { mutableStateOf<String?>(null) }

    // Zero Paid API / Free AI Engine Mode ($0.00 Guard)
    var freeAiModeEnabled by remember { mutableStateOf(securePrefs.freeAiModeEnabled) }
    var preferredImageModel by remember { mutableStateOf(securePrefs.preferredFreeImageModelId) }
    var preferredVideoModel by remember { mutableStateOf(securePrefs.preferredFreeVideoModelId) }
    var hfZeroGpuSpaceUrl by remember { mutableStateOf(securePrefs.hfZeroGpuSpaceUrl) }
    var freeComfyUiUrl by remember { mutableStateOf(securePrefs.freeComfyUiUrl) }
    var kaggleUsername by remember { mutableStateOf(securePrefs.kaggleUsername) }
    var kaggleApiKey by remember { mutableStateOf(securePrefs.kaggleApiKey) }
    var revealKaggleKey by remember { mutableStateOf(false) }
    var colabBridgeUrl by remember { mutableStateOf(securePrefs.colabBridgeUrl) }
    var isProbingFreeGpus by remember { mutableStateOf(false) }
    var freeGpuProbeResults by remember { mutableStateOf<List<FreeQuotaStatus>>(emptyList()) }

    // Apply FLAG_SECURE when SettingsScreen is open and flagSecureEnabled is true
    DisposableEffect(flagSecureEnabled) {
        val window = (context as? Activity)?.window
        if (flagSecureEnabled) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Settings & Keys (سیٹنگز اور کلیدیں)") }) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Storage Security Status & Safety Switches
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("App Signing Fingerprints (دستخطی فنگرپرنٹس)", style = MaterialTheme.typography.titleMedium)
                        Text("Google Cloud Android OAuth client SHA-1 matching:", style = MaterialTheme.typography.bodySmall)

                        val appSha1 = remember {
                            try {
                                val pm = context.packageManager
                                val packageName = context.packageName
                                val signatures = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                                    val psi = pm.getPackageInfo(packageName, android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES)
                                    psi.signingInfo?.apkContentsSigners ?: psi.signingInfo?.signingCertificateHistory
                                } else {
                                    @Suppress("DEPRECATION")
                                    val psi = pm.getPackageInfo(packageName, android.content.pm.PackageManager.GET_SIGNATURES)
                                    psi.signatures
                                }
                                val certBytes = signatures?.firstOrNull()?.toByteArray()
                                if (certBytes != null) {
                                    val md = java.security.MessageDigest.getInstance("SHA-1")
                                    val sha1Hex = md.digest(certBytes).joinToString(":") { "%02X".format(it) }
                                    val md256 = java.security.MessageDigest.getInstance("SHA-256")
                                    val sha256Hex = md256.digest(certBytes).joinToString(":") { "%02X".format(it) }
                                    "SHA-1: $sha1Hex\nSHA-256: $sha256Hex"
                                } else {
                                    "Signature not found via PackageManager"
                                }
                            } catch (e: Exception) {
                                "Error reading signature: ${e.localizedMessage}"
                            }
                        }

                        Text(
                            text = appSha1,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )

                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                        OutlinedButton(
                            onClick = {
                                val clip = android.content.ClipData.newPlainText("App Signing SHA-1", appSha1)
                                clipboard?.setPrimaryClip(clip)
                            }
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Copy Signatures (فنگرپرنٹ کاپی کریں)")
                        }
                    }
                }
            }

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
                                "Key Safety: EncryptedSharedPreferences (AES-256) Active"
                            } else {
                                "Key Safety: Fallback Mode (Keystore Warning)"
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
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Safety & Privacy Controls (حفاظتی سیٹنگز)", style = MaterialTheme.typography.titleMedium)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Global Kill Switch (ہنگامی بندش)", style = MaterialTheme.typography.bodyLarge)
                                Text("تمام خودکار اپلوڈ اور ایجنٹس فوراً بند کریں", style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(
                                checked = globalKillSwitch,
                                onCheckedChange = {
                                    globalKillSwitch = it
                                    securePrefs.globalKillSwitch = it
                                }
                            )
                        }

                        HorizontalDivider()

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Screenshot Block (FLAG_SECURE)", style = MaterialTheme.typography.bodyLarge)
                                Text("سیٹنگز اسکرین کا اسکرین شاٹ کالا آئے گا", style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(
                                checked = flagSecureEnabled,
                                onCheckedChange = {
                                    flagSecureEnabled = it
                                    securePrefs.flagSecureEnabled = it
                                }
                            )
                        }

                        HorizontalDivider()

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Exclude Secrets on Export", style = MaterialTheme.typography.bodyLarge)
                                Text("بیک اپ/ایکسپورٹ اور لاگز میں API keys شامل نہ کریں", style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(
                                checked = excludeSecretsOnExport,
                                onCheckedChange = {
                                    excludeSecretsOnExport = it
                                    securePrefs.excludeSecretsOnExport = it
                                }
                            )
                        }

                        HorizontalDivider()

                        var skillEngineEnabled by remember { mutableStateOf(securePrefs.isFeatureEnabled("feature_skill_engine", true)) }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Feature Flag: Skill Engine", style = MaterialTheme.typography.bodyLarge)
                                Text("ایجنٹس کے لیے SKILL.md پلگ ان سکلز فعال کریں", style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(
                                checked = skillEngineEnabled,
                                onCheckedChange = {
                                    skillEngineEnabled = it
                                    securePrefs.setFeatureEnabled("feature_skill_engine", it)
                                }
                            )
                        }

                        HorizontalDivider()

                        var experimentLabEnabled by remember { mutableStateOf(securePrefs.isFeatureEnabled("feature_experiment_lab", true)) }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Feature Flag: Experiment Lab", style = MaterialTheme.typography.bodyLarge)
                                Text("Bandit A/B تجربات اور 70/30 مکس پالیسی فعال کریں", style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(
                                checked = experimentLabEnabled,
                                onCheckedChange = {
                                    experimentLabEnabled = it
                                    securePrefs.setFeatureEnabled("feature_experiment_lab", it)
                                }
                            )
                        }
                    }
                }
            }

            // 2. YouTube / Google Sign-In Fields
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("YouTube / Google Sign-In", style = MaterialTheme.typography.titleMedium)

                        Text(
                            text = "نوٹ: اینڈرائیڈ کلائنٹ کے لیے الگ فیلڈ کی ضرورت نہیں، وہ پیکیج نیم اور SHA1 سے خودکار کام کرتا ہے۔ نیچے صرف Web Client ID درج کریں۔",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )

                        OutlinedTextField(
                            value = webClientId,
                            onValueChange = { input ->
                                val clean = input.replace("\n", "").replace("\r", "").trim()
                                webClientId = clean
                                securePrefs.googleWebClientId = clean
                            },
                            label = { Text("Google Web Client ID (serverClientId)") },
                            placeholder = { Text("xxxx.apps.googleusercontent.com") },
                            isError = webClientIdError != null,
                            supportingText = {
                                if (webClientIdError != null) {
                                    Text(webClientIdError, color = MaterialTheme.colorScheme.error)
                                } else {
                                    Text("Valid Web Client ID")
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Button(
                            onClick = {
                                scope.launch {
                                    isTestingSignIn = true
                                    signInResult = KeyHealthTester.testGoogleSignIn(context, webClientId)
                                    isTestingSignIn = false
                                }
                            },
                            enabled = !isTestingSignIn,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (isTestingSignIn) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text("Test sign-in (سائن ان ٹیسٹ کریں)")
                        }

                        signInResult?.let { result ->
                            Text(
                                text = result.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (result.success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            // 3. Key Health ("Test all keys")
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Key Health Monitor (کلیدوں کی جانچ)", style = MaterialTheme.typography.titleMedium)

                        Button(
                            onClick = {
                                scope.launch {
                                    isTestingAll = true
                                    val allKeys = securePrefs.getAllKeys().filter { it.enabled }
                                    val results = mutableListOf<KeyTestResult>()
                                    for (entry in allKeys) {
                                        val res = KeyHealthTester.testKey(entry)
                                        securePrefs.reportKeyResult(entry.provider, entry.id, res.status, res.detail)
                                        results.add(res)
                                    }
                                    allTestResults = results
                                    refreshTrigger++
                                    isTestingAll = false
                                }
                            },
                            enabled = !isTestingAll,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Verified, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (isTestingAll) "Testing Keys..." else "Test all keys (سب کلیدیں ٹیسٹ کریں)")
                        }

                        singleTestMessage?.let { msg ->
                            Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }

                        if (allTestResults.isNotEmpty()) {
                            HorizontalDivider()
                            allTestResults.forEach { r ->
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("${r.provider.uppercase()} (${r.label}: ${r.maskedKey})", style = MaterialTheme.typography.bodySmall)
                                        Text(
                                            "${r.status} • ${r.detail}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (r.status == ApiKeyEntry.STATUS_OK) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                        )
                                    }
                                    if (r.quotaHint.isNotBlank()) {
                                        Text(r.quotaHint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = onOpenApiDiagnostics,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.NetworkCheck, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("API Status Dashboard & Diagnostics کھولیں")
                        }
                    }
                }
            }

            // 3B. SupoClip Self-Hosted REST Server (Part C)
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("SupoClip Clip Engine (Self-Hosted REST API)", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "نوٹ: صرف ذاتی چینلز کے لیے (Noncommercial / Own Channels Only)۔ AssemblyAI اور LLM کلیدیں آپ کے SupoClip سرور پر رہتی ہیں۔",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = supoclipServerUrl,
                            onValueChange = { input ->
                                val clean = input.replace("\n", "").replace("\r", "").trim()
                                supoclipServerUrl = clean
                                securePrefs.supoclipServerUrl = clean
                            },
                            label = { Text("SupoClip Server URL") },
                            placeholder = { Text("https://supoclip.yourdomain.com") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = if (revealSupoclipKey) supoclipApiKey else SecurePrefs.maskKey(supoclipApiKey),
                            onValueChange = { input ->
                                if (revealSupoclipKey || supoclipApiKey.isEmpty()) {
                                    val clean = input.replace("\n", "").replace("\r", "").trim()
                                    supoclipApiKey = clean
                                    securePrefs.supoclipApiKey = clean
                                }
                            },
                            label = { Text("SupoClip API Key (sk_...)") },
                            placeholder = { Text("sk_...") },
                            readOnly = !revealSupoclipKey && supoclipApiKey.isNotEmpty(),
                            trailingIcon = {
                                IconButton(onClick = { revealSupoclipKey = !revealSupoclipKey }) {
                                    Icon(
                                        if (revealSupoclipKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = "Reveal SupoClip Key"
                                    )
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                scope.launch {
                                    isTestingSupoclip = true
                                    val client = SupoClipRestClient(redactor = { securePrefs.redactSecrets(it) })
                                    val res = client.checkConnection(SupoClipConfig(supoclipServerUrl, supoclipApiKey))
                                    supoclipTestResult = when (res) {
                                        is SupoClipResult.Success -> "متصل (OK): سرور پر ${res.data} tasks ملے"
                                        is SupoClipResult.Blocked -> res.reasonUrdu
                                        is SupoClipResult.Error -> "ناکام: ${res.message}"
                                    }
                                    isTestingSupoclip = false
                                }
                            },
                            enabled = !isTestingSupoclip,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (isTestingSupoclip) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text("Test SupoClip Connection (GET /tasks/)")
                        }
                        supoclipTestResult?.let { msg ->
                            Text(
                                msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (msg.startsWith("متصل")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            // 3C. Zero Paid API / Free AI Engine Mode ($0.00 Guard)
            item {
                Card(modifier = Modifier.fillMaxWidth().testTag("settings_free_ai_card")) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Zero Paid API / Free AI Engine ($0.00)", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Runway / Kling / Veo / Midjourney blocked. Open-weight models + free GPU adapters only.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = freeAiModeEnabled,
                                onCheckedChange = {
                                    freeAiModeEnabled = it
                                    securePrefs.freeAiModeEnabled = it
                                    if (it) securePrefs.freeAiSpendingLimitUsd = 0.0
                                },
                                modifier = Modifier.testTag("free_ai_mode_switch")
                            )
                        }

                        Text(
                            "Spending Cap: $${"%.2f".format(securePrefs.freeAiSpendingLimitUsd)} (Zero-Spend Protection Active)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )

                        Text("Default Free Image Model:", style = MaterialTheme.typography.labelMedium)
                        val imageModels = remember {
                            FreeAiModelCatalog.catalog.filter { it.category == AiModelCategory.IMAGE_GENERATION }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(imageModels) { spec ->
                                val shortName = spec.modelId.substringAfterLast('/')
                                FilterChip(
                                    selected = preferredImageModel == spec.modelId,
                                    onClick = {
                                        preferredImageModel = spec.modelId
                                        securePrefs.preferredFreeImageModelId = spec.modelId
                                    },
                                    label = { Text("$shortName (${spec.licenseSpdx})") }
                                )
                            }
                        }

                        Text("Default Free Video / Animation Model:", style = MaterialTheme.typography.labelMedium)
                        val videoModels = remember {
                            FreeAiModelCatalog.catalog.filter { it.category == AiModelCategory.VIDEO_GENERATION }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(videoModels) { spec ->
                                val shortName = spec.modelId.substringAfterLast('/')
                                FilterChip(
                                    selected = preferredVideoModel == spec.modelId,
                                    onClick = {
                                        preferredVideoModel = spec.modelId
                                        securePrefs.preferredFreeVideoModelId = spec.modelId
                                    },
                                    label = { Text("$shortName (${spec.licenseSpdx})") }
                                )
                            }
                        }

                        OutlinedTextField(
                            value = hfZeroGpuSpaceUrl,
                            onValueChange = { input ->
                                val clean = input.replace("\n", "").trim()
                                hfZeroGpuSpaceUrl = clean
                                securePrefs.hfZeroGpuSpaceUrl = clean
                            },
                            label = { Text("HF ZeroGPU Space URL (Gradio)") },
                            placeholder = { Text("https://username-z-image-turbo.hf.space") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("hf_zerogpu_url_field")
                        )

                        OutlinedTextField(
                            value = freeComfyUiUrl,
                            onValueChange = { input ->
                                val clean = input.replace("\n", "").trim()
                                freeComfyUiUrl = clean
                                securePrefs.freeComfyUiUrl = clean
                            },
                            label = { Text("Free / Self-Hosted ComfyUI URL") },
                            placeholder = { Text("http://127.0.0.1:8188") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("free_comfyui_url_field")
                        )

                        OutlinedTextField(
                            value = kaggleUsername,
                            onValueChange = { input ->
                                val clean = input.replace("\n", "").trim()
                                kaggleUsername = clean
                                securePrefs.kaggleUsername = clean
                            },
                            label = { Text("Kaggle Username (Optional Free 30h/wk GPU)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = if (revealKaggleKey) kaggleApiKey else SecurePrefs.maskKey(kaggleApiKey),
                            onValueChange = { input ->
                                if (revealKaggleKey || kaggleApiKey.isEmpty()) {
                                    val clean = input.replace("\n", "").trim()
                                    kaggleApiKey = clean
                                    securePrefs.kaggleApiKey = clean
                                }
                            },
                            label = { Text("Kaggle API Key") },
                            readOnly = !revealKaggleKey && kaggleApiKey.isNotEmpty(),
                            trailingIcon = {
                                IconButton(onClick = { revealKaggleKey = !revealKaggleKey }) {
                                    Icon(
                                        if (revealKaggleKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = "Reveal Kaggle Key"
                                    )
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = colabBridgeUrl,
                            onValueChange = { input ->
                                val clean = input.replace("\n", "").trim()
                                colabBridgeUrl = clean
                                securePrefs.colabBridgeUrl = clean
                            },
                            label = { Text("Google Colab Free T4 Tunnel URL (Optional)") },
                            placeholder = { Text("https://xxxx.trycloudflare.com") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Button(
                            onClick = {
                                scope.launch {
                                    isProbingFreeGpus = true
                                    val hfToken = securePrefs.getNextActiveKey(ApiProvider.HUGGINGFACE.id)?.key.orEmpty()
                                    val cfg = FreeGpuEndpointConfig(
                                        hfZeroGpuSpaceUrl = hfZeroGpuSpaceUrl,
                                        hfToken = hfToken,
                                        kaggleUsername = kaggleUsername,
                                        kaggleApiKey = kaggleApiKey,
                                        colabBridgeUrl = colabBridgeUrl,
                                        freeComfyUiUrl = freeComfyUiUrl,
                                        spendingLimitUsd = securePrefs.freeAiSpendingLimitUsd,
                                        freeAiModeEnabled = freeAiModeEnabled
                                    )
                                    val adapters = listOf(
                                        FreeComfyUiAdapter(),
                                        HfZeroGpuAdapter(),
                                        KaggleNotebookAdapter(),
                                        GoogleColabAdapter()
                                    )
                                    freeGpuProbeResults = withContext(Dispatchers.IO) {
                                        adapters.map { it.probeAvailability(cfg) }
                                    }
                                    isProbingFreeGpus = false
                                }
                            },
                            enabled = !isProbingFreeGpus,
                            modifier = Modifier.fillMaxWidth().testTag("settings_probe_free_gpus_button")
                        ) {
                            if (isProbingFreeGpus) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text("Probe Free Compute ($0.00)")
                        }

                        if (freeGpuProbeResults.isNotEmpty()) {
                            freeGpuProbeResults.forEach { st ->
                                Text(
                                    "• ${st.provider.displayName}: ${if (st.available) "READY (${st.hardwareLabel})" else st.detail}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (st.available) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // 4. Provider Fallback Order
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("AI Provider Fallback Order (ترتیب)", style = MaterialTheme.typography.titleMedium)
                        Text("اگر ایک پرووائیڈر ناکام ہو تو اگلے پرووائیڈر پر منتقل ہوگا:", style = MaterialTheme.typography.bodySmall)

                        providerOrder.forEachIndexed { index, providerId ->
                            val providerName = ApiProvider.fromId(providerId)?.displayName ?: providerId
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("${index + 1}. $providerName", style = MaterialTheme.typography.bodyMedium)
                                Row {
                                    IconButton(
                                        onClick = {
                                            if (index > 0) {
                                                val updated = providerOrder.toMutableList()
                                                val item = updated.removeAt(index)
                                                updated.add(index - 1, item)
                                                providerOrder = updated
                                                securePrefs.setProviderOrder(updated)
                                            }
                                        },
                                        enabled = index > 0
                                    ) {
                                        Icon(Icons.Default.ArrowUpward, contentDescription = "Move Up")
                                    }
                                    IconButton(
                                        onClick = {
                                            if (index < providerOrder.lastIndex) {
                                                val updated = providerOrder.toMutableList()
                                                val item = updated.removeAt(index)
                                                updated.add(index + 1, item)
                                                providerOrder = updated
                                                securePrefs.setProviderOrder(updated)
                                            }
                                        },
                                        enabled = index < providerOrder.lastIndex
                                    ) {
                                        Icon(Icons.Default.ArrowDownward, contentDescription = "Move Down")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 5. Multiple API Keys per Provider
            items(ApiProvider.entries) { provider ->
                val keys = keysByProvider[provider.id].orEmpty()
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(provider.displayName, style = MaterialTheme.typography.titleMedium)
                                if (provider == ApiProvider.YOUTUBE) {
                                    Text(
                                        "نوٹ: صرف Read/Search کے لیے؛ اپلوڈ OAuth سے ہوتا ہے",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                } else if (provider == ApiProvider.HUGGINGFACE) {
                                    Text(
                                        "نوٹ: Hugging Face Hub سرچ و ماڈل جائزہ کے لیے (آپشنل)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }
                            FilledTonalButton(
                                onClick = {
                                    newKeyLabel = "${provider.displayName} #${keys.size + 1}"
                                    newKeyValue = ""
                                    addKeyProvider = provider
                                }
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Add key")
                            }
                        }

                        if (provider == ApiProvider.GEMINI) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Rotation:", style = MaterialTheme.typography.bodySmall)
                                FilterChip(
                                    selected = geminiRotationMode == SecurePrefs.ROTATION_ROUND_ROBIN,
                                    onClick = {
                                        geminiRotationMode = SecurePrefs.ROTATION_ROUND_ROBIN
                                        securePrefs.geminiRotationMode = SecurePrefs.ROTATION_ROUND_ROBIN
                                    },
                                    label = { Text("Round-Robin") }
                                )
                                FilterChip(
                                    selected = geminiRotationMode == SecurePrefs.ROTATION_FIRST_WORKING,
                                    onClick = {
                                        geminiRotationMode = SecurePrefs.ROTATION_FIRST_WORKING
                                        securePrefs.geminiRotationMode = SecurePrefs.ROTATION_FIRST_WORKING
                                    },
                                    label = { Text("First Working") }
                                )
                            }
                            Text(
                                "429/Quota پر خودکار اگلی key استعمال ہوگی اور ناکام key کو 15 منٹ cooldown ملے گا۔",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }

                        if (keys.isEmpty()) {
                            Text(
                                "Key missing (کوئی کلید شامل نہیں)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        } else {
                            keys.forEach { entry ->
                                val isRevealed = revealedKeys[entry.id] == true
                                val displayKey = if (isRevealed) entry.key else SecurePrefs.maskKey(entry.key)
                                val statusLabel = if (entry.isInCooldown()) {
                                    "Cooldown (${entry.remainingCooldownMinutes()}m)"
                                } else {
                                    entry.status
                                }

                                Surface(
                                    tonalElevation = 2.dp,
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(entry.label, style = MaterialTheme.typography.titleSmall)
                                                Text(displayKey, style = MaterialTheme.typography.bodySmall)
                                                if (provider == ApiProvider.CUSTOM) {
                                                    Text(
                                                        "${entry.baseUrl} | ${entry.modelName}",
                                                        style = MaterialTheme.typography.labelSmall
                                                    )
                                                }
                                            }
                                            Badge { Text(statusLabel) }
                                        }

                                        Spacer(modifier = Modifier.height(6.dp))

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Switch(
                                                    checked = entry.enabled,
                                                    onCheckedChange = { enabled ->
                                                        securePrefs.updateKey(entry.copy(enabled = enabled))
                                                        refreshTrigger++
                                                    }
                                                )
                                                IconButton(onClick = {
                                                    revealedKeys[entry.id] = !isRevealed
                                                }) {
                                                    Icon(
                                                        if (isRevealed) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                                        contentDescription = "Reveal/Hide Key"
                                                    )
                                                }
                                            }

                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                OutlinedButton(
                                                    onClick = {
                                                        scope.launch {
                                                            singleTestMessage = "Testing ${entry.label}..."
                                                            val res = KeyHealthTester.testKey(entry)
                                                            securePrefs.reportKeyResult(entry.provider, entry.id, res.status, res.detail)
                                                            val hintPart = if (res.quotaHint.isNotBlank()) " • ${res.quotaHint}" else ""
                                                            singleTestMessage = "${entry.label}: ${res.status} (${res.detail}$hintPart)"
                                                            refreshTrigger++
                                                        }
                                                    }
                                                ) {
                                                    Text("Test")
                                                }
                                                IconButton(onClick = {
                                                    securePrefs.deleteKey(entry.provider, entry.id)
                                                    refreshTrigger++
                                                }) {
                                                    Icon(
                                                        Icons.Default.Delete,
                                                        contentDescription = "Delete Key",
                                                        tint = MaterialTheme.colorScheme.error
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Add Key Dialog
        val targetProvider = addKeyProvider
        if (targetProvider != null) {
            AlertDialog(
                onDismissRequest = { addKeyProvider = null },
                title = { Text("Add ${targetProvider.displayName} Key") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = newKeyLabel,
                            onValueChange = { newKeyLabel = it },
                            label = { Text("Label (نام)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = newKeyValue,
                            onValueChange = { input ->
                                newKeyValue = input.replace("\n", "").replace("\r", "").trim()
                            },
                            label = { Text("API Key") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (targetProvider == ApiProvider.CUSTOM) {
                            OutlinedTextField(
                                value = newCustomBaseUrl,
                                onValueChange = { newCustomBaseUrl = it.trim() },
                                label = { Text("Base URL") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = newCustomModel,
                                onValueChange = { newCustomModel = it.trim() },
                                label = { Text("Model Name") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val cleanKey = newKeyValue.trim()
                            if (cleanKey.isNotEmpty()) {
                                securePrefs.addKey(
                                    ApiKeyEntry(
                                        provider = targetProvider.id,
                                        label = newKeyLabel.trim().ifBlank { "Key" },
                                        key = cleanKey,
                                        baseUrl = if (targetProvider == ApiProvider.CUSTOM) newCustomBaseUrl.trim() else "",
                                        modelName = if (targetProvider == ApiProvider.CUSTOM) newCustomModel.trim() else ""
                                    )
                                )
                                refreshTrigger++
                                addKeyProvider = null
                            }
                        }
                    ) {
                        Text("Save")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { addKeyProvider = null }) {
                        Text("Cancel")
                    }
                }
            )
        }
    }
}
