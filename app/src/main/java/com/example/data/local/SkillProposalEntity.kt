package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "skill_proposals")
data class SkillProposalEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long = 0L,
    val agentName: String,
    val skillSlug: String,
    val proposedBy: String, // UpgradeAgent, AnalystAgent, URL_Import
    val proposedContentMd: String,
    val sourceUrl: String = "",
    val abSummary: String = "",
    val status: String = "PendingReview", // PendingReview, Approved, Rejected
    val createdAt: Long = System.currentTimeMillis()
)
