package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "video_post_mortems")
data class VideoPostMortemEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long = 1L,
    val videoTitle: String,
    val contentType: String = "Evergreen", // Evergreen, Trend
    val views7Day: Long = 0L,
    val retentionPct: Double = 0.0,
    val outcome: String, // Winner, Loser
    val probableCauseOrAction: String,
    val createdAt: Long = System.currentTimeMillis()
)
