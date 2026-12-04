package com.example.domain.diagnostics

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.data.local.ChannelEntity
import com.example.data.network.QuotaManager
import com.example.data.secure.ApiKeyEntry
import com.example.data.secure.ApiProvider
import com.example.data.secure.KeyHealthTester
import com.example.data.secure.KeyTestResult
import com.example.data.secure.SecurePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.InetAddress
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLSocket

enum class TrafficLight {
    GREEN,
    AMBER,
    RED
}

data class ProviderStatusCard(
    val providerId: String,
    val displayName: String,
    val light: TrafficLight,
    val statusLabelUrdu: String,
    val detailUrdu: String,
    val keyCount: Int,
    val usableKeyCount: Int,
    val lastLatencyMs: Long = 0L,
    val lastHttpCode: Int = 0
)

data class DiagnosticCheckResult(
    val id: String,
    val title: String,
    val light: TrafficLight,
    val detail: String,
    val latencyMs: Long = 0L
)

data class ApiErrorMapping(
    val shortUrdu: String,
    val remediationUrdu: String,
    val isQuotaOrRateLimit: Boolean,
    val isAuthFailure: Boolean
)

class ApiDiagnosticsEngine(
    private val context: Context,
    private val securePrefs: SecurePrefs,
    private val quotaManager: QuotaManager
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    fun buildApiStatusCards(
        activeChannel: ChannelEntity?,
        latestTests: Map<String, KeyTestResult> = emptyMap()
    ): List<ProviderStatusCard> {
        val now = System.currentTimeMillis()
        val cards = mutableListOf<ProviderStatusCard>()

        // 1. YouTube OAuth Card (per active channel)
        val hasToken = activeChannel != null && securePrefs.hasValidChannelOAuthToken(
            channelId = activeChannel.id,
            legacyChannelToken = activeChannel.accessToken,
            legacyExpiry = activeChannel.tokenExpiry
        )
        val scopes = if (activeChannel != null) securePrefs.getChannelOAuthScopes(activeChannel.id) else ""
        val webErr = SecurePrefs.validateWebClientId(securePrefs.googleWebClientId)
        val oauthLight = when {
            activeChannel == null -> TrafficLight.RED
            hasToken && webErr == null -> TrafficLight.GREEN
            hasToken || webErr == null -> TrafficLight.AMBER
            else -> TrafficLight.RED
        }
        val oauthStatusUrdu = when (oauthLight) {
            TrafficLight.GREEN -> "سبز (متصل)"
            TrafficLight.AMBER -> "امبر (جزوی کنفیگر)"
            TrafficLight.RED -> "سرخ (غیر متصل)"
        }
        val oauthDetail = when {
            activeChannel == null -> "کوئی فعال چینل منتخب نہیں۔"
            hasToken && webErr == null -> "OAuth ٹوکن فعال (${scopes.ifBlank { "Scopes check Diagnostics سے کریں" }})"
            hasToken -> "OAuth ٹوکن موجود ہے مگر Web Client ID: $webErr"
            else -> "YouTube Upload/Analytics v2 کے لیے Google OAuth ٹوکن درکار ہے۔ (پبلک فیچرز صرف YouTube API Key سے چلتے ہیں)"
        }
        cards.add(
            ProviderStatusCard(
                providerId = "youtube_oauth",
                displayName = "YouTube OAuth & Analytics v2",
                light = oauthLight,
                statusLabelUrdu = oauthStatusUrdu,
                detailUrdu = oauthDetail,
                keyCount = if (hasToken) 1 else 0,
                usableKeyCount = if (hasToken) 1 else 0
            )
        )

        // 2. All configured ApiProviders (YouTube Data API, Gemini, OpenRouter, Groq, DeepSeek, Mistral, Hugging Face, Custom)
        ApiProvider.entries.forEach { provider ->
            val keys = securePrefs.getKeysForProvider(provider.id)
            val health = computeProviderHealthStatus(keys, now)
            val test = latestTests[provider.id]
            val quotaNote = if (provider == ApiProvider.YOUTUBE) {
                " • آج کا کوٹہ: ${quotaManager.getUsedUnits()}/10,000"
            } else ""
            cards.add(
                ProviderStatusCard(
                    providerId = provider.id,
                    displayName = provider.displayName,
                    light = health.light,
                    statusLabelUrdu = health.labelUrdu,
                    detailUrdu = (test?.let { "${it.detail} • ${it.quotaHint}" } ?: health.detailUrdu) + quotaNote,
                    keyCount = keys.size,
                    usableKeyCount = keys.count { it.isUsable(now) },
                    lastLatencyMs = test?.latencyMs ?: 0L,
                    lastHttpCode = test?.httpCode ?: 0
                )
            )
        }
        return cards
    }

    suspend fun testProviderConnection(
        providerId: String,
        activeChannel: ChannelEntity?
    ): KeyTestResult = withContext(Dispatchers.IO) {
        if (providerId == "youtube_oauth") {
            val ch = activeChannel ?: return@withContext KeyTestResult(
                keyId = "oauth", provider = "youtube_oauth", label = "OAuth",
                maskedKey = "N/A", status = ApiKeyEntry.STATUS_INVALID,
                detail = "No active channel selected"
            )
            val token = securePrefs.getChannelOAuthToken(ch.id).ifBlank { ch.accessToken }
            if (token.isBlank()) {
                return@withContext KeyTestResult(
                    keyId = "oauth", provider = "youtube_oauth", label = ch.name,
                    maskedKey = "Missing", status = ApiKeyEntry.STATUS_INVALID,
                    detail = "OAuth Token missing — sign in via Channels tab",
                    httpCode = 401
                )
            }
            val start = System.currentTimeMillis()
            return@withContext try {
                val req = Request.Builder()
                    .url("https://oauth2.googleapis.com/tokeninfo?access_token=$token")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    val latency = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                    val body = securePrefs.redactSecrets(resp.body?.string().orEmpty())
                    if (resp.isSuccessful) {
                        val obj = JSONObject(body)
                        val scopes = obj.optString("scope", "")
                        val expiresIn = obj.optString("expires_in", "")
                        if (scopes.isNotBlank()) securePrefs.setChannelOAuthScopes(ch.id, scopes)
                        KeyTestResult(
                            keyId = "oauth", provider = "youtube_oauth", label = ch.name,
                            maskedKey = "ya29.••••", status = ApiKeyEntry.STATUS_OK,
                            detail = "HTTP ${resp.code} (${latency}ms) • exp ${expiresIn}s",
                            httpCode = resp.code, latencyMs = latency,
                            quotaHint = "Scopes: ${scopes.ifBlank { "none" }}"
                        )
                    } else {
                        val mapped = mapApiErrorToUrdu(resp.code, body, "YouTube OAuth")
                        KeyTestResult(
                            keyId = "oauth", provider = "youtube_oauth", label = ch.name,
                            maskedKey = "ya29.••••", status = ApiKeyEntry.STATUS_INVALID,
                            detail = "HTTP ${resp.code} (${latency}ms)",
                            httpCode = resp.code, latencyMs = latency,
                            quotaHint = "${mapped.shortUrdu} — ${mapped.remediationUrdu}"
                        )
                    }
                }
            } catch (e: Exception) {
                val latency = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                KeyTestResult(
                    keyId = "oauth", provider = "youtube_oauth", label = ch.name,
                    maskedKey = "ya29.••••", status = ApiKeyEntry.STATUS_INVALID,
                    detail = "Network Error (${latency}ms): ${e.javaClass.simpleName}",
                    latencyMs = latency,
                    quotaHint = securePrefs.redactSecrets(e.localizedMessage ?: "Failed")
                )
            }
        }

        val keys = securePrefs.getKeysForProvider(providerId)
        val target = keys.firstOrNull { it.enabled } ?: keys.firstOrNull()
        if (target == null) {
            return@withContext KeyTestResult(
                keyId = "", provider = providerId, label = providerId, maskedKey = "Missing",
                status = ApiKeyEntry.STATUS_INVALID, detail = "No API key added in Settings"
            )
        }
        val res = KeyHealthTester.testKey(target)
        securePrefs.reportKeyResult(providerId, target.id, res.status, res.detail)
        res
    }

    suspend fun runConnectionDiagnostics(activeChannel: ChannelEntity?): List<DiagnosticCheckResult> =
        withContext(Dispatchers.IO) {
            val results = mutableListOf<DiagnosticCheckResult>()

            // 1. Internet connectivity
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val network = cm?.activeNetwork
            val caps = if (network != null) cm.getNetworkCapabilities(network) else null
            val hasInternet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            val isValidated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
            val transport = when {
                caps == null -> "None"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                else -> "Other"
            }
            results.add(
                DiagnosticCheckResult(
                    id = "internet",
                    title = "1. Internet Connectivity",
                    light = when {
                        hasInternet && isValidated -> TrafficLight.GREEN
                        hasInternet -> TrafficLight.AMBER
                        else -> TrafficLight.RED
                    },
                    detail = when {
                        hasInternet && isValidated -> "Connected & validated via $transport"
                        hasInternet -> "Network ($transport) present, awaiting validation"
                        else -> "No active internet connection"
                    }
                )
            )

            // 2. DNS Lookup
            val dnsStart = System.currentTimeMillis()
            val dnsDetail = try {
                val googleIps = InetAddress.getAllByName("www.googleapis.com").take(2).mapNotNull { it.hostAddress }
                val ghIps = InetAddress.getAllByName("api.github.com").take(1).mapNotNull { it.hostAddress }
                val hfIps = InetAddress.getAllByName("huggingface.co").take(1).mapNotNull { it.hostAddress }
                TrafficLight.GREEN to "DNS OK: googleapis=${googleIps.firstOrNull()}, github=${ghIps.firstOrNull()}, hf=${hfIps.firstOrNull()}"
            } catch (e: Exception) {
                TrafficLight.RED to "DNS Lookup failed: ${e.javaClass.simpleName} (${e.localizedMessage})"
            }
            val dnsMs = (System.currentTimeMillis() - dnsStart).coerceAtLeast(1L)
            results.add(DiagnosticCheckResult("dns", "2. DNS Resolution", dnsDetail.first, "${dnsDetail.second} (${dnsMs}ms)", dnsMs))

            // 3. TLS Handshake
            val tlsStart = System.currentTimeMillis()
            val tlsRes = try {
                val factory = javax.net.ssl.SSLSocketFactory.getDefault()
                (factory.createSocket("www.googleapis.com", 443) as SSLSocket).use { socket ->
                    socket.soTimeout = 6000
                    socket.startHandshake()
                    val session = socket.session
                    TrafficLight.GREEN to "TLS OK: ${session.protocol} / ${session.cipherSuite}"
                }
            } catch (e: Exception) {
                TrafficLight.RED to "TLS Handshake failed: ${e.javaClass.simpleName} (${e.localizedMessage})"
            }
            val tlsMs = (System.currentTimeMillis() - tlsStart).coerceAtLeast(1L)
            results.add(DiagnosticCheckResult("tls", "3. TLS 1.2/1.3 Handshake", tlsRes.first, "${tlsRes.second} (${tlsMs}ms)", tlsMs))

            // 4. Host Reachability & Clock Skew
            val hosts = listOf(
                "https://www.googleapis.com/generate_204" to "Google APIs",
                "https://generativelanguage.googleapis.com" to "Gemini Endpoint",
                "https://api.github.com/zen" to "GitHub REST",
                "https://huggingface.co/api/models?limit=1" to "Hugging Face Hub"
            )
            var serverDateHeader: String? = null
            hosts.forEachIndexed { idx, (url, label) ->
                val start = System.currentTimeMillis()
                val (light, detail) = try {
                    client.newCall(Request.Builder().url(url).get().build()).execute().use { resp ->
                        if (idx == 0 && serverDateHeader == null) {
                            serverDateHeader = resp.header("Date")
                        }
                        val ms = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                        val ok = resp.code in 200..499
                        val lvl = if (resp.code in 200..399) TrafficLight.GREEN else TrafficLight.AMBER
                        (if (ok) lvl else TrafficLight.RED) to "$label HTTP ${resp.code} (${ms}ms)"
                    }
                } catch (e: Exception) {
                    val ms = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                    TrafficLight.RED to "$label unreachable (${ms}ms): ${e.javaClass.simpleName}"
                }
                results.add(
                    DiagnosticCheckResult(
                        id = "host_$idx",
                        title = "4.${idx + 1} Reachability: $label",
                        light = light,
                        detail = detail,
                        latencyMs = System.currentTimeMillis() - start
                    )
                )
            }

            // 5. Clock Skew vs Server Date Header
            val clockResult = evaluateClockSkew(serverDateHeader, System.currentTimeMillis())
            results.add(clockResult)

            // 6. Token Scopes & Channel Auth
            if (activeChannel == null) {
                results.add(
                    DiagnosticCheckResult(
                        id = "token_scopes",
                        title = "6. OAuth Token & Scopes",
                        light = TrafficLight.RED,
                        detail = "No active channel selected."
                    )
                )
            } else {
                val tok = securePrefs.getChannelOAuthToken(activeChannel.id).ifBlank { activeChannel.accessToken }
                if (tok.isBlank()) {
                    results.add(
                        DiagnosticCheckResult(
                            id = "token_scopes",
                            title = "6. OAuth Token & Scopes (${activeChannel.name})",
                            light = TrafficLight.AMBER,
                            detail = "OAuth token not signed in (public API key features still work; upload/Analytics v2 require OAuth)."
                        )
                    )
                } else {
                    val scopeRes = testProviderConnection("youtube_oauth", activeChannel)
                    results.add(
                        DiagnosticCheckResult(
                            id = "token_scopes",
                            title = "6. OAuth Token & Scopes (${activeChannel.name})",
                            light = if (scopeRes.status == ApiKeyEntry.STATUS_OK) TrafficLight.GREEN else TrafficLight.RED,
                            detail = securePrefs.redactSecrets("${scopeRes.detail} | ${scopeRes.quotaHint}"),
                            latencyMs = scopeRes.latencyMs
                        )
                    )
                }
            }

            results
        }

    companion object {
        data class ProviderHealthSummary(
            val light: TrafficLight,
            val labelUrdu: String,
            val detailUrdu: String
        )

        fun computeProviderHealthStatus(keys: List<ApiKeyEntry>, nowMillis: Long = System.currentTimeMillis()): ProviderHealthSummary {
            if (keys.isEmpty()) {
                return ProviderHealthSummary(
                    light = TrafficLight.RED,
                    labelUrdu = "سرخ (کلید موجود نہیں)",
                    detailUrdu = "کوئی API کلید شامل نہیں — Settings میں شامل کریں۔"
                )
            }
            val usable = keys.filter { it.isUsable(nowMillis) }
            if (usable.isEmpty()) {
                val cooldownCount = keys.count { it.isInCooldown(nowMillis) }
                return if (cooldownCount > 0) {
                    ProviderHealthSummary(
                        light = TrafficLight.AMBER,
                        labelUrdu = "امبر (Cooldown)",
                        detailUrdu = "تمام کلیدیں عارضی Cooldown میں ہیں ($cooldownCount) — خودکار ریکوری جاری۔"
                    )
                } else {
                    ProviderHealthSummary(
                        light = TrafficLight.RED,
                        labelUrdu = "سرخ (غیر فعال/غلط)",
                        detailUrdu = "کوئی فعال کلید باقی نہیں (${keys.size} کلیدیں ناکام/بند ہیں)۔"
                    )
                }
            }

            val testedOk = usable.count { it.status == ApiKeyEntry.STATUS_OK }
            val hasDegraded = keys.any { it.status == ApiKeyEntry.STATUS_INVALID || it.isInCooldown(nowMillis) }
            return when {
                testedOk > 0 && !hasDegraded -> ProviderHealthSummary(
                    light = TrafficLight.GREEN,
                    labelUrdu = "سبز (OK • ${usable.size}/${keys.size})",
                    detailUrdu = "${testedOk} تصدیق شدہ فعال کلیدیں دستیاب ہیں۔"
                )
                testedOk > 0 -> ProviderHealthSummary(
                    light = TrafficLight.AMBER,
                    labelUrdu = "امبر (${usable.size} فعال / کچھ خراب)",
                    detailUrdu = "${usable.size} کلیدیں فعال ہیں لیکن کچھ cooldown یا invalid ہیں۔"
                )
                else -> ProviderHealthSummary(
                    light = TrafficLight.AMBER,
                    labelUrdu = "امبر (غیر ٹیسٹ شدہ)",
                    detailUrdu = "${usable.size} کلیدیں محفوظ ہیں — تصدیق کے لیے Test دبائیں۔"
                )
            }
        }

        fun mapApiErrorToUrdu(httpCode: Int, responseBody: String, providerLabel: String = "API"): ApiErrorMapping {
            val cleanBody = SecurePrefs.redactRegexSecrets(responseBody)
            val lower = cleanBody.lowercase()
            return when {
                httpCode == 400 && (lower.contains("api key not valid") || lower.contains("keyinvalid")) ->
                    ApiErrorMapping(
                        shortUrdu = "$providerLabel کلید غلط ہے (HTTP 400 Key Invalid)",
                        remediationUrdu = "Settings میں درست API key درج کریں اور Test دبائیں۔",
                        isQuotaOrRateLimit = false,
                        isAuthFailure = true
                    )
                httpCode == 401 ->
                    ApiErrorMapping(
                        shortUrdu = "$providerLabel تصدیق ناکام (HTTP 401 Unauthorized)",
                        remediationUrdu = "OAuth ٹوکن یا API کلید کی میعاد ختم ہے — دوبارہ Sign-In یا کلید اپڈیٹ کریں۔",
                        isQuotaOrRateLimit = false,
                        isAuthFailure = true
                    )
                httpCode == 403 && lower.contains("quotaexceeded") ->
                    ApiErrorMapping(
                        shortUrdu = "$providerLabel یومیہ کوٹہ ختم (HTTP 403 quotaExceeded)",
                        remediationUrdu = "دوسری کلید روٹیٹ کریں یا اگلے دن کوٹہ بحال ہونے کا انتظار کریں۔",
                        isQuotaOrRateLimit = true,
                        isAuthFailure = false
                    )
                httpCode == 403 ->
                    ApiErrorMapping(
                        shortUrdu = "$providerLabel اجازت مسترد (HTTP 403 Forbidden)",
                        remediationUrdu = "Google Cloud Console میں API فعال کریں یا مطلوبہ OAuth scope چیک کریں۔",
                        isQuotaOrRateLimit = false,
                        isAuthFailure = true
                    )
                httpCode == 429 ->
                    ApiErrorMapping(
                        shortUrdu = "$providerLabel ریٹ لمٹ / کوٹہ حد (HTTP 429 Too Many Requests)",
                        remediationUrdu = "15 منٹ Cooldown لگ گیا ہے — دوسری کلید یا متبادل پرووائیڈر استعمال ہوگا۔",
                        isQuotaOrRateLimit = true,
                        isAuthFailure = false
                    )
                httpCode in 500..599 ->
                    ApiErrorMapping(
                        shortUrdu = "$providerLabel سرور خرابی (HTTP $httpCode)",
                        remediationUrdu = "عمدہ طور پر پرووائیڈر سرور عارضی طور پر بند ہے — تھوڑی دیر بعد دوبارہ کوشش کریں۔",
                        isQuotaOrRateLimit = false,
                        isAuthFailure = false
                    )
                httpCode == 0 ->
                    ApiErrorMapping(
                        shortUrdu = "$providerLabel نیٹ ورک/کنکشن خرابی",
                        remediationUrdu = "انٹرنیٹ، DNS یا TLS کنکشن Diagnostics میں چیک کریں۔",
                        isQuotaOrRateLimit = false,
                        isAuthFailure = false
                    )
                else ->
                    ApiErrorMapping(
                        shortUrdu = "$providerLabel خرابی (HTTP $httpCode)",
                        remediationUrdu = cleanBody.take(160).ifBlank { "دوبارہ کوشش کریں۔" },
                        isQuotaOrRateLimit = false,
                        isAuthFailure = false
                    )
            }
        }

        fun evaluateClockSkew(httpDateHeader: String?, localNowMillis: Long): DiagnosticCheckResult {
            if (httpDateHeader.isNullOrBlank()) {
                return DiagnosticCheckResult(
                    id = "clock_skew",
                    title = "5. System Clock Accuracy",
                    light = TrafficLight.AMBER,
                    detail = "Could not compare server Date header (offline or header missing)."
                )
            }
            return try {
                val serverMs = ZonedDateTime.parse(httpDateHeader, DateTimeFormatter.RFC_1123_DATE_TIME)
                    .toInstant().toEpochMilli()
                val diffSec = kotlin.math.abs(localNowMillis - serverMs) / 1000L
                val light = when {
                    diffSec <= 60L -> TrafficLight.GREEN
                    diffSec <= 300L -> TrafficLight.AMBER
                    else -> TrafficLight.RED
                }
                val detail = if (diffSec <= 60L) {
                    "Clock synchronized (skew ${diffSec}s <= 60s)"
                } else {
                    "Clock skew detected: ${diffSec}s (Enable Automatic Date & Time to prevent OAuth/TLS failures)"
                }
                DiagnosticCheckResult("clock_skew", "5. System Clock Accuracy", light, detail)
            } catch (_: Exception) {
                DiagnosticCheckResult(
                    id = "clock_skew",
                    title = "5. System Clock Accuracy",
                    light = TrafficLight.AMBER,
                    detail = "Unable to parse HTTP Date header"
                )
            }
        }

        fun formatDiagnosticsReport(
            checks: List<DiagnosticCheckResult>,
            cards: List<ProviderStatusCard>,
            redactFn: (String) -> String = { SecurePrefs.redactRegexSecrets(it) }
        ): String {
            val raw = buildString {
                appendLine("=== Toon Pilot API & Connection Diagnostics ===")
                appendLine("GeneratedAt: ${java.time.Instant.now()}")
                appendLine()
                appendLine("--- Connection Checks ---")
                checks.forEach { c ->
                    appendLine("[${c.light.name}] ${c.title}: ${c.detail}")
                }
                appendLine()
                appendLine("--- API Provider Status ---")
                cards.forEach { card ->
                    appendLine("[${card.light.name}] ${card.displayName}: ${card.statusLabelUrdu} | ${card.detailUrdu}")
                }
            }
            return redactFn(raw)
        }
    }
}
