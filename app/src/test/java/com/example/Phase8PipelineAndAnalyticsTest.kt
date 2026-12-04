package com.example

import com.example.data.analytics.YouTubeAnalyticsParser
import com.example.data.local.ChannelEntity
import com.example.data.local.ChannelSnapshotEntity
import com.example.data.local.PipelineStepEntity
import com.example.data.local.VideoStatEntity
import com.example.data.scheduler.CommunityAgent
import com.example.data.scheduler.UploadManager
import com.example.data.secure.SecurePrefs
import com.example.domain.diagnostics.FeatureTruthAudit
import com.example.domain.diagnostics.FeatureTruthStatus
import com.example.domain.diagnostics.PreflightEngine
import com.example.domain.pipeline.PipelineRunner
import com.example.domain.pipeline.PipelineSteps
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Phase8PipelineAndAnalyticsTest {

    @Test
    fun `pipeline creates all 12 ordered steps starting PENDING`() {
        val steps = PipelineRunner.defaultStepsForJob(jobId = 42L, channelId = 7L)
        assertEquals(12, steps.size)
        assertEquals(PipelineSteps.IDEA, steps.first().step)
        assertEquals(PipelineSteps.LIVE, steps.last().step)
        assertEquals((1..12).toList(), steps.map { it.stepOrder })
        assertTrue(steps.all { it.jobId == 42L && it.channelId == 7L && it.status == PipelineStepEntity.STATUS_PENDING })
    }

    @Test
    fun `status normalization maps all queue states accurately`() {
        assertEquals("PLANNED", PreflightEngine.normalizeStatus("Queued"))
        assertEquals("RENDERING", PreflightEngine.normalizeStatus("Producing"))
        assertEquals("UPLOADING", PreflightEngine.normalizeStatus("Publishing"))
        assertEquals("LIVE", PreflightEngine.normalizeStatus("Unlisted"))
        assertEquals("FAILED", PreflightEngine.normalizeStatus("Error"))
    }

    @Test
    fun `upload file guard rejects missing or empty mp4 files`() {
        val missingFile = File("nonexistent_test_file_8c.mp4")
        assertNotNull(UploadManager.validateFileForUpload(missingFile))

        val emptyTmp = kotlin.io.path.createTempFile("empty_vid", ".mp4").toFile()
        try {
            assertNotNull(UploadManager.validateFileForUpload(emptyTmp))
            emptyTmp.writeBytes(byteArrayOf(1, 2, 3, 4))
            assertNull(UploadManager.validateFileForUpload(emptyTmp))
        } finally {
            emptyTmp.delete()
        }
    }

    @Test
    fun `iso8601 duration and youtube analytics JSON parsing works correctly`() {
        assertEquals(45, YouTubeAnalyticsParser.parseIso8601DurationSeconds("PT45S"))
        assertEquals(125, YouTubeAnalyticsParser.parseIso8601DurationSeconds("PT2M5S"))
        assertEquals(3661, YouTubeAnalyticsParser.parseIso8601DurationSeconds("PT1H1M1S"))

        val chJson = """
            {
              "items": [{
                "id": "UC_TEST_123",
                "snippet": { "title": "Toon Pilot PK" },
                "statistics": { "subscriberCount": "1540", "viewCount": "98000", "videoCount": "24" },
                "contentDetails": { "relatedPlaylists": { "uploads": "UU_TEST_123" } }
              }]
            }
        """.trimIndent()
        val parsedCh = YouTubeAnalyticsParser.parsePublicChannelJson(chJson)
        assertNotNull(parsedCh)
        assertEquals("UC_TEST_123", parsedCh?.channelId)
        assertEquals(1540L, parsedCh?.subscriberCount)
        assertEquals("UU_TEST_123", parsedCh?.uploadsPlaylistId)

        val vidsJson = """
            {
              "items": [
                {
                  "id": "vid1",
                  "snippet": { "title": "Short Story", "publishedAt": "2026-12-01T10:00:00Z" },
                  "statistics": { "viewCount": "5000", "likeCount": "300", "commentCount": "25" },
                  "contentDetails": { "duration": "PT42S" }
                },
                {
                  "id": "vid2",
                  "snippet": { "title": "Long Moral Cartoon", "publishedAt": "2026-12-02T10:00:00Z" },
                  "statistics": { "viewCount": "12000", "likeCount": "800", "commentCount": "40" },
                  "contentDetails": { "duration": "PT8M15S" }
                }
              ]
            }
        """.trimIndent()
        val videos = YouTubeAnalyticsParser.parseVideosStatsJson(1L, vidsJson)
        assertEquals(2, videos.size)
        assertTrue(videos[0].isShort)
        assertFalse(videos[1].isShort)
        assertEquals(42, videos[0].durationSeconds)
        assertEquals(495, videos[1].durationSeconds)

        val reportJson = """
            {
              "columnHeaders": [{"name":"day"},{"name":"views"},{"name":"estimatedMinutesWatched"}],
              "rows": [["2026-12-01", 320, 410.5], ["2026-12-02", 580, 720.0]]
            }
        """.trimIndent()
        val table = YouTubeAnalyticsParser.parseAnalyticsReportJson(reportJson)
        assertEquals(listOf("day", "views", "estimatedMinutesWatched"), table.columnNames)
        assertEquals(2, table.rows.size)
        assertEquals("320", table.rows[0][1])
    }

    @Test
    fun `ypp projection and secret-free analytics export work properly`() {
        val ch = ChannelEntity(id = 1L, name = "Urdu Toons", youtubeChannelId = "UC123", niche = "Moral", accessToken = "ya29.SECRET_TOKEN")
        val snaps = listOf(
            ChannelSnapshotEntity(channelId = 1L, dateIso = "2026-12-01", subscribers = 500, totalViews = 10000, watchHoursEstimate = 1000.0),
            ChannelSnapshotEntity(channelId = 1L, dateIso = "2026-12-02", subscribers = 520, totalViews = 12000, watchHoursEstimate = 1100.0)
        )
        val vids = listOf(
            VideoStatEntity(channelId = 1L, videoId = "v1", title = "Story 1", isShort = true, durationSeconds = 30, views = 4000)
        )
        val ypp = YouTubeAnalyticsParser.computeYppProjection(snaps, vids)
        assertEquals(520L, ypp.subscribers)
        assertFalse(ypp.isPartnerEligibleLong)
        assertTrue(ypp.etaUrdu.contains("دن"))

        val csv = YouTubeAnalyticsParser.exportChannelAnalyticsCsv(ch, snaps, vids)
        assertTrue(csv.contains("Urdu Toons"))
        assertFalse(csv.contains("SECRET_TOKEN"))

        val json = YouTubeAnalyticsParser.exportChannelAnalyticsJson(ch, snaps, vids, emptyList())
        assertTrue(json.contains("UC123"))
        assertFalse(json.contains("SECRET_TOKEN"))
    }

    @Test
    fun `comment parser classifies spam and normal comments accurately`() {
        val json = """
            {
              "items": [
                {
                  "id": "th1",
                  "snippet": {
                    "videoId": "vid1",
                    "totalReplyCount": 0,
                    "topLevelComment": {
                      "id": "c1",
                      "snippet": { "authorDisplayName": "Ali", "textOriginal": "Bohat pyari kahani thi!", "likeCount": 5 }
                    }
                  }
                },
                {
                  "id": "th2",
                  "snippet": {
                    "videoId": "vid1",
                    "totalReplyCount": 0,
                    "topLevelComment": {
                      "id": "c2",
                      "snippet": { "authorDisplayName": "Spammer", "textOriginal": "Check free money https://bad.example", "likeCount": 0 }
                    }
                  }
                }
              ]
            }
        """.trimIndent()
        val parsed = CommunityAgent().parseCommentThreadsJson(json)
        assertEquals(2, parsed.size)
        assertFalse(parsed[0].isSpam)
        assertTrue(parsed[1].isSpam)
    }

    @Test
    fun `truth audit has zero stubs remaining and secrets are redacted`() {
        val features = FeatureTruthAudit.getAllFeatures()
        assertTrue(features.none { it.status == FeatureTruthStatus.STUB })

        val redacted = SecurePrefs.redactRegexSecrets("Bearer ya29.abcdef1234567890 key=AIzaSyDummyKey1234567890123")
        assertFalse(redacted.contains("ya29.abcdef1234567890"))
        assertFalse(redacted.contains("AIzaSyDummyKey1234567890123"))
    }
}
