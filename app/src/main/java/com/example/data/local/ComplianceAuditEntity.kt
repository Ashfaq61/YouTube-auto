package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "compliance_audits")
data class ComplianceAuditEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long = 0L,
    val title: String,
    val passed: Boolean,
    val similarityScore: Double,
    val reason: String,
    val checkedAt: Long = System.currentTimeMillis()
)
