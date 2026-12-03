package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "brain_memory")
data class BrainMemoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long,
    val lesson: String,
    val category: String, // Hook, Pacing, Thumbnail, SEO, Retention
    val timestamp: Long = System.currentTimeMillis()
)
