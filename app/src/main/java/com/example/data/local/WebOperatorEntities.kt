package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "web_operator_bookmarks")
data class BrowserBookmarkEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val title: String,
    val url: String,
    val category: String = "AI Video",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "web_operator_history")
data class BrowserHistoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val tabId: String,
    val title: String,
    val url: String,
    val visitedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "web_operator_downloads")
data class BrowserDownloadEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val url: String,
    val filename: String,
    val localPath: String = "",
    val mimeType: String = "video/mp4",
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val status: String = STATUS_PENDING, // PENDING, DOWNLOADING, COMPLETED, VERIFIED_VIDEO, FAILED
    val sourceDomain: String = "",
    val errorMessage: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val STATUS_PENDING = "PENDING"
        const val STATUS_DOWNLOADING = "DOWNLOADING"
        const val STATUS_COMPLETED = "COMPLETED"
        const val STATUS_VERIFIED_VIDEO = "VERIFIED_VIDEO"
        const val STATUS_FAILED = "FAILED"
    }
}

@Entity(tableName = "web_operator_sites")
data class VideoWebsiteDirectoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val domain: String,
    val displayName: String,
    val url: String,
    val category: String = "T2V_CARTOON", // T2V, I2V, T2V_CARTOON, AI_CARTOON, CHARACTER_ANIMATION, VIDEO_EDITING
    val freeTierAvailable: Boolean = false,
    val freeTierLimitSummary: String = "",
    val freeExportOptions: String = "",
    val hasWatermark: Boolean = true,
    val maxResolution: String = "",
    val downloadAvailable: Boolean = false,
    val commercialRightsNote: String = "",
    val apiAvailable: Boolean = false,
    val loginRequired: Boolean = false,
    val tosSummary: String = "",
    val qualityScore: Int = 0, // 0..100
    val verificationStatus: String = VERIFY_UNVERIFIED, // VERIFIED_FREE, FREEMIUM_WATERMARK, PAID_ONLY, UNAVAILABLE, UNVERIFIED
    val isUserPermitted: Boolean = true,
    val lastError: String = "",
    val lastCheckedAt: Long = 0L
) {
    companion object {
        const val VERIFY_FREE = "VERIFIED_FREE"
        const val VERIFY_FREEMIUM = "FREEMIUM_WATERMARK"
        const val VERIFY_PAID_ONLY = "PAID_ONLY"
        const val VERIFY_UNAVAILABLE = "UNAVAILABLE"
        const val VERIFY_UNVERIFIED = "UNVERIFIED"
    }
}

@Entity(tableName = "web_operator_tasks")
data class WebOperatorTaskEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long,
    val taskPrompt: String,
    val gagTitle: String = "",
    val autonomyMode: String = "ASSISTED", // OBSERVE, ASSISTED, AUTONOMOUS_FREE
    val currentStepIndex: Int = 0,
    val currentStepName: String = "CREATED",
    val status: String = STATUS_QUEUED, // QUEUED, RUNNING, PAUSED, NEEDS_USER_APPROVAL, BLOCKED_CAPTCHA, BLOCKED_PAYWALL, BLOCKED_SECURITY, COMPLETED_PENDING_YT_APPROVAL, FAILED, STOPPED
    val selectedWebsiteDomain: String = "",
    val attemptedDomainsJson: String = "[]",
    val gagScriptJson: String = "",
    val downloadedVideoPath: String = "",
    val queueJobId: Long = 0L,
    val youtubeVideoId: String = "",
    val lastActionSummary: String = "",
    val lastError: String = "",
    val retryCount: Int = 0,
    val maxRetries: Int = 3,
    val checkpointJson: String = "{}",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val STATUS_QUEUED = "QUEUED"
        const val STATUS_RUNNING = "RUNNING"
        const val STATUS_PAUSED = "PAUSED"
        const val STATUS_NEEDS_USER_APPROVAL = "NEEDS_USER_APPROVAL"
        const val STATUS_BLOCKED_CAPTCHA = "BLOCKED_CAPTCHA"
        const val STATUS_BLOCKED_PAYWALL = "BLOCKED_PAYWALL"
        const val STATUS_BLOCKED_SECURITY = "BLOCKED_SECURITY"
        const val STATUS_COMPLETED_PENDING_YT_APPROVAL = "COMPLETED_PENDING_YT_APPROVAL"
        const val STATUS_FAILED = "FAILED"
        const val STATUS_STOPPED = "STOPPED"
    }
}

@Entity(tableName = "web_operator_audit")
data class WebOperatorAuditEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val taskId: Long = 0L,
    val domain: String = "",
    val actionType: String,
    val targetSelectorOrCoords: String = "",
    val policyDecision: String = "ALLOWED", // ALLOWED, NEEDS_USER_APPROVAL, BLOCKED_INJECTION, BLOCKED_CAPTCHA, BLOCKED_PAYWALL, BLOCKED_SPEND, BLOCKED_OBSERVE_ONLY
    val detail: String = "",
    val screenshotPath: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "web_library_videos")
data class WebLibraryVideoEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val taskId: Long = 0L,
    val channelId: Long = 0L,
    val gagTitle: String,
    val websiteDomain: String,
    val generationJobId: String = "",
    val modelOrProvider: String = "",
    val thumbnailPath: String = "",
    val mp4FilePath: String,
    val width: Int = 0,
    val height: Int = 0,
    val durationMs: Long = 0L,
    val fileSizeBytes: Long = 0L,
    val licenseInfo: String = "",
    val jobLogs: String = "",
    val queueJobId: Long = 0L,
    val youtubeApprovalState: String = "PENDING_APPROVAL",
    val createdAt: Long = System.currentTimeMillis()
)

