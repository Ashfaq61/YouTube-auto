package com.example

import com.example.data.local.AppDao
import com.example.data.local.AppDatabase
import com.example.data.local.AuditLogEntity
import com.example.data.local.FreeAiJobEntity
import com.example.data.local.FreeAiModelCacheEntity
import com.example.data.local.QueueEntity
import com.example.domain.cartoon.CartoonQualityGate
import com.example.domain.cartoon.CharacterSpriteLibrary
import com.example.domain.cartoon.ComedyAudioMixer
import com.example.domain.cartoon.ComicExpression
import com.example.domain.cartoon.PurePngEncoder
import com.example.domain.cartoon.SilentGagEngine
import com.example.domain.freeai.AiIllustratedVideoComposer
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
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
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

    private fun createTexturedPngBytes(seed: Int, w: Int = 64, h: Int = 64): ByteArray {
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val r = ((x * 7 + y * 3 + seed * 31) and 0xFF)
                val g = ((x * 5 + y * 11 + seed * 17) and 0xFF)
                val b = ((x * 13 + y * 2 + seed * 43) and 0xFF)
                pixels[y * w + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        val f = File(tempDir, "tmp_tex_$seed.png")
        PurePngEncoder.encodeArgbToPng(pixels, w, h, f)
        return f.readBytes()
    }

    private fun createFlatPlaceholderPngFile(name: String, argbColor: Int, w: Int = 64, h: Int = 64): File {
        val pixels = IntArray(w * h) { argbColor }
        val f = File(tempDir, name)
        PurePngEncoder.encodeArgbToPng(pixels, w, h, f)
        return f
    }

    private fun createValidFakeMp4Bytes(sizeBytes: Int = 2048): ByteArray {
        val bytes = ByteArray(sizeBytes) { 0x11 }
        // ISO BMFF size + 'ftypisom'
        bytes[0] = 0
        bytes[1] = 0
        bytes[2] = 0
        bytes[3] = 24
        bytes[4] = 'f'.code.toByte()
        bytes[5] = 't'.code.toByte()
        bytes[6] = 'y'.code.toByte()
        bytes[7] = 'p'.code.toByte()
        bytes[8] = 'i'.code.toByte()
        bytes[9] = 's'.code.toByte()
        bytes[10] = 'o'.code.toByte()
        bytes[11] = 'm'.code.toByte()
        return bytes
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
    fun `1_free ai model catalog selects apache2 z-image-turbo wan22 ltx25 and builds image and video workflows`() {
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

        val imgWorkflow = JSONObject(
            FreeAiModelCatalog.buildComfyUiWorkflowJson(
                modelId = "Tongyi-MAI/Z-Image-Turbo",
                positivePrompt = "funny banana peel cartoon",
                negativePrompt = "text",
                width = 1080,
                height = 1920,
                seed = 777L
            )
        )
        assertEquals("KSampler", imgWorkflow.getJSONObject("3").getString("class_type"))
        assertEquals(1920, imgWorkflow.getJSONObject("5").getJSONObject("inputs").getInt("height"))

        val vidWorkflow = JSONObject(
            FreeAiModelCatalog.buildComfyUiWan22WorkflowJson(
                videoModelId = "Wan-AI/Wan2.2-TI2V-5B",
                referenceImageFilename = "boy_keyframe.png",
                positivePrompt = "boy slips on banana peel",
                negativePrompt = "static",
                width = 1080,
                height = 1920,
                numFrames = 49,
                fps = 16,
                seed = 888L
            )
        )
        assertEquals("LoadImage", vidWorkflow.getJSONObject("2").getString("class_type"))
        assertEquals("WanImageToVideo", vidWorkflow.getJSONObject("5").getString("class_type"))
        assertEquals("VHS_VideoCombine", vidWorkflow.getJSONObject("8").getString("class_type"))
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
    fun `3_hf zerogpu kaggle colab and comfyui adapters execute full polling binary downloads and respect 429`() {
        val baseUrl = server.url("").toString().trimEnd('/')
        val outDir = File(tempDir, "adapter_dl")
        val pngBytes = createTexturedPngBytes(11)
        val mp4Bytes = createValidFakeMp4Bytes(2048)

        // 1. HF ZeroGPU: 200 info -> 429 quota hit -> full SSE poll + download
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"named_endpoints":{"/infer":{}}}"""))
        server.enqueue(MockResponse().setResponseCode(429).addHeader("Retry-After", "180").setBody("ZeroGPU quota exceeded"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"event_id":"ev-hf-99"}"""))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                "event: generating\ndata: null\n\nevent: complete\ndata: [{\"url\":\"$baseUrl/gradio_api/file=boy_park.png\"}]\n"
            )
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(pngBytes)))

        val hfAdapter = HfZeroGpuAdapter(pollIntervalMs = 0L, maxPollAttempts = 3)
        val cfg = FreeGpuEndpointConfig(hfZeroGpuSpaceUrl = baseUrl, freeComfyUiUrl = baseUrl, colabBridgeUrl = baseUrl, kaggleUsername = "u", kaggleApiKey = "k")
        val hfProbe = hfAdapter.probeAvailability(cfg)
        assertTrue(hfProbe.available)
        assertEquals(24, hfProbe.estimatedVramGb)

        val hf429 = hfAdapter.submitImageJob(cfg, "Tongyi-MAI/Z-Image-Turbo", "prompt", "neg", 1080, 1920, 42L, outDir)
        assertFalse(hf429.success)
        assertTrue(hf429.quotaExhausted)
        assertEquals("FREE_AI_FAILED", hf429.modeUsed)
        assertEquals(180L, hf429.retryAfterSeconds)

        val hfOk = hfAdapter.submitImageJob(cfg, "Tongyi-MAI/Z-Image-Turbo", "boy in park", "text", 1080, 1920, 43L, outDir)
        assertTrue(hfOk.success)
        assertEquals("FREE_AI_KEYFRAME", hfOk.modeUsed)
        assertTrue(File(hfOk.downloadedFilePath).exists())
        assertTrue(File(hfOk.downloadedFilePath).length() > 100L)

        // 2. ComfyUI: /system_stats -> /prompt + /history + /view image -> /upload/image + /prompt + /history + /view Wan2.2 mp4
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"devices":[{"vram_total":16106127360}]}"""))
        // Image job
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"prompt_id":"comfy-img-101"}"""))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"comfy-img-101":{"status":{"status_str":"success"},"outputs":{"9":{"images":[{"filename":"keyframe.png","subfolder":"","type":"output"}]}}}}"""
            )
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(pngBytes)))
        // Video job
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"name":"uploaded_kf.png"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"prompt_id":"comfy-vid-202"}"""))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"comfy-vid-202":{"status":{"status_str":"success"},"outputs":{"9":{"videos":[{"filename":"wan22_out.mp4","subfolder":"","type":"output"}]}}}}"""
            )
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(mp4Bytes)))

        val comfy = FreeComfyUiAdapter(pollIntervalMs = 0L, maxPollAttempts = 3)
        val comfyProbe = comfy.probeAvailability(cfg)
        assertTrue(comfyProbe.available)
        assertEquals(15, comfyProbe.estimatedVramGb)

        val comfyImg = comfy.submitImageJob(cfg, "Tongyi-MAI/Z-Image-Turbo", "p", "n", 1080, 1920, 42L, outDir)
        assertTrue(comfyImg.success)
        assertEquals("FREE_AI_KEYFRAME", comfyImg.modeUsed)
        assertEquals("comfy-img-101", comfyImg.remoteJobId)
        assertTrue(File(comfyImg.downloadedFilePath).exists())

        val comfyVid = comfy.submitVideoJob(
            config = cfg,
            videoModelId = "Wan-AI/Wan2.2-TI2V-5B",
            referenceImageFile = File(comfyImg.downloadedFilePath),
            prompt = "boy slips on banana peel",
            negativePrompt = "static",
            width = 1080,
            height = 1920,
            seed = 77L,
            outputDir = outDir
        )
        assertTrue(comfyVid.success)
        assertEquals("FREE_AI_VIDEO", comfyVid.modeUsed)
        assertEquals("comfy-vid-202", comfyVid.remoteJobId)
        assertTrue(AiIllustratedVideoComposer.hasValidMp4Magic(File(comfyVid.downloadedFilePath).readBytes()))

        // 3. Kaggle: /kernels/list -> /kernels/push -> /kernels/status -> /kernels/output -> download
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ref":"u/toon-pilot-free-render"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"complete"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"files":[{"fileName":"frame.png","url":"$baseUrl/dl/kaggle_frame.png"}]}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(pngBytes)))

        val kaggle = KaggleNotebookAdapter(apiBaseUrl = baseUrl, pollIntervalMs = 0L, maxPollAttempts = 3)
        assertTrue(kaggle.probeAvailability(cfg).available)
        val kPush = kaggle.submitImageJob(cfg, "Tongyi-MAI/Z-Image-Turbo", "p", "n", 1080, 1920, 99L, outDir)
        assertTrue(kPush.success)
        assertEquals(FreeGpuProviderType.KAGGLE_NOTEBOOK, kPush.providerUsed)
        assertTrue(File(kPush.downloadedFilePath).exists())

        // 4. Colab Bridge /health + valid .ipynb generator
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"ok"}"""))
        val colab = GoogleColabAdapter(pollIntervalMs = 0L, maxPollAttempts = 3)
        assertTrue(colab.probeAvailability(cfg).available)
        val ipynb = JSONObject(buildKaggleOrColabNotebookJson("Tongyi-MAI/Z-Image-Turbo", "hero boy", "text", 1080, 1920, 11L, isKaggle = false))
        assertEquals(4, ipynb.getInt("nbformat"))
        assertEquals("GPU", ipynb.getJSONObject("metadata").getString("accelerator"))
    }

    @Test
    fun `4_hybrid ai engine sets FREE_AI_FAILED when offline and builds boy hero sheets and 3plus plates`() {
        val script = SilentGagEngine.buildNewOriginalBoyParkBananaGagScript(
            jobNonce = "nonce_404",
            videoType = "Short"
        )
        assertTrue(script.characters.contains("original_boy_hero"))
        assertTrue(script.gags.any { it.props.any { p -> p.propType == "banana_peel" } })
        assertTrue(script.gags.map { it.backgroundSetting }.distinct().size >= 3)

        val plan = HybridAiCartoonEngine.buildPlan(script)

        assertEquals("FREE_AI_FAILED", plan.modeUsed)
        assertTrue("Failure reason must explain missing free GPU endpoint", plan.fallbackReason.isNotBlank())
        assertTrue(plan.characterSheets.any { it.characterKey == "original_boy_hero" })
        val boySheet = plan.characterSheets.first { it.characterKey == "original_boy_hero" }
        assertTrue(boySheet.referencePrompt.contains("hoodie"))
        assertEquals(listOf("front", "side", "three_quarter"), boySheet.views)
        assertEquals(ComicExpression.entries.size, boySheet.expressions.size)
        assertTrue("Background plates must be >= 3", plan.backgroundPlates.size >= 3)
        assertEquals(script.gags.size * 4, plan.shotPlans.size)
        assertTrue(HybridAiCartoonEngine.verifyCharacterConsistency(script, plan))
    }

    @Test
    fun `5_autonomous job manager fails cleanly offline and completes full Z-Image-Turbo plus Wan22 production online`() = runBlocking {
        val (dao, _) = createInMemoryDao()
        val offlineSettings = object : FreeAiSettingsProvider {
            override fun currentEndpointConfig() = FreeGpuEndpointConfig(freeComfyUiUrl = "", spendingLimitUsd = 0.0, freeAiModeEnabled = true)
            override fun preferredImageModelId() = "Tongyi-MAI/Z-Image-Turbo"
            override fun preferredVideoModelId() = "Wan-AI/Wan2.2-TI2V-5B"
        }
        val offlineManager = AutonomousJobManager(
            dao = dao,
            settingsProvider = offlineSettings,
            cacheRootDir = File(tempDir, "cache_off"),
            adapters = listOf(FreeComfyUiAdapter(pollIntervalMs = 0L, maxPollAttempts = 2))
        )
        val script = SilentGagEngine.buildNewOriginalBoyParkBananaGagScript("test_off", "Short")
        val offlinePlan = HybridAiCartoonEngine.buildPlan(script)

        // Offline: must FAIL cleanly with zero legacy vector fallback
        val failedExec = offlineManager.runFullAiProduction(
            channelId = 1L,
            queueJobId = 10L,
            script = script,
            plan = offlinePlan,
            assetOutputDir = File(tempDir, "out_off"),
            jobNonce = "test_off"
        )
        assertFalse(failedExec.success)
        assertEquals("FAILED_PROVIDER_UNCONFIGURED", failedExec.inferenceStatus)
        assertEquals("FREE_AI_FAILED", failedExec.modeUsed)
        assertTrue(failedExec.backgroundPlateFiles.isEmpty())
        assertTrue(failedExec.generatedVideoFiles.isEmpty())

        // Online mock ComfyUI dispatcher serving unique PNGs + Wan 2.2 MP4
        var seq = 0
        val mp4Bytes = createValidFakeMp4Bytes(4096)
        val onlineServer = MockWebServer()
        onlineServer.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/system_stats") ->
                        MockResponse().setResponseCode(200).setBody("""{"devices":[{"vram_total":16106127360}]}""")
                    path.startsWith("/upload/image") ->
                        MockResponse().setResponseCode(200).setBody("""{"name":"kf_start.png"}""")
                    path.startsWith("/prompt") -> {
                        val body = request.body.readUtf8()
                        val id = if (body.contains("WanImageToVideo")) "vid-${++seq}" else "img-${++seq}"
                        MockResponse().setResponseCode(200).setBody("""{"prompt_id":"$id"}""")
                    }
                    path.startsWith("/history/vid-") -> {
                        val pid = path.substringAfterLast("/")
                        MockResponse().setResponseCode(200).setBody(
                            """{"$pid":{"status":{"status_str":"success"},"outputs":{"9":{"videos":[{"filename":"${pid}_out.mp4","subfolder":"","type":"output"}]}}}}"""
                        )
                    }
                    path.startsWith("/history/img-") -> {
                        val pid = path.substringAfterLast("/")
                        MockResponse().setResponseCode(200).setBody(
                            """{"$pid":{"status":{"status_str":"success"},"outputs":{"9":{"images":[{"filename":"${pid}_out.png","subfolder":"","type":"output"}]}}}}"""
                        )
                    }
                    path.startsWith("/view") && path.contains(".mp4") ->
                        MockResponse().setResponseCode(200).setBody(Buffer().write(mp4Bytes))
                    path.startsWith("/view") -> {
                        val seedIdx = path.substringAfter("img-").substringBefore("_").toIntOrNull() ?: (++seq)
                        val bytes = createTexturedPngBytes(seedIdx * 13)
                        MockResponse().setResponseCode(200).setBody(Buffer().write(bytes))
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        onlineServer.start()
        try {
            val onlineUrl = onlineServer.url("").toString().trimEnd('/')
            val onlineSettings = object : FreeAiSettingsProvider {
                override fun currentEndpointConfig() = FreeGpuEndpointConfig(freeComfyUiUrl = onlineUrl, spendingLimitUsd = 0.0, freeAiModeEnabled = true)
                override fun preferredImageModelId() = "Tongyi-MAI/Z-Image-Turbo"
                override fun preferredVideoModelId() = "Wan-AI/Wan2.2-TI2V-5B"
            }
            val onlineManager = AutonomousJobManager(
                dao = dao,
                settingsProvider = onlineSettings,
                cacheRootDir = File(tempDir, "cache_on"),
                adapters = listOf(FreeComfyUiAdapter(pollIntervalMs = 0L, maxPollAttempts = 3))
            )
            val execOk = onlineManager.runFullAiProduction(
                channelId = 1L,
                queueJobId = 11L,
                script = script,
                plan = offlinePlan,
                assetOutputDir = File(tempDir, "out_on"),
                jobNonce = "run_on_1"
            )
            assertTrue("Expected full AI run to succeed: ${execOk.errorReason}", execOk.success)
            assertEquals("SUCCEEDED", execOk.inferenceStatus)
            assertEquals("FREE_AI_VIDEO", execOk.modeUsed)
            assertEquals("Tongyi-MAI/Z-Image-Turbo", execOk.actualImageModelId)
            assertEquals("Wan-AI/Wan2.2-TI2V-5B", execOk.actualVideoModelId)
            assertNotNull(execOk.characterSheetFile)
            assertEquals(3, execOk.backgroundPlateFiles.size)
            assertEquals(script.gags.size, execOk.sceneKeyframeFiles.size)
            assertEquals(1, execOk.generatedVideoFiles.size)

            // Verify schema v13 migration and QueueEntity defaults
            assertEquals(13, AppDatabase.MIGRATION_12_13.endVersion)
            val q = QueueEntity(channelId = 1L, videoType = "Short", title = "Boy Park Test", script = "{}")
            assertEquals("AI_ILLUSTRATED", q.renderModeUsed)
        } finally {
            onlineServer.shutdown()
        }
    }

    @Test
    fun `6_strict ai visual quality gate rejects flat primitives duplicate frames and rig mode while passing rich ai art`() {
        val script = SilentGagEngine.buildNewOriginalBoyParkBananaGagScript("gate_test", "Short")
        val audio = ComedyAudioMixer.synthesizeAndMix(script).getOrThrow()

        val img1 = File(tempDir, "ai_1.png").apply { writeBytes(createTexturedPngBytes(1)) }
        val img2 = File(tempDir, "ai_2.png").apply { writeBytes(createTexturedPngBytes(2)) }
        val img3 = File(tempDir, "ai_3.png").apply { writeBytes(createTexturedPngBytes(3)) }
        val dupImg = File(tempDir, "ai_dup.png").apply { writeBytes(img1.readBytes()) }
        val flatPlaceholder = createFlatPlaceholderPngFile("flat_vector_stub.png", 0xFF3399CC.toInt())
        val mp4Clip = File(tempDir, "wan22.mp4").apply { writeBytes(createValidFakeMp4Bytes(2048)) }
        val contactSheet = AiIllustratedVideoComposer.buildPureJvmContactSheetFromPngs(
            pngFiles = listOf(img1, img2, img3),
            outFile = File(tempDir, "ai_sheet.png"),
            isPortrait = true
        )!!
        assertTrue(contactSheet.exists() && contactSheet.length() > 1024L)

        // A: Flat primitive placeholder must be rejected
        val flatReport = CartoonQualityGate.evaluateAiIllustratedProduction(
            script = script,
            modeUsed = "FREE_AI_VIDEO",
            inferenceStatus = "SUCCEEDED",
            actualImageModelId = "Tongyi-MAI/Z-Image-Turbo",
            actualVideoModelId = "Wan-AI/Wan2.2-TI2V-5B",
            providerName = "FREE_COMFYUI",
            imageFiles = listOf(img1, flatPlaceholder),
            videoFiles = listOf(mp4Clip),
            contactSheetFile = contactSheet,
            audioResult = audio
        )
        assertFalse("Flat single-color placeholder must fail quality gate", flatReport.passed)

        // B: Duplicate/reused cached image hashes must be rejected
        val dupReport = CartoonQualityGate.evaluateAiIllustratedProduction(
            script = script,
            modeUsed = "FREE_AI_VIDEO",
            inferenceStatus = "SUCCEEDED",
            actualImageModelId = "Tongyi-MAI/Z-Image-Turbo",
            actualVideoModelId = "Wan-AI/Wan2.2-TI2V-5B",
            providerName = "FREE_COMFYUI",
            imageFiles = listOf(img1, dupImg),
            videoFiles = listOf(mp4Clip),
            contactSheetFile = contactSheet,
            audioResult = audio
        )
        assertFalse("Duplicate reused frames must fail quality gate", dupReport.passed)

        // C: RIG_SILENT / legacy provenance must be rejected
        val rigReport = CartoonQualityGate.evaluateAiIllustratedProduction(
            script = script,
            modeUsed = "RIG_SILENT",
            inferenceStatus = "SUCCEEDED",
            actualImageModelId = "Tongyi-MAI/Z-Image-Turbo",
            actualVideoModelId = "Wan-AI/Wan2.2-TI2V-5B",
            providerName = "LOCAL_RIG_SILENT",
            imageFiles = listOf(img1, img2),
            videoFiles = listOf(mp4Clip),
            contactSheetFile = contactSheet,
            audioResult = audio
        )
        assertFalse("Legacy RIG_SILENT mode must fail AI quality gate", rigReport.passed)

        // D: Fresh textured AI images + valid Wan 2.2 MP4 + Audio + Sheet -> PASS!
        val passReport = CartoonQualityGate.evaluateAiIllustratedProduction(
            script = script,
            modeUsed = "FREE_AI_VIDEO",
            inferenceStatus = "SUCCEEDED",
            actualImageModelId = "Tongyi-MAI/Z-Image-Turbo",
            actualVideoModelId = "Wan-AI/Wan2.2-TI2V-5B",
            providerName = "FREE_COMFYUI",
            imageFiles = listOf(img1, img2, img3),
            videoFiles = listOf(mp4Clip),
            contactSheetFile = contactSheet,
            audioResult = audio
        )
        assertTrue("Valid AI production must pass: ${passReport.blockingReasonsUrdu}", passReport.passed)
        assertEquals(100, passReport.scoreOutOf100)
    }

    @Test
    fun `7_autonomous job manager handles enqueue dispatch 429 retry recovery and lru cache eviction`() = runBlocking {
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
            adapters = listOf(FreeComfyUiAdapter(pollIntervalMs = 0L, maxPollAttempts = 2))
        )

        val script = SilentGagEngine.buildOriginalDeterministicGagScript(
            titleMetadata = "Autonomous Manager Test",
            videoType = "Short",
            theme = "park"
        )
        val plan = HybridAiCartoonEngine.buildPlan(script)
        val ids = manager.enqueuePlanJobs(channelId = 1L, queueJobId = 99L, plan = plan)
        assertTrue(ids.isNotEmpty())

        // Probe OK -> first job completes via /prompt -> /history -> /view, remaining jobs hit 429 quota exhausted
        val pngBytes = createTexturedPngBytes(7)
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"devices":[{"vram_total":16106127360}]}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"prompt_id":"ok-1"}"""))
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"ok-1":{"status":{"status_str":"success"},"outputs":{"9":{"images":[{"filename":"ok.png","subfolder":"","type":"output"}]}}}}"""
            )
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(pngBytes)))
        repeat(ids.size - 1) {
            server.enqueue(MockResponse().setResponseCode(429).setBody("Quota exhausted"))
        }

        val summary = manager.processPendingQueue(channelId = 1L, nowMs = 1_000_000L)
        assertEquals(1, summary.jobsSucceeded)
        assertEquals(ids.size - 1, summary.jobsFallback)
        assertEquals(0.0, summary.totalEstimatedCostUsd, 0.0001)

        // Simulate restart: DISPATCHED job recovers back to FAILED_RETRYABLE
        dao.insertFreeAiJob(
            FreeAiJobEntity(
                channelId = 1L,
                queueJobId = 99L,
                taskType = "SCENE_KEYFRAME",
                prompt = "stalled test",
                modelId = "Tongyi-MAI/Z-Image-Turbo",
                gpuProvider = "FREE_COMFYUI",
                status = "DISPATCHED"
            )
        )
        val recovered = manager.recoverStalledJobs(nowMs = 2_000_000L)
        assertEquals(1, recovered)

        // Cache + LRU eviction
        manager.cacheWorkflowOrNotebookArtifact("Tongyi-MAI/Z-Image-Turbo", "k1", "WORKFLOW_JSON", "A".repeat(1200))
        manager.cacheWorkflowOrNotebookArtifact("Tongyi-MAI/Z-Image-Turbo", "k2", "NOTEBOOK_IPYNB", "B".repeat(1200))
        manager.evictCacheIfOverLimit(maxTotalBytes = 1500L)
        @Suppress("UNCHECKED_CAST")
        val remainingCache = state["cache"] as List<FreeAiModelCacheEntity>
        assertTrue(remainingCache.sumOf { it.sizeBytes } <= 1500L)
    }
}
