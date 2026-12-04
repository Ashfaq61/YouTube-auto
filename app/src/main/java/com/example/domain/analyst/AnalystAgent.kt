package com.example.domain.analyst

import com.example.data.local.AnalystReportEntity
import com.example.data.local.AppDao
import com.example.data.local.BrainMemoryEntity
import com.example.data.local.ChannelEntity
import com.example.data.local.ChannelInsightMetricEntity
import com.example.data.local.ChannelSnapshotEntity
import com.example.data.local.VideoStatEntity
import java.time.LocalDate

data class DailyReport(
    val channelId: Long,
    val date: String,
    val summaryUrdu: String,
    val whatWorked: String,
    val whatFailed: String,
    val nextExperiment: String
)

class AnalystAgent {

    fun generateDailyReport(channelId: Long, views: Long, subs: Int, watchHours: Double): DailyReport {
        val date = LocalDate.now().toString()
        val summary = "آج کے دن چینل پر کل $views ویوز اور $subs سبسکرائبرز ریکارڈ ہوئے۔ واچ آورز ${"%.1f".format(watchHours)} ہیں۔"
        val worked = "یہ اعداد و شمار اصل چینل ریکارڈ سے اخذ کیے گئے ہیں۔"
        val failed = if (views == 0L) "ابھی تک کوئی ویڈیو ویو ریکارڈ نہیں ہوا۔" else "مزید بہتری کے لیے اگلا تجربہ کریں۔"
        val nextExperiment = "بہتر تھمب نیل اور ابتدائی 2 سیکنڈ ہک ٹیسٹ کریں۔"
        return DailyReport(channelId, date, summary, worked, failed, nextExperiment)
    }

    fun buildRealDailyReport(
        channelId: Long,
        snapshots: List<ChannelSnapshotEntity>,
        videos: List<VideoStatEntity>
    ): AnalystReportEntity {
        val dateIso = LocalDate.now().toString()
        val latest = snapshots.lastOrNull()
        val prev = if (snapshots.size >= 2) snapshots[snapshots.size - 2] else null

        val totalViews = latest?.totalViews ?: videos.sumOf { it.views }
        val subs = latest?.subscribers ?: 0L
        val subsDelta = if (latest != null && prev != null) latest.subscribers - prev.subscribers else 0L
        val watchHours = latest?.watchHoursEstimate ?: (videos.sumOf { it.estimatedMinutesWatched } / 60.0)

        val topVideo = videos.maxByOrNull { it.views }
        val lowVideo = videos.filter { it.views >= 0 }.minByOrNull { it.engagementRatePct }
        val shortsCount = videos.count { it.isShort }
        val longCount = videos.count { !it.isShort }

        val summaryUrdu = if (latest == null && videos.isEmpty()) {
            "ابھی تک کوئی حقیقی یوٹیوب ڈیٹا موصول نہیں ہوا۔"
        } else {
            "چینل اسنیپ شاٹ ($dateIso): کل ویوز ${formatCount(totalViews)}، سبسکرائبرز ${formatCount(subs)} (تبدیلی ${if (subsDelta >= 0) "+$subsDelta" else "$subsDelta"})، اندازاً واچ آورز ${"%.1f".format(watchHours)}، ویڈیوز ($shortsCount Shorts / $longCount Long)۔"
        }

        val whatWorked = if (topVideo != null) {
            "سب سے کامیاب ویڈیو '${topVideo.title.take(48)}' نے ${formatCount(topVideo.views)} ویوز اور ${"%.2f".format(topVideo.engagementRatePct)}% انگیجمنٹ حاصل کی۔"
        } else {
            "ابھی کسی اپلوڈ شدہ ویڈیو کا ریکارڈ دستیاب نہیں۔"
        }

        val whatFailed = if (lowVideo != null && lowVideo.videoId != topVideo?.videoId) {
            "کم انگیجمنٹ (${"%.2f".format(lowVideo.engagementRatePct)}%): '${lowVideo.title.take(44)}' (${formatCount(lowVideo.views)} ویوز) — ابتدائی ہک اور ٹائٹل بہتر بنائیں۔"
        } else if (watchHours < 1.0) {
            "واچ آورز ابھی کم ہیں؛ Long ویڈیوز اور Shorts تسلسل سے شائع کریں۔"
        } else {
            "فی الحال کوئی واضح گراوٹ ریکارڈ نہیں ہوئی۔"
        }

        val nextExperiment = if (shortsCount > longCount) {
            "تجویز: Watch Hours بڑھانے کے لیے اس ہفتے ایک 5-8 منٹ کی Long کارٹون کہانی شائع کریں۔"
        } else {
            "تجویز: نئے سبسکرائبرز کے لیے بہترین ویڈیو سے 15-30 سیکنڈ کا Short ہک کاٹ کر ٹیسٹ کریں۔"
        }

        return AnalystReportEntity(
            channelId = channelId,
            dateIso = dateIso,
            views = totalViews,
            subsDelta = subsDelta,
            watchHours = watchHours,
            summaryUrdu = summaryUrdu,
            whatWorked = whatWorked,
            whatFailed = whatFailed,
            nextExperiment = nextExperiment
        )
    }

    suspend fun detectAndSaveDropOffRule(
        dao: AppDao,
        channelId: Long,
        video: VideoStatEntity,
        retentionPoints: List<ChannelInsightMetricEntity>
    ) {
        if (retentionPoints.size < 3) return
        var worstDrop = 0.0
        var worstSecond = 0
        for (i in 1 until retentionPoints.size) {
            val drop = retentionPoints[i - 1].valuePrimary - retentionPoints[i].valuePrimary
            if (drop > worstDrop) {
                worstDrop = drop
                worstSecond = retentionPoints[i].valueSecondary.toInt()
            }
        }
        if (worstDrop >= 8.0) {
            dao.insertMemory(
                BrainMemoryEntity(
                    channelId = channelId,
                    lesson = "Retention Drop-Off (${video.title.take(36)}): ناظرین نے تقریباً ${worstSecond}s پر ${"%.1f".format(worstDrop)}% ڈراپ کیا — یہاں تیز بصری تبدیلی (pattern interrupt) شامل کریں۔",
                    category = "Retention"
                )
            )
        }
    }

    fun summarizePortfolio(
        channels: List<ChannelEntity>,
        latestSnapshotsByChannel: Map<Long, ChannelSnapshotEntity>
    ): String {
        if (channels.isEmpty()) return "ابھی کوئی چینل موجود نہیں۔"
        val withData = channels.mapNotNull { ch ->
            latestSnapshotsByChannel[ch.id]?.let { ch to it }
        }
        if (withData.isEmpty()) return "چینلز کا موازنہ کرنے کے لیے کم از کم ایک چینل Sync کریں۔"
        val best = withData.maxByOrNull { it.second.totalViews } ?: return ""
        return "بہترین چینل: ${best.first.name} (${formatCount(best.second.totalViews)} ویوز، ${formatCount(best.second.subscribers)} سبسکرائبرز)۔"
    }

    private fun formatCount(n: Long): String {
        return when {
            n >= 1_000_000L -> "${"%.1f".format(n / 1_000_000.0)}M"
            n >= 1_000L -> "${"%.1f".format(n / 1_000.0)}K"
            else -> n.toString()
        }
    }
}
