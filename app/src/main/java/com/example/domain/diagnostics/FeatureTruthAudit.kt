package com.example.domain.diagnostics

enum class FeatureTruthStatus(val label: String) {
    REAL("REAL"),
    PARTIAL("PARTIAL"),
    STUB("STUB")
}

data class FeatureTruthItem(
    val featureName: String,
    val status: FeatureTruthStatus,
    val filePaths: String,
    val whatWorksUrdu: String,
    val whatIsMissingUrdu: String
)

object FeatureTruthAudit {
    fun getAllFeatures(): List<FeatureTruthItem> = listOf(
        FeatureTruthItem(
            featureName = "12-Step Video Job Pipeline & MP4 Renderer",
            status = FeatureTruthStatus.REAL,
            filePaths = "domain/pipeline/PipelineRunner.kt, data/worker/ProductionWorker.kt, data/local/PipelineStepEntity.kt",
            whatWorksUrdu = "تمام 12 مراحل (IDEA سے LIVE تک) Room میں ریکارڈ ہوتے ہیں، MediaCodec + MediaMuxer سے H.264 ویڈیو اور AAC آڈیو MP4 فائل بنتی ہے، اور MediaMetadataRetriever/MediaExtractor سے FILE_CHECK ہوتا ہے۔",
            whatIsMissingUrdu = "2D کارٹون رینڈرنگ فی الحال پروسیجرل Canvas سینز اور سنسائزڈ آڈیو/TTS استعمال کرتی ہے؛ بیرونی کردار رگس (Lottie/Rive) ابھی منسلک نہیں۔"
        ),
        FeatureTruthItem(
            featureName = "YouTube Resumable Upload & Processing Poll",
            status = FeatureTruthStatus.REAL,
            filePaths = "data/scheduler/UploadManager.kt, domain/diagnostics/PreflightEngine.kt",
            whatWorksUrdu = "YouTube Data API v3 Resumable Upload بائٹس پیشرفت (%) کے ساتھ چلتا ہے، videoId محفوظ ہوتا ہے، اور videos.list سے uploadStatus، privacyStatus، rejectionReason اور failureReason چیک ہوتے ہیں۔",
            whatIsMissingUrdu = "غیر آڈٹ شدہ API پروجیکٹس کے لیے YouTube پبلک ویڈیوز کو خودکار private رکھ سکتا ہے (اس پر واضح انتباہ دکھایا جاتا ہے)۔"
        ),
        FeatureTruthItem(
            featureName = "Pipeline Screen & Built-in ExoPlayer",
            status = FeatureTruthStatus.REAL,
            filePaths = "ui/screens/PipelineScreen.kt, ui/viewmodel/PipelineViewModel.kt, res/xml/file_paths.xml",
            whatWorksUrdu = "تمام جابز کی اسٹیٹ فلٹرنگ، ہر مرحلے کا ٹائم/ایرر، بلٹ ان Media3 ExoPlayer ویڈیو پلیئر، FileProvider شیئر، YouTube پر کھولنا، کسی بھی مرحلے سے Retry اور redacted diagnostics کاپی شامل ہے۔",
            whatIsMissingUrdu = "کچھ نہیں۔"
        ),
        FeatureTruthItem(
            featureName = "Multi-Provider AI Council & Script Generation",
            status = FeatureTruthStatus.REAL,
            filePaths = "data/network/CouncilService.kt, data/secure/KeyHealthTester.kt",
            whatWorksUrdu = "Gemini، OpenRouter، Groq، DeepSeek، Mistral اور Custom OpenAI-compatible APIs پر حقیقی HTTP کالز، key rotation، 429 cooldown اور ناکامی پر صاف 'Not connected' پیغام۔",
            whatIsMissingUrdu = "استعمال کے لیے صارف کی اپنی AI API key Settings میں شامل کرنا ضروری ہے۔"
        ),
        FeatureTruthItem(
            featureName = "Honest Dashboard & Pre-flight Checklist",
            status = FeatureTruthStatus.REAL,
            filePaths = "ui/screens/DashboardScreen.kt, ui/viewmodel/DashboardViewModel.kt, ui/screens/PreflightScreen.kt",
            whatWorksUrdu = "Room سے اصل queue counts، QuotaManager کے اصل یونٹس، ComplianceAuditEntity کا اصل ریکارڈ، 9 نکاتی پری-فلائٹ چیک لسٹ، اور 15 سیکنڈ Unlisted ٹیسٹ Short اینڈ-ٹو-اینڈ چلتا ہے۔",
            whatIsMissingUrdu = "کچھ نہیں۔"
        ),
        FeatureTruthItem(
            featureName = "YouTube Research & Outlier Trends",
            status = FeatureTruthStatus.REAL,
            filePaths = "data/network/YouTubeApiService.kt, data/repository/ResearchRepository.kt, ui/screens/ResearchScreen.kt",
            whatWorksUrdu = "YouTube Data API v3 search.list و videos.list Moshi کنورٹر کے ساتھ اصل ڈیٹا لاتا ہے اور نئے ٹاپکس/آؤٹ لائرز محفوظ کرتا ہے۔",
            whatIsMissingUrdu = "Settings میں فعال YouTube Data API key درکار ہے۔"
        ),
        FeatureTruthItem(
            featureName = "Encrypted Keys & Crash Catcher",
            status = FeatureTruthStatus.REAL,
            filePaths = "data/secure/SecurePrefs.kt, ToonPilotApp.kt, StartupTracker.kt, MainActivity.kt",
            whatWorksUrdu = "EncryptedSharedPreferences، متعدد کلیدیں، token/key redaction، attachBaseContext میں crash_log.txt اور Safe Mode لانچ مکمل کام کرتے ہیں۔",
            whatIsMissingUrdu = "کچھ نہیں۔"
        ),
        FeatureTruthItem(
            featureName = "System Logs & Device Health Monitor",
            status = FeatureTruthStatus.REAL,
            filePaths = "ui/screens/LogsScreen.kt, domain/health/HealthMonitor.kt",
            whatWorksUrdu = "Room app_logs سے اصل redacted لاگز اور MediaCodec/Storage/OAuth/Quota/Keys کی حقیقی ڈیوائس جانچ۔",
            whatIsMissingUrdu = "کچھ نہیں۔"
        ),
        FeatureTruthItem(
            featureName = "Skill Engine & Experiment Lab (Phase 7A)",
            status = FeatureTruthStatus.REAL,
            filePaths = "domain/skills/SkillEngine.kt, domain/experiments/ExperimentLab.kt, ui/screens/SkillsScreen.kt",
            whatWorksUrdu = "ورژن شدہ ایجنٹ سکلز، ورژن ہسٹری/رول بیک، اور Bandit/A-B تجربات فیچر فلیگز کے تحت Room میں محفوظ اور قابلِ تدوین ہیں۔",
            whatIsMissingUrdu = "کچھ نہیں۔"
        ),
        FeatureTruthItem(
            featureName = "Google Sign-In & Per-Channel OAuth Scopes",
            status = FeatureTruthStatus.REAL,
            filePaths = "ui/screens/ChannelsScreen.kt, ui/screens/PreflightScreen.kt, data/secure/KeyHealthTester.kt, data/secure/SecurePrefs.kt",
            whatWorksUrdu = "CredentialManager Google Sign-In، Web Client ID ویلیڈیشن، ہر چینل کے لیے علیحدہ Auth اسٹیٹس/Scopes معائنہ (oauth2/tokeninfo)، Re-Login اور Encrypted ٹوکن مینجمنٹ موجود ہے۔",
            whatIsMissingUrdu = "کلائنٹ ایپ میں بیک گراؤنڈ refresh_token کے لیے اپنا OAuth سرور یا صارف کا تازہ OAuth Access Token درج کرنا درکار ہوتا ہے۔"
        ),
        FeatureTruthItem(
            featureName = "Variety & Compliance Engine",
            status = FeatureTruthStatus.PARTIAL,
            filePaths = "data/repository/VarietyEngine.kt, data/repository/ComplianceAgent.kt, data/repository/QualityReviewer.kt",
            whatWorksUrdu = "Jaccard similarity اسکورنگ، بچوں کے مواد کی پالیسی چیک، اور ہر نتیجے کا Room آڈٹ ریکارڈ حقیقی ہے۔",
            whatIsMissingUrdu = "کلاؤڈ AI ماڈریشن یا کاپی رائٹ فنگرپرنٹ API شامل نہیں۔"
        ),
        FeatureTruthItem(
            featureName = "Channel Analytics & YPP Tracker",
            status = FeatureTruthStatus.REAL,
            filePaths = "data/analytics/ChannelAnalyticsRepository.kt, data/analytics/YouTubeAnalyticsParser.kt, data/worker/AnalyticsSyncWorker.kt, domain/analyst/AnalystAgent.kt, ui/screens/AnalyticsScreen.kt, ui/screens/AnalyticsCharts.kt",
            whatWorksUrdu = "YouTube Data API v3 پبلک اسٹیٹس، YouTube Analytics API v2 ٹائم سیریز/ٹریفک/ڈیموگرافکس/ریٹینشن، روزانہ Room اسنیپ شاٹس، Compose Canvas چارٹس، YPP ETA، ملٹی چینل موازنہ اور CSV/JSON/PNG ایکسپورٹ مکمل ہیں۔",
            whatIsMissingUrdu = "ٹریفک/عمر/ریٹینشن کے لیے OAuth (yt-analytics.readonly) ٹوکن درکار ہے؛ پبلک اسٹیٹس صرف YouTube API Key سے بھی آتے ہیں۔"
        ),
        FeatureTruthItem(
            featureName = "Comments Moderation & Auto-Reply",
            status = FeatureTruthStatus.REAL,
            filePaths = "data/scheduler/CommunityAgent.kt, ui/viewmodel/CommentsViewModel.kt, ui/screens/CommentsScreen.kt",
            whatWorksUrdu = "YouTube commentThreads.list سے اصل تبصرے، اسپام فلٹر، AI/اردو ڈرافٹ، comments.insert سے جواب پوسٹ، روزانہ کی حد (15/دن) اور کوٹہ (50u) ٹریکنگ موجود ہے۔",
            whatIsMissingUrdu = "کمنٹ پوسٹ کرنے کے لیے OAuth (youtube.force-ssl) ٹوکن درکار ہے۔"
        ),
        FeatureTruthItem(
            featureName = "Post-Upload Verification & Healer",
            status = FeatureTruthStatus.REAL,
            filePaths = "domain/pipeline/HealerService.kt, data/worker/VerificationWorker.kt, ui/screens/ChannelsScreen.kt",
            whatWorksUrdu = "اپلوڈ کے بعد LIVE ویڈیوز کی YouTube اسٹیٹس/پرائیویسی تصدیق اور 30 منٹ سے زیادہ رکی جابز کی خودکار بحالی (Retry دستیاب) کام کرتی ہے۔",
            whatIsMissingUrdu = "کچھ نہیں۔"
        )
    )
}
