package com.example.domain.skills

import android.content.Context
import com.example.data.local.AgentSkillEntity
import com.example.data.local.AppDao
import com.example.data.local.SkillProposalEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

class SkillEngine(private val context: Context, private val dao: AppDao) {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    suspend fun seedStarterSkillsIfEmpty() = withContext(Dispatchers.IO) {
        if (dao.getSkillCount() > 0) return@withContext

        val starters = listOf(
            AgentSkillEntity(
                channelId = 0L,
                agentName = "ScriptAgent",
                skillSlug = "viral-hook-writing",
                title = "وائرل ہک رائٹنگ (Viral Hook Writing)",
                contentMd = """
                    # Skill: viral-hook-writing
                    ## When to use
                    Use at the start (0-2 seconds) of every Urdu Short and Long video.
                    ## Steps
                    1. Start directly with curiosity, shock, or an unanswered question.
                    2. Avoid generic greetings ("Assalam-o-Alaikum dosto").
                    3. Match visual pattern interrupt with spoken hook.
                    ## Examples
                    - "کیا آپ جانتے ہیں اس صندوق میں کیا تھا؟"
                    ## Constraints
                    - Must be under 15 words in Urdu.
                """.trimIndent()
            ),
            AgentSkillEntity(
                channelId = 0L,
                agentName = "StoryWriter",
                skillSlug = "Urdu-moral-story-structure",
                title = "اردو اخلاقی کہانی کا ڈھانچہ",
                contentMd = """
                    # Skill: Urdu-moral-story-structure
                    ## When to use
                    When generating original moral stories for 2D cartoons.
                    ## Steps
                    1. Setup relatable character with a clear goal or flaw.
                    2. Introduce rising conflict and unexpected twist.
                    3. Deliver meaningful moral without preachy tone.
                    ## Constraints
                    - Must pass Variety Engine (<35% similarity vs last 60 videos).
                """.trimIndent()
            ),
            AgentSkillEntity(
                channelId = 0L,
                agentName = "ScriptAgent",
                skillSlug = "Shorts-loop-ending",
                title = "شارٹس لوپ اینڈنگ (Shorts Loop)",
                contentMd = """
                    # Skill: Shorts-loop-ending
                    ## When to use
                    Last 2 seconds of every YouTube Short.
                    ## Steps
                    1. End the final sentence mid-thought so it flows seamlessly back into the opening hook.
                    2. Never say "Thanks for watching" or "Subscribe".
                """.trimIndent()
            ),
            AgentSkillEntity(
                channelId = 0L,
                agentName = "SEOAgent",
                skillSlug = "title-variants",
                title = "ٹائٹل ویریئنٹس اور رومن اردو SEO",
                contentMd = """
                    # Skill: title-variants
                    ## When to use
                    Packaging every Short and Long video before upload.
                    ## Steps
                    1. Generate 3 distinct 60-70 char titles with Urdu script + Roman Urdu keywords.
                    2. Place primary keyword in first 30 characters.
                    3. Never use misleading clickbait.
                """.trimIndent()
            ),
            AgentSkillEntity(
                channelId = 0L,
                agentName = "AnalystAgent",
                skillSlug = "retention-fix",
                title = "ریٹینشن ڈراپ آف اصلاح (Retention Fix)",
                contentMd = """
                    # Skill: retention-fix
                    ## When to use
                    When retention curve drops >15% within first 30s.
                    ## Steps
                    1. Identify exact drop-off second.
                    2. Write pacing rule into BrainMemory for that channel.
                    3. Insert pattern interrupt 3s earlier in next script.
                """.trimIndent()
            ),
            AgentSkillEntity(
                channelId = 0L,
                agentName = "CommunityAgent",
                skillSlug = "comment-reply-tone",
                title = "کمنٹس کا اردو جواب (Community Tone)",
                contentMd = """
                    # Skill: comment-reply-tone
                    ## When to use
                    Replying to viewer comments in first 48 hours.
                    ## Steps
                    1. Reply warmly in natural Urdu matching channel persona.
                    2. Ask an open question to encourage thread replies.
                    3. Skip spam/links and avoid engagement bait.
                """.trimIndent()
            ),
            AgentSkillEntity(
                channelId = 0L,
                agentName = "ThumbnailAgent",
                skillSlug = "thumbnail-brief",
                title = "تھمب نیل بریف (2D Cartoon CTR)",
                contentMd = """
                    # Skill: thumbnail-brief
                    ## When to use
                    Designing thumbnails for Long videos.
                    ## Steps
                    1. Max 3 focal elements (expressive face, conflict object, short 2-3 word Urdu text).
                    2. High color contrast; never repeat title text verbatim.
                """.trimIndent()
            ),
            AgentSkillEntity(
                channelId = 0L,
                agentName = "ComplianceAgent",
                skillSlug = "policy-safe-check",
                title = "مونیٹائزیشن پالیسی سیفٹی چیک",
                contentMd = """
                    # Skill: policy-safe-check
                    ## When to use
                    Mandatory pre-upload audit.
                    ## Steps
                    1. Block template repetition, financial/medical/legal advice, or distressing visuals.
                    2. Verify madeForKids and synthetic content flags accurately.
                """.trimIndent()
            )
        )

        val skillsDir = File(context.filesDir, "skills")
        if (!skillsDir.exists()) skillsDir.mkdirs()

        starters.forEach { skill ->
            dao.insertSkill(skill)
            try {
                File(skillsDir, "${skill.skillSlug}_v${skill.version}.md").writeText(skill.contentMd)
            } catch (_: Exception) {}
        }
    }

    suspend fun getPromptSkillsForAgent(channelId: Long, agentName: String): String = withContext(Dispatchers.IO) {
        val active = dao.getActiveSkillsForAgent(channelId, agentName)
        if (active.isEmpty()) return@withContext ""
        active.joinToString("\n\n---\n\n") { "[${it.skillSlug} v${it.version}]\n${it.contentMd}" }
    }

    suspend fun editSkillWithVersion(skill: AgentSkillEntity, newContentMd: String) = withContext(Dispatchers.IO) {
        val updated = skill.copy(
            version = skill.version + 1,
            previousVersionContent = skill.contentMd,
            contentMd = newContentMd,
            updatedAt = System.currentTimeMillis()
        )
        dao.updateSkill(updated)
        try {
            val skillsDir = File(context.filesDir, "skills")
            if (!skillsDir.exists()) skillsDir.mkdirs()
            File(skillsDir, "${updated.skillSlug}_v${updated.version}.md").writeText(newContentMd)
        } catch (_: Exception) {}
    }

    suspend fun rollbackSkill(skill: AgentSkillEntity): Boolean = withContext(Dispatchers.IO) {
        if (skill.previousVersionContent.isBlank()) return@withContext false
        val rolledBack = skill.copy(
            version = skill.version + 1,
            contentMd = skill.previousVersionContent,
            previousVersionContent = skill.contentMd,
            updatedAt = System.currentTimeMillis()
        )
        dao.updateSkill(rolledBack)
        true
    }

    suspend fun fetchSkillFromUrlForReview(
        url: String,
        channelId: Long,
        agentName: String,
        skillSlug: String
    ): Result<SkillProposalEntity> = withContext(Dispatchers.IO) {
        try {
            val cleanUrl = url.trim()
            if (!cleanUrl.startsWith("https://")) {
                return@withContext Result.failure(IllegalArgumentException("Only HTTPS URLs are allowed."))
            }
            val req = Request.Builder().url(cleanUrl).get().build()
            val text = httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(Exception("HTTP ${resp.code}"))
                }
                resp.body?.string()?.take(20_000).orEmpty()
            }
            if (text.isBlank()) {
                return@withContext Result.failure(Exception("Empty file at URL"))
            }
            // Strictly text-only proposal requiring user approval; never execute code
            val proposal = SkillProposalEntity(
                channelId = channelId,
                agentName = agentName,
                skillSlug = skillSlug.ifBlank { "imported-skill" },
                proposedBy = "URL_Import",
                proposedContentMd = text,
                sourceUrl = cleanUrl,
                abSummary = "Pending manual review & A/B evaluation",
                status = "PendingReview"
            )
            val id = dao.insertSkillProposal(proposal)
            Result.success(proposal.copy(id = id))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun approveProposal(proposal: SkillProposalEntity) = withContext(Dispatchers.IO) {
        dao.updateSkillProposal(proposal.copy(status = "Approved"))
        dao.insertSkill(
            AgentSkillEntity(
                channelId = proposal.channelId,
                agentName = proposal.agentName,
                skillSlug = proposal.skillSlug,
                title = "${proposal.skillSlug} (${proposal.proposedBy})",
                version = 1,
                contentMd = proposal.proposedContentMd,
                enabled = true,
                isApproved = true,
                sourceType = if (proposal.proposedBy == "URL_Import") "imported_url" else "proposed"
            )
        )
    }

    suspend fun rejectProposal(proposal: SkillProposalEntity) = withContext(Dispatchers.IO) {
        dao.updateSkillProposal(proposal.copy(status = "Rejected"))
    }
}
