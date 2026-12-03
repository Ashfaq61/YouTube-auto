package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "council_sessions")
data class CouncilSessionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val topic: String,
    val judgeVerdict: String,
    val actionTaken: String,
    val result: String = "Pending",
    val timestamp: Long = System.currentTimeMillis()
)
