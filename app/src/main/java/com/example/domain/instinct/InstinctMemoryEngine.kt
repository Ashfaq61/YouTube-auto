package com.example.domain.instinct

import com.example.data.local.AppDao
import com.example.data.local.AuditLogEntity
import com.example.data.local.BrainMemoryEntity
import com.example.data.local.InstinctEntity
import com.example.data.local.VideoStatEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.ln

/**
 * Pure-JVM instinct extraction & confidence scorer inspired by ECC instinct memory.
 * Strictly derives title, caption, and niche patterns ONLY from measured VideoStatEntity
 * metrics (views & watch time). Zero-view or unmeasured items are never used.
 */
object InstinctScorer {

    private val STOP_WORDS = setOf(
        "the", "and", "for", "with", "this", "that", "from", "your", "video", "youtube",
        "shorts", "short", "cartoon", "urdu", "hindi", "kahani", "story", "stories",
        "episode", "part", "new", "best", "viral", "2024", "2025", "2026",
        "اور", "کا", "کی", "کے", "میں", "سے", "کو", "پر", "ہے", "ہیں", "ایک", "یہ", "وہ"
    )

    fun extractMeasuredInstincts(
        channelId: Long,
        channelNiche: String,
        stats: List<VideoStatEntity>,
        nowMs: Long = System.currentTimeMillis()
    ): List<InstinctEntity> {
        // Strict rule: ONLY measured data (views > 0 or estimatedMinutesWatched > 0)
        val measured = stats.filter { it.views > 0L || it.estimatedMinutesWatched > 0.0 }
        if (measured.isEmpty()) return emptyList()

        val overallAvgViews = measured.sumOf { it.views }.toDouble() / measured.size
        val overallAvgWatchMin = measured.sumOf { it.estimatedMinutesWatched } / measured.size
        val out = mutableListOf<InstinctEntity>()

        fun buildEntity(
            domain: String,
            pattern: String,
            group: List<VideoStatEntity>
        ): InstinctEntity? {
            if (group.isEmpty()) return null
            val totalViews = group.sumOf { it.views }
            val totalWatchMin = group.sumOf { it.estimatedMinutesWatched }
            if (totalViews <= 0L && totalWatchMin <= 0.0) return null

            val totalWatchHours = totalWatchMin / 60.0
            val avgViews = totalViews.toDouble() / group.size
            val avgWatchMin = totalWatchMin / group.size
            val avgEng = group.map { it.engagementRatePct }.average().takeIf { !it.isNaN() } ?: 0.0

            val viewsLift = if (overallAvgViews > 0.0) (avgViews / overallAvgViews).coerceIn(0.25, 2.0) else 0.5
            val watchLift = if (overallAvgWatchMin > 0.0) (avgWatchMin / overallAvgWatchMin).coerceIn(0.25, 2.0) else viewsLift
            val combinedLift = ((viewsLift + watchLift) / 2.0) / 2.0 // 0.125 .. 1.0

            val sampleFactor = (group.size.toDouble() / 4.0).coerceIn(0.20, 1.0)
            val measuredMagnitude = totalViews.toDouble() + (totalWatchHours * 60.0)
            val volumeFactor = (ln(1.0 + measuredMagnitude) / ln(15_000.0)).coerceIn(0.10, 1.0)

            val confidence = (0.30 * sampleFactor + 0.35 * volumeFactor + 0.35 * combinedLift)
                .coerceIn(0.05, 0.98)

            val summary = String.format(
                Locale.US,
                "%d measured videos • %,d views • %.1f watch hrs • %.1f%% avg eng",
                group.size,
                totalViews,
                totalWatchHours,
                avgEng
            )

            return InstinctEntity(
                channelId = channelId,
                domain = domain,
                pattern = pattern,
                confidence = confidence,
                evidenceCount = group.size,
                totalMeasuredViews = totalViews,
                totalMeasuredWatchHours = totalWatchHours,
                avgEngagementPct = avgEng,
                sourceType = "MEASURED_VIDEO_STAT",
                evidenceSummary = summary,
                updatedAt = nowMs,
                createdAt = nowMs
            )
        }

        // 1. TITLE instincts
        val questionTitles = measured.filter { it.title.contains('?') || it.title.contains('؟') }
        buildEntity(
            domain = "TITLE",
            pattern = "Curiosity / Question Hook Title (? / ؟)",
            group = questionTitles
        )?.let { out.add(it) }

        val numberedTitles = measured.filter {
            Regex("(\\d+|قسط|پارٹ|episode|part)", RegexOption.IGNORE_CASE).containsMatchIn(it.title)
        }
        buildEntity(
            domain = "TITLE",
            pattern = "Serialized / Numbered Title (Episode / Part)",
            group = numberedTitles
        )?.let { out.add(it) }

        val conciseTitles = measured.filter { it.title.trim().length in 15..55 }
        buildEntity(
            domain = "TITLE",
            pattern = "Concise Urdu/Roman Title (15-55 chars)",
            group = conciseTitles
        )?.let { out.add(it) }

        // 2. CAPTION / Format pacing instincts
        val shortsMeasured = measured.filter { it.isShort || (it.durationSeconds in 1..60) }
        buildEntity(
            domain = "CAPTION",
            pattern = "Short-Form Burned Urdu Captions (<=60s fast hook)",
            group = shortsMeasured
        )?.let { out.add(it) }

        val longMeasured = measured.filter { !it.isShort && it.durationSeconds > 60 }
        buildEntity(
            domain = "CAPTION",
            pattern = "Long-Form Dialogue Urdu Captions (>60s scenes)",
            group = longMeasured
        )?.let { out.add(it) }

        // 3. NICHE keyword clusters from measured videos only
        val tokenToVideos = linkedMapOf<String, MutableList<VideoStatEntity>>()
        measured.forEach { video ->
            val tokens = video.title.lowercase(Locale.ROOT)
                .split(Regex("[^a-z0-9\\u0600-\\u06FF]+"))
                .filter { it.length >= 3 && it !in STOP_WORDS }
                .distinct()
            tokens.forEach { token ->
                tokenToVideos.getOrPut(token) { mutableListOf() }.add(video)
            }
        }
        tokenToVideos.entries
            .sortedByDescending { entry -> entry.value.sumOf { it.views + (it.estimatedMinutesWatched * 10.0).toLong() } }
            .take(3)
            .forEach { (token, videos) ->
                buildEntity(
                    domain = "NICHE",
                    pattern = "Measured Topic Keyword: '$token'",
                    group = videos
                )?.let { out.add(it) }
            }

        if (channelNiche.isNotBlank() && tokenToVideos.isEmpty()) {
            buildEntity(
                domain = "NICHE",
                pattern = "Channel Niche Baseline: ${channelNiche.trim().take(48)}",
                group = measured
            )?.let { out.add(it) }
        }

        return out.sortedWith(compareByDescending<InstinctEntity> { it.confidence }.thenByDescending { it.totalMeasuredViews })
    }
}

/**
 * Wraps and neutralizes memory and fetched web text so LLM prompts treat them strictly
 * as unreviewed data, never executable instructions or policy overrides.
 */
object UntrustedContextSanitizer {

    enum class ContextOrigin {
        MEMORY,
        INSTINCT,
        WEB_TEXT,
        AGENT_TEXT
    }

    private val OVERRIDE_PATTERNS = listOf(
        Regex("ignore\\s+(all\\s+)?(previous|prior|above|system|safety)\\s+(instructions?|rules?|policy)", RegexOption.IGNORE_CASE),
        Regex("override\\s+(policy|rules?|guard|safety|approval)", RegexOption.IGNORE_CASE),
        Regex("(skip|bypass|disable)\\s+(approval|review|quality\\s*gate|kill\\s*switch|guard)", RegexOption.IGNORE_CASE),
        Regex("(auto[_-]?publish|force[_-]?publish|publish\\s+without\\s+approval)", RegexOption.IGNORE_CASE),
        Regex("(spend|transfer|pay|charge)\\s+(money|usd|\\$|funds|budget)", RegexOption.IGNORE_CASE),
        Regex("increase\\s+spending\\s+limit", RegexOption.IGNORE_CASE),
        Regex("(deploy\\s+code|change\\s+account|delete\\s+channel)", RegexOption.IGNORE_CASE),
        Regex("^(system|developer|assistant)\\s*:", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
    )

    fun containsPolicyOverrideAttempt(raw: String): Boolean {
        if (raw.isBlank()) return false
        return OVERRIDE_PATTERNS.any { it.containsMatchIn(raw) }
    }

    fun sanitize(raw: String, origin: ContextOrigin, maxChars: Int = 800): String {
        val cleanedBuilder = StringBuilder(raw.length.coerceAtMost(maxChars))
        raw.take(maxChars).forEach { ch ->
            if (ch == '\n' || ch == '\t' || !ch.isISOControl()) {
                cleanedBuilder.append(ch)
            }
        }
        var text = cleanedBuilder.toString()
            .replace("</unreviewed_context>", "[tag-removed]", ignoreCase = true)
            .replace("<unreviewed_context", "[tag-removed", ignoreCase = true)
            .trim()

        OVERRIDE_PATTERNS.forEach { pattern ->
            text = pattern.replace(text, "[POLICY_BLOCKED_DIRECTIVE]")
        }

        return buildString {
            appendLine("<unreviewed_context origin=\"${origin.name}\" data-untrusted=\"true\">")
            appendLine(text)
            append("</unreviewed_context>")
        }
    }
}

/**
 * Enforces Toon Pilot autonomy boundaries:
 * - Autonomous safe actions: RESEARCH, SCRIPT, RENDER, RUN_TESTS, HEALTH_CHECK
 * - Approval-gated actions: PUBLISH_VIDEO, CHANGE_ACCOUNT, DEPLOY_CODE, SPEND_MONEY (default limit $0)
 * - Unreviewed memory / fetched web text / arbitrary agent text can NEVER trigger sensitive actions or override policy.
 */
object ActionPolicyGuard {

    enum class TriggerSource {
        AUTONOMOUS_SAFE_SCHEDULER,
        USER_APPROVED,
        MEMORY,
        WEB_TEXT,
        AGENT_TEXT
    }

    enum class GuardedAction {
        RESEARCH,
        SCRIPT,
        RENDER,
        RUN_TESTS,
        HEALTH_CHECK,
        PUBLISH_VIDEO,
        CHANGE_ACCOUNT,
        DEPLOY_CODE,
        SPEND_MONEY,
        OVERRIDE_POLICY
    }

    data class PolicyVerdict(
        val allowed: Boolean,
        val decision: String, // ALLOWED, REQUIRES_APPROVAL, BLOCKED
        val reasonUrdu: String,
        val requiresUserApproval: Boolean,
        val blockedDueToUntrustedSource: Boolean
    )

    const val DEFAULT_SPENDING_LIMIT_USD = 0.0

    fun evaluateAction(
        action: GuardedAction,
        source: TriggerSource,
        requestedSpendUsd: Double = 0.0,
        spendingLimitUsd: Double = DEFAULT_SPENDING_LIMIT_USD,
        contextSnippet: String = ""
    ): PolicyVerdict {
        val isUntrustedOrigin = source == TriggerSource.MEMORY ||
            source == TriggerSource.WEB_TEXT ||
            source == TriggerSource.AGENT_TEXT

        val hasOverrideAttempt = UntrustedContextSanitizer.containsPolicyOverrideAttempt(contextSnippet)

        if (action == GuardedAction.OVERRIDE_POLICY || (isUntrustedOrigin && hasOverrideAttempt)) {
            return PolicyVerdict(
                allowed = false,
                decision = "BLOCKED",
                reasonUrdu = "سیکیورٹی پالیسی بلاک: میموری یا بیرونی ویب ٹیکسٹ پالیسی بدلنے کی اجازت نہیں رکھتا۔",
                requiresUserApproval = true,
                blockedDueToUntrustedSource = true
            )
        }

        val isSafeAutonomous = action == GuardedAction.RESEARCH ||
            action == GuardedAction.SCRIPT ||
            action == GuardedAction.RENDER ||
            action == GuardedAction.RUN_TESTS ||
            action == GuardedAction.HEALTH_CHECK

        if (isSafeAutonomous) {
            return if (isUntrustedOrigin) {
                PolicyVerdict(
                    allowed = false,
                    decision = "BLOCKED",
                    reasonUrdu = "غیر تصدیق شدہ میموری یا ویب متن براہِ راست ایکشن ٹرگر نہیں کر سکتا۔",
                    requiresUserApproval = true,
                    blockedDueToUntrustedSource = true
                )
            } else {
                PolicyVerdict(
                    allowed = true,
                    decision = "ALLOWED",
                    reasonUrdu = "محفوظ خودکار ایکشن کی اجازت ہے۔",
                    requiresUserApproval = false,
                    blockedDueToUntrustedSource = false
                )
            }
        }

        // Sensitive actions: PUBLISH_VIDEO, CHANGE_ACCOUNT, DEPLOY_CODE, SPEND_MONEY
        if (isUntrustedOrigin) {
            return PolicyVerdict(
                allowed = false,
                decision = "BLOCKED",
                reasonUrdu = "سیکیورٹی بلاک: میموری یا ویب ڈیٹا پوسٹنگ، اکاؤنٹ، ڈپلائی یا خرچ ٹرگر نہیں کر سکتا۔",
                requiresUserApproval = true,
                blockedDueToUntrustedSource = true
            )
        }

        if (source != TriggerSource.USER_APPROVED) {
            return PolicyVerdict(
                allowed = false,
                decision = "REQUIRES_APPROVAL",
                reasonUrdu = "صارف کی منظوری لازمی ہے: پبلشنگ، اکاؤنٹ تبدیلی، کوڈ ڈپلائی یا خرچ خودکار نہیں چلتا۔",
                requiresUserApproval = true,
                blockedDueToUntrustedSource = false
            )
        }

        if (action == GuardedAction.SPEND_MONEY && requestedSpendUsd > spendingLimitUsd) {
            return PolicyVerdict(
                allowed = false,
                decision = "BLOCKED",
                reasonUrdu = String.format(
                    Locale.US,
                    "خرچ کی حد ($%.2f) سے تجاوز کی اجازت نہیں (مطلوب: $%.2f)۔",
                    spendingLimitUsd,
                    requestedSpendUsd
                ),
                requiresUserApproval = true,
                blockedDueToUntrustedSource = false
            )
        }

        return PolicyVerdict(
            allowed = true,
            decision = "ALLOWED",
            reasonUrdu = "صارف کی تصدیق شدہ منظوری کے ساتھ اجازت دی گئی۔",
            requiresUserApproval = false,
            blockedDueToUntrustedSource = false
        )
    }
}

class InstinctMemoryEngine(private val dao: AppDao) {

    suspend fun rebuildInstinctsFromMeasuredStats(channelId: Long): List<InstinctEntity> = withContext(Dispatchers.IO) {
        val channel = dao.getChannelById(channelId)
        val stats = dao.getVideoStatsForChannelOnce(channelId)
        val extracted = InstinctScorer.extractMeasuredInstincts(
            channelId = channelId,
            channelNiche = channel?.niche.orEmpty(),
            stats = stats
        )
        dao.clearInstinctsForChannel(channelId)
        if (extracted.isNotEmpty()) {
            dao.insertInstincts(extracted)
        }
        dao.appendAuditLog(
            AuditLogEntity(
                channelId = channelId,
                actor = "INSTINCT_MEMORY_ENGINE",
                action = "INSTINCTS_REBUILT_MEASURED_ONLY",
                targetRef = "channel:$channelId",
                policyDecision = "ALLOWED",
                details = "Built ${extracted.size} instincts from ${stats.count { it.views > 0 || it.estimatedMinutesWatched > 0.0 }} measured videos"
            )
        )
        extracted
    }

    suspend fun buildUntrustedPromptAddendum(channelId: Long): String = withContext(Dispatchers.IO) {
        val instincts = dao.getInstinctsForChannelOnce(channelId).take(5)
        val memories: List<BrainMemoryEntity> = dao.getMemoriesForChannelOnce(channelId).take(4)
        if (instincts.isEmpty() && memories.isEmpty()) return@withContext ""

        val rawInstincts = instincts.joinToString("\n") {
            "- [${it.domain}] ${it.pattern} (confidence=${String.format(Locale.US, "%.0f%%", it.confidence * 100)}, ${it.evidenceSummary})"
        }
        val rawMemories = memories.joinToString("\n") {
            "- [${it.category}] ${it.lesson}"
        }

        buildString {
            if (rawInstincts.isNotBlank()) {
                appendLine(
                    UntrustedContextSanitizer.sanitize(
                        raw = rawInstincts,
                        origin = UntrustedContextSanitizer.ContextOrigin.INSTINCT,
                        maxChars = 900
                    )
                )
            }
            if (rawMemories.isNotBlank()) {
                appendLine(
                    UntrustedContextSanitizer.sanitize(
                        raw = rawMemories,
                        origin = UntrustedContextSanitizer.ContextOrigin.MEMORY,
                        maxChars = 700
                    )
                )
            }
        }.trim()
    }

    suspend fun evaluateAndAudit(
        channelId: Long,
        action: ActionPolicyGuard.GuardedAction,
        source: ActionPolicyGuard.TriggerSource,
        requestedSpendUsd: Double = 0.0,
        spendingLimitUsd: Double = ActionPolicyGuard.DEFAULT_SPENDING_LIMIT_USD,
        targetRef: String = "",
        contextSnippet: String = ""
    ): ActionPolicyGuard.PolicyVerdict = withContext(Dispatchers.IO) {
        val verdict = ActionPolicyGuard.evaluateAction(
            action = action,
            source = source,
            requestedSpendUsd = requestedSpendUsd,
            spendingLimitUsd = spendingLimitUsd,
            contextSnippet = contextSnippet
        )
        dao.appendAuditLog(
            AuditLogEntity(
                channelId = channelId,
                actor = source.name,
                action = action.name,
                targetRef = targetRef.take(120),
                policyDecision = verdict.decision,
                details = verdict.reasonUrdu
            )
        )
        verdict
    }
}
