package com.example

import com.example.data.insights.AnalyzedVideoDetail
import com.example.data.insights.CompetitorComparisonRow
import com.example.data.insights.SeoCheckItem
import com.example.data.insights.YouTubeInsightsParser
import com.example.data.local.AnalystReportEntity
import com.example.data.local.ChannelEntity
import com.example.data.local.ChannelSnapshotEntity
import com.example.data.local.CompetitorReportEntity
import com.example.data.local.QueueEntity
import com.example.data.local.VideoIntelligenceEntity
import com.example.data.local.VideoStatEntity
import com.example.data.local.WatchlistChannelEntity
import com.example.domain.assistant.AssistantAgent
import com.example.domain.reports.ReportBuilder
import com.example.domain.reports.ReportType
import com.example.domain.seo.SEOAgent
import com.example.domain.seo.SeoTitleVariant
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class Phase9BTests {

    @Test
    fun `seo autocomplete parser extracts non-empty distinct queries without volume guesswork`() {
        val raw = """["urdu moral story",["urdu moral story for kids","urdu moral story cartoon","urdu moral story","  "]]"""
        val parsed = SEOAgent.parseYouTubeAutocompleteJson(raw)
        assertEquals(listOf("urdu moral story for kids", "urdu moral story cartoon", "urdu moral story"), parsed)
        assertTrue(SEOAgent.parseYouTubeAutocompleteJson("invalid json").isEmpty())
    }

    @Test
    fun `seo variant serialization roundtrips cleanly`() {
        val variants = listOf(
            SeoTitleVariant("Chalaki Lomri Ki Kahani", "Curiosity hook"),
            SeoTitleVariant("3 Moral Lessons for Kids", "Number + clear value")
        )
        val json = SEOAgent.serializeVariants(variants)
        val decoded = SEOAgent.deserializeVariants(json)
        assertEquals(variants, decoded)
    }

    @Test
    fun `competitor keyword gap finds high-weight competitor keywords absent from my channel`() {
        val myVideos = listOf(
            VideoStatEntity(channelId = 1L, videoId = "m1", title = "Honest Woodcutter Urdu Story", views = 1200)
        )
        val myIntel = listOf(
            VideoIntelligenceEntity(
                channelId = 1L,
                videoId = "m2",
                title = "Kind Elephant Story",
                tagsJson = YouTubeInsightsParser.serializeStrings(listOf("elephant", "kindness"))
            )
        )
        val compVideos = listOf(
            AnalyzedVideoDetail(
                videoId = "c1",
                title = "Clever Jackal Jungle Trap",
                tags = listOf("jackal", "jungle mystery", "honesty"),
                views = 80000,
                outlierScore = 3.5
            ),
            AnalyzedVideoDetail(
                videoId = "c2",
                title = "Brave Sparrow Rescue Mission",
                tags = listOf("sparrow", "rescue"),
                views = 45000,
                outlierScore = 2.1
            )
        )
        val competitor = WatchlistChannelEntity(
            channelId = 1L,
            youtubeChannelId = "UC_COMP",
            title = "Rival Toons",
            isCompetitor = true,
            recentVideosJson = YouTubeInsightsParser.serializeVideos(compVideos)
        )

        val gap = SEOAgent.computeCompetitorKeywordGap(myVideos, myIntel, listOf(competitor))
        assertTrue(gap.contains("jackal"))
        assertTrue(gap.contains("jungle mystery"))
        assertFalse(gap.contains("elephant"))
        assertFalse(gap.contains("woodcutter"))
    }

    @Test
    fun `assistant room lookup grounds citations and reports missing data honestly`() {
        val ch = ChannelEntity(id = 1L, name = "Toon Pilot Urdu", youtubeChannelId = "UC_TP_1", niche = "Moral Stories")
        val snaps = listOf(
            ChannelSnapshotEntity(channelId = 1L, dateIso = "2026-12-01", subscribers = 1500, totalViews = 42000, watchHoursEstimate = 320.5, shortsViews90d = 18000)
        )
        val videos = listOf(
            VideoStatEntity(channelId = 1L, videoId = "vidABC12345", title = "Brave Lion Urdu Cartoon", views = 14000, likes = 650, engagementRatePct = 4.9, publishedAt = "2026-11-28T10:00:00Z")
        )
        val jobs = listOf(
            QueueEntity(id = 7L, channelId = 1L, videoType = "Short", title = "Fox Story Ep 4", script = "Story script", status = "FAILED", errorMessage = "401 Unauthorized")
        )

        val grounded = AssistantAgent.buildRoomContext(
            channelId = 1L,
            channels = listOf(ch),
            snapshots = snaps,
            videos = videos,
            videoIntel = emptyList(),
            watchlist = emptyList(),
            compReports = emptyList(),
            jobs = jobs
        )

        assertTrue(grounded.citations.any { it.contains("Toon Pilot Urdu") })
        assertTrue(grounded.citations.any { it.contains("Snapshot: 2026-12-01") })
        assertTrue(grounded.citations.any { it.contains("vidABC12345") })
        assertTrue(grounded.citations.any { it.contains("Job #7 (FAILED)") })
        assertTrue(grounded.missingDataNotes.any { it.contains("Watchlist") || it.contains("Competitor") })

        val emptyGrounded = AssistantAgent.buildRoomContext(
            channelId = 99L,
            channels = emptyList(),
            snapshots = emptyList(),
            videos = emptyList(),
            videoIntel = emptyList(),
            watchlist = emptyList(),
            compReports = emptyList(),
            jobs = emptyList()
        )
        assertEquals(5, emptyGrounded.missingDataNotes.size)
        assertTrue(emptyGrounded.citations.isEmpty())
    }

    @Test
    fun `assistant detects confirm-only actions cleanly`() {
        val analyze = AssistantAgent.detectSuggestedAction("Please analyze https://youtube.com/@RivalToons", "")
        assertEquals("ANALYZE_CHANNEL", analyze.actionType)
        assertEquals("https://youtube.com/@RivalToons", analyze.payload)

        val seo = AssistantAgent.detectSuggestedAction("Mujhe viral titles aur SEO tags chahiye", "")
        assertEquals("GENERATE_TITLES", seo.actionType)

        val report = AssistantAgent.detectSuggestedAction("Generate weekly PDF report", "")
        assertEquals("CREATE_REPORT", report.actionType)
        assertEquals("WEEKLY", report.payload)

        val none = AssistantAgent.detectSuggestedAction("Hello how are you", "")
        assertEquals("", none.actionType)
    }

    @Test
    fun `report builder builds all 7 real-data reports and escapes csv properly`() {
        val today = LocalDate.now().toString()
        val yesterday = LocalDate.now().minusDays(1).toString()
        val ch1 = ChannelEntity(id = 1L, name = "Toon \"Urdu\", Kids", youtubeChannelId = "UC_1", niche = "Kids")
        val ch2 = ChannelEntity(id = 2L, name = "Bedtime Kahani", youtubeChannelId = "UC_2", niche = "Bedtime")
        val snaps1 = listOf(
            ChannelSnapshotEntity(channelId = 1L, dateIso = yesterday, subscribers = 1000, totalViews = 20000, watchHoursEstimate = 100.0, shortsViews90d = 5000),
            ChannelSnapshotEntity(channelId = 1L, dateIso = today, subscribers = 1080, totalViews = 24500, watchHoursEstimate = 135.5, shortsViews90d = 8000)
        )
        val videos = listOf(
            VideoStatEntity(channelId = 1L, videoId = "v1", title = "Rabbit \"Fast\" Story", views = 9000, likes = 450, engagementRatePct = 5.0)
        )
        val intel = listOf(
            VideoIntelligenceEntity(
                channelId = 1L,
                videoId = "v1",
                title = "Rabbit \"Fast\" Story",
                views = 9000,
                viewsPerHour = 120.0,
                engagementRatePct = 5.0,
                seoScore = 82,
                seoAuditJson = YouTubeInsightsParser.serializeSeoChecks(
                    listOf(SeoCheckItem("Tags", passed = false, score = 5, maxScore = 10, findingUrdu = "کم ٹیگز", fixUrdu = "Add 5+ tags"))
                )
            )
        )
        val compReport = CompetitorReportEntity(
            channelId = 1L,
            regionCode = "PK",
            comparisonSummaryJson = YouTubeInsightsParser.serializeComparisonRows(
                listOf(
                    CompetitorComparisonRow(
                        youtubeChannelId = "UC_RIVAL",
                        title = "Rival Kids",
                        subscribers = 50000,
                        totalViews = 2000000L,
                        videoCount = 120,
                        avgViewsPerVideo = 12000.0,
                        uploadFrequencyPerWeek = 3.0,
                        topTags = listOf("urdu", "story"),
                        questionTitlePct = 40,
                        numberTitlePct = 20,
                        curiosityTitlePct = 10,
                        bestPublishHourWindow = "18:00-18:59 UTC"
                    )
                )
            ),
            reportMarkdown = "# Competitor Intel\nReal report"
        )
        val jobs = listOf(
            QueueEntity(id = 11L, channelId = 1L, videoType = "Short", title = "Ep 11", script = "Rabbit script", status = "LIVE", updatedAt = System.currentTimeMillis())
        )
        val analyst = listOf(
            AnalystReportEntity(channelId = 1L, dateIso = today, views = 24500, subsDelta = 80, watchHours = 135.5, summaryUrdu = "Growth strong", whatWorked = "Hooks", whatFailed = "None", nextExperiment = "B")
        )

        ReportType.entries.forEach { type ->
            val report = ReportBuilder.buildReport(
                type = type,
                channel = ch1,
                allChannels = listOf(ch1, ch2),
                snapshotsByChannel = mapOf(1L to snaps1),
                videos = videos,
                videoIntel = intel,
                compReports = listOf(compReport),
                jobs = jobs,
                analystReports = analyst
            )
            assertEquals(1L, report.channelId)
            assertEquals(type.id, report.reportType)
            assertTrue(report.title.isNotBlank())
            assertTrue(report.bodyMarkdown.isNotBlank())
            assertTrue(report.csvContent.isNotBlank())
            if (type == ReportType.DAILY || type == ReportType.WEEKLY || type == ReportType.MONTHLY) {
                assertTrue(report.summaryUrdu.contains("1080"))
                assertTrue(report.csvContent.contains("\"Toon \"\"Urdu\"\", Kids\""))
            }
            if (type == ReportType.COMPARISON) {
                assertTrue(report.bodyMarkdown.contains("Bedtime Kahani"))
            }
            if (type == ReportType.SEO_AUDIT) {
                assertTrue(report.summaryUrdu.contains("82/100"))
                assertTrue(report.bodyMarkdown.contains("Add 5+ tags"))
            }
            if (type == ReportType.COMPETITOR) {
                assertTrue(report.csvContent.contains("UC_RIVAL"))
            }
        }

        // Honest empty fallback when no snapshots/intel exist
        val emptyDaily = ReportBuilder.buildReport(
            type = ReportType.DAILY,
            channel = ch2,
            allChannels = listOf(ch2),
            snapshotsByChannel = emptyMap(),
            videos = emptyList(),
            videoIntel = emptyList(),
            compReports = emptyList(),
            jobs = emptyList(),
            analystReports = emptyList()
        )
        assertTrue(emptyDaily.bodyMarkdown.contains("Not connected") || emptyDaily.summaryUrdu.contains("محفوظ نہیں"))
    }
}
