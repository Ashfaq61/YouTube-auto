package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ChannelEntity::class,
        StoryBankEntity::class,
        BrainMemoryEntity::class,
        QueueEntity::class,
        CouncilSessionEntity::class,
        LogEntity::class,
        AgentSkillEntity::class,
        SkillProposalEntity::class,
        ExperimentEntity::class,
        VideoPostMortemEntity::class,
        ComplianceAuditEntity::class,
        PipelineStepEntity::class,
        ChannelSnapshotEntity::class,
        VideoStatEntity::class,
        ChannelInsightMetricEntity::class,
        AnalystReportEntity::class,
        WatchlistChannelEntity::class,
        WatchlistSnapshotEntity::class,
        VideoIntelligenceEntity::class,
        CompetitorReportEntity::class,
        SeoPackageEntity::class,
        AssistantMessageEntity::class,
        SavedReportEntity::class,
        SavedMarketplaceToolEntity::class,
        AssetLicenseEntity::class,
        CartoonCharacterEntity::class,
        AuditLogEntity::class,
        ClipJobEntity::class,
        ClipEntity::class,
        InstinctEntity::class,
        FreeAiJobEntity::class,
        FreeAiModelCacheEntity::class,
        BrowserBookmarkEntity::class,
        BrowserHistoryEntity::class,
        BrowserDownloadEntity::class,
        VideoWebsiteDirectoryEntity::class,
        WebOperatorTaskEntity::class,
        WebOperatorAuditEntity::class,
        WebLibraryVideoEntity::class,
        CinematicProjectEntity::class,
        CinematicAssetEntity::class,
        CinematicSourceEntity::class
    ],
    version = 16,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun appDao(): AppDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `agent_skills` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `channelId` INTEGER NOT NULL,
                        `agentName` TEXT NOT NULL,
                        `skillSlug` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `version` INTEGER NOT NULL,
                        `contentMd` TEXT NOT NULL,
                        `enabled` INTEGER NOT NULL,
                        `isApproved` INTEGER NOT NULL,
                        `abWinRate` REAL NOT NULL,
                        `sourceType` TEXT NOT NULL,
                        `previousVersionContent` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `skill_proposals` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `channelId` INTEGER NOT NULL,
                        `agentName` TEXT NOT NULL,
                        `skillSlug` TEXT NOT NULL,
                        `proposedBy` TEXT NOT NULL,
                        `proposedContentMd` TEXT NOT NULL,
                        `sourceUrl` TEXT NOT NULL,
                        `abSummary` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `experiments` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `channelId` INTEGER NOT NULL,
                        `experimentType` TEXT NOT NULL,
                        `hypothesis` TEXT NOT NULL,
                        `variantA` TEXT NOT NULL,
                        `variantB` TEXT NOT NULL,
                        `impressionsA` INTEGER NOT NULL,
                        `impressionsB` INTEGER NOT NULL,
                        `metricValueA` REAL NOT NULL,
                        `metricValueB` REAL NOT NULL,
                        `minSampleThreshold` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `contentPillar` TEXT NOT NULL,
                        `winnerNote` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `video_post_mortems` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `channelId` INTEGER NOT NULL,
                        `videoTitle` TEXT NOT NULL,
                        `contentType` TEXT NOT NULL,
                        `views7Day` INTEGER NOT NULL,
                        `retentionPct` REAL NOT NULL,
                        `outcome` TEXT NOT NULL,
                        `probableCauseOrAction` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `queue` ADD COLUMN `errorMessage` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `queue` ADD COLUMN `videoId` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `queue` ADD COLUMN `updatedAt` INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `compliance_audits` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `channelId` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `passed` INTEGER NOT NULL,
                        `similarityScore` REAL NOT NULL,
                        `reason` TEXT NOT NULL,
                        `checkedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `queue` ADD COLUMN `outputFilePath` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `queue` ADD COLUMN `uploadBytesSent` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `queue` ADD COLUMN `uploadBytesTotal` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `queue` ADD COLUMN `uploadStatus` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `queue` ADD COLUMN `privacyStatus` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `queue` ADD COLUMN `requestedPrivacy` TEXT NOT NULL DEFAULT 'unlisted'")
                db.execSQL("ALTER TABLE `queue` ADD COLUMN `rejectionReason` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `queue` ADD COLUMN `failureReason` TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pipeline_steps` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `jobId` INTEGER NOT NULL,
                        `channelId` INTEGER NOT NULL,
                        `step` TEXT NOT NULL,
                        `stepOrder` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `startedAt` INTEGER NOT NULL,
                        `endedAt` INTEGER NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `providerUsed` TEXT NOT NULL,
                        `retryCount` INTEGER NOT NULL,
                        `errorMessage` TEXT NOT NULL,
                        `outputRef` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `channel_snapshots` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `channelId` INTEGER NOT NULL,
                        `dateIso` TEXT NOT NULL,
                        `subscribers` INTEGER NOT NULL,
                        `totalViews` INTEGER NOT NULL,
                        `videoCount` INTEGER NOT NULL,
                        `watchHoursEstimate` REAL NOT NULL,
                        `shortsViews90d` INTEGER NOT NULL,
                        `dailyViews` INTEGER NOT NULL,
                        `dailyWatchMinutes` REAL NOT NULL,
                        `avgViewDurationSec` REAL NOT NULL,
                        `source` TEXT NOT NULL,
                        `capturedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `video_stats` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `channelId` INTEGER NOT NULL,
                        `videoId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `publishedAt` TEXT NOT NULL,
                        `isShort` INTEGER NOT NULL,
                        `durationSeconds` INTEGER NOT NULL,
                        `views` INTEGER NOT NULL,
                        `likes` INTEGER NOT NULL,
                        `comments` INTEGER NOT NULL,
                        `estimatedMinutesWatched` REAL NOT NULL,
                        `avgViewDurationSec` REAL NOT NULL,
                        `engagementRatePct` REAL NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `channel_insight_metrics` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `channelId` INTEGER NOT NULL,
                        `category` TEXT NOT NULL,
                        `label` TEXT NOT NULL,
                        `valuePrimary` REAL NOT NULL,
                        `valueSecondary` REAL NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `analyst_reports` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `channelId` INTEGER NOT NULL,
                        `dateIso` TEXT NOT NULL,
                        `views` INTEGER NOT NULL,
                        `subsDelta` INTEGER NOT NULL,
                        `watchHours` REAL NOT NULL,
                        `summaryUrdu` TEXT NOT NULL,
                        `whatWorked` TEXT NOT NULL,
                        `whatFailed` TEXT NOT NULL,
                        `nextExperiment` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `watchlist_channels` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `channelId` INTEGER NOT NULL,
                        `youtubeChannelId` TEXT NOT NULL,
                        `handle` TEXT NOT NULL,
                        `inputQuery` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `thumbnailUrl` TEXT NOT NULL,
                        `country` TEXT NOT NULL,
                        `publishedAt` TEXT NOT NULL,
                        `uploadsPlaylistId` TEXT NOT NULL,
                        `subscriberCount` INTEGER NOT NULL,
                        `viewCount` INTEGER NOT NULL,
                        `videoCount` INTEGER NOT NULL,
                        `avgViewsPerVideo` REAL NOT NULL,
                        `medianViews` REAL NOT NULL,
                        `uploadFrequencyPerWeek` REAL NOT NULL,
                        `shortsCount` INTEGER NOT NULL,
                        `longCount` INTEGER NOT NULL,
                        `isCompetitor` INTEGER NOT NULL,
                        `recentVideosJson` TEXT NOT NULL,
                        `lastSyncedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `watchlist_snapshots` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `channelId` INTEGER NOT NULL,
                        `watchlistId` INTEGER NOT NULL,
                        `youtubeChannelId` TEXT NOT NULL,
                        `dateIso` TEXT NOT NULL,
                        `subscriberCount` INTEGER NOT NULL,
                        `viewCount` INTEGER NOT NULL,
                        `videoCount` INTEGER NOT NULL,
                        `capturedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `video_intelligence` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `channelId` INTEGER NOT NULL,
                        `videoId` TEXT NOT NULL,
                        `videoChannelId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `tagsJson` TEXT NOT NULL,
                        `categoryId` TEXT NOT NULL,
                        `durationSeconds` INTEGER NOT NULL,
                        `publishedAt` TEXT NOT NULL,
                        `thumbnailUrl` TEXT NOT NULL,
                        `views` INTEGER NOT NULL,
                        `likes` INTEGER NOT NULL,
                        `comments` INTEGER NOT NULL,
                        `engagementRatePct` REAL NOT NULL,
                        `viewsPerHour` REAL NOT NULL,
                        `seoScore` INTEGER NOT NULL,
                        `seoAuditJson` TEXT NOT NULL,
                        `aiSuggestionsJson` TEXT NOT NULL,
                        `analyzedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `competitor_reports` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `channelId` INTEGER NOT NULL,
                        `regionCode` TEXT NOT NULL,
                        `categoryId` TEXT NOT NULL,
                        `competitorIdsJson` TEXT NOT NULL,
                        `comparisonSummaryJson` TEXT NOT NULL,
                        `opportunitiesJson` TEXT NOT NULL,
                        `trendingSummaryJson` TEXT NOT NULL,
                        `reportMarkdown` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `seo_packages` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `channelId` INTEGER NOT NULL,
                        `topic` TEXT NOT NULL,
                        `languageMode` TEXT NOT NULL,
                        `variantsJson` TEXT NOT NULL,
                        `improvedDescription` TEXT NOT NULL,
                        `keywordsJson` TEXT NOT NULL,
                        `competitorGapJson` TEXT NOT NULL,
                        `hashtagsJson` TEXT NOT NULL,
                        `thumbnailConcept` TEXT NOT NULL,
                        `providerUsed` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `assistant_messages` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `channelId` INTEGER NOT NULL,
                        `role` TEXT NOT NULL,
                        `content` TEXT NOT NULL,
                        `citationsJson` TEXT NOT NULL,
                        `suggestedActionType` TEXT NOT NULL,
                        `suggestedActionPayload` TEXT NOT NULL,
                        `providerUsed` TEXT NOT NULL,
                        `errorMessage` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `saved_reports` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `channelId` INTEGER NOT NULL,
                        `reportType` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `summaryUrdu` TEXT NOT NULL,
                        `bodyMarkdown` TEXT NOT NULL,
                        `csvContent` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `saved_marketplace_tools` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `channelId` INTEGER NOT NULL,
                        `source` TEXT NOT NULL,
                        `toolId` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `author` TEXT NOT NULL,
                        `url` TEXT NOT NULL,
                        `licenseSpdx` TEXT NOT NULL,
                        `commercialSafe` TEXT NOT NULL,
                        `desktopOnlyFlag` INTEGER NOT NULL,
                        `desktopOnlyReason` TEXT NOT NULL,
                        `starsOrDownloads` INTEGER NOT NULL,
                        `description` TEXT NOT NULL,
                        `aiSummary` TEXT NOT NULL,
                        `savedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `asset_licenses` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `channelId` INTEGER NOT NULL,
                        `assetKey` TEXT NOT NULL,
                        `assetType` TEXT NOT NULL,
                        `licenseType` TEXT NOT NULL,
                        `ownerVerified` INTEGER NOT NULL,
                        `attributionNotes` TEXT NOT NULL,
                        `recordedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cartoon_characters` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `channelId` INTEGER NOT NULL,
                        `characterKey` TEXT NOT NULL,
                        `displayNameUrdu` TEXT NOT NULL,
                        `role` TEXT NOT NULL,
                        `primaryColorHex` TEXT NOT NULL,
                        `secondaryColorHex` TEXT NOT NULL,
                        `outfitStyle` TEXT NOT NULL,
                        `headgearStyle` TEXT NOT NULL,
                        `voicePitch` REAL NOT NULL,
                        `voiceRate` REAL NOT NULL,
                        `licenseType` TEXT NOT NULL,
                        `isBuiltIn` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `audit_logs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `channelId` INTEGER NOT NULL,
                        `actor` TEXT NOT NULL,
                        `action` TEXT NOT NULL,
                        `targetRef` TEXT NOT NULL,
                        `policyDecision` TEXT NOT NULL,
                        `details` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `clip_jobs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `channelId` INTEGER NOT NULL,
                        `sourceTitle` TEXT NOT NULL,
                        `sourceFilePath` TEXT NOT NULL,
                        `clipLengthPreset` TEXT NOT NULL,
                        `instructions` TEXT NOT NULL,
                        `rightsConfirmed` INTEGER NOT NULL,
                        `rightsConfirmedAt` INTEGER NOT NULL,
                        `remoteUploadRef` TEXT NOT NULL,
                        `remoteTaskId` TEXT NOT NULL,
                        `state` TEXT NOT NULL,
                        `checkpointStep` TEXT NOT NULL,
                        `progressPercent` INTEGER NOT NULL,
                        `progressStage` TEXT NOT NULL,
                        `retryCount` INTEGER NOT NULL,
                        `maxRetries` INTEGER NOT NULL,
                        `lastError` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `clips` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `channelId` INTEGER NOT NULL,
                        `clipJobId` INTEGER NOT NULL,
                        `remoteTaskId` TEXT NOT NULL,
                        `remoteClipId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `viralityScore` INTEGER NOT NULL,
                        `viralityReason` TEXT NOT NULL,
                        `durationSeconds` REAL NOT NULL,
                        `downloadUrl` TEXT NOT NULL,
                        `localFilePath` TEXT NOT NULL,
                        `downloadState` TEXT NOT NULL,
                        `publishState` TEXT NOT NULL,
                        `queueJobId` INTEGER NOT NULL,
                        `youtubeVideoId` TEXT NOT NULL,
                        `publishRetryCount` INTEGER NOT NULL,
                        `lastError` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `instincts` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `channelId` INTEGER NOT NULL,
                        `domain` TEXT NOT NULL,
                        `pattern` TEXT NOT NULL,
                        `confidence` REAL NOT NULL,
                        `evidenceCount` INTEGER NOT NULL,
                        `totalMeasuredViews` INTEGER NOT NULL,
                        `totalMeasuredWatchHours` REAL NOT NULL,
                        `avgEngagementPct` REAL NOT NULL,
                        `sourceType` TEXT NOT NULL,
                        `evidenceSummary` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `queue` ADD COLUMN `renderModeUsed` TEXT NOT NULL DEFAULT 'RIG_SILENT'")
                db.execSQL("ALTER TABLE `queue` ADD COLUMN `fallbackReason` TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `free_ai_jobs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `channelId` INTEGER NOT NULL,
                        `queueJobId` INTEGER NOT NULL,
                        `taskType` TEXT NOT NULL,
                        `prompt` TEXT NOT NULL,
                        `negativePrompt` TEXT NOT NULL,
                        `characterKey` TEXT NOT NULL,
                        `modelId` TEXT NOT NULL,
                        `gpuProvider` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `modeUsed` TEXT NOT NULL,
                        `fallbackReason` TEXT NOT NULL,
                        `remoteJobId` TEXT NOT NULL,
                        `outputAssetPath` TEXT NOT NULL,
                        `estimatedCostUsd` REAL NOT NULL,
                        `retryCount` INTEGER NOT NULL,
                        `maxRetries` INTEGER NOT NULL,
                        `nextRetryAt` INTEGER NOT NULL,
                        `lastError` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `free_ai_model_cache` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `modelId` TEXT NOT NULL,
                        `artifactKey` TEXT NOT NULL,
                        `artifactType` TEXT NOT NULL,
                        `localPath` TEXT NOT NULL,
                        `sha256` TEXT NOT NULL,
                        `sizeBytes` INTEGER NOT NULL,
                        `licenseSpdx` TEXT NOT NULL,
                        `lastUsedAt` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `queue` ADD COLUMN `actualImageModelId` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `queue` ADD COLUMN `actualVideoModelId` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `queue` ADD COLUMN `providerName` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `queue` ADD COLUMN `gpuExecutionProvider` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `queue` ADD COLUMN `imageOutputFilenames` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `queue` ADD COLUMN `videoOutputFilenames` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `queue` ADD COLUMN `generationTimestampMs` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `queue` ADD COLUMN `inferenceStatus` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `queue` ADD COLUMN `renderLogs` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `free_ai_jobs` ADD COLUMN `providerUsedHardware` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `free_ai_jobs` ADD COLUMN `executionLog` TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `web_operator_bookmarks` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `url` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `web_operator_history` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `tabId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `url` TEXT NOT NULL,
                        `visitedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `web_operator_downloads` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `url` TEXT NOT NULL,
                        `filename` TEXT NOT NULL,
                        `localPath` TEXT NOT NULL,
                        `mimeType` TEXT NOT NULL,
                        `bytesDownloaded` INTEGER NOT NULL,
                        `totalBytes` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `sourceDomain` TEXT NOT NULL,
                        `errorMessage` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `web_operator_sites` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `domain` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `url` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `freeTierAvailable` INTEGER NOT NULL,
                        `freeTierLimitSummary` TEXT NOT NULL,
                        `hasWatermark` INTEGER NOT NULL,
                        `maxResolution` TEXT NOT NULL,
                        `downloadAvailable` INTEGER NOT NULL,
                        `commercialRightsNote` TEXT NOT NULL,
                        `apiAvailable` INTEGER NOT NULL,
                        `loginRequired` INTEGER NOT NULL,
                        `tosSummary` TEXT NOT NULL,
                        `qualityScore` INTEGER NOT NULL,
                        `verificationStatus` TEXT NOT NULL,
                        `isUserPermitted` INTEGER NOT NULL,
                        `lastError` TEXT NOT NULL,
                        `lastCheckedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `web_operator_tasks` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `channelId` INTEGER NOT NULL,
                        `taskPrompt` TEXT NOT NULL,
                        `gagTitle` TEXT NOT NULL,
                        `autonomyMode` TEXT NOT NULL,
                        `currentStepIndex` INTEGER NOT NULL,
                        `currentStepName` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `selectedWebsiteDomain` TEXT NOT NULL,
                        `attemptedDomainsJson` TEXT NOT NULL,
                        `gagScriptJson` TEXT NOT NULL,
                        `downloadedVideoPath` TEXT NOT NULL,
                        `queueJobId` INTEGER NOT NULL,
                        `youtubeVideoId` TEXT NOT NULL,
                        `lastActionSummary` TEXT NOT NULL,
                        `lastError` TEXT NOT NULL,
                        `retryCount` INTEGER NOT NULL,
                        `maxRetries` INTEGER NOT NULL,
                        `checkpointJson` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `web_operator_audit` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `taskId` INTEGER NOT NULL,
                        `domain` TEXT NOT NULL,
                        `actionType` TEXT NOT NULL,
                        `targetSelectorOrCoords` TEXT NOT NULL,
                        `policyDecision` TEXT NOT NULL,
                        `detail` TEXT NOT NULL,
                        `screenshotPath` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `web_operator_sites` ADD COLUMN `freeExportOptions` TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `web_library_videos` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `taskId` INTEGER NOT NULL,
                        `channelId` INTEGER NOT NULL,
                        `gagTitle` TEXT NOT NULL,
                        `websiteDomain` TEXT NOT NULL,
                        `generationJobId` TEXT NOT NULL,
                        `modelOrProvider` TEXT NOT NULL,
                        `thumbnailPath` TEXT NOT NULL,
                        `mp4FilePath` TEXT NOT NULL,
                        `width` INTEGER NOT NULL,
                        `height` INTEGER NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `fileSizeBytes` INTEGER NOT NULL,
                        `licenseInfo` TEXT NOT NULL,
                        `jobLogs` TEXT NOT NULL,
                        `queueJobId` INTEGER NOT NULL,
                        `youtubeApprovalState` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cinematic_projects` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `channelId` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `genreMode` TEXT NOT NULL,
                        `visualLook` TEXT NOT NULL,
                        `scriptJson` TEXT NOT NULL,
                        `beatsMd` TEXT NOT NULL,
                        `factNotesMd` TEXT NOT NULL,
                        `renderPreset` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `localProjectDir` TEXT NOT NULL,
                        `outputMp4Path` TEXT NOT NULL,
                        `contactSheetPath` TEXT NOT NULL,
                        `srtPath` TEXT NOT NULL,
                        `creditsPath` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cinematic_assets` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `projectId` INTEGER NOT NULL,
                        `assetKey` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `commonsFilename` TEXT NOT NULL,
                        `sourceUrl` TEXT NOT NULL,
                        `credit` TEXT NOT NULL,
                        `license` TEXT NOT NULL,
                        `isCommercialVerified` INTEGER NOT NULL,
                        `localFilePath` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cinematic_sources` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `projectId` INTEGER NOT NULL,
                        `claimIndex` INTEGER NOT NULL,
                        `claimText` TEXT NOT NULL,
                        `sourceUrl` TEXT NOT NULL,
                        `archiveName` TEXT NOT NULL,
                        `verifiedDate` TEXT NOT NULL,
                        `factStatus` TEXT NOT NULL,
                        `recordedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "yt_autopilot_database"
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10,
                        MIGRATION_10_11,
                        MIGRATION_11_12,
                        MIGRATION_12_13,
                        MIGRATION_13_14,
                        MIGRATION_14_15,
                        MIGRATION_15_16
                    )
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
