package com.example

import com.example.data.local.AppDatabase
import com.example.data.local.AuditLogEntity
import com.example.data.local.ChannelEntity
import com.example.data.local.ClipEntity
import com.example.data.local.ClipJobEntity
import com.example.data.local.QueueEntity
import com.example.data.scheduler.UploadManager
import com.example.data.secure.SecurePrefs
import com.example.domain.clips.ClipEngineOrchestrator
import com.example.domain.clips.ClipPersistence
import com.example.domain.clips.CreateClipJobOutcome
import com.example.domain.clips.SupoClipConfig
import com.example.domain.clips.SupoClipRestClient
import com.example.domain.clips.SupoClipResult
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

class PartCTests {

    private lateinit var server: MockWebServer
    private lateinit var tempDir: File
    private lateinit var sourceMp4: File
    private lateinit var restClient: SupoClipRestClient

    private class FakeClipPersistence : ClipPersistence {
        val jobs = linkedMapOf<Long, ClipJobEntity>()
        val clips = linkedMapOf<Long, ClipEntity>()
        val queue = linkedMapOf<Long, QueueEntity>()
        val audits = mutableListOf<AuditLogEntity>()
        private var nextJobId = 1L
        private var nextClipId = 1L
        private var nextQueueId = 1L

        override suspend fun getResumableClipJobs(): List<ClipJobEntity> {
            return jobs.values.filter {
                it.state in setOf(
                    ClipJobEntity.STATE_QUEUED,
                    ClipJobEntity.STATE_UPLOADING_SOURCE,
                    ClipJobEntity.STATE_TASK_CREATED,
                    ClipJobEntity.STATE_PROCESSING
                )
            }
        }

        override suspend fun getClipJobById(id: Long): ClipJobEntity? = jobs[id]

        override suspend fun insertClipJob(job: ClipJobEntity): Long {
            val id = if (job.id > 0L) job.id else nextJobId++
            jobs[id] = job.copy(id = id)
            return id
        }

        override suspend fun updateClipJob(job: ClipJobEntity) {
            jobs[job.id] = job
        }

        override suspend fun getClipsForJob(clipJobId: Long): List<ClipEntity> {
            return clips.values.filter { it.clipJobId == clipJobId }
        }

        override suspend fun getClipByRemoteId(remoteTaskId: String, remoteClipId: String): ClipEntity? {
            return clips.values.firstOrNull { it.remoteTaskId == remoteTaskId && it.remoteClipId == remoteClipId }
        }

        override suspend fun getClipById(id: Long): ClipEntity? = clips[id]

        override suspend fun insertClip(clip: ClipEntity): Long {
            val id = if (clip.id > 0L) clip.id else nextClipId++
            clips[id] = clip.copy(id = id)
            return id
        }

        override suspend fun updateClip(clip: ClipEntity) {
            clips[clip.id] = clip
        }

        override suspend fun getClipsPendingPublish(): List<ClipEntity> {
            return clips.values.filter {
                it.publishState == ClipEntity.PUBLISH_APPROVED ||
                    it.publishState == ClipEntity.PUBLISH_FAILED_RETRY_QUEUED
            }
        }

        override suspend fun insertApprovalQueueJob(queueJob: QueueEntity): Long {
            val id = if (queueJob.id > 0L) queueJob.id else nextQueueId++
            queue[id] = queueJob.copy(id = id)
            return id
        }

        override suspend fun getApprovalQueueJobById(queueId: Long): QueueEntity? = queue[queueId]

        override suspend fun updateApprovalQueueJob(queueJob: QueueEntity) {
            queue[queueJob.id] = queueJob
        }

        override suspend fun getChannelById(channelId: Long): ChannelEntity? = null

        override suspend fun appendAudit(entry: AuditLogEntity) {
            audits.add(entry)
        }
    }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        tempDir = kotlin.io.path.createTempDirectory("part_c_test").toFile()
        sourceMp4 = File(tempDir, "toon_pilot_long.mp4").apply {
            writeBytes(ByteArray(2048) { (it % 97).toByte() })
        }
        restClient = SupoClipRestClient(
            client = OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .build()
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
        tempDir.deleteRecursively()
    }

    @Test
    fun `1_missing server url or api key returns BLOCKED state with zero network calls`() = runBlocking {
        val emptyUrl = SupoClipConfig(serverUrl = "", apiKey = "sk_test_1234567890abcdef")
        val emptyKey = SupoClipConfig(serverUrl = server.url("/").toString(), apiKey = "")

        val res1 = restClient.checkConnection(emptyUrl)
        val res2 = restClient.createClipTask(emptyKey, "uploads/video.mp4")

        assertTrue("Missing URL must return Blocked", res1 is SupoClipResult.Blocked)
        assertTrue((res1 as SupoClipResult.Blocked).reasonUrdu.contains("BLOCKED"))
        assertTrue("Missing API key must return Blocked", res2 is SupoClipResult.Blocked)
        assertEquals("Zero network requests should be fired when blocked", 0, server.requestCount)
    }

    @Test
    fun `2_rights confirmation checkbox is strictly enforced before queuing clip job`() = runBlocking {
        val persistence = FakeClipPersistence()
        val orchestrator = ClipEngineOrchestrator(persistence, restClient, File(tempDir, "clips"))
        val validConfig = SupoClipConfig(server.url("/").toString().trimEnd('/'), "sk_test_1234567890abcdef")

        val outcome = orchestrator.enqueueOwnedClipJob(
            channelId = 1L,
            sourceTitle = "Chacha Mian Story",
            sourceFilePath = sourceMp4.absolutePath,
            rightsConfirmed = false,
            config = validConfig
        )

        assertTrue("Unchecked rights checkbox must return Blocked", outcome is CreateClipJobOutcome.Blocked)
        assertTrue(persistence.jobs.isEmpty())
        assertEquals("BLOCKED", persistence.audits.lastOrNull()?.policyDecision)
    }

    @Test
    fun `3_rest client creates task polls sse progress lists virality clips and downloads mp4`() = runBlocking {
        val baseUrl = server.url("").toString().trimEnd('/')
        val config = SupoClipConfig(baseUrl, "sk_live_secret_key_0011223344")

        // 1. POST /upload
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"url":"https://storage.local/uploads/toon_pilot_long.mp4","filename":"toon_pilot_long.mp4"}""")
        )
        // 2. POST /tasks/
        server.enqueue(
            MockResponse().setResponseCode(201)
                .setBody("""{"task_id":"task-uuid-9001","status":"queued"}""")
        )
        // 3. GET /tasks/task-uuid-9001/progress (SSE stream format)
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("data: {\"status\":\"processing\",\"progress\":0.45,\"stage\":\"transcribing\"}\n\ndata: {\"status\":\"processing\",\"progress\":0.82,\"stage\":\"rendering\"}\n\n")
        )
        // 4. GET /tasks/task-uuid-9001/clips
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody(
                    """
                    {
                      "clips": [
                        {
                          "id": "clip-1",
                          "title": "چچا میاں کا مزاحیہ جواب",
                          "virality_score": 91,
                          "virality_reason": "Strong opening punchline and high retention curve",
                          "duration": 29.4,
                          "download_url": "/clips/clip-1/file.mp4"
                        }
                      ]
                    }
                    """.trimIndent()
                )
        )
        // 5. Download clip file
        val clipBytes = ByteArray(1024) { 0x42 }
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(okio.Buffer().write(clipBytes))
        )

        val up = restClient.uploadSourceVideo(config, sourceMp4)
        assertTrue("Upload should succeed: $up", up is SupoClipResult.Success)
        val uploadRef = (up as SupoClipResult.Success).data.sourceRef

        val create = restClient.createClipTask(config, uploadRef, clipLength = "short", instructions = "Urdu hook")
        assertTrue(create is SupoClipResult.Success)
        val taskId = (create as SupoClipResult.Success).data
        assertEquals("task-uuid-9001", taskId)

        val prog = restClient.getTaskProgress(config, taskId)
        assertTrue(prog is SupoClipResult.Success)
        assertEquals(82, (prog as SupoClipResult.Success).data.progressPercent)
        assertEquals("rendering", prog.data.stage)

        val clipsRes = restClient.listTaskClips(config, taskId)
        assertTrue(clipsRes is SupoClipResult.Success)
        val clipList = (clipsRes as SupoClipResult.Success).data
        assertEquals(1, clipList.size)
        assertEquals(91, clipList[0].viralityScore)
        assertTrue(clipList[0].viralityReason.contains("Strong opening punchline"))

        val dlDest = File(tempDir, "downloaded_clip_1.mp4")
        val dl = restClient.downloadClipFile(config, clipList[0].downloadUrl, dlDest)
        assertTrue("Clip download must succeed", dl is SupoClipResult.Success)
        assertEquals(1024L, dlDest.length())

        // Verify auth header sent on SupoClip API calls
        val uploadReq = server.takeRequest()
        assertEquals("/upload", uploadReq.path)
        assertEquals("Bearer sk_live_secret_key_0011223344", uploadReq.getHeader("Authorization"))
        val createReq = server.takeRequest()
        assertEquals("/tasks/", createReq.path)
    }

    @Test
    fun `4_worker resumes interrupted checkpoint from UPLOADED and auto retries failed publish`() = runBlocking {
        val baseUrl = server.url("").toString().trimEnd('/')
        val config = SupoClipConfig(baseUrl, "sk_worker_key_9988776655")
        val persistence = FakeClipPersistence()
        val clipsDir = File(tempDir, "clips_worker")
        val orchestrator = ClipEngineOrchestrator(persistence, restClient, clipsDir)

        // Simulate app restart after source video ALREADY finished uploading (checkpoint = UPLOADED)
        val resumedJobId = persistence.insertClipJob(
            ClipJobEntity(
                channelId = 2L,
                sourceTitle = "Resumed Story",
                sourceFilePath = sourceMp4.absolutePath,
                rightsConfirmed = true,
                rightsConfirmedAt = 1000L,
                remoteUploadRef = "https://storage.local/already_uploaded.mp4",
                state = ClipJobEntity.STATE_UPLOADING_SOURCE,
                checkpointStep = ClipJobEntity.CHECKPOINT_UPLOADED
            )
        )

        // Server expectations: NO /upload call! Only POST /tasks/, GET /tasks/{id}, GET /tasks/{id}/clips, GET clip MP4
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"task_id":"task-resumed-77"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":"task-resumed-77","status":"completed","progress":100}"""))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"clips":[{"id":"c-77","title":"Short #77","virality_score":86,"virality_reason":"Funny ending","duration":22.0,"download_url":"/dl/c77.mp4"}]}"""
            )
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("MP4_DATA_CONTENT_77"))

        // Also seed a previously approved clip whose YouTube upload failed earlier (FAILED_RETRY_QUEUED)
        val retryLocalMp4 = File(tempDir, "retry_clip.mp4").apply { writeText("VALID_CLIP_BYTES") }
        val failedClipId = persistence.insertClip(
            ClipEntity(
                channelId = 2L,
                clipJobId = 99L,
                remoteTaskId = "old-task",
                remoteClipId = "old-clip",
                title = "Auto Retry Short",
                viralityScore = 88,
                viralityReason = "Great hook",
                localFilePath = retryLocalMp4.absolutePath,
                downloadState = ClipEntity.DOWNLOAD_DOWNLOADED,
                publishState = ClipEntity.PUBLISH_FAILED_RETRY_QUEUED,
                publishRetryCount = 1
            )
        )

        val summary = orchestrator.runWorkerSweep(config, globalKillSwitch = false) { _, _, _ ->
            UploadManager.UploadResult(
                success = true,
                videoId = "yt_retried_ok_555",
                message = "OK",
                uploadStatus = "uploaded",
                privacyStatus = "public"
            )
        }

        assertEquals(1, summary.processedJobs)
        assertEquals(1, summary.completedJobs)
        assertEquals(1, summary.retriedPublishes)
        assertEquals(1, summary.successfulPublishes)

        val updatedJob = persistence.getClipJobById(resumedJobId)!!
        assertEquals(ClipJobEntity.STATE_CLIPS_READY, updatedJob.state)
        assertEquals(ClipJobEntity.CHECKPOINT_COMPLETED, updatedJob.checkpointStep)
        assertEquals("task-resumed-77", updatedJob.remoteTaskId)

        // Confirm first request was POST /tasks/ (did NOT re-upload source file)
        val firstReq = server.takeRequest()
        assertEquals("/tasks/", firstReq.path)

        val retriedClip = persistence.getClipById(failedClipId)!!
        assertEquals(ClipEntity.PUBLISH_LIVE, retriedClip.publishState)
        assertEquals("yt_retried_ok_555", retriedClip.youtubeVideoId)
    }

    @Test
    fun `5_supoclip api key never leaks into errors or logs and migration 9 to 10 exists`() = runBlocking {
        val baseUrl = server.url("").toString().trimEnd('/')
        val secretKey = "sk_super_secret_supoclip_9876543210"
        val config = SupoClipConfig(baseUrl, secretKey)

        // Server echoes raw key inside error body — client MUST redact it before returning/storing!
        server.enqueue(
            MockResponse()
                .setResponseCode(500)
                .setBody("Auth failed for header Bearer $secretKey inside backend debug trace")
        )

        val res = restClient.checkConnection(config)
        assertTrue(res is SupoClipResult.Error)
        val errMsg = (res as SupoClipResult.Error).message
        assertFalse("SupoClip API key must NEVER appear in error message", errMsg.contains(secretKey))
        assertTrue("Redacted token marker must replace key", errMsg.contains("REDACTED"))

        val redactedByPrefs = SecurePrefs.redactRegexSecrets("Failed calling SupoClip with $secretKey")
        assertFalse(redactedByPrefs.contains(secretKey))

        assertEquals(9, AppDatabase.MIGRATION_9_10.startVersion)
        assertEquals(10, AppDatabase.MIGRATION_9_10.endVersion)
    }
}
