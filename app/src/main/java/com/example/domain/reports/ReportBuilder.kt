package com.example.domain.reports

import com.example.data.analytics.YouTubeAnalyticsParser
import com.example.data.insights.YouTubeInsightsParser
import com.example.data.local.AnalystReportEntity
import com.example.data.local.ChannelEntity
import com.example.data.local.ChannelSnapshotEntity
import com.example.data.local.CompetitorReportEntity
import com.example.data.local.QueueEntity
import com.example.data.local.SavedReportEntity
import com.example.data.local.VideoIntelligenceEntity
import com.example.data.local.VideoStatEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

enum class ReportType(val id: String, val labelUrdu: String) {
    DAILY("DAILY", "روزانہ رپورٹ (Daily)"),
    WEEKLY("WEEKLY", "ہفتہ وار رپورٹ (Weekly)"),
    MONTHLY("MONTHLY", "ماہانہ رپورٹ (Monthly)"),
    COMPARISON("COMPARISON", "چینل موازنہ (Channel Comparison)"),
    SEO_AUDIT("SEO_AUDIT", "SEO آڈٹ رپورٹ (SEO Audit)"),
    COMPETITOR("COMPETITOR", "حریف رپورٹ (Competitor)"),
    MONETIZATION("MONETIZATION", "مونیٹائزیشن/YPP (Monetization)")
}

object ReportBuilder {

    fun buildReport(
        type: ReportType,
        channel: ChannelEntity?,
        allChannels: List<ChannelEntity>,
        snapshotsByChannel: Map<Long, List<ChannelSnapshotEntity>>,
        videos: List<VideoStatEntity>,
        videoIntel: List<VideoIntelligenceEntity>,
        compReports: List<CompetitorReportEntity>,
        jobs: List<QueueEntity>,
        analystReports: List<AnalystReportEntity>,
        nowMillis: Long = System.currentTimeMillis()
    ): SavedReportEntity {
        val channelId = channel?.id ?: 0L
        val channelName = channel?.name ?: "No Channel Selected"
        val today = LocalDate.now().toString()
        val channelSnapshots = snapshotsByChannel[channelId].orEmpty()

        return when (type) {
            ReportType.DAILY, ReportType.WEEKLY, ReportType.MONTHLY -> {
                val daysWindow = when (type) {
                    ReportType.DAILY -> 1L
                    ReportType.WEEKLY -> 7L
                    else -> 30L
                }
                val cutoff = Instant.ofEpochMilli(nowMillis).minus(daysWindow, ChronoUnit.DAYS)
                val windowSnaps = channelSnapshots.filter { s ->
                    try {
                        !LocalDate.parse(s.dateIso).isBefore(cutoff.atZone(ZoneId.systemDefault()).toLocalDate())
                    } catch (_: Exception) {
                        true
                    }
                }
                val latest = channelSnapshots.lastOrNull()
                val firstInWindow = windowSnaps.firstOrNull()
                val subsDelta = if (latest != null && firstInWindow != null) latest.subscribers - firstInWindow.subscribers else 0L
                val viewsDelta = if (latest != null && firstInWindow != null) latest.totalViews - firstInWindow.totalViews else 0L
                val windowJobs = jobs.filter { it.updatedAt >= cutoff.toEpochMilli() }

                val summaryUrdu = if (latest == null) {
                    "$channelName کے لیے ابھی کوئی Analytics اسنیپ شاٹ محفوظ نہیں — Analytics ٹیب میں Sync چلائیں۔"
                } else {
                    "$channelName (${type.labelUrdu}): کل سبسکرائبرز ${latest.subscribers} (تبدیلی: $subsDelta)، کل ویوز ${latest.totalViews} (تبدیلی: $viewsDelta)، پائپ لائن جابز ${windowJobs.size}۔"
                }

                val md = buildString {
                    appendLine("# Toon Pilot — ${type.labelUrdu}")
                    appendLine("چینل: $channelName (${channel?.youtubeChannelId.orEmpty().ifBlank { "No YT ID" }}) | تاریخ: $today")
                    appendLine()
                    if (latest == null) {
                        appendLine("کوئی اسنیپ شاٹ ڈیٹا موجود نہیں (Not connected / No stored snapshots)۔")
                    } else {
                        appendLine("## اسنیپ شاٹ خلاصہ (${windowSnaps.size} دنوں کا ڈیٹا)")
                        appendLine("- سبسکرائبرز: ${latest.subscribers} (ونڈو تبدیلی: $subsDelta)")
                        appendLine("- کل ویوز: ${latest.totalViews} (ونڈو تبدیلی: $viewsDelta)")
                        appendLine("- اندازاً واچ آورز: ${"%.1f".format(latest.watchHoursEstimate)}")
                        appendLine("- 90 دن کے Shorts ویوز: ${latest.shortsViews90d}")
                    }
                    appendLine()
                    appendLine("## ٹاپ ویڈیوز (${videos.size} محفوظ)")
                    if (videos.isEmpty()) {
                        appendLine("- کوئی ویڈیو ڈیٹا محفوظ نہیں۔")
                    } else {
                        videos.sortedByDescending { it.views }.take(5).forEach { v ->
                            appendLine("- ${v.title}: ${v.views} views, ${v.likes} likes, engagement ${"%.2f".format(v.engagementRatePct)}%")
                        }
                    }
                    appendLine()
                    appendLine("## پائپ لائن جابز (${windowJobs.size} حالیہ)")
                    if (windowJobs.isEmpty()) {
                        appendLine("- اس ونڈو میں کوئی جاب نہیں چلی۔")
                    } else {
                        windowJobs.take(8).forEach { j ->
                            appendLine("- #${j.id} ${j.title} → ${j.status}${if (j.errorMessage.isNotBlank()) " (${j.errorMessage.take(80)})" else ""}")
                        }
                    }
                    analystReports.firstOrNull()?.let { ar ->
                        appendLine()
                        appendLine("## تازہ اینالسٹ رپورٹ (${ar.dateIso})")
                        appendLine(ar.summaryUrdu)
                    }
                }

                val csv = buildString {
                    appendLine("REPORT_TYPE,CHANNEL,DATE_ISO,SUBSCRIBERS,TOTAL_VIEWS,WATCH_HOURS,SHORTS_90D")
                    if (windowSnaps.isEmpty()) {
                        appendLine("${type.id},${csvEsc(channelName)},$today,0,0,0.0,0")
                    } else {
                        windowSnaps.forEach { s ->
                            appendLine("${type.id},${csvEsc(channelName)},${s.dateIso},${s.subscribers},${s.totalViews},${"%.2f".format(s.watchHoursEstimate)},${s.shortsViews90d}")
                        }
                    }
                }

                SavedReportEntity(
                    channelId = channelId,
                    reportType = type.id,
                    title = "${type.labelUrdu} — $channelName ($today)",
                    summaryUrdu = summaryUrdu,
                    bodyMarkdown = md,
                    csvContent = csv,
                    createdAt = nowMillis
                )
            }

            ReportType.COMPARISON -> {
                val md = buildString {
                    appendLine("# Toon Pilot — ${type.labelUrdu}")
                    appendLine("تاریخ: $today | کل چینلز: ${allChannels.size}")
                    appendLine()
                    if (allChannels.isEmpty()) {
                        appendLine("کوئی چینل محفوظ نہیں۔")
                    } else {
                        allChannels.forEach { ch ->
                            val latest = snapshotsByChannel[ch.id]?.lastOrNull()
                            if (latest == null) {
                                appendLine("- **${ch.name}**: ابھی کوئی اسنیپ شاٹ محفوظ نہیں (Sync کریں)")
                            } else {
                                appendLine("- **${ch.name}**: Subs=${latest.subscribers}, Views=${latest.totalViews}, WatchHours=${"%.1f".format(latest.watchHoursEstimate)}, LastSync=${latest.dateIso}")
                            }
                        }
                    }
                }
                val csv = buildString {
                    appendLine("CHANNEL_ID,NAME,YT_ID,LAST_DATE,SUBSCRIBERS,TOTAL_VIEWS,WATCH_HOURS")
                    allChannels.forEach { ch ->
                        val latest = snapshotsByChannel[ch.id]?.lastOrNull()
                        appendLine("${ch.id},${csvEsc(ch.name)},${csvEsc(ch.youtubeChannelId)},${latest?.dateIso ?: "NONE"},${latest?.subscribers ?: 0},${latest?.totalViews ?: 0},${"%.2f".format(latest?.watchHoursEstimate ?: 0.0)}")
                    }
                }
                SavedReportEntity(
                    channelId = channelId,
                    reportType = type.id,
                    title = "چینل موازنہ رپورٹ ($today)",
                    summaryUrdu = "${allChannels.size} چینلز کے حقیقی اسنیپ شاٹس کا موازنہ۔",
                    bodyMarkdown = md,
                    csvContent = csv,
                    createdAt = nowMillis
                )
            }

            ReportType.SEO_AUDIT -> {
                val avgScore = if (videoIntel.isNotEmpty()) videoIntel.map { it.seoScore }.average().toInt() else 0
                val md = buildString {
                    appendLine("# Toon Pilot — ${type.labelUrdu}")
                    appendLine("چینل: $channelName | تاریخ: $today | اوسط SEO اسکور: $avgScore/100")
                    appendLine()
                    if (videoIntel.isEmpty()) {
                        appendLine("ابھی Video Intelligence میں کوئی ویڈیو آڈٹ محفوظ نہیں۔")
                    } else {
                        videoIntel.forEach { v ->
                            appendLine("## ${v.title} (${v.videoId}) — ${v.seoScore}/100")
                            appendLine("Views: ${v.views} | Views/hr: ${"%.1f".format(v.viewsPerHour)} | Engagement: ${"%.2f".format(v.engagementRatePct)}%")
                            YouTubeInsightsParser.deserializeSeoChecks(v.seoAuditJson).filter { !it.passed }.forEach { chk ->
                                appendLine("- [کمزوری] ${chk.criterion}: ${chk.fixUrdu}")
                            }
                            appendLine()
                        }
                    }
                }
                val csv = buildString {
                    appendLine("VIDEO_ID,TITLE,SEO_SCORE,VIEWS,VIEWS_PER_HOUR,ENGAGEMENT_PCT")
                    videoIntel.forEach { v ->
                        appendLine("${csvEsc(v.videoId)},${csvEsc(v.title)},${v.seoScore},${v.views},${"%.1f".format(v.viewsPerHour)},${"%.2f".format(v.engagementRatePct)}")
                    }
                }
                SavedReportEntity(
                    channelId = channelId,
                    reportType = type.id,
                    title = "SEO آڈٹ رپورٹ — $channelName ($today)",
                    summaryUrdu = if (videoIntel.isEmpty()) "کوئی ویڈیو آڈٹ محفوظ نہیں۔" else "${videoIntel.size} ویڈیوز کا اوسط SEO اسکور: $avgScore/100",
                    bodyMarkdown = md,
                    csvContent = csv,
                    createdAt = nowMillis
                )
            }

            ReportType.COMPETITOR -> {
                val latestComp = compReports.firstOrNull()
                val md = latestComp?.reportMarkdown ?: "# حریف رپورٹ\nابھی کوئی Competitor رپورٹ محفوظ نہیں — Competitors ٹیب سے تجزیہ چلائیں۔"
                val rows = latestComp?.let { YouTubeInsightsParser.deserializeComparisonRows(it.comparisonSummaryJson) }.orEmpty()
                val csv = buildString {
                    appendLine("CHANNEL_ID,TITLE,SUBSCRIBERS,AVG_VIEWS,FREQ_PER_WEEK,BEST_PUBLISH_WINDOW")
                    rows.forEach { r ->
                        appendLine("${csvEsc(r.youtubeChannelId)},${csvEsc(r.title)},${r.subscribers},${r.avgViewsPerVideo.toLong()},${"%.1f".format(r.uploadFrequencyPerWeek)},${csvEsc(r.bestPublishHourWindow)}")
                    }
                }
                SavedReportEntity(
                    channelId = channelId,
                    reportType = type.id,
                    title = "حریف انٹیلیجنس رپورٹ — $channelName ($today)",
                    summaryUrdu = if (latestComp == null) "کوئی حریف رپورٹ محفوظ نہیں۔" else "${rows.size} حریف چینلز اور مواقع کا خلاصہ (${latestComp.regionCode})۔",
                    bodyMarkdown = md,
                    csvContent = csv,
                    createdAt = nowMillis
                )
            }

            ReportType.MONETIZATION -> {
                val ypp = YouTubeAnalyticsParser.computeYppProjection(channelSnapshots, videos)
                val md = buildString {
                    appendLine("# Toon Pilot — ${type.labelUrdu}")
                    appendLine("چینل: $channelName | تاریخ: $today")
                    appendLine()
                    appendLine("- سبسکرائبرز: ${ypp.subscribers} / ${ypp.subscriberGoal}")
                    appendLine("- واچ آورز: ${"%.1f".format(ypp.watchHours)} / ${ypp.watchHoursGoal.toInt()}")
                    appendLine("- 90 دن Shorts ویوز: ${ypp.shortsViews90d} / ${ypp.shortsViewsGoal}")
                    appendLine("- Long اہلیت: ${if (ypp.isPartnerEligibleLong) "مکمل" else "جاری"} | Shorts اہلیت: ${if (ypp.isPartnerEligibleShorts) "مکمل" else "جاری"}")
                    appendLine("- اندازہ (ETA): ${ypp.etaUrdu}")
                }
                val csv = buildString {
                    appendLine("CHANNEL,SUBS,SUB_GOAL,WATCH_HOURS,WATCH_GOAL,SHORTS_90D,SHORTS_GOAL,ETA")
                    appendLine("${csvEsc(channelName)},${ypp.subscribers},${ypp.subscriberGoal},${"%.1f".format(ypp.watchHours)},${ypp.watchHoursGoal.toInt()},${ypp.shortsViews90d},${ypp.shortsViewsGoal},${csvEsc(ypp.etaUrdu)}")
                }
                SavedReportEntity(
                    channelId = channelId,
                    reportType = type.id,
                    title = "YPP مونیٹائزیشن رپورٹ — $channelName ($today)",
                    summaryUrdu = ypp.etaUrdu,
                    bodyMarkdown = md,
                    csvContent = csv,
                    createdAt = nowMillis
                )
            }
        }
    }

    private fun csvEsc(raw: String): String = "\"${raw.replace("\"", "\"\"")}\""
}
