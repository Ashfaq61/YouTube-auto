package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "app_logs")
data class LogEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long = 0L,
    val level: String, // INFO, WARN, ERROR
    val message: String,
    val timestamp: Long = System.currentTimeMillis()
)
