# YT AutoPilot 2 — Autonomous Urdu 2D-Cartoon YouTube Agent (Android)

YT AutoPilot 2 is a fully autonomous multi-channel YouTube channel manager built for Android (Kotlin, Jetpack Compose, MVVM, Room, WorkManager, Retrofit).

## Features & Master Checklist
| Feature | Status | File Path |
| :--- | :--- | :--- |
| **Multi-Channel Support** | Done | `/app/src/main/java/com/example/data/local/ChannelEntity.kt` |
| **Anti-Template Variety Engine** | Done | `/app/src/main/java/com/example/data/repository/VarietyEngine.kt` |
| **Compliance & Quality Agents** | Done | `/app/src/main/java/com/example/data/repository/ComplianceAgent.kt` |
| **Viral Research Engine & Quota** | Done | `/app/src/main/java/com/example/data/repository/ResearchRepository.kt` |
| **AI Council & Strategy** | Done | `/app/src/main/java/com/example/data/network/CouncilService.kt` |
| **Production Pipeline & Scene Repair** | Done | `/app/src/main/java/com/example/data/production/ProductionPipeline.kt` |
| **Urdu Voice Generator (TTS)** | Done | `/app/src/main/java/com/example/data/production/VoiceGenerator.kt` |
| **Scheduler & Upload Manager** | Done | `/app/src/main/java/com/example/data/scheduler/UploadManager.kt` |
| **Community Urdu Auto-Replies** | Done | `/app/src/main/java/com/example/data/scheduler/CommunityAgent.kt` |
| **Analyst Agent & Hook Library** | Done | `/app/src/main/java/com/example/domain/analyst/AnalystAgent.kt` |
| **Channel Health Monitor** | Done | `/app/src/main/java/com/example/domain/health/HealthMonitor.kt` |
| **Telegram Alerts** | Done | `/app/src/main/java/com/example/domain/alerts/TelegramNotifier.kt` |

## Build Instructions
1. Open project in Android Studio or build via Gradle:
   `gradle assembleDebug`
2. Configure API keys (OpenRouter, YouTube Data API, Telegram Bot Token) in Settings screen (stored securely via EncryptedSharedPreferences).
