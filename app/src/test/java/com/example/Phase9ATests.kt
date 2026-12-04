package com.example

import com.example.data.insights.AnalyzedChannelInfo
import com.example.data.insights.AnalyzedVideoDetail
import com.example.data.insights.ChannelInputKind
import com.example.data.insights.YouTubeInsightsParser
import org.junit.Assert.*
import org.junit.Test

class Phase9ATests {

    @Test
    fun `channel URL and handle parser handles all YouTube formats`() {
        val h1 = YouTubeInsightsParser.parseChannelInput("https://www.youtube.com/@ToonPilotPK/videos")
        assertEquals(ChannelInputKind.HANDLE, h1?.kind)
        assertEquals("@ToonPilotPK", h1?.value)

        val h2 = YouTubeInsightsParser.parseChannelInput("@UrduCartoons")
        assertEquals(ChannelInputKind.HANDLE, h2?.kind)
        assertEquals("@UrduCartoons", h2?.value)

        val id1 = YouTubeInsightsParser.parseChannelInput("https://youtube.com/channel/UC1234567890ABCDEF")
        assertEquals(ChannelInputKind.CHANNEL_ID, id1?.kind)
        assertEquals("UC1234567890ABCDEF", id1?.value)

        val c1 = YouTubeInsightsParser.parseChannelInput("https://www.youtube.com/c/KidsKahani")
        assertEquals(ChannelInputKind.CUSTOM_NAME, c1?.kind)
        assertEquals("KidsKahani", c1?.value)

        val u1 = YouTubeInsightsParser.parseChannelInput("https://www.youtube.com/user/OldToonUser")
        assertEquals(ChannelInputKind.USERNAME, u1?.kind)
        assertEquals("OldToonUser", u1?.value)
    }

    @Test
    fun `video URL parser extracts 11-char ID from watch youtu_be shorts and embed`() {
        assertEquals("dQw4w9WgXcQ", YouTubeInsightsParser.parseVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=12s"))
        assertEquals("abcDEF12345", YouTubeInsightsParser.parseVideoId("https://youtu.be/abcDEF12345?si=xyz"))
        assertEquals("shrt9876543", YouTubeInsightsParser.parseVideoId("https://youtube.com/shorts/shrt9876543?feature=share"))
        assertEquals("emb12345678", YouTubeInsightsParser.parseVideoId("https://www.youtube.com/embed/emb12345678"))
        assertEquals("raw12345678", YouTubeInsightsParser.parseVideoId("raw12345678"))
        assertNull(YouTubeInsightsParser.parseVideoId("not a valid url"))
    }

    @Test
    fun `channel and video JSON parsing plus median outlier calculation work on sample JSON`() {
        val channelJson = """
            {
              "items": [{
                "id": "UC_COMP_1",
                "snippet": {
                  "title": "Kids Moral Toons",
                  "description": "Urdu animated stories",
                  "customUrl": "@kidsmoraltoons",
                  "country": "PK",
                  "publishedAt": "2023-05-10T00:00:00Z",
                  "thumbnails": { "high": { "url": "https://img.example/ch.jpg" } }
                },
                "statistics": { "subscriberCount": "45000", "viewCount": "3200000", "videoCount": "120" },
                "contentDetails": { "relatedPlaylists": { "uploads": "UU_COMP_1" } }
              }]
            }
        """.trimIndent()
        val info = YouTubeInsightsParser.parseChannelDetailsJson(channelJson)
        assertNotNull(info)
        assertEquals("UC_COMP_1", info?.youtubeChannelId)
        assertEquals("PK", info?.country)
        assertEquals(45000L, info?.subscriberCount)

        val nowMs = 1_765_000_000_000L
        val videosJson = """
            {
              "items": [
                {
                  "id": "v1",
                  "snippet": {
                    "channelId": "UC_COMP_1",
                    "title": "Clever Fox Moral Story in Urdu",
                    "description": "Watch this clever fox Urdu cartoon story with family moral lessons. Subscribe for more! 0:00 Intro 0:30 Story #UrduStories #Cartoon",
                    "tags": ["clever fox", "urdu cartoon", "moral story", "kids story", "kahani"],
                    "categoryId": "1",
                    "publishedAt": "2025-12-01T10:00:00Z",
                    "thumbnails": { "high": { "url": "https://img.example/v1.jpg" } }
                  },
                  "statistics": { "viewCount": "1000", "likeCount": "50", "commentCount": "10" },
                  "contentDetails": { "duration": "PT3M10S" }
                },
                {
                  "id": "v2",
                  "snippet": {
                    "channelId": "UC_COMP_1",
                    "title": "Why Honest Woodcutter Won Gold Axe?",
                    "description": "Short moral",
                    "publishedAt": "2025-12-02T12:00:00Z",
                    "thumbnails": { "high": { "url": "https://img.example/v2.jpg" } }
                  },
                  "statistics": { "viewCount": "2000", "likeCount": "120", "commentCount": "15" },
                  "contentDetails": { "duration": "PT45S" }
                },
                {
                  "id": "v3",
                  "snippet": {
                    "channelId": "UC_COMP_1",
                    "title": "Magical Jungle Mystery 3 Secrets",
                    "description": "Jungle story",
                    "tags": ["magical jungle", "urdu story"],
                    "publishedAt": "2025-12-03T14:00:00Z",
                    "thumbnails": { "high": { "url": "https://img.example/v3.jpg" } }
                  },
                  "statistics": { "viewCount": "10000", "likeCount": "900", "commentCount": "80" },
                  "contentDetails": { "duration": "PT5M00S" }
                }
              ]
            }
        """.trimIndent()

        val parsedVids = YouTubeInsightsParser.parseDetailedVideosJson(videosJson, nowMs)
        assertEquals(3, parsedVids.size)
        val (median, scored) = YouTubeInsightsParser.attachOutlierScores(parsedVids)
        assertEquals(2000.0, median, 0.001)
        assertEquals(0.5, scored[0].outlierScore, 0.001)
        assertEquals(5.0, scored[2].outlierScore, 0.001)
    }

    @Test
    fun `seo audit rubric gives higher score to complete metadata than sparse metadata`() {
        val strong = AnalyzedVideoDetail(
            videoId = "s1",
            title = "Clever Fox Moral Story in Urdu | Bachon Ki Kahani",
            description = "Watch this clever fox moral story in Urdu for kids and families with lessons about honesty and wisdom. " +
                "0:00 Introduction\n0:40 Fox meets crow\n2:15 Moral lesson\nSubscribe and comment your favorite story! #UrduStories #MoralCartoon #KidsStory",
            tags = listOf("clever fox", "moral story", "urdu stories", "bachon ki kahani", "cartoon"),
            durationSeconds = 190,
            isShort = false,
            thumbnailUrl = "https://i.ytimg.com/vi/s1/hqdefault.jpg"
        )
        val weak = AnalyzedVideoDetail(
            videoId = "w1",
            title = "VIDEO 1",
            description = "hi",
            tags = emptyList(),
            durationSeconds = 200,
            isShort = false,
            thumbnailUrl = ""
        )

        val strongAudit = YouTubeInsightsParser.evaluateVideoSeo(strong)
        val weakAudit = YouTubeInsightsParser.evaluateVideoSeo(weak)

        assertTrue("Strong SEO score (${strongAudit.totalScore}) should be >= 85", strongAudit.totalScore >= 85)
        assertTrue("Weak SEO score (${weakAudit.totalScore}) should be <= 25", weakAudit.totalScore <= 25)
        assertEquals(8, strongAudit.checks.size)
        assertTrue(weakAudit.checks.any { !it.passed && it.fixUrdu.isNotBlank() })
    }

    @Test
    fun `competitor comparison and opportunity finder surface outlier topics with real source URLs`() {
        val ch = AnalyzedChannelInfo(youtubeChannelId = "UC_X", title = "Competitor A", subscriberCount = 50000, viewCount = 1000000, videoCount = 40)
        val vids = listOf(
            AnalyzedVideoDetail(
                videoId = "out1",
                title = "3 Secrets of Honest Rabbit in Urdu",
                tags = listOf("rabbit", "honesty"),
                publishedAt = "2025-12-01T15:00:00Z",
                views = 45000,
                viewsPerHour = 1200.0,
                outlierScore = 3.2
            ),
            AnalyzedVideoDetail(
                videoId = "norm1",
                title = "Why Sleep Early?",
                tags = listOf("sleep"),
                publishedAt = "2025-12-02T15:00:00Z",
                views = 5000,
                viewsPerHour = 100.0,
                outlierScore = 0.8
            )
        )

        val row = YouTubeInsightsParser.buildCompetitorComparisonRow(ch, vids)
        assertEquals(50, row.questionTitlePct)
        assertEquals(50, row.numberTitlePct)
        assertEquals(50, row.curiosityTitlePct)
        assertEquals("15:00-15:59 UTC", row.bestPublishHourWindow)

        val opps = YouTubeInsightsParser.findContentOpportunities(vids, emptyList())
        assertTrue(opps.isNotEmpty())
        assertTrue(opps.any { it.keyword == "rabbit" && it.sourceVideoUrls.contains("https://www.youtube.com/watch?v=out1") })
    }
}
