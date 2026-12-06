package com.example

import com.example.data.local.AppDao
import com.example.data.local.AppDatabase
import com.example.data.local.AuditLogEntity
import com.example.data.local.FreeAiJobEntity
import com.example.data.local.FreeAiModelCacheEntity
import com.example.data.local.QueueEntity
import com.example.domain.cartoon.ComicExpression
import com.example.domain.cartoon.SilentGagEngine
import com.example.domain.freeai.AiModelCategory
import com.example.domain.freeai.AutonomousJobManager
import com.example.domain.freeai.CommercialLicenseVerdict
import com.example.domain.freeai.FreeAiModelCatalog
import com.example.domain.freeai.FreeAiSettingsProvider
import com.example.domain.freeai.FreeComfyUiAdapter
import com.example.domain.freeai.FreeGpuEndpointConfig
import com.example.domain.freeai.FreeGpuProviderType
import com.example.domain.freeai.GoogleColabAdapter
import com.example.domain.freeai.HfZeroGpuAdapter
import com.example.domain.freeai.HybridAiCartoonEngine
import com.example.domain.freeai.KaggleNotebookAdapter
import com.example.domain.freeai.ZeroSpendGuard
import com.example.domain.freeai.buildKaggleOrColabNotebookJson
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy
import java.nio.file.Files

class FreeAiEngineTests {

    private lateinit var server: MockWebServer
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        tempDir = Files.createTempDirectory("toon_pilot_freeai_test").toFile()
    }

    @After
    fun tearDown() {
        server.shutdown()
        tempDir.deleteRecursively()
    }

    private fun createInMemoryDao(): Pair<AppDao, MutableMap<String, Any>> {
        val jobs = mutableListOf<FreeAiJobEntity>()
        val cache = mutableListOf<FreeAiModelCacheEntity>()
        val audits = mutableListOf<AuditLogEntity>()
        var nextJobId = 1L
        var nextCacheId = 1L

        val state = mutableMapOf<String, Any>(
            "jobs" to jobs,
            "cache" to cache,
            "audits" to audits
        )

        val dao = Proxy.newProxyInstance(
            AppDao::class.java.classLoader,
            arrayOf(AppDao::class.java)
        ) { _, method, args ->
            when (method.name) {
                "insertFreeAiJob" -> {
                    val entity = args[0] as FreeAiJobEntity
                    val assigned = if (entity.id > 0L) entity else entity.copy(id = nextJobId++)
                    jobs.removeAll { it.id == assigned.id }
                    jobs.add(assigned)
                    assigned.id
                }
                "updateFreeAiJob" -> {
                    val entity = args[0] as FreeAiJobEntity
                    val idx = jobs.indexOfFirst { it.id == entity.id }
                    if (idx >= 0) jobs[idx] = entity else jobs.add(entity)
                    Unit
                }
                "getAllFreeAiJobsOnce" -> jobs.toList()
                "getPendingFreeAiJobsOnce" -> jobs.filter { it.status in setOf("QUEUED", "FAILED_RETRYABLE", "POLLING") }
                "getFreeAiJobById" -> jobs.firstOrNull { it.id == (args[0] as Long) }
                "insertModelCacheEntry" -> {
                    val entry = args[0] as FreeAiModelCacheEntity
                    val assigned = if (entry.id > 0L) entry else entry.copy(id = nextCacheId++)
                    cache.removeAll { it.artifactKey == assigned.artifactKey }
                    cache.add(assigned)
                    assigned.id
                }
                "getAllModelCacheEntriesOnce" -> cache.sortedBy { it.lastUsedAt }
                "getModelCacheEntryByKey" -> cache.firstOrNull { it.artifactKey == (args[0] as String) }
                "deleteModelCacheEntry" -> {
                    val entry = args[0] as FreeAiModelCacheEntity
                    cache.removeAll { it.id == entry.id || it.artifactKey == entry.artifactKey }
                    Unit
                }
                "appendAuditLog" -> {
                    audits.add(args[0] as AuditLogEntity)
                    audits.size.toLong()
                }
                else -> null
            }
        } as AppDao

        return dao to state
    }

    @Test
    fun `1_free ai model catalog selects apache2 z-image-turbo wan22 ltx25 and flags unverified flux3`() {
        val bestImg = FreeAiModelCatalog.selectBestFreeModel(
            category = AiModelCategory.IMAGE_GENERATION,
            preferredModelId = "Tongyi-MAI/Z-Image-Turbo",
            availableVramGb = 15
        )
        assertNotNull(bestImg)
        assertEquals("Tongyi-MAI/Z-Image-Turbo", bestImg!!.modelId)
        assertEquals("Apache-2.0", bestImg.licenseSpdx)
        assertEquals(CommercialLicenseVerdict.OPEN_COMMERCIAL_SAFE, bestImg.licenseVerdict)

        val flux3 = FreeAiModelCatalog.findModel("black-forest-labs/flux-3-image-klein")
        assertNotNull(flux3)
        assertEquals(CommercialLicenseVerdict.UNVERIFIED_VERIFY_BEFORE_COMMERCIAL, flux3!!.licenseVerdict)
        // Must not be selected automatically for commercial runs when unverified
        val skippedFlux3 = FreeAiModelCatalog.selectBestFreeModel(
            category = AiModelCategory.IMAGE_GENERATION,
            preferredModelId = "black-forest-labs/flux-3-image-klein",
            availableVramGb = 15
        )
        assertNotEquals("black-forest-labs/flux-3-image-klein", skippedFlux3?.modelId)

        val wan22 = FreeAiModelCatalog.findModel("Wan-AI/Wan2.2-TI2V-5B")
        val wanAnim2 = FreeAiModelCatalog.findModel("Wan-AI/Wan2.2-Animate-2-14B")
        val ltx25 = FreeAiModelCatalog.findModel("Lightricks/LTX-2.5")
        val toonCrafter = FreeAiModelCatalog.findModel("ToonCrafter/ToonCrafter")
        assertNotNull(wan22)
        assertNotNull(wanAnim2)
        assertNotNull(ltx25)
        assertNotNull(toonCrafter)
        assertEquals(CommercialLicenseVerdict.COMMUNITY_LICENSE_CONDITIONAL, ltx25!!.licenseVerdict)

        val workflow = JSONObject(
            FreeAiModelCatalog.buildComfyUiWorkflowJson(
                modelId = "Tongyi-MAI/Z-Image-Turbo",
                positivePrompt = "funny banana peel cartoon",
                negativePrompt = "text",
                width = 1080,
                height = 1920,
                seed = 777L
            )
        )
        assertEquals("KSampler", workflow.getJSONObject("3").getString("class_type"))
        assertEquals(1920, workflow.getJSONObject("5").getJSONObject("inputs").getInt("height"))
    }

    @Test
    fun `2_zero spend guard blocks paid apis and non-zero spend while preserving 0 dollar cap`() {
        listOf("runway", "kling", "veo", "midjourney", "sora").forEach { paid ->
            val decision = ZeroSpendGuard.evaluateProviderDispatch(
                providerNameOrUrl = "https://api.$paid.com/v1/generate",
                modelId = "$paid-pro",
                estimatedCostUsd = 0.0,
                spendingLimitUsd = 0.0,
                freeAiModeEnabled = true
            )
            assertFalse("$paid must be blocked", decision.allowed)
            assertTrue(decision.requiresOwnerNotice)
        }

        val nonZero = ZeroSpendGuard.evaluateProviderDispatch(
            providerNameOrUrl = FreeGpuProviderType.HF_ZEROGPU.id,
            modelId = "Tongyi-MAI/Z-Image-Turbo",
            estimatedCostUsd = 0.05,
            spendingLimitUsd = 0.0,
            freeAiModeEnabled = true
        )
        assertFalse("Any non-zero spend must be blocked in Free AI Mode", nonZero.allowed)

        val freeAllowed = ZeroSpendGuard.evaluateProviderDispatch(
            providerNameOrUrl = FreeGpuProviderType.FREE_COMFYUI.id,
            modelId = "Tongyi-MAI/Z-Image-Turbo",
            estimatedCostUsd = 0.0,
            spendingLimitUsd = 0.0,
            freeAiModeEnabled = true
        )
        assertTrue(freeAllowed.allowed)

        val notice = ZeroSpendGuard.formatQuotaExhaustedNotice(FreeGpuProviderType.HF_ZEROGPU, 90L)
        assertTrue(notice.contains("90s"))
        assertTrue(notice.contains("Zero-Spend $0 guard"))
    }

    @Test
    fun `3_hf zerogpu kaggle colab and comfyui adapters respect 429 quotas and dispatch cleanly`() {
        val baseUrl = server.url("").toString().trimEnd('/')

        // 1. HF ZeroGPU 200 info + 429 quota hit
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"named_endpoints":{"/infer":{}}}"""))
        server.enqueue(MockResponse().setResponseCode(429).addHeader("Retry-After", "180").setBody("ZeroGPU quota exceeded"))

        val hfAdapter = HfZeroGpuAdapter()
        val cfg = FreeGpuEndpointConfig(hfZeroGpuSpaceUrl = baseUrl, freeComfyUiUrl = baseUrl, colabBridgeUrl = baseUrl, kaggleUsername = "u", kaggleApiKey = "k")
        val hfProbe = hfAdapter.probeAvailability(cfg)
        assertTrue(hfProbe.available)
        assertEquals(24, hfProbe.estimatedVramGb)

        val hf429 = hfAdapter.submitImageJob(cfg, "Tongyi-MAI/Z-Image-Turbo", "prompt", "neg", 1080, 1920, 42L)
        assertFalse(hf429.success)
        assertTrue(hf429.quotaExhausted)
        assertEquals("RIG_SILENT", hf429.modeUsed)
        assertEquals(180L, hf429.retryAfterSeconds)

        // 2. ComfyUI /system_stats + /prompt
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"devices":[{"vram_total":16106127360}]}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"prompt_id":"comfy-job-101"}"""))
        val comfy = FreeComfyUiAdapter()
        val comfyProbe = comfy.probeAvailability(cfg)
        assertTrue(comfyProbe.available)
        assertEquals(15, comfyProbe.estimatedVramGb)
        val comfyDispatch = comfy.submitImageJob(cfg, "Tongyi-MAI/Z-Image-Turbo", "p", "n", 1080, 1920, 42L)
        assertTrue(comfyDispatch.success)
        assertEquals("FREE_AI_KEYFRAME", comfyDispatch.modeUsed)
        assertEquals("comfy-job-101", comfyDispatch.remoteJobId)

        // 3. Kaggle /kernels/list + /kernels/push
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ref":"u/toon-pilot-free-render"}"""))
        val kaggle = KaggleNotebookAdapter(apiBaseUrl = baseUrl)
        assertTrue(kaggle.probeAvailability(cfg).available)
        val kPush = kaggle.submitImageJob(cfg, "Tongyi-MAI/Z-Image-Turbo", "p", "n", 1080, 1920, 99L)
        assertTrue(kPush.success)
        assertEquals(FreeGpuProviderType.KAGGLE_NOTEBOOK, kPush.providerUsed)

        // 4. Colab Bridge /health + valid .ipynb generator
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"ok"}"""))
        val colab = GoogleColabAdapter()
        assertTrue(colab.probeAvailability(cfg).available)
        val ipynb = JSONObject(buildKaggleOrColabNotebookJson("Tongyi-MAI/Z-Image-Turbo", "hero cat", "text", 1080, 1920, 11L, isKaggle = false))
        assertEquals(4, ipynb.getInt("nbformat"))
        assertEquals("GPU", ipynb.getJSONObject("metadata").getString("accelerator"))
    }

    @Test
    fun `4_hybrid ai cartoon engine builds character turnaround sheets 3plus background plates and 4shot plans`() {
        val script = SilentGagEngine.buildOriginalDeterministicGagScript(
            titleMetadata = "Funny Banana Peel Street Chaos",
            topicHint = "banana peel mishap",
            videoType = "Short",
            theme = "street"
        )
        val plan = HybridAiCartoonEngine.buildPlan(script)

        assertEquals("RIG_SILENT", plan.modeUsed)
        assertTrue("Fallback reason must never be silent when offline", plan.fallbackReason.isNotBlank())
        assertTrue(plan.characterSheets.size >= 2)
        plan.characterSheets.forEach { sheet ->
            assertEquals(listOf("front", "side", "three_quarter"), sheet.views)
            assertEquals(ComicExpression.entries.size, sheet.expressions.size)
            assertEquals(sheet.consistencySeed, HybridAiCartoonEngine.seedForCharacter(sheet.characterKey))
        }
        assertTrue("Background plates must be >= 3", plan.backgroundPlates.size >= 3)
        assertEquals(script.gags.size * 4, plan.shotPlans.size)
        assertTrue(HybridAiCartoonEngine.verifyCharacterConsistency(script, plan))
    }

    @Test
    fun `5_autonomous job manager handles enqueue dispatch 429 fallback recovery and lru cache eviction`() = runBlocking {
        val (dao, state) = createInMemoryDao()
        val baseUrl = server.url("").toString().trimEnd('/')

        val settings = object : FreeAiSettingsProvider {
            override fun currentEndpointConfig() = FreeGpuEndpointConfig(
                freeComfyUiUrl = baseUrl,
                spendingLimitUsd = 0.0,
                freeAiModeEnabled = true
            )
            override fun preferredImageModelId() = "Tongyi-MAI/Z-Image-Turbo"
            override fun preferredVideoModelId() = "Wan-AI/Wan2.2-TI2V-5B"
        }

        val manager = AutonomousJobManager(
            dao = dao,
            settingsProvider = settings,
            cacheRootDir = File(tempDir, "cache"),
            adapters = listOf(FreeComfyUiAdapter())
        )

        val script = SilentGagEngine.buildOriginalDeterministicGagScript(
            titleMetadata = "Autonomous Manager Test",
            videoType = "Short",
            theme = "park"
        )
        val plan = HybridAiCartoonEngine.buildPlan(script)
        val ids = manager.enqueuePlanJobs(channelId = 1L, queueJobId = 99L, plan = plan)
        assertTrue(ids.isNotEmpty())

        // Probe OK -> first job succeeds, remaining jobs hit 429 quota exhausted -> explicit RIG_SILENT fallback
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"devices":[{"vram_total":16106127360}]}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"prompt_id":"ok-1"}"""))
        repeat(ids.size - 1) {
            server.enqueue(MockResponse().setResponseCode(429).setBody("Quota exhausted"))
        }

        val summary = manager.processPendingQueue(channelId = 1L, nowMs = 1_000_000L)
        assertEquals(1, summary.jobsSucceeded)
        assertEquals(ids.size - 1, summary.jobsFallback)
        assertEquals(0.0, summary.totalEstimatedCostUsd, 0.0001)

        // Simulate restart: DISPATCHED job recovers back to FAILED_RETRYABLE
        val recovered = manager.recoverStalledJobs(nowMs = 2_000_000L)
        assertEquals(1, recovered)

        // Cache + LRU eviction
        manager.cacheWorkflowOrNotebookArtifact("Tongyi-MAI/Z-Image-Turbo", "k1", "WORKFLOW_JSON", "A".repeat(1200))
        manager.cacheWorkflowOrNotebookArtifact("Tongyi-MAI/Z-Image-Turbo", "k2", "NOTEBOOK_IPYNB", "B".repeat(1200))
        manager.evictCacheIfOverLimit(maxTotalBytes = 1500L)
        @Suppress("UNCHECKED_CAST")
        val remainingCache = state["cache"] as List<FreeAiModelCacheEntity>
        assertTrue(remainingCache.sumOf { it.sizeBytes } <= 1500L)

        // Schema v12 + QueueEntity defaults sanity check
        assertEquals(12, AppDatabase.MIGRATION_11_12.endVersion)
        val q = QueueEntity(channelId = 1L, videoType = "Short", title = "Test", script = "{}")
        assertEquals("RIG_SILENT", q.renderModeUsed)
    }
}
