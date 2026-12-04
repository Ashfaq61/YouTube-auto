package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "watchlist_channels")
data class WatchlistChannelEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long,
    val youtubeChannelId: String,
    val handle: String = "",
    val inputQuery: String = "",
    val title: String,
    val description: String = "",
    val thumbnailUrl: String = "",
    val country: String = "",
    val publishedAt: String = "",
    val uploadsPlaylistId: String = "",
    val subscriberCount: Long = 0L,
    val viewCount: Long = 0L,
    val videoCount: Int = 0,
    val avgViewsPerVideo: Double = 0.0,
    val medianViews: Double = 0.0,
    val uploadFrequencyPerWeek: Double = 0.0,
    val shortsCount: Int = 0,
    val longCount: Int = 0,
    val isCompetitor: Boolean = false,
    val recentVideosJson: String = "[]",
    val lastSyncedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "watchlist_snapshots")
data class WatchlistSnapshotEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long,
    val watchlistId: Long,
    val youtubeChannelId: String,
    val dateIso: String,
    val subscriberCount: Long = 0L,
    val viewCount: Long = 0L,
    val videoCount: Int = 0,
    val capturedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "video_intelligence")
data class VideoIntelligenceEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long,
    val videoId: String,
    val videoChannelId: String = "",
    val title: String,
    val description: String = "",
    val tagsJson: String = "[]",
    val categoryId: String = "",
    val durationSeconds: Int = 0,
    val publishedAt: String = "",
    val thumbnailUrl: String = "",
    val views: Long = 0L,
    val likes: Long = 0L,
    val comments: Long = 0L,
    val engagementRatePct: Double = 0.0,
    val viewsPerHour: Double = 0.0,
    val seoScore: Int = 0,
    val seoAuditJson: String = "[]",
    val aiSuggestionsJson: String = "",
    val analyzedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "competitor_reports")
data class CompetitorReportEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long,
    val regionCode: String = "PK",
    val categoryId: String = "",
    val competitorIdsJson: String = "[]",
    val comparisonSummaryJson: String = "[]",
    val opportunitiesJson: String = "[]",
    val trendingSummaryJson: String = "[]",
    val reportMarkdown: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "seo_packages")
data class SeoPackageEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long,
    val topic: String,
    val languageMode: String = "Urdu + English + Roman Urdu",
    val variantsJson: String = "[]",
    val improvedDescription: String = "",
    val keywordsJson: String = "[]",
    val competitorGapJson: String = "[]",
    val hashtagsJson: String = "[]",
    val thumbnailConcept: String = "",
    val providerUsed: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "assistant_messages")
data class AssistantMessageEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long,
    val role: String, // user, assistant
    val content: String,
    val citationsJson: String = "[]",
    val suggestedActionType: String = "", // ANALYZE_CHANNEL, GENERATE_TITLES, CREATE_REPORT
    val suggestedActionPayload: String = "",
    val providerUsed: String = "",
    val errorMessage: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "saved_reports")
data class SavedReportEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long,
    val reportType: String, // DAILY, WEEKLY, MONTHLY, COMPARISON, SEO_AUDIT, COMPETITOR, MONETIZATION
    val title: String,
    val summaryUrdu: String = "",
    val bodyMarkdown: String,
    val csvContent: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "saved_marketplace_tools")
data class SavedMarketplaceToolEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long,
    val source: String, // GITHUB, HUGGINGFACE
    val toolId: String,
    val name: String,
    val author: String = "",
    val url: String,
    val licenseSpdx: String = "UNKNOWN",
    val commercialSafe: String = "UNKNOWN", // SAFE, CAUTION, RESTRICTED, UNKNOWN
    val desktopOnlyFlag: Boolean = false,
    val desktopOnlyReason: String = "",
    val starsOrDownloads: Long = 0L,
    val description: String = "",
    val aiSummary: String = "",
    val savedAt: Long = System.currentTimeMillis()
)

