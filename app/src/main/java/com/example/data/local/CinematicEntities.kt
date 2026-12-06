package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "cinematic_projects")
data class CinematicProjectEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long,
    val title: String,
    val genreMode: String, // HISTORICAL, TRUE_CRIME, SCIENCE_TECH, BUSINESS, FOUNDER, PRODUCT_LAUNCH, MAPS, EDUCATIONAL, YOUTUBE_STORY
    val visualLook: String, // wall, slate, charcoal, paper, studio, blueprint, night
    val scriptJson: String,
    val beatsMd: String,
    val factNotesMd: String,
    val renderPreset: String, // draft, final, low_mem
    val status: String, // CREATED, SCRIPT_READY, BEATS_APPROVED, DRAFT_RENDERED, FINAL_RENDERED
    val localProjectDir: String,
    val outputMp4Path: String,
    val contactSheetPath: String,
    val srtPath: String,
    val creditsPath: String,
    val updatedAt: Long = System.currentTimeMillis(),
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "cinematic_assets")
data class CinematicAssetEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val projectId: Long,
    val assetKey: String, // P01, etc.
    val kind: String, // photo, doc, map, recreation
    val title: String,
    val commonsFilename: String,
    val sourceUrl: String,
    val credit: String,
    val license: String,
    val isCommercialVerified: Boolean,
    val localFilePath: String,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "cinematic_sources")
data class CinematicSourceEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val projectId: Long,
    val claimIndex: Int,
    val claimText: String,
    val sourceUrl: String,
    val archiveName: String,
    val verifiedDate: String,
    val factStatus: String, // VERIFIED, RECREATION, UNCERTAIN
    val recordedAt: Long = System.currentTimeMillis()
)
