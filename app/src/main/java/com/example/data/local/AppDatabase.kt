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
        AnalystReportEntity::class
    ],
    version = 5,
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

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "yt_autopilot_database"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .fallbackToDestructiveMigration()
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
