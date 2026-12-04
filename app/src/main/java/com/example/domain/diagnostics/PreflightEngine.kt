package com.example.domain.diagnostics

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.PowerManager
import android.os.StatFs
import com.example.data.local.AppDao
import com.example.data.local.ChannelEntity
import com.example.data.local.PipelineStepEntity
import com.example.data.local.QueueEntity
import com.example.data.network.QuotaManager
import com.example.data.secure.ApiProvider
import com.example.data.secure.SecurePrefs
import com.example.domain.pipeline.PipelineRunner
import com.example.domain.pipeline.PipelineSteps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

enum class PreflightAction {
    NONE,
    OPEN_SETTINGS,
    OPEN_CHANNELS,
    CONFIGURE_TOKEN,
    TOGGLE_REVIEW_MODE,
    OPEN_BATTERY_SETTINGS
}

data class PreflightCheckItem(
    val id: String,
    val titleUrdu: String,
    val passed: Boolean,
    val statusLabel: String,
    val detailUrdu: String,
    val actionType: PreflightAction = PreflightAction.NONE
)

enum class StepState {
    PENDING,
    RUNNING,
    PASS,
    FAIL
}

data class TestUploadStep(
    val stepNumber: Int,
    val titleUrdu: String,
    val state: StepState,
    val detailUrdu: String
)

class PreflightEngine(
    private val context: Context,
    private val dao: AppDao,
    private val securePrefs: SecurePrefs,
    private val quotaManager: QuotaManager
) {
    private val pipelineRunner = PipelineRunner(context, dao, securePrefs, quotaManager)
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    fun evaluateChannel(
        channel: ChannelEntity?,
        allQueueJobs: List<QueueEntity>,
        latestFailedStep: PipelineStepEntity? = null
    ): List<PreflightCheckItem> {
        val checks = mutableListOf<PreflightCheckItem>()

        // 1. Google OAuth Token & Scopes
        val webClientErr = SecurePrefs.validateWebClientId(securePrefs.googleWebClientId)
        val hasOAuthToken = channel != null && securePrefs.hasValidChannelOAuthToken(
            channelId = channel.id,
            legacyChannelToken = channel.accessToken,
            legacyExpiry = channel.tokenExpiry
        )
        val storedScopes = if (channel != null) securePrefs.getChannelOAuthScopes(channel.id) else ""
        val tokenDetail = when {
            channel == null -> "پہلے کوئی چینل شامل کریں یا منتخب کریں۔"
            hasOAuthToken && storedScopes.isNotBlank() && webClientErr == null ->
                "OAuth Token اور Web Client ID درست ہیں • Scopes: $storedScopes"
            hasOAuthToken && webClientErr == null ->
                "OAuth Token اور Google Web Client ID محفوظ اور فعال ہیں۔"
            hasOAuthToken ->
                "OAuth Access Token محفوظ ہے (Settings میں Web Client ID: $webClientErr)۔"
            else -> "اس چینل کے لیے YouTube OAuth Access Token (youtube.upload scope) موجود نہیں یا میعاد ختم ہے۔"
        }
        checks.add(
            PreflightCheckItem(
                id = "google_token",
                titleUrdu = "1. Google Token (OAuth اپلوڈ اجازت و Scopes)",
                passed = hasOAuthToken,
                statusLabel = if (hasOAuthToken) "PASS" else "FAIL",
                detailUrdu = tokenDetail,
                actionType = if (channel == null) PreflightAction.OPEN_CHANNELS else PreflightAction.CONFIGURE_TOKEN
            )
        )

        // 2. AI Keys
        val aiKeys = ApiProvider.entries.filter { it.isAiProvider }
            .flatMap { securePrefs.getKeysForProvider(it.id) }
        val usableAiKeys = aiKeys.filter { it.isUsable() }
        checks.add(
            PreflightCheckItem(
                id = "ai_keys",
                titleUrdu = "2. AI Keys (اسکرپٹ و کونسل کلیدیں)",
                passed = usableAiKeys.isNotEmpty(),
                statusLabel = if (usableAiKeys.isNotEmpty()) "PASS" else "FAIL",
                detailUrdu = if (usableAiKeys.isNotEmpty()) {
                    "${usableAiKeys.size} فعال AI کلید دستیاب ہے۔"
                } else {
                    "کوئی فعال AI کلید دستیاب نہیں (یا تمام cooldown/invalid ہیں)۔ Settings میں کلید شامل کریں۔"
                },
                actionType = PreflightAction.OPEN_SETTINGS
            )
        )

        // 3. YouTube Data API Key
        val ytKeys = securePrefs.getKeysForProvider(ApiProvider.YOUTUBE.id)
        val usableYtKeys = ytKeys.filter { it.isUsable() }
        checks.add(
            PreflightCheckItem(
                id = "youtube_api_key",
                titleUrdu = "3. YouTube API Key (ریسرچ و اینالیٹکس)",
                passed = usableYtKeys.isNotEmpty(),
                statusLabel = if (usableYtKeys.isNotEmpty()) "PASS" else "FAIL",
                detailUrdu = if (usableYtKeys.isNotEmpty()) {
                    "${usableYtKeys.size} فعال YouTube Data API کلید موجود ہے (آج کا کوٹہ: ${quotaManager.getUsedUnits()}/10,000)۔"
                } else {
                    "یوٹیوب Data API کلید موجود نہیں یا کوٹہ/غلطی کی وجہ سے رکی ہے۔"
                },
                actionType = PreflightAction.OPEN_SETTINGS
            )
        )

        // 4. Review Mode & Global Kill Switch
        val killSwitch = securePrefs.globalKillSwitch
        val reviewMode = securePrefs.reviewMode
        val reviewPassed = !killSwitch && reviewMode == SecurePrefs.REVIEW_FULL_AUTO
        val reviewDetail = when {
            killSwitch -> "Global Kill Switch آن ہے — تمام خودکار اپلوڈ اور ایجنٹس بند ہیں۔"
            reviewMode == SecurePrefs.REVIEW_DRY_RUN -> "Review Mode: Dry-Run — ویڈیو صرف لوکل MP4 بنتی ہے، YouTube اپلوڈ نہیں ہوتا۔"
            reviewMode == SecurePrefs.REVIEW_SEMI_AUTO -> "Review Mode: Semi-Auto — ویڈیو رینڈر کے بعد آپ کی منظوری کا انتظار کرتی ہے۔"
            else -> "Review Mode: Full-Auto اور Kill Switch بند — خودکار پوسٹنگ کی مکمل اجازت ہے۔"
        }
        checks.add(
            PreflightCheckItem(
                id = "review_mode",
                titleUrdu = "4. Review Mode ($reviewMode) & Kill Switch",
                passed = reviewPassed,
                statusLabel = if (reviewPassed) "PASS" else "FAIL",
                detailUrdu = reviewDetail,
                actionType = if (killSwitch) PreflightAction.OPEN_SETTINGS else PreflightAction.TOGGLE_REVIEW_MODE
            )
        )

        // 5. Scheduler Slot
        val slotPassed = channel != null &&
            channel.status.equals("Active", ignoreCase = true) &&
            (channel.postingPlanShorts > 0 || channel.postingPlanLong > 0)
        val slotDetail = when {
            channel == null -> "کوئی چینل موجود نہیں۔"
            !channel.status.equals("Active", ignoreCase = true) ->
                "چینل '${channel.name}' اس وقت '${channel.status}' اسٹیٹس پر ہے؛ Active کریں۔"
            channel.postingPlanShorts <= 0 && channel.postingPlanLong <= 0 ->
                "اس چینل کے لیے روزانہ Shorts اور ہفتہ وار Long پلان 0 مقرر ہے۔"
            else ->
                "فعال پلان: ${channel.postingPlanShorts} Shorts/دن، ${channel.postingPlanLong} Long/ہفتہ (${channel.timezone})۔"
        }
        checks.add(
            PreflightCheckItem(
                id = "scheduler_slot",
                titleUrdu = "5. Scheduler Slot (پوسٹنگ شیڈول)",
                passed = slotPassed,
                statusLabel = if (slotPassed) "PASS" else "FAIL",
                detailUrdu = slotDetail,
                actionType = PreflightAction.OPEN_CHANNELS
            )
        )

        // 6. Battery Optimisation
        val batteryExempt = isIgnoringBatteryOptimizations()
        checks.add(
            PreflightCheckItem(
                id = "battery_opt",
                titleUrdu = "6. Battery Optimisation (بیک گراؤنڈ سروس)",
                passed = batteryExempt,
                statusLabel = if (batteryExempt) "PASS" else "FAIL",
                detailUrdu = if (batteryExempt) {
                    "ایپ بیٹری آپٹیمائزیشن سے مستثنیٰ ہے؛ شیڈولر وقت پر چل سکتا ہے۔"
                } else {
                    "سسٹم بیٹری آپٹیمائزیشن ایپ کو بیک گراؤنڈ میں روک سکتی ہے — Unrestricted منتخب کریں۔"
                },
                actionType = PreflightAction.OPEN_BATTERY_SETTINGS
            )
        )

        // 7. Storage
        val freeMb = getAvailableStorageMb()
        val storagePassed = freeMb >= 100L
        checks.add(
            PreflightCheckItem(
                id = "storage",
                titleUrdu = "7. Storage (ویڈیو رینڈرنگ اسپیس)",
                passed = storagePassed,
                statusLabel = if (storagePassed) "PASS" else "FAIL",
                detailUrdu = if (storagePassed) {
                    "کافی جگہ دستیاب ہے: $freeMb MB خالی ہے۔"
                } else {
                    "اسٹوریج بہت کم ہے ($freeMb MB) — ویڈیو رینڈرنگ کے لیے کم از کم 100 MB خالی جگہ درکار ہے۔"
                }
            )
        )

        // 8. Internet
        val hasNet = isInternetAvailable()
        checks.add(
            PreflightCheckItem(
                id = "internet",
                titleUrdu = "8. Internet Connectivity (انٹرنیٹ)",
                passed = hasNet,
                statusLabel = if (hasNet) "PASS" else "FAIL",
                detailUrdu = if (hasNet) {
                    "انٹرنیٹ کنکشن دستیاب اور فعال ہے۔"
                } else {
                    "انٹرنیٹ دستیاب نہیں — اپلوڈ اور API کالز کام نہیں کریں گی۔"
                }
            )
        )

        // 9. Aakhri Job Error (reads latest PipelineStep failure if present)
        val channelJobs = if (channel != null) {
            allQueueJobs.filter { it.channelId == channel.id }
        } else {
            allQueueJobs
        }
        val latestFailed = channelJobs.firstOrNull { isFailedStatus(it.status) }
        val latestJob = channelJobs.firstOrNull()
        val jobCheckPassed = latestFailed == null ||
            (latestJob != null && !isFailedStatus(latestJob.status) && latestJob.updatedAt >= latestFailed.updatedAt)

        val stepDetail = if (latestFailedStep != null && (channel == null || latestFailedStep.channelId == channel.id)) {
            val safeStepErr = securePrefs.redactSecrets(latestFailedStep.errorMessage)
            "آخری ناکام مرحلہ [${latestFailedStep.step}]: $safeStepErr"
        } else null

        val jobDetail = when {
            latestFailed != null && !jobCheckPassed -> {
                val safeErr = securePrefs.redactSecrets(latestFailed.errorMessage.ifBlank { "وجہ ریکارڈ میں موجود نہیں" })
                "${stepDetail ?: safeErr} (${formatTime(latestFailed.updatedAt.takeIf { it > 0L } ?: latestFailed.scheduledTime)})"
            }
            latestJob != null -> {
                "آخری جاب (${normalizeStatus(latestJob.status)} • ${formatTime(latestJob.updatedAt.takeIf { it > 0L } ?: latestJob.scheduledTime)}): ${latestJob.title}"
            }
            else -> "ابھی تک کوئی جاب چلی نہیں (کوئی ناکام ایرر موجود نہیں)۔"
        }
        checks.add(
            PreflightCheckItem(
                id = "last_job_error",
                titleUrdu = "9. Aakhri Job Error (آخری جاب کی خرابی)",
                passed = jobCheckPassed,
                statusLabel = if (jobCheckPassed) "PASS" else "FAIL",
                detailUrdu = jobDetail
            )
        )

        return checks
    }

    suspend fun inspectOAuthTokenScopes(channelId: Long): String = withContext(Dispatchers.IO) {
        val token = securePrefs.getChannelOAuthToken(channelId)
        if (token.isBlank()) return@withContext "OAuth ٹوکن موجود نہیں۔"
        return@withContext try {
            val req = Request.Builder()
                .url("https://oauth2.googleapis.com/tokeninfo?access_token=$token")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    "Token verification HTTP ${resp.code}: ${securePrefs.redactSecrets(raw.take(150))}"
                } else {
                    val obj = JSONObject(raw)
                    val scopes = obj.optString("scope", "")
                    val exp = obj.optString("expires_in", "")
                    if (scopes.isNotBlank()) {
                        securePrefs.setChannelOAuthScopes(channelId, scopes)
                    }
                    "Valid token (expires in ${exp}s) • Scopes: $scopes"
                }
            }
        } catch (e: Exception) {
            "Token check error: ${securePrefs.redactSecrets(e.localizedMessage ?: e.javaClass.simpleName)}"
        }
    }

    suspend fun runTestVideoAndUnlistedUpload(
        channel: ChannelEntity?,
        onProgress: (List<TestUploadStep>) -> Unit
    ): Long = withContext(Dispatchers.IO) {
        val targetChannelId = channel?.id ?: 0L
        val title = "Toon Pilot 15s Test Short #${System.currentTimeMillis() % 10000}"
        val script = "ایک ننھی چڑیا نے سب دوستوں کو سچ بولنے اور مل جل کر رہنے کی پیاری کہانی سنائی۔"

        val jobId = dao.insertQueueReturnId(
            QueueEntity(
                channelId = targetChannelId,
                videoType = "Short",
                title = title,
                script = script,
                status = "PLANNED",
                requestedPrivacy = "unlisted",
                scheduledTime = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
        )
        pipelineRunner.ensureStepsExist(dao.getQueueJobById(jobId)!!)

        suspend fun emitSteps() {
            val dbSteps = dao.getStepsForJobOnce(jobId)
            val uiSteps = dbSteps.map { row ->
                val state = when (row.status) {
                    PipelineStepEntity.STATUS_SUCCESS -> StepState.PASS
                    PipelineStepEntity.STATUS_FAILED -> StepState.FAIL
                    PipelineStepEntity.STATUS_RUNNING -> StepState.RUNNING
                    else -> StepState.PENDING
                }
                val detail = when {
                    row.errorMessage.isNotBlank() -> row.errorMessage
                    row.outputRef.isNotBlank() -> row.outputRef
                    row.status == PipelineStepEntity.STATUS_RUNNING -> "جاری ہے..."
                    else -> "منتظر..."
                }
                TestUploadStep(
                    stepNumber = row.stepOrder,
                    titleUrdu = PipelineSteps.urduLabel(row.step),
                    state = state,
                    detailUrdu = detail
                )
            }
            onProgress(uiSteps)
        }

        emitSteps()
        pipelineRunner.runJob(
            jobId = jobId,
            bypassDryRun = true,
            durationSeconds = 15
        ) { _, _ ->
            emitSteps()
        }
        emitSteps()
        jobId
    }

    fun isIgnoringBatteryOptimizations(): Boolean {
        return try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
        } catch (_: Exception) {
            false
        }
    }

    fun getAvailableStorageMb(): Long {
        return try {
            val stat = StatFs(context.filesDir.absolutePath)
            stat.availableBytes / (1024L * 1024L)
        } catch (_: Exception) {
            0L
        }
    }

    fun isInternetAvailable(): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val network = cm?.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        fun normalizeStatus(raw: String): String {
            return when (raw.trim().uppercase(Locale.US)) {
                "PLANNED", "QUEUED", "PENDINGREVIEW" -> "PLANNED"
                "RENDERING", "PRODUCING" -> "RENDERING"
                "UPLOADING", "PUBLISHING" -> "UPLOADING"
                "LIVE", "PUBLISHED", "UNLISTED" -> "LIVE"
                "FAILED", "ERROR" -> "FAILED"
                else -> "PLANNED"
            }
        }

        fun isFailedStatus(raw: String): Boolean = normalizeStatus(raw) == "FAILED"

        fun formatTime(millis: Long): String {
            if (millis <= 0L) return "ابھی کوئی اپڈیٹ نہیں"
            return try {
                SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(millis))
            } catch (_: Exception) {
                millis.toString()
            }
        }
    }
}
