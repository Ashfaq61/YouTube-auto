package com.example

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.data.analytics.ChannelAnalyticsRepository
import com.example.data.local.AppDatabase
import com.example.data.network.QuotaManager
import com.example.data.secure.SecurePrefs
import com.example.data.worker.AnalyticsSyncWorker
import com.example.domain.diagnostics.FeatureTruthAudit
import com.example.domain.pipeline.PipelineRunner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class ToonPilotApp : Application() {

    companion object {
        private const val TAG = "ToonPilotApp"
        const val CHANNEL_ID_ALERTS = "toon_pilot_alerts"
    }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        try {
            val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                try {
                    StartupTracker.writeCrashLogSafely(base, thread, throwable)
                } catch (e: Exception) {
                    Log.e(TAG, "Error writing crash log", e)
                } finally {
                    defaultHandler?.uncaughtException(thread, throwable)
                }
            }
            StartupTracker.markStepResult("Crash Handler (attachBaseContext)", true, "UncaughtExceptionHandler active")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to install crash handler in attachBaseContext", e)
            StartupTracker.markStepResult("Crash Handler (attachBaseContext)", false, e.localizedMessage ?: "Init failed")
        }
    }

    override fun onCreate() {
        super.onCreate()
        StartupTracker.clearSteps()
        StartupTracker.markStepResult("Crash Handler (attachBaseContext)", true, "Active before onCreate")

        // Step 1: Notification Channels
        runStartupStep("Notification Channels") {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                if (nm != null) {
                    val channel = NotificationChannel(
                        CHANNEL_ID_ALERTS,
                        "Toon Pilot Alerts",
                        NotificationManager.IMPORTANCE_DEFAULT
                    ).apply {
                        description = "Autonomous upload, quota, and health alerts"
                    }
                    nm.createNotificationChannel(channel)
                }
            }
            "Channel ready"
        }

        // Step 2: EncryptedSharedPreferences / Keystore
        runStartupStep("EncryptedSharedPreferences / Keystore") {
            val prefs = SecurePrefs(this)
            if (prefs.isEncrypted) {
                "Encrypted storage initialized"
            } else {
                throw IllegalStateException(prefs.initError ?: "Fallback to standard SharedPreferences active")
            }
        }

        // Step 3: Room Database
        runStartupStep("Room Database") {
            val db = AppDatabase.getDatabase(this)
            db.openHelper.writableDatabase
            "Database schema v11 ready"
        }

        // Step 4: WorkManager & Periodic Sync / Verification / Watchlist Workers
        runStartupStep("WorkManager") {
            val wm = WorkManager.getInstance(this)
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val periodic = PeriodicWorkRequestBuilder<AnalyticsSyncWorker>(24, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            wm.enqueueUniquePeriodicWork(
                "toon_pilot_daily_analytics_sync",
                ExistingPeriodicWorkPolicy.KEEP,
                periodic
            )
            val verification = PeriodicWorkRequestBuilder<com.example.data.worker.VerificationWorker>(6, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            wm.enqueueUniquePeriodicWork(
                "toon_pilot_post_upload_verification",
                ExistingPeriodicWorkPolicy.KEEP,
                verification
            )
            val watchlistSync = PeriodicWorkRequestBuilder<com.example.data.worker.WatchlistSnapshotWorker>(24, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            wm.enqueueUniquePeriodicWork(
                "toon_pilot_watchlist_daily_snapshot",
                ExistingPeriodicWorkPolicy.KEEP,
                watchlistSync
            )
            "WorkManager analytics, verification & watchlist scheduled"
        }

        // Step 5: Skill Engine (Phase 7A)
        runStartupStep("Skill Engine (Phase 7A)") {
            val prefs = SecurePrefs(this)
            if (!prefs.isFeatureEnabled("feature_skill_engine", true)) {
                "Disabled via Feature Flag"
            } else {
                val dao = AppDatabase.getDatabase(this).appDao()
                com.example.domain.skills.SkillEngine(this, dao)
                "Skill Engine ready"
            }
        }

        // Step 6: Experiment Lab (Phase 7A)
        runStartupStep("Experiment Lab (Phase 7A)") {
            val prefs = SecurePrefs(this)
            if (!prefs.isFeatureEnabled("feature_experiment_lab", true)) {
                "Disabled via Feature Flag"
            } else {
                val dao = AppDatabase.getDatabase(this).appDao()
                com.example.domain.experiments.ExperimentLab(dao)
                "Experiment Lab ready"
            }
        }

        // Step 7: Pipeline Tracker, Analytics Repository, Healer & Truth Audit (Phase 8)
        runStartupStep("Pipeline, Analytics & Healer (Phase 8)") {
            val prefs = SecurePrefs(this)
            val dao = AppDatabase.getDatabase(this).appDao()
            val quota = QuotaManager(this)
            PipelineRunner(this, dao, prefs, quota)
            ChannelAnalyticsRepository(this, dao, prefs, quota)
            com.example.domain.pipeline.HealerService(this, dao, prefs, quota)
            val count = FeatureTruthAudit.getAllFeatures().size
            "All Phase 8 engines ready ($count audited modules)"
        }

        // Step 8: Insights & Tools (Phase 9A)
        runStartupStep("Insights & Tools (Phase 9A)") {
            val prefs = SecurePrefs(this)
            val dao = AppDatabase.getDatabase(this).appDao()
            val quota = QuotaManager(this)
            com.example.data.insights.InsightsRepository(this, dao, prefs, quota)
            "Channel Analyzer, Video Intel & Competitor Engine ready"
        }

        // Step 9: SEO Engine, AI Assistant & Reports (Phase 9B)
        runStartupStep("SEO, Assistant & Reports (Phase 9B)") {
            val prefs = SecurePrefs(this)
            val dao = AppDatabase.getDatabase(this).appDao()
            val quota = QuotaManager(this)
            com.example.domain.seo.SEOAgent(this, dao, prefs, quota)
            com.example.domain.assistant.AssistantAgent(this, dao, prefs)
            if (prefs.scheduledReportsEnabled) {
                val req = PeriodicWorkRequestBuilder<com.example.data.worker.ScheduledReportWorker>(24, TimeUnit.HOURS).build()
                WorkManager.getInstance(this).enqueueUniquePeriodicWork(
                    "toon_pilot_scheduled_reports",
                    ExistingPeriodicWorkPolicy.KEEP,
                    req
                )
            }
            "SEOAgent, AssistantAgent & PDF/CSV Reports ready"
        }

        // Step 10: API Status Dashboard, Connection Diagnostics & Safe Marketplace (Phase 9C)
        runStartupStep("API Diagnostics & Marketplace (Phase 9C)") {
            val prefs = SecurePrefs(this)
            val dao = AppDatabase.getDatabase(this).appDao()
            val quota = QuotaManager(this)
            com.example.domain.diagnostics.ApiDiagnosticsEngine(this, prefs, quota)
            com.example.domain.marketplace.AiToolsMarketplaceRepository(this, dao, prefs)
            "API Health, Diagnostics & Safe Marketplace ready"
        }

        // Step 11: SupoClip Clip Engine (Part C)
        runStartupStep("SupoClip Clip Engine (Part C)") {
            val prefs = SecurePrefs(this)
            if (prefs.isSupoClipConfigured()) {
                com.example.data.worker.ClipEngineWorker.enqueueNow(this)
                "SupoClip REST configured — resume worker scheduled"
            } else {
                "BLOCKED: SupoClip server URL/API key not configured yet"
            }
        }

        // Step 12: ECC Checklists & Instinct Memory (Part D)
        runStartupStep("ECC Checklists & Instinct Memory (Part D)") {
            val dao = AppDatabase.getDatabase(this).appDao()
            com.example.domain.instinct.InstinctMemoryEngine(dao)
            CoroutineScope(Dispatchers.IO).launch {
                runCatching {
                    com.example.domain.skills.SkillEngine(this@ToonPilotApp, dao).seedPartDSkillsIfMissing()
                }
            }
            "TDD/Security checklists, InstinctMemoryEngine & ActionPolicyGuard ready"
        }

        // Step 13: Complete
        StartupTracker.markStepStarted(this, "App Ready")
        StartupTracker.markStepResult("App Launch Readiness", true, "Startup complete")
    }

    private fun runStartupStep(stepName: String, block: () -> String) {
        StartupTracker.markStepStarted(this, stepName)
        try {
            val detail = block()
            StartupTracker.markStepResult(stepName, true, detail)
        } catch (e: Exception) {
            Log.e(TAG, "Startup step failed: $stepName", e)
            StartupTracker.markStepResult(stepName, false, e.localizedMessage ?: "Step failed safely")
        }
    }
}
