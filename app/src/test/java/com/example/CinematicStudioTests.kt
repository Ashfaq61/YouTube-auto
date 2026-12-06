package com.example

import com.example.domain.cinematic.*
import com.example.domain.universal.*
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class CinematicStudioTests {

    @Test
    fun universalProductionManager_routesRequestsCorrectly() {
        val docDecision = UniversalProductionManager.routeRequest("Documentary about the 1903 Wright Brothers flight at Kitty Hawk")
        assertEquals(ProductionEngineTarget.CINEMATIC_FILM, docDecision.targetEngine)
        assertEquals(0.0, docDecision.estimatedCostUsd, 0.001)

        val crimeDecision = UniversalProductionManager.routeRequest("True crime investigation with evidence strings and maps")
        assertEquals(ProductionEngineTarget.CINEMATIC_FILM, crimeDecision.targetEngine)

        val gagDecision = UniversalProductionManager.routeRequest("Funny banana peel slip comedy cartoon")
        assertEquals(ProductionEngineTarget.SILENT_2D_COMEDY, gagDecision.targetEngine)

        val cartoonDecision = UniversalProductionManager.routeRequest("AI illustrated cartoon story with Wan animation")
        assertEquals(ProductionEngineTarget.AI_CARTOON, cartoonDecision.targetEngine)

        val browserDecision = UniversalProductionManager.routeRequest("Search websites and discover free AI generation sites")
        assertEquals(ProductionEngineTarget.AI_WEB_BROWSER, browserDecision.targetEngine)
    }

    @Test
    fun cinematicResearchAgent_validatesLicensesCorrectly() {
        assertTrue(CinematicResearchAgent.isLicenseCommercialSafe("Public domain"))
        assertTrue(CinematicResearchAgent.isLicenseCommercialSafe("PD-US"))
        assertTrue(CinematicResearchAgent.isLicenseCommercialSafe("CC0 1.0 Universal"))
        assertTrue(CinematicResearchAgent.isLicenseCommercialSafe("CC BY 4.0"))
        assertTrue(CinematicResearchAgent.isLicenseCommercialSafe("CC BY-SA 3.0"))

        assertFalse(CinematicResearchAgent.isLicenseCommercialSafe("CC BY-NC 4.0"))
        assertFalse(CinematicResearchAgent.isLicenseCommercialSafe("CC BY-ND 4.0"))
        assertFalse(CinematicResearchAgent.isLicenseCommercialSafe("All rights reserved"))
        assertFalse(CinematicResearchAgent.isLicenseCommercialSafe("Unverified rights"))
    }

    @Test
    fun cinematicResearchAgent_linterCatchesIssues() {
        val badScript = """{
  "title": "Bad Script",
  "takes": [
    {
      "take": "T01_open",
      "lines": [
        {"id": 1, "text": "In 1900 it began.", "spoken": "In nineteen hundred it began.", "hero": "title", "typed": "1900"}
      ]
    },
    {
      "take": "T02_development",
      "lines": [
        {"id": 2, "text": "In 1940 a very long sentence that has way more than twenty two words in order to trigger the line length linter check and enforce conciseness.", "spoken": "In nineteen forty something happened.", "hero": "hero", "typed": ""},
        {"id": 3, "text": "In 1910 something happened earlier.", "spoken": "In 1910 digits here.", "hero": "", "typed": ""}
      ]
    }
  ]
}"""
        val result = CinematicResearchAgent.lintScript(badScript)
        assertFalse(result.isValid)
        val allWarnings = result.warnings.joinToString("\n")
        assertTrue(allWarnings.contains("words"))
        assertTrue(allWarnings.contains("no hero"))
        assertTrue(allWarnings.contains("digits in spoken"))
        assertTrue(allWarnings.contains("1910 steps back in time after 1940"))
    }

    @Test
    fun cinematicProjectExporter_createsValidBundleAndPreservesMitNotice() {
        val tmpDir = File(System.getProperty("java.io.tmpdir"), "test_cinematic_export_${System.currentTimeMillis()}")
        try {
            val scriptJson = CinematicResearchAgent.generateDefaultScript("Apollo 11", CinematicGenre.HISTORICAL)
            val bundle = CinematicProjectExporter.exportProjectBundle(tmpDir, "Apollo 11", scriptJson, "wall")

            assertTrue(bundle.containsKey("scriptJson"))
            assertTrue(bundle.containsKey("scenePy"))
            assertTrue(File(tmpDir, "script.json").exists())
            assertTrue(File(tmpDir, "scene.py").exists())
            assertTrue(File(tmpDir, "photos.json").exists())
            assertTrue(File(tmpDir, "map.json").exists())
            assertTrue(File(tmpDir, "credits.md").exists())
            assertTrue(File(tmpDir, "NOTICE.md").exists())

            val noticeContent = File(tmpDir, "NOTICE.md").readText()
            assertTrue(noticeContent.contains("MIT License"))
            assertTrue(noticeContent.contains("Copyright (c) 2026 exploraX"))
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun cinematicRenderClient_handlesMockServerSuccessAndFailure() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val baseUrl = server.url("").toString().trimEnd('/')
            val client = CinematicRenderClient(baseUrl)

            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"engine":"Moh4696/cinematic-skill","skiaAvailable":true,"ffmpegAvailable":true}"""))
            val health = client.checkHealth()
            assertTrue(health["ok"] as Boolean)

            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true,"projectDir":"/tmp/proj","mp4Path":"/tmp/proj/out/draft.mp4","contactSheetPath":"/tmp/proj/strip.jpg","srtPath":"/tmp/proj/c.srt","creditsPath":"/tmp/proj/credits.md"}"""))
            val renderRes = client.renderProject(File("/tmp/proj"))
            assertTrue(renderRes.ok)
            assertEquals("/tmp/proj/out/draft.mp4", renderRes.mp4Path)
            assertEquals("/tmp/proj/strip.jpg", renderRes.contactSheetPath)

            server.enqueue(MockResponse().setResponseCode(500).setBody("""{"ok":false,"error":"Worker crash"}"""))
            val failRes = client.renderProject(File("/tmp/proj"))
            assertFalse(failRes.ok)
            assertEquals("Worker crash", failRes.error)
        } finally {
            server.shutdown()
        }
    }
}
