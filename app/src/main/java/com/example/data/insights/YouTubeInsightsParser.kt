package com.example.data.insights

import com.example.data.analytics.YouTubeAnalyticsParser
import com.example.data.local.WatchlistSnapshotEntity
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import java.net.URI
import java.time.Instant
import java.time.LocalDate
import kotlin.math.max

data class WatchlistGrowthSummary(
    val hasEnoughDays: Boolean,
    val dayCount: Int,
    val latestSubscribers: Long,
    val latestViews: Long,
    val subsDelta7d: Long,
    val viewsDelta7d: Long,
    val subsDelta30d: Long,
    val viewsDelta30d: Long
)

enum class ChannelInputKind {
    CHANNEL_ID,
    HANDLE,
    CUSTOM_NAME,
    USERNAME
}

data class ParsedChannelInput(
    val kind: ChannelInputKind,
    val value: String
)

@JsonClass(generateAdapter = true)
data class AnalyzedChannelInfo(
    val youtubeChannelId: String,
    val handle: String = "",
    val title: String,
    val description: String = "",
    val thumbnailUrl: String = "",
    val country: String = "",
    val publishedAt: String = "",
    val subscriberCount: Long = 0L,
    val viewCount: Long = 0L,
    val videoCount: Int = 0,
    val uploadsPlaylistId: String = ""
)

@JsonClass(generateAdapter = true)
data class AnalyzedVideoDetail(
    val videoId: String,
    val videoChannelId: String = "",
    val channelTitle: String = "",
    val title: String,
    val description: String = "",
    val tags: List<String> = emptyList(),
    val categoryId: String = "",
    val durationSeconds: Int = 0,
    val isShort: Boolean = false,
    val publishedAt: String = "",
    val thumbnailUrl: String = "",
    val views: Long = 0L,
    val likes: Long = 0L,
    val comments: Long = 0L,
    val engagementRatePct: Double = 0.0,
    val viewsPerHour: Double = 0.0,
    val outlierScore: Double = 0.0
)

@JsonClass(generateAdapter = true)
data class SeoCheckItem(
    val criterion: String,
    val passed: Boolean,
    val score: Int,
    val maxScore: Int,
    val findingUrdu: String,
    val fixUrdu: String
)

@JsonClass(generateAdapter = true)
data class VideoSeoAuditResult(
    val totalScore: Int,
    val checks: List<SeoCheckItem>
)

@JsonClass(generateAdapter = true)
data class AiVideoSuggestions(
    val providerUsed: String = "",
    val titles: List<String> = emptyList(),
    val improvedDescription: String = "",
    val keywordsUrdu: List<String> = emptyList(),
    val keywordsEnglish: List<String> = emptyList(),
    val keywordsRomanUrdu: List<String> = emptyList(),
    val hashtags: List<String> = emptyList(),
    val thumbnailConcept: String = "",
    val rawText: String = ""
)

@JsonClass(generateAdapter = true)
data class CompetitorComparisonRow(
    val youtubeChannelId: String,
    val title: String,
    val subscribers: Long,
    val totalViews: Long,
    val videoCount: Int,
    val avgViewsPerVideo: Double,
    val uploadFrequencyPerWeek: Double,
    val topTags: List<String>,
    val questionTitlePct: Int,
    val numberTitlePct: Int,
    val curiosityTitlePct: Int,
    val bestPublishHourWindow: String
)

@JsonClass(generateAdapter = true)
data class ContentOpportunityItem(
    val keyword: String,
    val outlierVideoCount: Int,
    val avgOutlierScore: Double,
    val avgViews: Long,
    val patternNoteUrdu: String,
    val sourceVideoUrls: List<String>
)

object YouTubeInsightsParser {

    private val moshi: Moshi = Moshi.Builder().build()
    private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(mapType)

    private val videoListType = Types.newParameterizedType(List::class.java, AnalyzedVideoDetail::class.java)
    private val videoListAdapter = moshi.adapter<List<AnalyzedVideoDetail>>(videoListType)

    private val seoCheckListType = Types.newParameterizedType(List::class.java, SeoCheckItem::class.java)
    private val seoCheckListAdapter = moshi.adapter<List<SeoCheckItem>>(seoCheckListType)

    private val stringListType = Types.newParameterizedType(List::class.java, String::class.java)
    private val stringListAdapter = moshi.adapter<List<String>>(stringListType)

    private val aiSuggestionsAdapter = moshi.adapter(AiVideoSuggestions::class.java)

    private val compRowListType = Types.newParameterizedType(List::class.java, CompetitorComparisonRow::class.java)
    private val compRowListAdapter = moshi.adapter<List<CompetitorComparisonRow>>(compRowListType)

    private val oppListType = Types.newParameterizedType(List::class.java, ContentOpportunityItem::class.java)
    private val oppListAdapter = moshi.adapter<List<ContentOpportunityItem>>(oppListType)

    fun serializeVideos(list: List<AnalyzedVideoDetail>): String = videoListAdapter.toJson(list)
    fun deserializeVideos(raw: String): List<AnalyzedVideoDetail> =
        try { if (raw.isBlank()) emptyList() else videoListAdapter.fromJson(raw).orEmpty() } catch (_: Exception) { emptyList() }

    fun serializeSeoChecks(list: List<SeoCheckItem>): String = seoCheckListAdapter.toJson(list)
    fun deserializeSeoChecks(raw: String): List<SeoCheckItem> =
        try { if (raw.isBlank()) emptyList() else seoCheckListAdapter.fromJson(raw).orEmpty() } catch (_: Exception) { emptyList() }

    fun serializeStrings(list: List<String>): String = stringListAdapter.toJson(list)
    fun deserializeStrings(raw: String): List<String> =
        try { if (raw.isBlank()) emptyList() else stringListAdapter.fromJson(raw).orEmpty() } catch (_: Exception) { emptyList() }

    fun serializeAiSuggestions(s: AiVideoSuggestions): String = aiSuggestionsAdapter.toJson(s)
    fun deserializeAiSuggestions(raw: String): AiVideoSuggestions? =
        try { if (raw.isBlank()) null else aiSuggestionsAdapter.fromJson(raw) } catch (_: Exception) { null }

    fun serializeComparisonRows(list: List<CompetitorComparisonRow>): String = compRowListAdapter.toJson(list)
    fun deserializeComparisonRows(raw: String): List<CompetitorComparisonRow> =
        try { if (raw.isBlank()) emptyList() else compRowListAdapter.fromJson(raw).orEmpty() } catch (_: Exception) { emptyList() }

    fun serializeOpportunities(list: List<ContentOpportunityItem>): String = oppListAdapter.toJson(list)
    fun deserializeOpportunities(raw: String): List<ContentOpportunityItem> =
        try { if (raw.isBlank()) emptyList() else oppListAdapter.fromJson(raw).orEmpty() } catch (_: Exception) { emptyList() }

    fun parseChannelInput(rawInput: String): ParsedChannelInput? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null

        if (trimmed.startsWith("UC") && !trimmed.contains("/") && !trimmed.contains(" ") && trimmed.length >= 12) {
            return ParsedChannelInput(ChannelInputKind.CHANNEL_ID, trimmed)
        }
        if (trimmed.startsWith("@") && !trimmed.contains("/")) {
            val handle = trimmed.substringBefore("?").trimEnd('/')
            return ParsedChannelInput(ChannelInputKind.HANDLE, handle)
        }

        val normalizedUrl = if (trimmed.contains("youtube.com") || trimmed.contains("youtu.be")) {
            if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) trimmed else "https://$trimmed"
        } else null

        if (normalizedUrl != null) {
            return try {
                val uri = URI(normalizedUrl)
                val segments = uri.path.orEmpty().split("/").filter { it.isNotBlank() }
                when {
                    segments.isEmpty() -> null
                    segments[0].startsWith("@") -> ParsedChannelInput(ChannelInputKind.HANDLE, segments[0])
                    segments[0].equals("channel", ignoreCase = true) && segments.size >= 2 ->
                        ParsedChannelInput(ChannelInputKind.CHANNEL_ID, segments[1])
                    segments[0].equals("c", ignoreCase = true) && segments.size >= 2 ->
                        ParsedChannelInput(ChannelInputKind.CUSTOM_NAME, segments[1])
                    segments[0].equals("user", ignoreCase = true) && segments.size >= 2 ->
                        ParsedChannelInput(ChannelInputKind.USERNAME, segments[1])
                    else -> ParsedChannelInput(ChannelInputKind.CUSTOM_NAME, segments[0])
                }
            } catch (_: Exception) {
                null
            }
        }

        return ParsedChannelInput(ChannelInputKind.HANDLE, "@${trimmed.removePrefix("@")}")
    }

    fun parseVideoId(rawInput: String): String? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null
        val idPattern = Regex("^[A-Za-z0-9_-]{11}$")
        if (idPattern.matches(trimmed)) return trimmed

        val normalized = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) trimmed else "https://$trimmed"
        return try {
            val uri = URI(normalized)
            val host = uri.host.orEmpty().lowercase()
            val pathSegments = uri.path.orEmpty().split("/").filter { it.isNotBlank() }

            if (host.contains("youtu.be") && pathSegments.isNotEmpty()) {
                return pathSegments[0].takeIf { idPattern.matches(it) } ?: pathSegments[0]
            }

            if (host.contains("youtube.com") || host.contains("youtube-nocookie.com")) {
                val query = uri.rawQuery.orEmpty()
                query.split("&").forEach { param ->
                    val kv = param.split("=")
                    if (kv.size == 2 && kv[0] == "v" && kv[1].isNotBlank()) {
                        return kv[1].take(11)
                    }
                }
                if (pathSegments.size >= 2 && pathSegments[0].lowercase() in setOf("shorts", "embed", "live", "v")) {
                    return pathSegments[1].take(11)
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    fun parseChannelDetailsJson(rawJson: String): AnalyzedChannelInfo? {
        return try {
            val root = mapAdapter.fromJson(rawJson) ?: return null
            val items = root["items"] as? List<*> ?: return null
            val first = items.firstOrNull() as? Map<*, *> ?: return null
            val snippet = first["snippet"] as? Map<*, *>
            val stats = first["statistics"] as? Map<*, *>
            val content = first["contentDetails"] as? Map<*, *>
            val related = content?.get("relatedPlaylists") as? Map<*, *>
            val thumbs = snippet?.get("thumbnails") as? Map<*, *>
            val thumbUrl = ((thumbs?.get("high") as? Map<*, *>)?.get("url")
                ?: (thumbs?.get("medium") as? Map<*, *>)?.get("url")
                ?: (thumbs?.get("default") as? Map<*, *>)?.get("url"))?.toString().orEmpty()

            AnalyzedChannelInfo(
                youtubeChannelId = first["id"]?.toString().orEmpty(),
                handle = snippet?.get("customUrl")?.toString().orEmpty(),
                title = snippet?.get("title")?.toString().orEmpty(),
                description = snippet?.get("description")?.toString().orEmpty(),
                thumbnailUrl = thumbUrl,
                country = snippet?.get("country")?.toString().orEmpty(),
                publishedAt = snippet?.get("publishedAt")?.toString().orEmpty(),
                subscriberCount = stats?.get("subscriberCount").asLongVal(),
                viewCount = stats?.get("viewCount").asLongVal(),
                videoCount = stats?.get("videoCount").asIntVal(),
                uploadsPlaylistId = related?.get("uploads")?.toString().orEmpty()
            )
        } catch (_: Exception) {
            null
        }
    }

    fun parseDetailedVideosJson(rawJson: String, nowEpochMillis: Long = System.currentTimeMillis()): List<AnalyzedVideoDetail> {
        return try {
            val root = mapAdapter.fromJson(rawJson) ?: return emptyList()
            val items = root["items"] as? List<*> ?: return emptyList()
            val list = mutableListOf<AnalyzedVideoDetail>()
            for (raw in items) {
                val item = raw as? Map<*, *> ?: continue
                val vid = item["id"]?.toString().orEmpty()
                if (vid.isBlank()) continue
                val snippet = item["snippet"] as? Map<*, *>
                val stats = item["statistics"] as? Map<*, *>
                val content = item["contentDetails"] as? Map<*, *>

                val title = snippet?.get("title")?.toString().orEmpty()
                val desc = snippet?.get("description")?.toString().orEmpty()
                val publishedAt = snippet?.get("publishedAt")?.toString().orEmpty()
                val videoChId = snippet?.get("channelId")?.toString().orEmpty()
                val chTitle = snippet?.get("channelTitle")?.toString().orEmpty()
                val categoryId = snippet?.get("categoryId")?.toString().orEmpty()
                val rawTags = (snippet?.get("tags") as? List<*>)?.mapNotNull { it?.toString()?.takeIf { t -> t.isNotBlank() } }.orEmpty()

                val thumbs = snippet?.get("thumbnails") as? Map<*, *>
                val thumbUrl = ((thumbs?.get("maxres") as? Map<*, *>)?.get("url")
                    ?: (thumbs?.get("high") as? Map<*, *>)?.get("url")
                    ?: (thumbs?.get("medium") as? Map<*, *>)?.get("url")
                    ?: (thumbs?.get("default") as? Map<*, *>)?.get("url"))?.toString().orEmpty()

                val durationSec = YouTubeAnalyticsParser.parseIso8601DurationSeconds(content?.get("duration")?.toString())
                val isShort = durationSec in 1..60 || title.contains("#short", ignoreCase = true)

                val views = stats?.get("viewCount").asLongVal()
                val likes = stats?.get("likeCount").asLongVal()
                val comments = stats?.get("commentCount").asLongVal()
                val engagementPct = if (views > 0L) ((likes + comments) * 100.0) / views.toDouble() else 0.0
                val hoursSincePublish = computeHoursSincePublish(publishedAt, nowEpochMillis)
                val viewsPerHour = if (hoursSincePublish > 0.0) views.toDouble() / hoursSincePublish else 0.0

                list.add(
                    AnalyzedVideoDetail(
                        videoId = vid,
                        videoChannelId = videoChId,
                        channelTitle = chTitle,
                        title = title,
                        description = desc,
                        tags = rawTags,
                        categoryId = categoryId,
                        durationSeconds = durationSec,
                        isShort = isShort,
                        publishedAt = publishedAt,
                        thumbnailUrl = thumbUrl,
                        views = views,
                        likes = likes,
                        comments = comments,
                        engagementRatePct = engagementPct,
                        viewsPerHour = viewsPerHour
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun computeHoursSincePublish(publishedAtIso: String, nowEpochMillis: Long = System.currentTimeMillis()): Double {
        if (publishedAtIso.isBlank()) return 0.0
        return try {
            val pubMs = Instant.parse(publishedAtIso).toEpochMilli()
            val diffHours = (nowEpochMillis - pubMs) / 3_600_000.0
            max(1.0, diffHours)
        } catch (_: Exception) {
            0.0
        }
    }

    fun computeMedianViews(videos: List<AnalyzedVideoDetail>): Double {
        if (videos.isEmpty()) return 0.0
        val sorted = videos.map { it.views }.sorted()
        val n = sorted.size
        return if (n % 2 == 1) {
            sorted[n / 2].toDouble()
        } else {
            (sorted[n / 2 - 1] + sorted[n / 2]) / 2.0
        }
    }

    fun computeOutlierScore(videoViews: Long, medianViews: Double): Double {
        if (medianViews <= 0.0) return 0.0
        return videoViews.toDouble() / medianViews
    }

    fun attachOutlierScores(videos: List<AnalyzedVideoDetail>): Pair<Double, List<AnalyzedVideoDetail>> {
        val median = computeMedianViews(videos)
        val updated = videos.map { it.copy(outlierScore = computeOutlierScore(it.views, median)) }
        return median to updated
    }

    fun computeUploadFrequencyPerWeek(videos: List<AnalyzedVideoDetail>): Double {
        val timestamps = videos.mapNotNull { v ->
            try { if (v.publishedAt.isNotBlank()) Instant.parse(v.publishedAt).toEpochMilli() else null } catch (_: Exception) { null }
        }.sorted()
        if (timestamps.size < 2) return 0.0
        val spanDays = ((timestamps.last() - timestamps.first()) / 86_400_000.0).coerceAtLeast(1.0)
        return (timestamps.size.toDouble() / spanDays) * 7.0
    }

    fun evaluateVideoSeo(video: AnalyzedVideoDetail): VideoSeoAuditResult {
        val checks = mutableListOf<SeoCheckItem>()
        val title = video.title.trim()
        val desc = video.description.trim()

        // 1. Title length & keyword position (15 pts)
        val titleLenOk = title.length in 30..70
        val notAllCaps = title.any { it.isLowerCase() } || title.any { it.code in 0x0600..0x06FF }
        val firstWords = title.split(Regex("\\s+")).filter { it.length >= 3 }.take(4)
        val first35 = title.take(35).lowercase()
        val kwFrontLoaded = firstWords.any { first35.contains(it.lowercase()) }
        val titleScore = when {
            titleLenOk && notAllCaps && kwFrontLoaded -> 15
            title.length in 15..90 -> 9
            title.isNotEmpty() -> 4
            else -> 0
        }
        checks.add(
            SeoCheckItem(
                criterion = "Title Length & Keyword Position",
                passed = titleScore >= 12,
                score = titleScore,
                maxScore = 15,
                findingUrdu = "عنوان ${title.length} حروف کا ہے" + if (!notAllCaps) " (ALL CAPS سے بچیں)" else "",
                fixUrdu = if (titleScore >= 12) "بہترین! عنوان سرچ اور کلک کے لیے مناسب ہے۔" else "عنوان 35 تا 65 حروف میں رکھیں اور مرکزی کی ورڈ پہلے 35 حروف میں لکھیں۔"
            )
        )

        // 2. Description length & first 150 chars hook (15 pts)
        val first150 = desc.take(150)
        val descWords = first150.split(Regex("\\s+")).filter { it.length >= 3 }
        val descHasTopicMatch = firstWords.any { w -> desc.lowercase().contains(w.lowercase()) }
        val descScore = when {
            desc.length >= 200 && first150.length >= 80 && descHasTopicMatch -> 15
            desc.length >= 80 -> 9
            desc.isNotEmpty() -> 4
            else -> 0
        }
        checks.add(
            SeoCheckItem(
                criterion = "Description & First 150 Chars",
                passed = descScore >= 12,
                score = descScore,
                maxScore = 15,
                findingUrdu = "تفصیل ${desc.length} حروف کی ہے (پہلے 150 حروف: ${descWords.size} الفاظ)۔",
                fixUrdu = if (descScore >= 12) "تفصیل مضبوط ہے اور ابتدائی 2 سطروں میں موضوع واضح ہے۔" else "پہلے 150 حروف میں عنوان کا مرکزی کی ورڈ اور کہانی کا خلاصہ لکھیں، اور کل تفصیل 200+ حروف رکھیں۔"
            )
        )

        // 3. Tags count & relevance (15 pts)
        val titleTokens = title.lowercase().split(Regex("[^a-z0-9\\u0600-\\u06FF]+")).filter { it.length >= 3 }.toSet()
        val matchingTags = video.tags.count { tag ->
            val tagTokens = tag.lowercase().split(Regex("\\s+"))
            tagTokens.any { it in titleTokens }
        }
        val tagScore = when {
            video.tags.size in 5..25 && matchingTags >= 2 -> 15
            video.tags.isNotEmpty() && matchingTags >= 1 -> 9
            video.tags.isNotEmpty() -> 5
            else -> 0
        }
        checks.add(
            SeoCheckItem(
                criterion = "Tags Count & Relevance",
                passed = tagScore >= 12,
                score = tagScore,
                maxScore = 15,
                findingUrdu = "${video.tags.size} ٹیگز موجود ہیں ($matchingTags عنوان سے مطابقت رکھتے ہیں)۔",
                fixUrdu = if (tagScore >= 12) "ٹیگز کی تعداد اور موضوعی مطابقت اچھی ہے۔" else "8 سے 18 متعلقہ ٹیگز شامل کریں جن میں عنوان کے الفاظ اور اردو/رومن اردو متبادل ہوں۔"
            )
        )

        // 4. Hashtags (10 pts)
        val hashtags = Regex("#[\\p{L}0-9_]+").findAll("$title $desc").map { it.value }.toList()
        val hashtagScore = when {
            hashtags.size in 2..5 -> 10
            hashtags.size == 1 || hashtags.size in 6..10 -> 6
            hashtags.size > 15 -> 2
            else -> 0
        }
        checks.add(
            SeoCheckItem(
                criterion = "Hashtags",
                passed = hashtagScore >= 8,
                score = hashtagScore,
                maxScore = 10,
                findingUrdu = "${hashtags.size} ہیش ٹیگز ملے۔",
                fixUrdu = if (hashtagScore >= 8) "ہیش ٹیگز درست حد (2-5) میں ہیں۔" else "تفصیل کے آخر میں 3 تا 5 متعلقہ ہیش ٹیگز (مثلاً #UrduStories #Cartoon) شامل کریں۔"
            )
        )

        // 5. Chapters / Timestamps (10 pts)
        val hasTimestamps = Regex("\\b\\d{1,2}:\\d{2}\\b").containsMatchIn(desc)
        val chapterScore = when {
            video.isShort || video.durationSeconds in 1..75 -> 10
            hasTimestamps -> 10
            else -> 0
        }
        checks.add(
            SeoCheckItem(
                criterion = "Chapters / Timestamps",
                passed = chapterScore == 10,
                score = chapterScore,
                maxScore = 10,
                findingUrdu = if (video.isShort || video.durationSeconds in 1..75) "Short ویڈیو (چیپٹرز اختیاری)۔" else if (hasTimestamps) "ٹائم اسٹیمپ چیپٹرز موجود ہیں۔" else "طویل ویڈیو میں 0:00 چیپٹرز نہیں ہیں۔",
                fixUrdu = if (chapterScore == 10) "چیپٹر اسٹرکچر درست ہے۔" else "تفصیل میں کم از کم 3 چیپٹرز شامل کریں (مثلاً 0:00 آغاز، 0:45 کہانی، 3:20 سبق)۔"
            )
        )

        // 6. CTA (10 pts)
        val ctaWords = listOf("subscribe", "like", "comment", "share", "watch", "سبسکرائب", "لائک", "کمنٹ", "شیئر")
        val hasCta = ctaWords.any { desc.contains(it, ignoreCase = true) }
        val ctaScore = if (hasCta) 10 else 0
        checks.add(
            SeoCheckItem(
                criterion = "Call to Action (CTA)",
                passed = hasCta,
                score = ctaScore,
                maxScore = 10,
                findingUrdu = if (hasCta) "تفصیل میں ناظرین کے لیے CTA موجود ہے۔" else "سبسکرائب/کمنٹ CTA تفصیل میں نہیں ملا۔",
                fixUrdu = if (hasCta) "بہترین!" else "تفصیل میں ایک واضح دعوت شامل کریں: 'مزید اردو کہانیوں کے لیے چینل سبسکرائب کریں اور کمنٹ میں اپنی رائے دیں'۔"
            )
        )

        // 7. Language clarity (10 pts)
        val hasUrdu = Regex("[\\u0600-\\u06FF]").containsMatchIn("$title $desc")
        val hasLatinWords = Regex("[A-Za-z]{3,}").containsMatchIn("$title $desc")
        val langScore = when {
            hasUrdu && hasLatinWords -> 10
            hasUrdu || hasLatinWords -> 8
            else -> 0
        }
        checks.add(
            SeoCheckItem(
                criterion = "Language Clarity",
                passed = langScore >= 8,
                score = langScore,
                maxScore = 10,
                findingUrdu = when {
                    hasUrdu && hasLatinWords -> "اردو + انگریزی/رومن اردو دونوں کی ورڈز موجود ہیں۔"
                    hasUrdu -> "اردو متن واضح ہے۔"
                    hasLatinWords -> "انگریزی/رومن اردو متن موجود ہے۔"
                    else -> "زبان واضح نہیں۔"
                },
                fixUrdu = if (langScore >= 8) "زبان سرچ کے لیے واضح ہے۔" else "عنوان اور تفصیل میں واضح اردو اور رومن اردو/انگریزی کی ورڈز شامل کریں۔"
            )
        )

        // 8. Thumbnail present (15 pts)
        val thumbScore = if (video.thumbnailUrl.startsWith("http")) 15 else 0
        checks.add(
            SeoCheckItem(
                criterion = "Thumbnail Present",
                passed = thumbScore == 15,
                score = thumbScore,
                maxScore = 15,
                findingUrdu = if (thumbScore == 15) "تھمب نیل URL دستیاب ہے (${video.thumbnailUrl.substringAfterLast("/")})۔" else "تھمب نیل نہیں ملا۔",
                fixUrdu = if (thumbScore == 15) "تھمب نیل موجود ہے (چہرے کے تاثرات اور 3-4 الفاظ کا ہائی کنٹراسٹ ٹیکسٹ رکھیں)۔" else "YouTube Studio میں کسٹم ہائی ریزولیوشن (1280x720) تھمب نیل اپلوڈ کریں۔"
            )
        )

        val total = checks.sumOf { it.score }.coerceIn(0, 100)
        return VideoSeoAuditResult(total, checks)
    }

    fun buildCompetitorComparisonRow(
        channel: AnalyzedChannelInfo,
        videos: List<AnalyzedVideoDetail>
    ): CompetitorComparisonRow {
        val avgViews = if (videos.isNotEmpty()) videos.map { it.views }.average() else 0.0
        val freq = computeUploadFrequencyPerWeek(videos)
        val tagCounts = mutableMapOf<String, Int>()
        videos.forEach { v ->
            v.tags.forEach { t ->
                val clean = t.trim().lowercase()
                if (clean.length >= 2) tagCounts[clean] = (tagCounts[clean] ?: 0) + 1
            }
        }
        val topTags = tagCounts.entries.sortedByDescending { it.value }.take(8).map { it.key }

        val n = videos.size.coerceAtLeast(1)
        val qPct = (videos.count { it.title.contains("?") || it.title.contains("؟") || Regex("\\b(why|how|what|who|kyun|kaise|kya)\\b", RegexOption.IGNORE_CASE).containsMatchIn(it.title) } * 100) / n
        val numPct = (videos.count { Regex("\\b\\d+\\b").containsMatchIn(it.title) } * 100) / n
        val curPct = (videos.count { Regex("(secret|shocking|never|truth|mystery|راز|حیرت|انوکھی)", RegexOption.IGNORE_CASE).containsMatchIn(it.title) } * 100) / n

        // Publish hour bucket velocity
        val hourBuckets = mutableMapOf<Int, MutableList<Double>>()
        videos.forEach { v ->
            try {
                if (v.publishedAt.isNotBlank()) {
                    val hour = Instant.parse(v.publishedAt).atZone(java.time.ZoneOffset.UTC).hour
                    hourBuckets.getOrPut(hour) { mutableListOf() }.add(v.viewsPerHour)
                }
            } catch (_: Exception) {}
        }
        val bestHour = hourBuckets.maxByOrNull { it.value.average() }?.key
        val bestWindow = if (bestHour != null) "%02d:00-%02d:59 UTC".format(bestHour, bestHour) else "N/A"

        return CompetitorComparisonRow(
            youtubeChannelId = channel.youtubeChannelId,
            title = channel.title,
            subscribers = channel.subscriberCount,
            totalViews = channel.viewCount,
            videoCount = channel.videoCount,
            avgViewsPerVideo = avgViews,
            uploadFrequencyPerWeek = freq,
            topTags = topTags,
            questionTitlePct = qPct,
            numberTitlePct = numPct,
            curiosityTitlePct = curPct,
            bestPublishHourWindow = bestWindow
        )
    }

    fun findContentOpportunities(
        competitorVideos: List<AnalyzedVideoDetail>,
        trendingVideos: List<AnalyzedVideoDetail>
    ): List<ContentOpportunityItem> {
        val stopWords = setOf(
            "the", "and", "for", "with", "this", "that", "from", "your", "video", "youtube", "shorts", "short",
            "cartoon", "urdu", "story", "stories", "kahani", "kahaniya", "moral", "kids", "episode"
        )
        val combined = (competitorVideos + trendingVideos).distinctBy { it.videoId }
        val keywordToVideos = mutableMapOf<String, MutableList<AnalyzedVideoDetail>>()

        combined.forEach { vid ->
            val words = (vid.title + " " + vid.tags.joinToString(" "))
                .lowercase()
                .split(Regex("[^a-z0-9\\u0600-\\u06FF]+"))
                .filter { it.length >= 4 && it !in stopWords }
                .distinct()
            words.forEach { w ->
                keywordToVideos.getOrPut(w) { mutableListOf() }.add(vid)
            }
        }

        return keywordToVideos.entries
            .mapNotNull { (kw, vids) ->
                val outliers = vids.filter { it.outlierScore >= 1.5 || it.views >= 10_000L }
                if (outliers.isEmpty()) return@mapNotNull null
                // High outlier performance with relatively few videos (1..6) signals an opportunity gap
                if (vids.size > 8) return@mapNotNull null
                val avgOutlier = outliers.map { max(1.0, it.outlierScore) }.average()
                val avgViews = outliers.map { it.views }.average().toLong()
                ContentOpportunityItem(
                    keyword = kw,
                    outlierVideoCount = outliers.size,
                    avgOutlierScore = avgOutlier,
                    avgViews = avgViews,
                    patternNoteUrdu = "حریفوں/ٹرینڈنگ میں '$kw' پر کم ویڈیوز (${vids.size}) مگر زیادہ اوسط ویوز ($avgViews) ملے — اصل کہانی بنائی جا سکتی ہے۔",
                    sourceVideoUrls = outliers.sortedByDescending { it.views }.take(3).map { "https://www.youtube.com/watch?v=${it.videoId}" }
                )
            }
            .sortedByDescending { it.avgOutlierScore * it.avgViews }
            .take(10)
    }

    private fun Any?.asLongVal(): Long = when (this) {
        is Number -> this.toLong()
        is String -> this.toLongOrNull() ?: this.toDoubleOrNull()?.toLong() ?: 0L
        else -> 0L
    }

    private fun Any?.asIntVal(): Int = when (this) {
        is Number -> this.toInt()
        is String -> this.toIntOrNull() ?: this.toDoubleOrNull()?.toInt() ?: 0
        else -> 0
    }

    fun computeSnapshotGrowth(snapshots: List<WatchlistSnapshotEntity>): WatchlistGrowthSummary {
        if (snapshots.isEmpty()) {
            return WatchlistGrowthSummary(false, 0, 0L, 0L, 0L, 0L, 0L, 0L)
        }
        val sorted = snapshots.sortedBy { it.dateIso }
        val latest = sorted.last()
        val latestDate = try { LocalDate.parse(latest.dateIso) } catch (_: Exception) { LocalDate.now() }
        val cutoff7d = latestDate.minusDays(7)
        val cutoff30d = latestDate.minusDays(30)

        val base7d = sorted.firstOrNull { snap ->
            val d = try { LocalDate.parse(snap.dateIso) } catch (_: Exception) { latestDate }
            !d.isBefore(cutoff7d)
        } ?: sorted.first()

        val base30d = sorted.firstOrNull { snap ->
            val d = try { LocalDate.parse(snap.dateIso) } catch (_: Exception) { latestDate }
            !d.isBefore(cutoff30d)
        } ?: sorted.first()

        return WatchlistGrowthSummary(
            hasEnoughDays = sorted.size >= 2,
            dayCount = sorted.size,
            latestSubscribers = latest.subscriberCount,
            latestViews = latest.viewCount,
            subsDelta7d = latest.subscriberCount - base7d.subscriberCount,
            viewsDelta7d = latest.viewCount - base7d.viewCount,
            subsDelta30d = latest.subscriberCount - base30d.subscriberCount,
            viewsDelta30d = latest.viewCount - base30d.viewCount
        )
    }
}

