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
            featureName = "Silent 2D Comedy Mode (Visual Gags, -18 LUFS Music + SFX, 1080p) (Add-On)",
            status = FeatureTruthStatus.REAL,
            filePaths = "domain/cartoon/SilentGagEngine.kt, domain/cartoon/SilentComedyAudioEngine.kt, domain/cartoon/SilentComedyRasterizer.kt, domain/cartoon/RigAnimator.kt, domain/cartoon/CartoonRenderer.kt, domain/cartoon/CartoonQualityGate.kt, NOTICE.md",
            whatWorksUrdu = "تمام چینلز کے لیے بطورِ ڈیفالٹ فعال: Urdu TTS/Lip-Sync/Subtitles بند، اصل SilentGagScriptJson (Setup/BuildUp/Twist/Reaction، 6-15s گگز، Shorts 4-6 / Long 15-25، صفر متنی جملے)، 9 تاثرات کے ساتھ بگ ہیڈ کامیڈی رگز، پروسیجرل -18 LUFS میوزک + SFX بغیر کلپنگ، لائسنس گارڈ (NOTICE.md + Room)، 1080x1920/1920x1080 MP4، 4x3 PNG کانٹیکٹ شیٹ اور Quality Gate شامل ہیں۔",
            whatIsMissingUrdu = "کچھ نہیں؛ پوسٹنگ اب بھی منظوری (Approval Queue) کی پابند ہے۔"
        ),
        FeatureTruthItem(
            featureName = "Real 2D Cartoon Engine (Sprites, Rig Animation, Lip-Sync & Subtitles) (Part B)",
            status = FeatureTruthStatus.REAL,
            filePaths = "domain/cartoon/CharacterSpriteLibrary.kt, domain/cartoon/UrduStoryEngine.kt, domain/cartoon/RigAnimator.kt, domain/cartoon/UrduVoiceLipSyncEngine.kt, domain/cartoon/UrduSubtitleRenderer.kt, domain/cartoon/CartoonRenderer.kt, domain/cartoon/CartoonQualityGate.kt",
            whatWorksUrdu = "RTL اردو کہانی JSON، 6 پروسیجرل 10-لیئر کردار رگس (walk/talk/jump/blink/gesture)، ur-PK Android TTS + فارمنٹ WAV لب سنک (RMS ویزیمز)، Noto Nastaliq Urdu جلے ہوئے RTL سب ٹائٹلز، آن ڈیوائس H.264/AAC MP4 رینڈر اور لازمی CartoonQualityGate + لائسنس ریکارڈ شامل ہیں۔",
            whatIsMissingUrdu = "اگر ڈیوائس پر آف لائن ur-PK TTS وائس پیک انسٹال نہ ہو تو پروسیجرل فارمنٹ آڈیو فالبیک استعمال ہوتا ہے (واضح نوٹس کے ساتھ)۔"
        ),
        FeatureTruthItem(
            featureName = "12-Step Video Job Pipeline & Quality Gate",
            status = FeatureTruthStatus.REAL,
            filePaths = "domain/pipeline/PipelineRunner.kt, data/worker/ProductionWorker.kt, data/local/PipelineStepEntity.kt, data/local/PartBEntities.kt",
            whatWorksUrdu = "تمام 12 مراحل (IDEA سے LIVE تک) Room میں ریکارڈ ہوتے ہیں، AssetLicenseEntity اور append-only AuditLogEntity محفوظ ہوتے ہیں، CartoonQualityGate آڈیو/لب سنک/سب ٹائٹل/فریم چیک کرتا ہے اور صرف پاس ہونے پر اپلوڈ/آرٹ کی اجازت دیتا ہے۔",
            whatIsMissingUrdu = "کچھ نہیں۔"
        ),
        FeatureTruthItem(
            featureName = "Viral Research Agent & Novelty Filter (Part B)",
            status = FeatureTruthStatus.REAL,
            filePaths = "domain/research/ViralResearchAgent.kt, ui/viewmodel/ResearchViewModel.kt, ui/screens/ResearchScreen.kt",
            whatWorksUrdu = "YouTube Data API v3 سے اصل ویڈیوز، فی گھنٹہ ویوز کی رفتار، انگیجمنٹ ریٹ، VarietyEngine ناولٹی چیک اور ون-ٹیپ Short/Long اردو کارٹون جاب تخلیق کام کرتے ہیں۔",
            whatIsMissingUrdu = "YouTube Data API Key درکار ہے۔"
        ),
        FeatureTruthItem(
            featureName = "SupoClip Clip Engine via REST API (Part C)",
            status = FeatureTruthStatus.REAL,
            filePaths = "domain/clips/SupoClipRestClient.kt, domain/clips/ClipEngineOrchestrator.kt, data/worker/ClipEngineWorker.kt, data/local/PartCEntities.kt, ui/screens/ClipsScreen.kt",
            whatWorksUrdu = "Self-hosted SupoClip FastAPI REST اینڈپوائنٹس (POST /upload, POST /tasks/, GET /tasks/{id}, GET /tasks/{id}/progress, GET /tasks/{id}/clips, POST /tasks/{id}/resume, MP4 ڈاؤن لوڈ)، حقوق کی تصدیق کا چیک باکس، Room checkpoints، WorkManager ریزیوم اور Part A اپلوڈر کے ذریعے منظوری کے بعد یوٹیوب پبلشنگ شامل ہے۔",
            whatIsMissingUrdu = "Settings میں اپنا self-hosted SupoClip Server URL اور API Key درج کرنا ضروری ہے (نہ ہونے پر واضح BLOCKED اسٹیٹ نظر آتی ہے)۔"
        ),
        FeatureTruthItem(
            featureName = "ECC Checklists, Measured Instinct Memory & Security Guard (Part D)",
            status = FeatureTruthStatus.REAL,
            filePaths = ".agents/skills/*, NOTICE.md, .github/workflows/build.yml, data/local/PartDEntities.kt, domain/instinct/InstinctMemoryEngine.kt",
            whatWorksUrdu = "TDD و Security-Review چیک لسٹس، صرف ماپے گئے views اور watch time سے Title/Caption/Niche Instinct Memory (Room v11 instincts ٹیبل)، ان ٹرسٹڈ میموری/ویب ٹیکسٹ سینڈ باکس (ActionPolicyGuard + UntrustedContextSanitizer)، اور GitHub Actions میں ecc-agentshield@1.6.0 رپورٹ اسٹیپ شامل ہے۔",
            whatIsMissingUrdu = "کچھ نہیں؛ Instinct اسکورنگ صرف حقیقی synced ویڈیو اسٹیٹس ہونے پر بنتی ہے۔"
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
            featureName = "One-Tap Google Sign-In & Posting Health (Part A)",
            status = FeatureTruthStatus.REAL,
            filePaths = "domain/auth/ChannelAuthManager.kt, ui/screens/PostingHealthScreen.kt, ui/screens/ChannelsScreen.kt, data/scheduler/UploadManager.kt, domain/pipeline/PipelineRunner.kt",
            whatWorksUrdu = "AuthorizationClient + CredentialManager سے بغیر ٹوکن کاپی پیسٹ کے ون-ٹیپ لاگ اِن، youtube.upload و youtube.readonly، سائلنٹ ریفریش، ری-لاگ اِن الرٹس، ریزومیبل اپلوڈ، 1600 کوٹہ ٹریکنگ، پرائیویٹ لاک کا سرخ انتباہ، Approval Queue اور فال بیک موڈ (YouTube Studio) فعال ہے۔",
            whatIsMissingUrdu = "اگر یوٹیوب پروجیکٹ آڈٹ مکمل نہ ہو تو ویڈیو خودکار Private رہتی ہے، جس کے لیے فال بیک موڈ شامل کیا گیا ہے۔"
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
        ),
        FeatureTruthItem(
            featureName = "Channel Analyzer & Watchlist Snapshots (Phase 9A)",
            status = FeatureTruthStatus.REAL,
            filePaths = "data/insights/YouTubeInsightsParser.kt, data/insights/InsightsRepository.kt, data/worker/WatchlistSnapshotWorker.kt, ui/screens/ChannelAnalyzerTab.kt",
            whatWorksUrdu = "ہینڈل/@URL/UC ID پارسنگ، پبلک اسٹیٹس، تازہ اپلوڈز، آؤٹ لائر اسکور، Shorts/Long تقسیم، واچ لسٹ اور روزانہ Room اسنیپ شاٹس (گراف >= 2 دن پر) کام کرتے ہیں۔",
            whatIsMissingUrdu = "پبلک تجزیہ صرف YouTube Data API Key سے چلتا ہے۔"
        ),
        FeatureTruthItem(
            featureName = "Video Intelligence, SEO Audit & Apply (Phase 9A)",
            status = FeatureTruthStatus.REAL,
            filePaths = "data/insights/YouTubeInsightsParser.kt, data/insights/InsightsRepository.kt, ui/screens/VideoIntelligenceTab.kt",
            whatWorksUrdu = "100 پوائنٹس SEO روبرک آڈٹ، فی گھنٹہ رفتار، AI کونسل تجاویز (اردو/انگریزی/رومن اردو)، Copy/Share اور تصدیق کے بعد OAuth videos.update کام کرتا ہے۔",
            whatIsMissingUrdu = "اپنی ویڈیو پر اپلائی کرنے کے لیے OAuth (force-ssl) ٹوکن درکار ہے۔"
        ),
        FeatureTruthItem(
            featureName = "Competitor & Trending Intelligence (Phase 9A)",
            status = FeatureTruthStatus.REAL,
            filePaths = "data/insights/YouTubeInsightsParser.kt, data/insights/InsightsRepository.kt, ui/screens/CompetitorIntelTab.kt",
            whatWorksUrdu = "حریف چینلز کا موازنہ، ٹائٹل پیٹرنز، پبلش رفتار، mostPopular علاقائی ٹرینڈنگ، اور اصل سورس لنکس کے ساتھ Opportunity رپورٹ Room میں محفوظ ہوتی ہے۔",
            whatIsMissingUrdu = "YouTube Data API Key درکار ہے۔"
        ),
        FeatureTruthItem(
            featureName = "AI SEO Engine & Pipeline Link (Phase 9B)",
            status = FeatureTruthStatus.REAL,
            filePaths = "domain/seo/SEOAgent.kt, ui/screens/SeoEngineTab.kt",
            whatWorksUrdu = "YouTube Autocomplete، حریف کی ورڈ گیپ، AI کونسل سے 3-10 عنوانات، تفصیل، اردو/انگریزی/رومن اردو کی ورڈز اور اگلی Pipeline جاب سے براہِ راست لنک موجود ہے۔",
            whatIsMissingUrdu = "AI کلید درکار ہے؛ کوئی فرضی سرچ والیوم نہیں دکھایا جاتا۔"
        ),
        FeatureTruthItem(
            featureName = "AI Assistant Chat with Room Citations (Phase 9B)",
            status = FeatureTruthStatus.REAL,
            filePaths = "domain/assistant/AssistantAgent.kt, ui/screens/AiAssistantTab.kt",
            whatWorksUrdu = "اردو/انگریزی/رومن اردو چیٹ جو Room کے اصل چینلز، اسنیپ شاٹس، ویڈیوز اور جابز سے حوالوں کے ساتھ جواب دیتی ہے اور صرف صارف کے confirm بٹن پر ایکشن شروع کرتی ہے۔",
            whatIsMissingUrdu = "AI پرووائیڈر کلید نہ ہونے پر لوکل Room حقائق اور واضح 'Not connected' وجہ دکھاتی ہے۔"
        ),
        FeatureTruthItem(
            featureName = "Urdu Nastaliq PDF, CSV & Scheduled Reports (Phase 9B)",
            status = FeatureTruthStatus.REAL,
            filePaths = "domain/reports/ReportBuilder.kt, domain/reports/PdfReportExporter.kt, data/worker/ScheduledReportWorker.kt, ui/screens/ReportsTab.kt",
            whatWorksUrdu = "Daily/Weekly/Monthly/Comparison/SEO/Competitor/Monetization رپورٹس Room سے بنتی ہیں، Noto Nastaliq Urdu RTL فونٹ کے ساتھ PdfDocument و CSV FileProvider سے شیئر ہوتی ہیں اور WorkManager/Telegram الرٹ چلتا ہے۔",
            whatIsMissingUrdu = "کچھ نہیں۔"
        ),
        FeatureTruthItem(
            featureName = "API Status Dashboard, Connection Diagnostics & Hugging Face Token (Phase 9C)",
            status = FeatureTruthStatus.REAL,
            filePaths = "domain/diagnostics/ApiDiagnosticsEngine.kt, data/secure/KeyHealthTester.kt, data/secure/SecurePrefs.kt, ui/screens/ApiHealthDiagnosticsTab.kt, ui/screens/SettingsScreen.kt",
            whatWorksUrdu = "تمام پرووائیڈرز بشمول Hugging Face کے لیے سبز/امبر/سرخ اسٹیٹس، HTTP کوڈ و لیٹنسی (ms)، کوٹہ اشارے، انٹرنیٹ/DNS/TLS/کلاک/OAuth Scopes تشخیص، اور Redacted رپورٹ کاپی شامل ہے۔",
            whatIsMissingUrdu = "کچھ نہیں۔"
        ),
        FeatureTruthItem(
            featureName = "Safe AI Tools Marketplace (Review-Only, Zero Auto-Exec) (Phase 9C)",
            status = FeatureTruthStatus.REAL,
            filePaths = "domain/marketplace/AiToolsMarketplaceRepository.kt, ui/screens/AiToolsMarketplaceTab.kt, data/local/Phase9Entities.kt",
            whatWorksUrdu = "GitHub REST اور Hugging Face Hub پر سرچ، SPDX لائسنس کمرشل سیفٹی، Desktop-Only انتباہ، Read-Only AI README خلاصہ، Tools to Review بک مارکس اور براؤزر لنک موجود ہیں؛ کوئی کوڈ خودکار ڈاؤن لوڈ یا رن نہیں ہوتا۔",
            whatIsMissingUrdu = "کچھ نہیں۔"
        )
    )
}

