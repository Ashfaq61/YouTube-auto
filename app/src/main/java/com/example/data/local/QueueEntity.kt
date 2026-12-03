package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "queue")
data class QueueEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long,
    val videoType: String, // Short or Long
    val title: String,
    val script: String,
    val status: String = "Queued", // Queued, Producing, Publishing, Published, Failed
    val scheduledTime: Long = System.currentTimeMillis()
)
