package com.example

import com.example.data.local.PipelineStepEntity
import com.example.data.local.QueueEntity
import com.example.data.network.QuotaManager
import com.example.data.network.QuotaStore
import com.example.data.scheduler.UploadManager
import com.example.data.secure.SecurePrefs
import com.example.domain.auth.ChannelAuthManager
import com.example.domain.auth.TokenHealthState
import com.example.domain.pipeline.PipelineRunner
import com.example.domain.pipeline.PipelineSteps
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

class PartATests {

    private lateinit var mockWebServer: MockWebServer
    private lateinit var fakeQuotaStore: FakeQuotaStore
    private lateinit var quotaManager: QuotaManager
    private lateinit var testVideoFile: File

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

    @Before
    fun setUp() {
        mockWebServer = MockWebServer()
        mockWebServer.start()

        fakeQuotaStore = FakeQuotaStore()
        quotaManager = QuotaManager(fakeQuotaStore)

        // Create a temporary 2KB dummy MP4 file for upload testing
        testVideoFile = kotlin.io.path.createTempFile("part_a_test", ".mp4").toFile()
        testVideoFile.writeBytes(ByteArray(2048) { (it % 128).toByte() })
    }

    @After
    fun tearDown() {
        mockWebServer.shutdown()
        if (testVideoFile.exists()) {
            testVideoFile.delete()
        }
    }

    @Test
    fun `1_required oauth scopes strictly contain only upload and readonly`() {
        val scopes = ChannelAuthManager.REQUIRED_SCOPE_STRINGS
        assertEquals(2, scopes.size)
        assertTrue("youtube.upload must be present", scopes.contains(ChannelAuthManager.SCOPE_YOUTUBE_UPLOAD))
        assertTrue("youtube.readonly must be present", scopes.contains(ChannelAuthManager.SCOPE_YOUTUBE_READONLY))
        assertFalse("Manual token copy scope should not exist", scopes.contains("offline_access"))
    }

    @Test
    fun `2_token health states have correct urdu labels`() {
        assertEquals("فعال (Active)", TokenHealthState.ACTIVE.labelUrdu)
        assertEquals("دوبارہ لاگ اِن درکار ہے (Re-login Required)", TokenHealthState.NEEDS_RELOGIN.labelUrdu)
        assertEquals("میعاد ختم (Expired)", TokenHealthState.EXPIRED.labelUrdu)
        assertEquals("لاگ اِن نہیں ہوا (Not Connected)", TokenHealthState.UNCONFIGURED.labelUrdu)
    }

    @Test
    fun `3_secrets and tokens are never leaked into logs or strings`() {
        val rawLog = "Upload error for token ya29.a0AfH6SMCx1234567890abcdef and key AIzaSyABC123456789012345678901234567890 with header Bearer ya29.secretBearerToken987654"
        val redacted = SecurePrefs.redactRegexSecrets(rawLog)

        assertFalse("Raw ya29 token must not be in redacted text", redacted.contains("ya29.a0AfH6SMCx1234567890abcdef"))
        assertFalse("Raw AIza key must not be in redacted text", redacted.contains("AIzaSyABC123456789012345678901234567890"))
        assertFalse("Raw Bearer token must not be in redacted text", redacted.contains("ya29.secretBearerToken987654"))
        assertTrue("Redaction tag must be present", redacted.contains("••••REDACTED"))
    }

    @Test
    fun `4_upload manager strictly forbids API key in upload URL`() {
        val forbiddenUrl = "${mockWebServer.url("/upload")}?key=AIzaSyTestForbiddenKey"
        val manager = UploadManager(
            quotaManager = quotaManager,
            uploadBaseUrl = forbiddenUrl
        )

        var thrown = false
        try {
            runBlocking {
                manager.uploadVideoFile(
                    file = testVideoFile,
                    title = "Test Video",
                    description = "Test Desc",
                    tags = listOf("tag1"),
                    oauthAccessToken = "mock_token"
                )
            }
        } catch (e: IllegalArgumentException) {
            thrown = true
            assertTrue(e.message?.contains("YouTube API Key must never be used for video upload") == true)
        }
        assertTrue("UploadManager must throw IllegalArgumentException when API key is in upload URL", thrown)
    }

    @Test
    fun `5_insufficient quota blocks upload before sending HTTP requests`() = runBlocking {
        // Consume 9000 units so only 1000 units remain (< 1600 needed)
        quotaManager.consumeUnits(9000)

        val manager = UploadManager(
            quotaManager = quotaManager,
            uploadBaseUrl = mockWebServer.url("/upload").toString()
        )

        val result = manager.uploadVideoFile(
            file = testVideoFile,
            title = "Blocked Video",
            description = "Desc",
            tags = emptyList(),
            oauthAccessToken = "valid_oauth_token"
        )

        assertFalse("Upload must fail when quota is insufficient", result.success)
        assertTrue("Error message must mention quota", result.message.contains("کوٹہ ناکافی ہے"))
        assertEquals("No network requests should be made", 0, mockWebServer.requestCount)
    }

    @Test
    fun `6_successful resumable upload deducts 1600 units and extracts videoId`() = runBlocking {
        val sessionPath = "/resumable-session-12345"
        val sessionUrl = mockWebServer.url(sessionPath).toString()

        // Response 1: Resumable Init -> 200 OK with Location header
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Location", sessionUrl)
        )

        // Response 2: Chunk PUT -> 200 OK with YouTube Video JSON
        val successJson = """
            {
              "id": "yt_video_success_777",
              "status": {
                "uploadStatus": "uploaded",
                "privacyStatus": "unlisted"
              }
            }
        """.trimIndent()
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(successJson)
        )

        val client = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()

        val manager = UploadManager(
            quotaManager = quotaManager,
            client = client,
            uploadBaseUrl = mockWebServer.url("/upload").toString()
        )

        var progressReported = false
        val result = manager.uploadVideoFile(
            file = testVideoFile,
            title = "Moral Urdu Cartoon #1",
            description = "Story of honesty",
            tags = listOf("Urdu", "Cartoon"),
            oauthAccessToken = "mock_access_token_abc",
            privacyStatus = "unlisted",
            onProgress = { sent, total ->
                if (sent > 0 && total > 0) progressReported = true
            }
        )

        assertTrue("Upload should succeed but got: ${result.message}", result.success)
        assertEquals("yt_video_success_777", result.videoId)
        assertEquals("unlisted", result.privacyStatus)
        assertFalse("Should not be locked to private: ${result.warningUrdu}", result.isLockedPrivate)
        assertTrue("Progress callback should be invoked", progressReported)

        // Verify exactly 1600 units deducted
        assertEquals("1600 quota units must be consumed", 1600, quotaManager.getUsedUnits())

        // Verify Init Request headers
        val initRequest = mockWebServer.takeRequest()
        assertEquals("Bearer mock_access_token_abc", initRequest.getHeader("Authorization"))
        assertEquals("video/mp4", initRequest.getHeader("X-Upload-Content-Type"))
        assertEquals(testVideoFile.length().toString(), initRequest.getHeader("X-Upload-Content-Length"))

        // Verify PUT Request headers
        val putRequest = mockWebServer.takeRequest()
        assertEquals(sessionPath, putRequest.path)
        assertEquals("bytes 0-${testVideoFile.length() - 1}/${testVideoFile.length()}", putRequest.getHeader("Content-Range"))
    }

    @Test
    fun `7_compliance private lock detection sets isLockedPrivate and returns red warning`() = runBlocking {
        val sessionPath = "/resumable-session-audit-lock"
        val sessionUrl = mockWebServer.url(sessionPath).toString()

        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Location", sessionUrl)
        )

        // YouTube returns "private" even though user requested "unlisted"
        val lockedJson = """
            {
              "id": "yt_locked_video_999",
              "status": {
                "uploadStatus": "uploaded",
                "privacyStatus": "private"
              }
            }
        """.trimIndent()
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(lockedJson)
        )

        val manager = UploadManager(
            quotaManager = quotaManager,
            uploadBaseUrl = mockWebServer.url("/upload").toString()
        )

        val result = manager.uploadVideoFile(
            file = testVideoFile,
            title = "Unlisted cartoon that YouTube locks to private",
            description = "Desc",
            tags = emptyList(),
            oauthAccessToken = "mock_oauth_token",
            privacyStatus = "unlisted"
        )

        // User requested unlisted, but YouTube locked to private: MUST NOT REPORT SUCCESS
        assertFalse("Must NOT report success when locked to private by YouTube compliance audit", result.success)
        assertTrue("isLockedPrivate must be true", result.isLockedPrivate)
        assertEquals("yt_locked_video_999", result.videoId)
        assertTrue(
            "Warning message must warn about YouTube audit lock",
            result.message.contains("Private پر لاک") || result.warningUrdu.contains("Private پر لاک")
        )
    }

    @Test
    fun `8_resumable upload recovers from 308 Resume Incomplete`() = runBlocking {
        val sessionPath = "/resumable-session-308"
        val sessionUrl = mockWebServer.url(sessionPath).toString()

        // Step 1: Init request
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Location", sessionUrl)
        )

        // Step 2: First PUT chunk receives 308 with Range header
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(308)
                .setHeader("Range", "bytes=0-1023")
        )

        // Step 3: Second PUT chunk finishes remaining bytes and returns 200
        val successJson = """
            {
              "id": "yt_video_resumed_444",
              "status": {
                "uploadStatus": "uploaded",
                "privacyStatus": "unlisted"
              }
            }
        """.trimIndent()
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(successJson)
        )

        val manager = UploadManager(
            quotaManager = quotaManager,
            uploadBaseUrl = mockWebServer.url("/upload").toString()
        )

        val result = manager.uploadVideoFile(
            file = testVideoFile,
            title = "Resumed Upload Video",
            description = "Desc",
            tags = emptyList(),
            oauthAccessToken = "mock_token"
        )

        assertTrue("Upload should succeed after 308 resume", result.success)
        assertEquals("yt_video_resumed_444", result.videoId)
        assertEquals(3, mockWebServer.requestCount)
    }

    @Test
    fun `9_approval queue status transitions and fallback mode`() {
        val initialJob = QueueEntity(
            id = 101L,
            channelId = 1L,
            videoType = "Short",
            title = "Test Cartoon Approval",
            script = "Script content",
            status = "PENDING_APPROVAL",
            outputFilePath = testVideoFile.absolutePath
        )

        // Approve transition
        val approvedJob = initialJob.copy(
            status = "APPROVED",
            errorMessage = "منظور شدہ — اپلوڈ کے لیے تیار ہے۔",
            updatedAt = System.currentTimeMillis()
        )
        assertEquals("APPROVED", approvedJob.status)
        assertTrue(approvedJob.errorMessage.contains("منظور شدہ"))

        // Reject transition
        val rejectedJob = initialJob.copy(
            status = "REJECTED",
            rejectionReason = "کیفیت معیار پر نہیں ہے",
            errorMessage = "مسترد: کیفیت معیار پر نہیں ہے",
            updatedAt = System.currentTimeMillis()
        )
        assertEquals("REJECTED", rejectedJob.status)
        assertEquals("کیفیت معیار پر نہیں ہے", rejectedJob.rejectionReason)

        // Fallback posted transition
        val fallbackJob = initialJob.copy(
            status = "FALLBACK_POSTED",
            errorMessage = "فال بیک موڈ: YouTube Studio کے ذریعے پوسٹ کیا گیا",
            updatedAt = System.currentTimeMillis()
        )
        assertEquals("FALLBACK_POSTED", fallbackJob.status)
        assertTrue(fallbackJob.errorMessage.contains("فال بیک موڈ"))
    }

    @Test
    fun `10_pipeline runner 12 steps order and structure`() {
        val steps = PipelineRunner.defaultStepsForJob(jobId = 55L, channelId = 2L)
        assertEquals(12, steps.size)
        assertEquals(PipelineSteps.IDEA, steps[0].step)
        assertEquals(PipelineSteps.SCRIPT, steps[1].step)
        assertEquals(PipelineSteps.PROOFREAD, steps[2].step)
        assertEquals(PipelineSteps.COMPLIANCE, steps[3].step)
        assertEquals(PipelineSteps.VOICE, steps[4].step)
        assertEquals(PipelineSteps.IMAGES, steps[5].step)
        assertEquals(PipelineSteps.ANIMATION, steps[6].step)
        assertEquals(PipelineSteps.RENDER, steps[7].step)
        assertEquals(PipelineSteps.FILE_CHECK, steps[8].step)
        assertEquals(PipelineSteps.UPLOAD, steps[9].step)
        assertEquals(PipelineSteps.PROCESSING, steps[10].step)
        assertEquals(PipelineSteps.LIVE, steps[11].step)

        assertTrue(steps.all { it.status == PipelineStepEntity.STATUS_PENDING })
    }
}
