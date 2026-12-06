package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "clip_jobs")
data class ClipJobEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long,
    val sourceTitle: String,
    val sourceFilePath: String,
    val clipLengthPreset: String = "auto", // auto, short, medium, long
    val instructions: String = "",
    val rightsConfirmed: Boolean = false,
    val rightsConfirmedAt: Long = 0L,
    val remoteUploadRef: String = "",
    val remoteTaskId: String = "",
    val state: String = STATE_QUEUED, // QUEUED, UPLOADING_SOURCE, TASK_CREATED, PROCESSING, CLIPS_READY, FAILED, BLOCKED
    val checkpointStep: String = CHECKPOINT_NONE, // NONE, UPLOADED, TASK_SUBMITTED, CLIPS_FETCHED, COMPLETED
    val progressPercent: Int = 0,
    val progressStage: String = "",
    val retryCount: Int = 0,
    val maxRetries: Int = 3,
    val lastError: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val STATE_QUEUED = "QUEUED"
        const val STATE_UPLOADING_SOURCE = "UPLOADING_SOURCE"
        const val STATE_TASK_CREATED = "TASK_CREATED"
        const val STATE_PROCESSING = "PROCESSING"
        const val STATE_CLIPS_READY = "CLIPS_READY"
        const val STATE_FAILED = "FAILED"
        const val STATE_BLOCKED = "BLOCKED"

        const val CHECKPOINT_NONE = "NONE"
        const val CHECKPOINT_UPLOADED = "UPLOADED"
        const val CHECKPOINT_TASK_SUBMITTED = "TASK_SUBMITTED"
        const val CHECKPOINT_CLIPS_FETCHED = "CLIPS_FETCHED"
        const val CHECKPOINT_COMPLETED = "COMPLETED"
    }
}

@Entity(tableName = "clips")
data class ClipEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long,
    val clipJobId: Long,
    val remoteTaskId: String,
    val remoteClipId: String,
    val title: String,
    val viralityScore: Int = 0,
    val viralityReason: String = "",
    val durationSeconds: Double = 0.0,
    val downloadUrl: String = "",
    val localFilePath: String = "",
    val downloadState: String = DOWNLOAD_PENDING, // PENDING, DOWNLOADING, DOWNLOADED, FAILED
    val publishState: String = PUBLISH_NOT_QUEUED, // NOT_QUEUED, PENDING_APPROVAL, APPROVED, PUBLISHING, LIVE, FAILED_RETRY_QUEUED, LOCKED_PRIVATE
    val queueJobId: Long = 0L,
    val youtubeVideoId: String = "",
    val publishRetryCount: Int = 0,
    val lastError: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val DOWNLOAD_PENDING = "PENDING"
        const val DOWNLOAD_DOWNLOADING = "DOWNLOADING"
        const val DOWNLOAD_DOWNLOADED = "DOWNLOADED"
        const val DOWNLOAD_FAILED = "FAILED"

        const val PUBLISH_NOT_QUEUED = "NOT_QUEUED"
        const val PUBLISH_PENDING_APPROVAL = "PENDING_APPROVAL"
        const val PUBLISH_APPROVED = "APPROVED"
        const val PUBLISH_PUBLISHING = "PUBLISHING"
        const val PUBLISH_LIVE = "LIVE"
        const val PUBLISH_FAILED_RETRY_QUEUED = "FAILED_RETRY_QUEUED"
        const val PUBLISH_LOCKED_PRIVATE = "LOCKED_PRIVATE"
    }
}
