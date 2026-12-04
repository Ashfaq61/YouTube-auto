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
        VideoPostMortemEntity::class
    ],
    version = 2,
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

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "yt_autopilot_database"
                )
                    .addMigrations(MIGRATION_1_2)
                    .fallbackToDestructiveMigration()
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
