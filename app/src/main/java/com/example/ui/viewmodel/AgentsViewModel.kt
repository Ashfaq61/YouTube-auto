package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppDatabase
import com.example.data.local.ComplianceAuditEntity
import com.example.data.local.StoryBankEntity
import com.example.data.repository.ComplianceAgent
import com.example.data.repository.QualityReviewer
import com.example.data.repository.VarietyEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class AgentsViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AppDatabase.getDatabase(application).appDao()
    private val varietyEngine = VarietyEngine()
    private val complianceAgent = ComplianceAgent()
    private val qualityReviewer = QualityReviewer()

    private val _auditResult = MutableStateFlow<String>("No audit run yet.")
    val auditResult: StateFlow<String> = _auditResult.asStateFlow()

    fun addStoryToBank(channelId: Long, topic: String, plot: String, hook: String) {
        viewModelScope.launch {
            dao.insertStory(
                StoryBankEntity(
                    channelId = channelId,
                    topic = topic,
                    plot = plot,
                    hook = hook
                )
            )
        }
    }

    fun testVarietyAndCompliance(channelId: Long, topic: String, script: String, hook: String, pastStories: List<StoryBankEntity>) {
        val similarity = varietyEngine.calculateSimilarity(topic, pastStories)
        val compliance = complianceAgent.auditScript(topic, script, similarity)
        val quality = qualityReviewer.review(hook, script)

        viewModelScope.launch {
            try {
                dao.insertComplianceAudit(
                    ComplianceAuditEntity(
                        channelId = channelId,
                        title = topic.ifBlank { "Untitled Script" },
                        passed = compliance.isPassed && quality.overallPassed,
                        similarityScore = similarity,
                        reason = compliance.reason
                    )
                )
            } catch (_: Exception) {}
        }

        _auditResult.value = """
            [Variety Engine]: Similarity Score = ${(similarity * 100).toInt()}% (Threshold: 35%)
            [Compliance Agent]: ${compliance.reason} (Made for Kids: ${compliance.madeForKids})
            [Quality Reviewer]: Hook=${quality.hookScore}/10, Pacing=${quality.pacingScore}/10, Passed=${quality.overallPassed}
        """.trimIndent()
    }
}
