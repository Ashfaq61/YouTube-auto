package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "story_bank")
data class StoryBankEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long,
    val topic: String,
    val plot: String,
    val hook: String,
    val status: String = "Available", // Available, Used, Rejected
    val createdAt: Long = System.currentTimeMillis()
)
