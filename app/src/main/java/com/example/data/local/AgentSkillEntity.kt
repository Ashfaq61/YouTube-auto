package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "agent_skills")
data class AgentSkillEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long = 0L,
    val agentName: String,
    val skillSlug: String,
    val title: String,
    val version: Int = 1,
    val contentMd: String,
    val enabled: Boolean = true,
    val isApproved: Boolean = true,
    val abWinRate: Double = 0.0,
    val sourceType: String = "built_in", // built_in, proposed, imported_url
    val previousVersionContent: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)
