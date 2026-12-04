package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "experiments")
data class ExperimentEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val channelId: Long = 1L,
    val experimentType: String, // Hook, Title, Thumbnail, PublishSlot, SkillAB
    val hypothesis: String,
    val variantA: String,
    val variantB: String,
    val impressionsA: Int = 0,
    val impressionsB: Int = 0,
    val metricValueA: Double = 0.0,
    val metricValueB: Double = 0.0,
    val minSampleThreshold: Int = 500,
    val status: String = "Running", // Running, Inconclusive, WinnerA, WinnerB
    val contentPillar: String = "Evergreen", // Evergreen, Trend
    val winnerNote: String = "",
    val createdAt: Long = System.currentTimeMillis()
)
