package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "channel_snapshots")
data class ChannelSnapshotEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long,
    val dateIso: String, // YYYY-MM-DD
    val subscribers: Long = 0L,
    val totalViews: Long = 0L,
    val videoCount: Int = 0,
    val watchHoursEstimate: Double = 0.0,
    val shortsViews90d: Long = 0L,
    val dailyViews: Long = 0L,
    val dailyWatchMinutes: Double = 0.0,
    val avgViewDurationSec: Double = 0.0,
    val source: String = "DATA_API", // DATA_API, ANALYTICS_API
    val capturedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "video_stats")
data class VideoStatEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long,
    val videoId: String,
    val title: String,
    val publishedAt: String = "",
    val isShort: Boolean = false,
    val durationSeconds: Int = 0,
    val views: Long = 0L,
    val likes: Long = 0L,
    val comments: Long = 0L,
    val estimatedMinutesWatched: Double = 0.0,
    val avgViewDurationSec: Double = 0.0,
    val engagementRatePct: Double = 0.0,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "channel_insight_metrics")
data class ChannelInsightMetricEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long,
    val category: String, // TRAFFIC, DEMOGRAPHICS, COUNTRY, RETENTION
    val label: String,
    val valuePrimary: Double = 0.0,
    val valueSecondary: Double = 0.0,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "analyst_reports")
data class AnalystReportEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long,
    val dateIso: String,
    val views: Long = 0L,
    val subsDelta: Long = 0L,
    val watchHours: Double = 0.0,
    val summaryUrdu: String,
    val whatWorked: String,
    val whatFailed: String,
    val nextExperiment: String,
    val createdAt: Long = System.currentTimeMillis()
)
