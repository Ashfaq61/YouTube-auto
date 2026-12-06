package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "instincts")
data class InstinctEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long,
    val domain: String, // TITLE, CAPTION, NICHE
    val pattern: String,
    val confidence: Double, // 0.0..1.0 computed strictly from measured views & watch time
    val evidenceCount: Int,
    val totalMeasuredViews: Long,
    val totalMeasuredWatchHours: Double,
    val avgEngagementPct: Double,
    val sourceType: String = "MEASURED_VIDEO_STAT",
    val evidenceSummary: String,
    val updatedAt: Long = System.currentTimeMillis(),
    val createdAt: Long = System.currentTimeMillis()
)
