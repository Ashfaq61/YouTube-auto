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
    val status: String = "PLANNED", // PLANNED, RENDERING, UPLOADING, LIVE, FAILED
    val scheduledTime: Long = System.currentTimeMillis(),
    val errorMessage: String = "",
    val videoId: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    val outputFilePath: String = "",
    val uploadBytesSent: Long = 0L,
    val uploadBytesTotal: Long = 0L,
    val uploadStatus: String = "",
    val privacyStatus: String = "",
    val requestedPrivacy: String = "unlisted",
    val rejectionReason: String = "",
    val failureReason: String = "",
    val renderModeUsed: String = "AI_ILLUSTRATED",
    val fallbackReason: String = "",
    val actualImageModelId: String = "",
    val actualVideoModelId: String = "",
    val providerName: String = "",
    val gpuExecutionProvider: String = "",
    val imageOutputFilenames: String = "",
    val videoOutputFilenames: String = "",
    val generationTimestampMs: Long = 0L,
    val inferenceStatus: String = "",
    val renderLogs: String = ""
)
