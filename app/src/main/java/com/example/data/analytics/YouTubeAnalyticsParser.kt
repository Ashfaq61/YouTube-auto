package com.example.data.analytics

import com.example.data.local.ChannelEntity
import com.example.data.local.ChannelInsightMetricEntity
import com.example.data.local.ChannelSnapshotEntity
import com.example.data.local.VideoStatEntity
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.ceil

data class PublicChannelStats(
    val channelId: String,
    val title: String,
    val subscriberCount: Long,
    val viewCount: Long,
    val videoCount: Int,
    val uploadsPlaylistId: String
)

data class AnalyticsReportTable(
    val columnNames: List<String>,
    val rows: List<List<String>>
)

data class YppProjection(
    val subscribers: Long,
    val subscriberGoal: Long,
    val watchHours: Double,
    val watchHoursGoal: Double,
    val shortsViews90d: Long,
    val shortsViewsGoal: Long,
    val isPartnerEligibleLong: Boolean,
    val isPartnerEligibleShorts: Boolean,
    val etaUrdu: String
)

object YouTubeAnalyticsParser {

    private val moshi: Moshi = Moshi.Builder().build()
    private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(mapType)

    private fun parseJsonMap(rawJson: String): Map<*, *>? {
        if (rawJson.isBlank()) return null
        return mapAdapter.fromJson(rawJson)
    }

    private fun Map<*, *>?.str(key: String, default: String = ""): String {
        val v = this?.get(key) ?: return default
        return v.toString()
    }

    private fun Map<*, *>?.map(key: String): Map<*, *>? = this?.get(key) as? Map<*, *>

    private fun Map<*, *>?.list(key: String): List<*>? = this?.get(key) as? List<*>

    private fun Any?.asLongValue(default: Long = 0L): Long = when (this) {
        is Number -> this.toLong()
        is String -> this.toLongOrNull() ?: this.toDoubleOrNull()?.toLong() ?: default
        else -> default
    }

    private fun Any?.asIntValue(default: Int = 0): Int = when (this) {
        is Number -> this.toInt()
        is String -> this.toIntOrNull() ?: this.toDoubleOrNull()?.toInt() ?: default
        else -> default
    }

    private fun Any?.asCellString(): String = when (this) {
        null -> ""
        is Double -> if (this % 1.0 == 0.0 && this in Long.MIN_VALUE.toDouble()..Long.MAX_VALUE.toDouble()) {
            this.toLong().toString()
        } else {
            this.toString()
        }
        is Float -> if (this % 1.0f == 0.0f) this.toLong().toString() else this.toString()
        else -> this.toString()
    }

    fun parseIso8601DurationSeconds(iso: String?): Int {
        if (iso.isNullOrBlank()) return 0
        val regex = Regex("^P(?:(\\d+)D)?T?(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?$")
        val match = regex.matchEntire(iso.trim().uppercase()) ?: return 0
        val days = match.groupValues[1].toIntOrNull() ?: 0
        val hours = match.groupValues[2].toIntOrNull() ?: 0
        val mins = match.groupValues[3].toIntOrNull() ?: 0
        val secs = match.groupValues[4].toIntOrNull() ?: 0
        return days * 86400 + hours * 3600 + mins * 60 + secs
    }

    fun parsePublicChannelJson(rawJson: String): PublicChannelStats? {
        return try {
            val root = parseJsonMap(rawJson) ?: return null
            val items = root.list("items") ?: return null
            val first = items.firstOrNull() as? Map<*, *> ?: return null
            val snippet = first.map("snippet")
            val stats = first.map("statistics")
            val related = first.map("contentDetails").map("relatedPlaylists")
            PublicChannelStats(
                channelId = first.str("id"),
                title = snippet.str("title"),
                subscriberCount = stats?.get("subscriberCount").asLongValue(0L),
                viewCount = stats?.get("viewCount").asLongValue(0L),
                videoCount = stats?.get("videoCount").asIntValue(0),
                uploadsPlaylistId = related.str("uploads")
            )
        } catch (_: Exception) {
            null
        }
    }

    fun parsePlaylistVideoIds(rawJson: String): List<String> {
        return try {
            val root = parseJsonMap(rawJson) ?: return emptyList()
            val items = root.list("items") ?: return emptyList()
            val ids = mutableListOf<String>()
            for (rawItem in items) {
                val item = rawItem as? Map<*, *> ?: continue
                val vid = item.map("contentDetails").str("videoId").takeIf { it.isNotBlank() }
                    ?: item.map("snippet").map("resourceId").str("videoId")
                if (vid.isNotBlank()) ids.add(vid)
            }
            ids.distinct()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun parseVideosStatsJson(channelDbId: Long, rawJson: String, nowMillis: Long = System.currentTimeMillis()): List<VideoStatEntity> {
        return try {
            val root = parseJsonMap(rawJson) ?: return emptyList()
            val items = root.list("items") ?: return emptyList()
            val result = mutableListOf<VideoStatEntity>()
            for (rawItem in items) {
                val item = rawItem as? Map<*, *> ?: continue
                val vid = item.str("id")
                if (vid.isBlank()) continue
                val snippet = item.map("snippet")
                val stats = item.map("statistics")
                val content = item.map("contentDetails")

                val title = snippet.str("title", "Untitled")
                val publishedAt = snippet.str("publishedAt")
                val durationSec = parseIso8601DurationSeconds(content.str("duration"))
                val isShort = durationSec in 1..60 || title.contains("#short", ignoreCase = true)

                val views = stats?.get("viewCount").asLongValue(0L)
                val likes = stats?.get("likeCount").asLongValue(0L)
                val comments = stats?.get("commentCount").asLongValue(0L)
                val engagementPct = if (views > 0L) ((likes + comments) * 100.0) / views.toDouble() else 0.0

                result.add(
                    VideoStatEntity(
                        channelId = channelDbId,
                        videoId = vid,
                        title = title,
                        publishedAt = publishedAt,
                        isShort = isShort,
                        durationSeconds = durationSec,
                        views = views,
                        likes = likes,
                        comments = comments,
                        estimatedMinutesWatched = 0.0,
                        avgViewDurationSec = 0.0,
                        engagementRatePct = engagementPct,
                        updatedAt = nowMillis
                    )
                )
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun parseAnalyticsReportJson(rawJson: String): AnalyticsReportTable {
        return try {
            val root = parseJsonMap(rawJson) ?: return AnalyticsReportTable(emptyList(), emptyList())
            val headers = root.list("columnHeaders").orEmpty()
            val columns = headers.mapIndexed { i, h ->
                (h as? Map<*, *>).str("name", "col_$i")
            }
            val rowsJson = root.list("rows").orEmpty()
            val rows = rowsJson.mapNotNull { r ->
                val arr = r as? List<*> ?: return@mapNotNull null
                arr.map { it.asCellString() }
            }
            AnalyticsReportTable(columns, rows)
        } catch (_: Exception) {
            AnalyticsReportTable(emptyList(), emptyList())
        }
    }

    fun isPublishedWithinDays(publishedAtIso: String, days: Long, nowInstant: Instant = Instant.now()): Boolean {
        if (publishedAtIso.isBlank()) return false
        return try {
            val pub = Instant.parse(publishedAtIso)
            val cutoff = nowInstant.minus(days, ChronoUnit.DAYS)
            !pub.isBefore(cutoff)
        } catch (_: Exception) {
            false
        }
    }

    fun computeYppProjection(
        snapshots: List<ChannelSnapshotEntity>,
        videos: List<VideoStatEntity>
    ): YppProjection {
        val latest = snapshots.lastOrNull()
        val subs = latest?.subscribers ?: 0L
        val watchHours = latest?.watchHoursEstimate
            ?: (videos.sumOf { it.estimatedMinutesWatched } / 60.0)
        val shorts90d = latest?.shortsViews90d
            ?: videos.filter { it.isShort && isPublishedWithinDays(it.publishedAt, 90L) }.sumOf { it.views }

        val longEligible = subs >= 1000L && watchHours >= 4000.0
        val shortsEligible = subs >= 1000L && shorts90d >= 10_000_000L

        val etaUrdu = when {
            longEligible || shortsEligible -> "مبارک! YPP اہلیت کے اہداف مکمل ہو چکے ہیں۔"
            snapshots.size < 2 -> "ETA حساب کے لیے کم از کم 2 دن کا ڈیٹا درکار ہے۔"
            else -> {
                val first = snapshots.first()
                val last = snapshots.last()
                val daySpan = (snapshots.size - 1).coerceAtLeast(1)
                val subsPerDay = (last.subscribers - first.subscribers).toDouble() / daySpan
                val hoursPerDay = (last.watchHoursEstimate - first.watchHoursEstimate) / daySpan
                val subsNeeded = (1000L - subs).coerceAtLeast(0L)
                val hoursNeeded = (4000.0 - watchHours).coerceAtLeast(0.0)

                val daysForSubs = if (subsNeeded == 0L) 0.0 else if (subsPerDay > 0.05) subsNeeded / subsPerDay else Double.POSITIVE_INFINITY
                val daysForHours = if (hoursNeeded == 0.0) 0.0 else if (hoursPerDay > 0.05) hoursNeeded / hoursPerDay else Double.POSITIVE_INFINITY
                val estDays = maxOf(daysForSubs, daysForHours)

                if (estDays.isInfinite() || estDays > 3650.0) {
                    "موجودہ رفتار بہت کم ہے — مزید باقاعدہ اپلوڈز کے بعد ETA واضح ہوگا۔"
                } else {
                    "موجودہ رفتار سے اندازاً ${ceil(estDays).toInt()} دن میں YPP ہدف ممکن ہے (اسنیپ شاٹس: ${snapshots.size})۔"
                }
            }
        }

        return YppProjection(
            subscribers = subs,
            subscriberGoal = 1000L,
            watchHours = watchHours,
            watchHoursGoal = 4000.0,
            shortsViews90d = shorts90d,
            shortsViewsGoal = 10_000_000L,
            isPartnerEligibleLong = longEligible,
            isPartnerEligibleShorts = shortsEligible,
            etaUrdu = etaUrdu
        )
    }

    fun exportChannelAnalyticsCsv(
        channel: ChannelEntity,
        snapshots: List<ChannelSnapshotEntity>,
        videos: List<VideoStatEntity>
    ): String {
        val sb = StringBuilder()
        sb.appendLine("# Toon Pilot Channel Analytics CSV (No API keys or tokens included)")
        sb.appendLine("Channel,${csvEscape(channel.name)},YouTubeID,${csvEscape(channel.youtubeChannelId)}")
        sb.appendLine()
        sb.appendLine("SNAPSHOT_DATE,SUBSCRIBERS,TOTAL_VIEWS,DAILY_VIEWS,DAILY_WATCH_MINS,WATCH_HOURS_EST,SHORTS_VIEWS_90D,AVG_VIEW_SEC,SOURCE")
        snapshots.forEach { s ->
            sb.appendLine("${s.dateIso},${s.subscribers},${s.totalViews},${s.dailyViews},${"%.2f".format(s.dailyWatchMinutes)},${"%.2f".format(s.watchHoursEstimate)},${s.shortsViews90d},${"%.1f".format(s.avgViewDurationSec)},${s.source}")
        }
        sb.appendLine()
        sb.appendLine("VIDEO_ID,TITLE,TYPE,DURATION_SEC,VIEWS,LIKES,COMMENTS,WATCH_MINS,ENGAGEMENT_PCT,PUBLISHED_AT")
        videos.forEach { v ->
            val type = if (v.isShort) "Short" else "Long"
            sb.appendLine("${csvEscape(v.videoId)},${csvEscape(v.title)},$type,${v.durationSeconds},${v.views},${v.likes},${v.comments},${"%.1f".format(v.estimatedMinutesWatched)},${"%.2f".format(v.engagementRatePct)},${csvEscape(v.publishedAt)}")
        }
        return sb.toString()
    }

    fun exportChannelAnalyticsJson(
        channel: ChannelEntity,
        snapshots: List<ChannelSnapshotEntity>,
        videos: List<VideoStatEntity>,
        insights: List<ChannelInsightMetricEntity>
    ): String {
        val root = linkedMapOf<String, Any?>(
            "channelName" to channel.name,
            "youtubeChannelId" to channel.youtubeChannelId,
            "niche" to channel.niche,
            "snapshots" to snapshots.map { s ->
                linkedMapOf<String, Any?>(
                    "date" to s.dateIso,
                    "subscribers" to s.subscribers,
                    "totalViews" to s.totalViews,
                    "dailyViews" to s.dailyViews,
                    "dailyWatchMinutes" to s.dailyWatchMinutes,
                    "watchHoursEstimate" to s.watchHoursEstimate,
                    "shortsViews90d" to s.shortsViews90d,
                    "avgViewDurationSec" to s.avgViewDurationSec,
                    "source" to s.source
                )
            },
            "videos" to videos.map { v ->
                linkedMapOf<String, Any?>(
                    "videoId" to v.videoId,
                    "title" to v.title,
                    "isShort" to v.isShort,
                    "durationSeconds" to v.durationSeconds,
                    "views" to v.views,
                    "likes" to v.likes,
                    "comments" to v.comments,
                    "estimatedMinutesWatched" to v.estimatedMinutesWatched,
                    "engagementRatePct" to v.engagementRatePct,
                    "publishedAt" to v.publishedAt
                )
            },
            "insights" to insights.map { m ->
                linkedMapOf<String, Any?>(
                    "category" to m.category,
                    "label" to m.label,
                    "valuePrimary" to m.valuePrimary,
                    "valueSecondary" to m.valueSecondary
                )
            }
        )
        return mapAdapter.indent("  ").toJson(root)
    }

    private fun csvEscape(raw: String): String {
        val clean = raw.replace("\"", "\"\"")
        return "\"$clean\""
    }
}
