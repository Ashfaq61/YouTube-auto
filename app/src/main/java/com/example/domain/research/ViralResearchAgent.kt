package com.example.domain.research

import com.example.data.local.AppDao
import com.example.data.local.AuditLogEntity
import com.example.data.local.StoryBankEntity
import com.example.data.network.CouncilService
import com.example.data.network.VideoItem
import com.example.data.repository.ResearchRepository
import com.example.data.repository.VarietyEngine
import com.example.domain.cartoon.SilentGagEngine
import com.example.domain.cartoon.SilentGagScriptJson
import com.example.domain.cartoon.UrduStoryEngine
import com.example.domain.cartoon.UrduStoryJson
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.temporal.ChronoUnit

data class ViralOutlierInsight(
    val videoId: String,
    val title: String,
    val channelTitle: String,
    val views: Long,
    val likes: Long,
    val comments: Long,
    val viewsPerHour: Double,
    val engagementPct: Double,
    val duplicateSimilarity: Double,
    val isNovelTopic: Boolean,
    val recommendedAngleUrdu: String
)

object ViralScoreCalculator {
    fun evaluateOutlier(
        video: VideoItem,
        pastStories: List<StoryBankEntity>,
        nowMillis: Long = System.currentTimeMillis()
    ): ViralOutlierInsight {
        val title = video.snippet?.title.orEmpty().ifBlank { "Untitled" }
        val chTitle = video.snippet?.channelTitle.orEmpty().ifBlank { "Unknown" }
        val views = video.statistics?.viewCount?.toLongOrNull() ?: 0L
        val likes = video.statistics?.likeCount?.toLongOrNull() ?: 0L
        val comments = video.statistics?.commentCount?.toLongOrNull() ?: 0L

        val hoursSince = try {
            val pub = video.snippet?.publishedAt.orEmpty()
            if (pub.isNotBlank()) {
                val inst = Instant.parse(pub)
                ChronoUnit.HOURS.between(inst, Instant.ofEpochMilli(nowMillis)).coerceAtLeast(1L)
            } else 24L
        } catch (_: Exception) {
            24L
        }

        val velocity = views.toDouble() / hoursSince.toDouble()
        val engPct = if (views > 0L) ((likes + comments).toDouble() / views.toDouble()) * 100.0 else 0.0
        val sim = VarietyEngine().calculateSimilarity(title, pastStories)
        val isNovel = sim < 0.45

        val angle = if (isNovel) {
            "نیا موضوع (Novelty ${(100 - (sim * 100)).toInt()}%): اس پیٹرن پر اصل Silent 2D Comedy گیگز یا کارٹون بنائیں۔"
        } else {
            "چینل پر ملتا جلتا موضوع پہلے سے موجود ہے (${(sim * 100).toInt()}% مشابہت) — منفرد موڑ شامل کریں۔"
        }

        return ViralOutlierInsight(
            videoId = video.id.orEmpty(),
            title = title,
            channelTitle = chTitle,
            views = views,
            likes = likes,
            comments = comments,
            viewsPerHour = velocity,
            engagementPct = engPct,
            duplicateSimilarity = sim,
            isNovelTopic = isNovel,
            recommendedAngleUrdu = angle
        )
    }
}

class ViralResearchAgent(
    private val dao: AppDao,
    private val researchRepository: ResearchRepository,
    private val councilService: CouncilService
) {
    suspend fun discoverViralCartoonOpportunities(
        channelId: Long,
        query: String,
        youtubeApiKey: String
    ): List<ViralOutlierInsight> {
        val pastStories = try {
            if (channelId > 0L) dao.getStoriesForChannel(channelId).first() else emptyList()
        } catch (_: Exception) {
            emptyList()
        }

        val rawOutliers = researchRepository.fetchOutliers(query, youtubeApiKey)
        val insights = rawOutliers.map { (video, _) ->
            ViralScoreCalculator.evaluateOutlier(video, pastStories)
        }.sortedByDescending { if (it.isNovelTopic) it.viewsPerHour * 1.25 else it.viewsPerHour * 0.5 }

        try {
            dao.appendAuditLog(
                AuditLogEntity(
                    channelId = channelId,
                    actor = "VIRAL_RESEARCH_AGENT",
                    action = "RESEARCH_OUTLIERS",
                    targetRef = query,
                    policyDecision = "ALLOWED",
                    details = "Found ${insights.size} real YouTube outliers (${insights.count { it.isNovelTopic }} novel)"
                )
            )
        } catch (_: Exception) {}

        return insights
    }

    suspend fun convertInsightToSilentGagScript(
        channelId: Long,
        insight: ViralOutlierInsight,
        videoType: String = "Short",
        theme: String = "street"
    ): Result<SilentGagScriptJson> {
        val pastStories = try {
            if (channelId > 0L) dao.getStoriesForChannel(channelId).first() else emptyList()
        } catch (_: Exception) {
            emptyList()
        }
        val aiRes = SilentGagEngine.generateGagScriptWithCouncil(
            councilService = councilService,
            topic = "Original silent 2D slapstick visual gag compilation inspired by audience theme: ${insight.title}",
            videoType = videoType,
            theme = theme,
            pastStories = pastStories
        )
        if (aiRes.isSuccess) {
            val gScript = aiRes.getOrThrow()
            try {
                dao.insertStory(
                    StoryBankEntity(
                        channelId = channelId,
                        topic = gScript.titleMetadata,
                        plot = gScript.gags.joinToString(" | ") { it.twistSummary }.take(350),
                        hook = gScript.gags.firstOrNull()?.setupSummary.orEmpty(),
                        status = "Available"
                    )
                )
                dao.appendAuditLog(
                    AuditLogEntity(
                        channelId = channelId,
                        actor = "VIRAL_RESEARCH_AGENT",
                        action = "SILENT_GAG_BRIEF_CREATED",
                        targetRef = gScript.titleMetadata,
                        policyDecision = "ALLOWED",
                        details = "Created original Silent 2D Comedy script (${gScript.gags.size} gags) from outlier ${insight.videoId}"
                    )
                )
            } catch (_: Exception) {}
            return Result.success(gScript)
        }
        return aiRes
    }

    suspend fun convertInsightToStoryJson(
        channelId: Long,
        insight: ViralOutlierInsight,
        videoType: String = "Short"
    ): Result<UrduStoryJson> {
        val aiStory = UrduStoryEngine.generateStructuredStoryWithCouncil(
            councilService = councilService,
            topic = "Original Urdu 2D moral cartoon inspired by audience interest in: ${insight.title}",
            videoType = videoType
        )
        if (aiStory.isSuccess) {
            val story = aiStory.getOrThrow()
            try {
                dao.insertStory(
                    StoryBankEntity(
                        channelId = channelId,
                        topic = story.title,
                        plot = story.moralLesson,
                        hook = story.scenes.firstOrNull()?.dialogues?.firstOrNull()?.textUrdu.orEmpty(),
                        status = "Available"
                    )
                )
                dao.appendAuditLog(
                    AuditLogEntity(
                        channelId = channelId,
                        actor = "VIRAL_RESEARCH_AGENT",
                        action = "STORY_BRIEF_CREATED",
                        targetRef = story.title,
                        policyDecision = "ALLOWED",
                        details = "Created original RTL Urdu story brief from YouTube outlier ${insight.videoId}"
                    )
                )
            } catch (_: Exception) {}
            return Result.success(story)
        }
        return aiStory
    }
}
