package com.example

import com.example.data.analytics.YouTubeAnalyticsParser
import com.example.data.local.ChannelEntity
import com.example.data.local.ChannelSnapshotEntity
import com.example.data.local.PipelineStepEntity
import com.example.data.local.QueueEntity
import com.example.data.local.StoryBankEntity
import com.example.data.local.VideoStatEntity
import com.example.data.network.QuotaManager
import com.example.data.network.QuotaStore
import com.example.data.repository.VarietyEngine
import com.example.data.scheduler.CommunityAgent
import com.example.data.scheduler.UploadManager
import com.example.data.secure.SecurePrefs
import com.example.domain.diagnostics.FeatureTruthAudit
import com.example.domain.diagnostics.FeatureTruthStatus
import com.example.domain.diagnostics.PreflightEngine
import com.example.domain.pipeline.HealerService
import com.example.domain.pipeline.PipelineRunner
import com.example.domain.pipeline.PipelineSteps
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Phase8PipelineAndAnalyticsTest {

    private class FakeQuotaStore : QuotaStore {
        private val strings = mutableMapOf<String, String>()
        private val ints = mutableMapOf<String, Int>()
        private val longs = mutableMapOf<String, Long>()

        override fun getString(key: String, default: String): String = strings[key] ?: default
        override fun getInt(key: String, default: Int): Int = ints[key] ?: default
        override fun getLong(key: String, default: Long): Long = longs[key] ?: default
        override fun saveQuotaState(date: String, usedUnits: Int, updatedAt: Long) {
            strings["quota_date"] = date
            ints["used_units"] = usedUnits
            longs["quota_updated_at"] = updatedAt
        }
    }

    @Test
    fun `variety engine scores duplicate topics high and distinct topics low`() {
        val engine = VarietyEngine()
        val past = listOf(
            StoryBankEntity(
                id = 1L,
                channelId = 1L,
                topic = "Clever fox and crow forest adventure",
                plot = "Fox tricks crow for cheese in the forest",
                hook = "Watch what happens when the crow sings!"
            )
        )

        assertEquals(0.0, engine.calculateSimilarity("Clever fox adventure", emptyList()), 0.0001)

        val duplicateScore = engine.calculateSimilarity("Clever fox and crow forest story", past)
        val distinctScore = engine.calculateSimilarity("Space rocket moon landing astronauts", past)

        assertTrue("Expected duplicate similarity > 0.3, was $duplicateScore", duplicateScore > 0.3)
        assertEquals(0.0, distinctScore, 0.0001)
    }

    @Test
    fun `quota manager tracks daily units limit and resets on date rollover using fake store`() {
        var currentDay = "2026-12-03"
        var currentTime = 1_000_000L
        val manager = QuotaManager(
            store = FakeQuotaStore(),
            todayProvider = { currentDay },
            nowMillisProvider = { currentTime }
        )

        assertEquals(0, manager.getUsedUnits())
        assertTrue(manager.hasQuota(1600))

        manager.consumeUnits(1600)
        assertEquals(1600, manager.getUsedUnits())
        assertEquals(1_000_000L, manager.getLastUpdatedAt())

        manager.consumeUnits(8000)
        assertEquals(9600, manager.getUsedUnits())
        assertTrue(manager.hasQuota(400))
        assertFalse(manager.hasQuota(401))

        // Next day rollover resets quota and timestamp
        currentDay = "2026-12-04"
        assertEquals(0, manager.getUsedUnits())
        assertEquals(0L, manager.getLastUpdatedAt())
        assertTrue(manager.hasQuota(1600))
    }

    @Test
    fun `healer service recovers stalled jobs and verifies post-upload statuses`() = runTest {
        val now = 10_000_000L
        val stalledUpdatedAt = now - HealerService.STALLED_THRESHOLD_MS - 60_000L
        val recentUpdatedAt = now - 5 * 60_000L

        val jobs = mutableListOf(
            QueueEntity(id = 1L, channelId = 1L, videoType = "Short", title = "Stalled Render", script = "s1", status = "RENDERING", updatedAt = stalledUpdatedAt),
            QueueEntity(id = 2L, channelId = 1L, videoType = "Short", title = "Active Render", script = "s2", status = "RENDERING", updatedAt = recentUpdatedAt),
            QueueEntity(id = 3L, channelId = 1L, videoType = "Short", title = "Public Kept Private", script = "s3", status = "LIVE", videoId = "vid_priv", requestedPrivacy = "public"),
            QueueEntity(id = 4L, channelId = 1L, videoType = "Short", title = "Rejected Video", script = "s4", status = "LIVE", videoId = "vid_rej", requestedPrivacy = "unlisted")
        )
        val steps = mutableListOf(
            PipelineStepEntity(id = 10L, jobId = 1L, channelId = 1L, step = PipelineSteps.RENDER, stepOrder = 8, status = PipelineStepEntity.STATUS_RUNNING, startedAt = stalledUpdatedAt)
        )

        val summary = HealerService.runVerificationAndHealing(
            jobs = jobs.toList(),
            nowMillis = now,
            ytKey = "test-yt-key",
            getStepsForJob = { jobId -> steps.filter { it.jobId == jobId } },
            updateStep = { updated ->
                val idx = steps.indexOfFirst { it.id == updated.id }
                if (idx >= 0) steps[idx] = updated
            },
            updateQueue = { updated ->
                val idx = jobs.indexOfFirst { it.id == updated.id }
                if (idx >= 0) jobs[idx] = updated
            },
            getOAuthTokenForChannel = { "" },
            pollStatus = { videoId, _, _ ->
                when (videoId) {
                    "vid_priv" -> UploadManager.ProcessingStatusResult(true, uploadStatus = "processed", privacyStatus = "private")
                    "vid_rej" -> UploadManager.ProcessingStatusResult(true, uploadStatus = "rejected", privacyStatus = "private", rejectionReason = "duplicate")
                    else -> UploadManager.ProcessingStatusResult(false)
                }
            }
        )

        assertEquals(1, summary.recoveredStalledCount)
        assertEquals(2, summary.verifiedLiveCount)
        assertEquals(1, summary.privateAuditWarnings)
        assertEquals("FAILED", jobs[0].status)
        assertEquals(PipelineStepEntity.STATUS_FAILED, steps[0].status)
        assertEquals("RENDERING", jobs[1].status)
        assertEquals("private", jobs[2].privacyStatus)
        assertEquals("FAILED", jobs[3].status)
        assertTrue(jobs[3].errorMessage.contains("duplicate"))
    }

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
    fun `scheduler status normalization and upload file guard work accurately`() {
        assertEquals("PLANNED", PreflightEngine.normalizeStatus("Queued"))
        assertEquals("RENDERING", PreflightEngine.normalizeStatus("Producing"))
        assertEquals("UPLOADING", PreflightEngine.normalizeStatus("Publishing"))
        assertEquals("LIVE", PreflightEngine.normalizeStatus("Unlisted"))
        assertEquals("FAILED", PreflightEngine.normalizeStatus("Error"))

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
