package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "pipeline_steps")
data class PipelineStepEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val jobId: Long,
    val channelId: Long,
    val step: String, // IDEA, SCRIPT, PROOFREAD, COMPLIANCE, VOICE, IMAGES, ANIMATION, RENDER, FILE_CHECK, UPLOAD, PROCESSING, LIVE
    val stepOrder: Int,
    val status: String = "PENDING", // PENDING, RUNNING, OK, FAILED, SKIPPED
    val startedAt: Long = 0L,
    val endedAt: Long = 0L,
    val durationMs: Long = 0L,
    val providerUsed: String = "",
    val retryCount: Int = 0,
    val errorMessage: String = "",
    val outputRef: String = ""
) {
    companion object {
        const val STATUS_PENDING = "PENDING"
        const val STATUS_RUNNING = "RUNNING"
        const val STATUS_SUCCESS = "OK"
        const val STATUS_FAILED = "FAILED"
        const val STATUS_SKIPPED = "SKIPPED"
    }
}
