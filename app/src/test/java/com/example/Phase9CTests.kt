package com.example

import com.example.data.insights.YouTubeInsightsParser
import com.example.data.local.WatchlistSnapshotEntity
import com.example.data.network.QuotaManager
import com.example.data.network.QuotaStore
import com.example.data.secure.ApiKeyEntry
import com.example.data.secure.SecurePrefs
import com.example.domain.diagnostics.ApiDiagnosticsEngine
import com.example.domain.diagnostics.DiagnosticCheckResult
import com.example.domain.diagnostics.FeatureTruthAudit
import com.example.domain.diagnostics.FeatureTruthStatus
import com.example.domain.diagnostics.ProviderStatusCard
import com.example.domain.diagnostics.TrafficLight
import com.example.domain.marketplace.AiToolsMarketplaceRepository
import org.junit.Assert.*
import org.junit.Test
import java.time.ZonedDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

class Phase9CTests {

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
    fun `snapshot growth calculation computes 7d and 30d deltas accurately`() {
        val single = listOf(
            WatchlistSnapshotEntity(channelId = 1L, watchlistId = 1L, youtubeChannelId = "UC_1", dateIso = "2026-12-04", subscriberCount = 5000, viewCount = 120_000, videoCount = 40)
        )
        val singleSummary = YouTubeInsightsParser.computeSnapshotGrowth(single)
        assertFalse(singleSummary.hasEnoughDays)
        assertEquals(0L, singleSummary.subsDelta7d)

        val series = listOf(
            WatchlistSnapshotEntity(channelId = 1L, watchlistId = 1L, youtubeChannelId = "UC_1", dateIso = "2026-11-10", subscriberCount = 4000, viewCount = 90_000, videoCount = 30),
            WatchlistSnapshotEntity(channelId = 1L, watchlistId = 1L, youtubeChannelId = "UC_1", dateIso = "2026-11-28", subscriberCount = 4600, viewCount = 110_000, videoCount = 36),
            WatchlistSnapshotEntity(channelId = 1L, watchlistId = 1L, youtubeChannelId = "UC_1", dateIso = "2026-12-04", subscriberCount = 5000, viewCount = 125_000, videoCount = 40)
        )
        val growth = YouTubeInsightsParser.computeSnapshotGrowth(series)
        assertTrue(growth.hasEnoughDays)
        assertEquals(3, growth.dayCount)
        assertEquals(400L, growth.subsDelta7d)
        assertEquals(15_000L, growth.viewsDelta7d)
        assertEquals(1000L, growth.subsDelta30d)
        assertEquals(35_000L, growth.viewsDelta30d)
    }

    @Test
    fun `api error mapping returns clear Urdu guidance and redacts leaked secrets`() {
        val leakedBody = """{"error":{"message":"API key not valid: AIzaSyDUMMY1234567890ABCDEFGHIJK"}}"""
        val invalid = ApiDiagnosticsEngine.mapApiErrorToUrdu(400, leakedBody, "YouTube")
        assertTrue(invalid.isAuthFailure)
        assertTrue(invalid.shortUrdu.contains("400"))

        val quota = ApiDiagnosticsEngine.mapApiErrorToUrdu(403, """{"error":{"errors":[{"reason":"quotaExceeded"}]}}""", "YouTube")
        assertTrue(quota.isQuotaOrRateLimit)
        assertTrue(quota.shortUrdu.contains("quotaExceeded"))

        val rate = ApiDiagnosticsEngine.mapApiErrorToUrdu(429, "Too Many Requests", "Gemini")
        assertTrue(rate.isQuotaOrRateLimit)
        assertTrue(rate.shortUrdu.contains("429"))

        val server = ApiDiagnosticsEngine.mapApiErrorToUrdu(503, "Service Unavailable", "OpenRouter")
        assertFalse(server.isAuthFailure)
        assertTrue(server.shortUrdu.contains("503"))

        val redacted = SecurePrefs.redactRegexSecrets(
            "keys: AIzaSyDUMMY1234567890ABCDEFGHIJK ya29.a0ARrdaM_exampleToken123 hf_abcdefghijklmnopqrstuvwx sk-1234567890abcdefghij"
        )
        assertFalse(redacted.contains("AIzaSyDUMMY"))
        assertFalse(redacted.contains("a0ARrdaM"))
        assertFalse(redacted.contains("hf_abcdefgh"))
        assertFalse(redacted.contains("sk-12345678"))
    }

    @Test
    fun `provider traffic lights reflect empty, untested, cooldown, and healthy states`() {
        val now = 1_765_000_000_000L
        assertEquals(TrafficLight.RED, ApiDiagnosticsEngine.computeProviderHealthStatus(emptyList(), now).light)

        val untested = listOf(ApiKeyEntry(provider = "huggingface", label = "HF1", key = "hf_abcdef1234567890abcdef", status = ApiKeyEntry.STATUS_UNTESTED))
        assertEquals(TrafficLight.AMBER, ApiDiagnosticsEngine.computeProviderHealthStatus(untested, now).light)

        val cooldownOnly = listOf(
            ApiKeyEntry(provider = "gemini", label = "G1", key = "AIzaTestKey12345678901234", status = ApiKeyEntry.STATUS_COOLDOWN, cooldownUntilMillis = now + 60_000L)
        )
        assertEquals(TrafficLight.AMBER, ApiDiagnosticsEngine.computeProviderHealthStatus(cooldownOnly, now).light)

        val healthy = listOf(
            ApiKeyEntry(provider = "gemini", label = "G1", key = "AIzaTestKey12345678901234", status = ApiKeyEntry.STATUS_OK)
        )
        assertEquals(TrafficLight.GREEN, ApiDiagnosticsEngine.computeProviderHealthStatus(healthy, now).light)
    }

    @Test
    fun `clock skew evaluator flags drifted clocks and accepts synced clocks`() {
        val serverTime = ZonedDateTime.of(2026, 12, 4, 12, 0, 0, 0, ZoneOffset.UTC)
        val header = DateTimeFormatter.RFC_1123_DATE_TIME.format(serverTime)
        val serverMs = serverTime.toInstant().toEpochMilli()

        val synced = ApiDiagnosticsEngine.evaluateClockSkew(header, serverMs + 5_000L)
        assertEquals(TrafficLight.GREEN, synced.light)

        val drifted = ApiDiagnosticsEngine.evaluateClockSkew(header, serverMs + 600_000L)
        assertEquals(TrafficLight.RED, drifted.light)
    }

    @Test
    fun `diagnostics formatter redacts sensitive keys cleanly`() {
        val report = ApiDiagnosticsEngine.formatDiagnosticsReport(
            checks = listOf(DiagnosticCheckResult("dns", "DNS", TrafficLight.GREEN, "OK with token hf_abcdefghijklmnopqrstuvwxyz")),
            cards = listOf(ProviderStatusCard("youtube", "YouTube", TrafficLight.GREEN, "OK", "Bearer ya29.verysecret_oauth_token_string", 1, 1))
        )
        assertFalse(report.contains("hf_abcdef"))
        assertFalse(report.contains("verysecret"))
        assertTrue(report.contains("REDACTED"))
    }

    @Test
    fun `marketplace parses GitHub & HuggingFace JSON, evaluates SPDX licenses, and detects desktop-only tools`() {
        val ghJson = """
            {
              "items": [
                {
                  "full_name": "creator/urdu-tts-mcp",
                  "name": "urdu-tts-mcp",
                  "owner": { "login": "creator" },
                  "html_url": "https://github.com/creator/urdu-tts-mcp",
                  "default_branch": "main",
                  "description": "MCP server and CUDA PyTorch pipeline for desktop TTS",
                  "stargazers_count": 420,
                  "license": { "spdx_id": "MIT" },
                  "topics": ["mcp", "tts", "pytorch"]
                },
                {
                  "full_name": "studio/noncomm-voices",
                  "name": "noncomm-voices",
                  "owner": { "login": "studio" },
                  "html_url": "https://github.com/studio/noncomm-voices",
                  "description": "Web JSON API helper",
                  "stargazers_count": 50,
                  "license": { "spdx_id": "CC-BY-NC-4.0" },
                  "topics": ["rest"]
                }
              ]
            }
        """.trimIndent()

        val ghList = AiToolsMarketplaceRepository.parseGitHubSearchJson(ghJson)
        assertEquals(2, ghList.size)
        assertEquals("SAFE", ghList[0].commercialSafety.status)
        assertTrue(ghList[0].desktopAssessment.isDesktopOnly)
        assertEquals("RESTRICTED", ghList[1].commercialSafety.status)
        assertFalse(ghList[1].desktopAssessment.isDesktopOnly)

        val hfJson = """
            [
              {
                "id": "org/urdu-cartoon-diffuser",
                "author": "org",
                "pipeline_tag": "text-to-image",
                "downloads": 12500,
                "tags": ["license:apache-2.0", "safetensors", "diffusers"]
              }
            ]
        """.trimIndent()

        val hfList = AiToolsMarketplaceRepository.parseHuggingFaceModelsJson(hfJson)
        assertEquals(1, hfList.size)
        assertEquals("HUGGINGFACE", hfList[0].source)
        assertEquals("SAFE", hfList[0].commercialSafety.status)
        assertTrue(hfList[0].desktopAssessment.isDesktopOnly)
    }

    @Test
    fun `quota manager resets daily quota cleanly on date rollover`() {
        var currentDay = "2026-12-03"
        val store = FakeQuotaStore()
        val manager = QuotaManager(store = store, todayProvider = { currentDay }, nowMillisProvider = { 1000L })

        manager.consumeUnits(100)
        manager.consumeUnits(50)
        assertEquals(150, manager.getUsedUnits())
        assertTrue(manager.hasQuota(100))

        currentDay = "2026-12-04"
        assertEquals(0, manager.getUsedUnits())
    }

    @Test
    fun `feature truth audit covers all phases including 9C with zero stubs`() {
        val all = FeatureTruthAudit.getAllFeatures()
        assertTrue(all.any { it.filePaths.contains("ApiDiagnosticsEngine.kt") && it.status == FeatureTruthStatus.REAL })
        assertTrue(all.any { it.filePaths.contains("AiToolsMarketplaceRepository.kt") && it.status == FeatureTruthStatus.REAL })
        assertEquals(0, all.count { it.status == FeatureTruthStatus.STUB })
    }
}
