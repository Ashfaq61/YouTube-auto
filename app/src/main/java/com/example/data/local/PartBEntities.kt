package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "asset_licenses")
data class AssetLicenseEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long,
    val assetKey: String,
    val assetType: String, // CHARACTER_RIG, MUSIC, SFX, VOICE_TTS, BACKGROUND
    val licenseType: String, // TOON_PILOT_ORIGINAL_CC0, USER_OWNED, ROYALTY_FREE_VERIFIED
    val ownerVerified: Boolean = true,
    val attributionNotes: String = "",
    val recordedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "cartoon_characters")
data class CartoonCharacterEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long,
    val characterKey: String,
    val displayNameUrdu: String,
    val role: String, // Elder, Kid, Animal, Narrator
    val primaryColorHex: String,
    val secondaryColorHex: String,
    val outfitStyle: String, // KURTA_WAISTCOAT, FROCK_DUPATTA, FUR_MANE, FEATHERS
    val headgearStyle: String, // PAGRI, TOPI, BOW, NONE
    val voicePitch: Float = 1.0f,
    val voiceRate: Float = 0.95f,
    val licenseType: String = "TOON_PILOT_ORIGINAL_CC0",
    val isBuiltIn: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "audit_logs")
data class AuditLogEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long,
    val actor: String, // AUTONOMOUS_AGENT, USER_APPROVED, QUALITY_GATE, UPLOAD_GUARD
    val action: String, // STORY_GENERATED, RENDER_STARTED, QUALITY_GATE_PASS, UPLOAD_BLOCKED, JOB_APPROVED
    val targetRef: String = "",
    val policyDecision: String = "ALLOWED", // ALLOWED, REQUIRES_APPROVAL, BLOCKED
    val details: String = "",
    val createdAt: Long = System.currentTimeMillis()
)
