package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "channels")
data class ChannelEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val name: String,
    val youtubeChannelId: String,
    val niche: String,
    val language: String = "Urdu",
    val voiceStyle: String = "Urdu Cartoon Male",
    val postingPlanShorts: Int = 2,
    val postingPlanLong: Int = 3, // per week
    val timezone: String = "Asia/Karachi",
    val status: String = "Active", // Active, Paused, Error
    val yppProgressSubscribers: Int = 0,
    val yppProgressWatchHours: Int = 0,
    val yppProgressShortsViews: Long = 0L,
    val accessToken: String = "",
    val refreshToken: String = "",
    val tokenExpiry: Long = 0L,
    val createdAt: Long = System.currentTimeMillis()
)
