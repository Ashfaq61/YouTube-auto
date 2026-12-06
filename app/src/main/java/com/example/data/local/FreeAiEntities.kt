package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "free_ai_jobs")
data class FreeAiJobEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long,
    val queueJobId: Long = 0L,
    val taskType: String, // CHARACTER_SHEET, BACKGROUND_PLATE, SCENE_KEYFRAME, VIDEO_CLIP, FRAME_INTERP
    val prompt: String,
    val negativePrompt: String = "",
    val characterKey: String = "",
    val modelId: String,
    val gpuProvider: String, // HF_ZEROGPU, KAGGLE_NOTEBOOK, GOOGLE_COLAB, FREE_COMFYUI, LOCAL_RIG_SILENT
    val status: String = "QUEUED", // QUEUED, DISPATCHED, POLLING, COMPLETED, FALLBACK_RIG, FAILED_RETRYABLE, BLOCKED_ZERO_SPEND
    val modeUsed: String = "RIG_SILENT", // FREE_AI_KEYFRAME, RIG_SILENT
    val fallbackReason: String = "",
    val remoteJobId: String = "",
    val outputAssetPath: String = "",
    val estimatedCostUsd: Double = 0.0,
    val retryCount: Int = 0,
    val maxRetries: Int = 3,
    val nextRetryAt: Long = 0L,
    val lastError: String = "",
    val providerUsedHardware: String = "",
    val executionLog: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "free_ai_model_cache")
data class FreeAiModelCacheEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val modelId: String,
    val artifactKey: String,
    val artifactType: String, // WORKFLOW_JSON, NOTEBOOK_IPYNB, CHARACTER_SHEET_PNG, BG_PLATE_PNG, SCENE_PNG, WEIGHT_MANIFEST
    val localPath: String,
    val sha256: String = "",
    val sizeBytes: Long = 0L,
    val licenseSpdx: String = "Apache-2.0",
    val lastUsedAt: Long = System.currentTimeMillis(),
    val createdAt: Long = System.currentTimeMillis()
)
