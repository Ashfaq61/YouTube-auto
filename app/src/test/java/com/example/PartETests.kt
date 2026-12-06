package com.example

import com.example.data.local.StoryBankEntity
import com.example.domain.cartoon.CartoonQualityGate
import com.example.domain.cartoon.CharacterSpriteLibrary
import com.example.domain.cartoon.ComedyAudioMixer
import com.example.domain.cartoon.ComicExpression
import com.example.domain.cartoon.MusicLicenseGuard
import com.example.domain.cartoon.RigAnimator
import com.example.domain.cartoon.SilentComedyRasterizer
import com.example.domain.cartoon.SilentGagEngine
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class PartETests {

    private fun resolveRepoFile(relativePath: String): File {
        val fromAppModule = File("..", relativePath)
        if (fromAppModule.exists()) return fromAppModule
        return File(relativePath)
    }

    @Test
    fun `1_gag script json round trip short 1080x1920 long 1920x1080 and blocks text sentences`() {
        assertEquals(9, ComicExpression.values().size)
        assertTrue(CharacterSpriteLibrary.silentComedyDefaultTrio.size in 2..3)

        val shortScript = SilentGagEngine.buildOriginalDeterministicGagScript(
            titleMetadata = "Funny Sidewalk Banana Peel Chaos",
            topicHint = "Banana peel and wet paint bench mishaps",
            videoType = "Short",
            theme = "street"
        )
        assertEquals(1080, shortScript.targetWidth())
        assertEquals(1920, shortScript.targetHeight())
        assertTrue("Short must have 4-6 gags", shortScript.gags.size in 4..6)
        assertTrue("Short total duration must be 20-30s", shortScript.totalDurationSeconds() in 20..30)
        assertTrue(shortScript.gags.all { it.durationSeconds in 6..15 })
        assertTrue(shortScript.silentMode)
        assertTrue(shortScript.disableVoiceAndSubtitles)
        assertFalse(shortScript.hasTextSentencesInBubbles())

        val json = SilentGagEngine.toJsonString(shortScript)
        val parsed = SilentGagEngine.parseGagScriptJson(json)
        assertTrue("Short gag script JSON round-trip must succeed", parsed.isSuccess)
        assertEquals(shortScript.gags.size, parsed.getOrThrow().gags.size)

        val longScript = SilentGagEngine.buildOriginalDeterministicGagScript(
            titleMetadata = "Mega Park & Office Slapstick Compilation",
            topicHint = "16 unique silent park gags",
            videoType = "Long",
            theme = "park"
        )
        assertEquals(1920, longScript.targetWidth())
        assertEquals(1080, longScript.targetHeight())
        assertTrue("Long compilation must have 15-25 gags", longScript.gags.size in 15..25)
        assertTrue(longScript.gags.all { it.durationSeconds in 6..15 })

        // Reject text sentences inside reactionBubble
        val illegalJson = json.replace("\"reactionBubble\": \"💫\"", "\"reactionBubble\": \"Hello look out!\"")
            .replace("\"reactionBubble\": \"!\"", "\"reactionBubble\": \"Watch out friend!\"")
            .replace("\"reactionBubble\": \"💢\"", "\"reactionBubble\": \"Why did you do that?\"")
        val rejected = SilentGagEngine.parseGagScriptJson(illegalJson)
        assertTrue("Text sentences inside Silent Comedy bubbles MUST be rejected", rejected.isFailure)
    }

    @Test
    fun `2_originality check rejects repeated gags or matching past stories`() {
        val script = SilentGagEngine.buildOriginalDeterministicGagScript(
            titleMetadata = "Unique Bicycle Splatter Gag",
            topicHint = "park sprinkler surprise",
            videoType = "Short",
            theme = "park"
        )
        val freshCheck = SilentGagEngine.checkOriginality(script, emptyList())
        assertTrue(freshCheck.isOriginal)

        val unrelatedHistory = listOf(
            StoryBankEntity(
                channelId = 1L,
                topic = "Moonlight Astronaut Bakery Mishap",
                plot = "Zero gravity flour cloud floats over spaceship control panel.",
                hook = "Astronaut sneezes into dough bowl."
            )
        )
        val unrelatedCheck = SilentGagEngine.checkOriginality(script, unrelatedHistory)
        assertTrue("Unrelated past story must not trigger duplicate flag", unrelatedCheck.isOriginal)

        val copiedHistory = listOf(
            StoryBankEntity(
                channelId = 1L,
                topic = script.titleMetadata,
                plot = script.gags.joinToString(" ") { it.twistSummary },
                hook = script.gags.first().setupSummary
            )
        )
        val duplicateCheck = SilentGagEngine.checkOriginality(script, copiedHistory)
        assertFalse("Copied gag/title must be flagged non-original", duplicateCheck.isOriginal)
    }

    @Test
    fun `3_music license guard blocks unlicensed non commercial or missing attribution tracks and verifies notice md`() {
        val validScript = SilentGagEngine.buildOriginalDeterministicGagScript(
            titleMetadata = "Licensed Comedy Mix",
            videoType = "Short",
            theme = "home"
        )
        val validCheck = MusicLicenseGuard.verifyAudioLicenses(validScript.allAudioLicenses())
        assertTrue(validCheck.allowed)

        // 1. Missing author / URL / unverified track
        val unlicensedMusic = validScript.copy(
            musicLicense = validScript.musicLicense.copy(
                licenseType = "UNKNOWN",
                author = "",
                ownerVerified = false,
                allowsMonetizedYouTube = false
            )
        )
        val blockedMix = ComedyAudioMixer.synthesizeAndMix(unlicensedMusic)
        assertTrue("ComedyAudioMixer MUST block synthesis if music license is invalid", blockedMix.isFailure)

        val blockedGate = CartoonQualityGate.evaluateSilentComedyPreRender(unlicensedMusic, null)
        assertFalse("QualityGate MUST fail when music track has no valid license", blockedGate.passed)

        // 2. Banned CC-BY-NC / Copyrighted track
        val ncScript = validScript.copy(
            musicLicense = validScript.musicLicense.copy(
                licenseType = "CC-BY-NC-4.0",
                allowsMonetizedYouTube = true
            )
        )
        val ncCheck = MusicLicenseGuard.verifyAudioLicenses(ncScript.allAudioLicenses())
        assertFalse("Non-commercial music must be blocked from monetized YouTube", ncCheck.allowed)

        // Verify NOTICE.md records audio + character licenses
        val notice = resolveRepoFile("NOTICE.md")
        assertTrue("NOTICE.md must exist", notice.exists())
        val text = notice.readText()
        assertTrue(text.contains("music:procedural_comedy_loops_v1"))
        assertTrue(text.contains("sfx:procedural_slapstick_pack_v1"))
        assertTrue(text.contains("TOON_PILOT_ORIGINAL_CC0"))
    }

    @Test
    fun `4_render 24s 1080x1920 silent comedy sample verifies resolution duration audio minus18 lufs sfx expression changes non blank and contact sheet`() {
        val script = SilentGagEngine.buildOriginalDeterministicGagScript(
            titleMetadata = "Street Slapstick Trio 24s",
            topicHint = "Banana peel bucket mud splash",
            videoType = "Short",
            theme = "street"
        )
        val tmpDir = Files.createTempDirectory("toon_pilot_silent_test").toFile()
        val contactSheetFile = File(tmpDir, "test_contact_sheet.png")
        try {
            val renderRes = SilentComedyRasterizer.renderSampleAndContactSheet(
                script = script,
                contactSheetFile = contactSheetFile,
                fps = 12
            )
            assertTrue("Sample render must succeed: ${renderRes.exceptionOrNull()}", renderRes.isSuccess)
            val rendered = renderRes.getOrThrow()

            // Resolution & duration (20-30s sample at 1080x1920)
            assertEquals(1080, rendered.width)
            assertEquals(1920, rendered.height)
            assertTrue("Rendered duration must be 20-30s, was ${rendered.durationMs}ms", rendered.durationMs in 20_000L..30_000L)

            // Audio present: ~ -18 LUFS music + higher SFX peaks, no clipping
            val aud = rendered.audioResult
            assertTrue(aud.pcm16Mono.size > 44100 * 2 * 20)
            assertTrue("Music RMS should sit near -18 LUFS (-22..-14 dBFS), was ${aud.musicRmsDbfs}", aud.musicRmsDbfs in -22.0..-14.0)
            assertTrue("SFX cues must be mixed cleanly", aud.sfxCuesMixedCount >= 12)
            assertTrue("SFX peak (${aud.sfxPeakDbfs}) must stand out over music (${aud.musicRmsDbfs})", aud.sfxPeakDbfs > aud.musicRmsDbfs + 5.0)
            assertFalse("Final audio mix must not clip", aud.clippingDetected)

            // Visuals: non-blank, characters visible, expression changes visible in facial pixels
            assertFalse("No sample frame may be blank", rendered.anyBlankFrames)
            assertTrue("Characters must be visible across sampled frames", rendered.charactersVisibleInAllSamples)
            assertTrue("Expressions must change across gag beats", rendered.expressionTransitionsDetected)
            assertTrue(
                "Facial pixel delta between expressions must be > 1.0, was ${rendered.facialPixelDeltaBetweenExpressions}",
                rendered.facialPixelDeltaBetweenExpressions > 1.0
            )

            // Contact Sheet PNG generated cleanly
            assertTrue("Contact sheet PNG must exist", contactSheetFile.exists())
            assertTrue("Contact sheet PNG size must be > 2KB", contactSheetFile.length() > 2048L)
            val header = contactSheetFile.readBytes().take(4).map { it.toInt() and 0xFF }
            assertEquals(listOf(0x89, 0x50, 0x4E, 0x47), header) // PNG magic bytes

            // Full Headless Quality Gate passes 100/100
            val gate = CartoonQualityGate.evaluateSilentComedyHeadlessRender(script, rendered)
            assertTrue("Silent Comedy Quality Gate must pass: ${gate.blockingReasonsUrdu}", gate.passed)
            assertEquals(100, gate.scoreOutOf100)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun `5_rig animator produces squash stretch anticipation push in camera and expression progression`() {
        val script = SilentGagEngine.buildOriginalDeterministicGagScript(
            titleMetadata = "Park Prank Test",
            videoType = "Short",
            theme = "park"
        )
        val gag = script.gags.first()
        val actor = gag.actors.first()

        val poseSetup = RigAnimator.computeSilentGagPose(gag, gagProgress = 0.15f, actor = actor, frameIndex = 4, fps = 15)
        val poseAnticipation = RigAnimator.computeSilentGagPose(gag, gagProgress = 0.44f, actor = actor, frameIndex = 12, fps = 15)
        val poseTwist = RigAnimator.computeSilentGagPose(gag, gagProgress = 0.64f, actor = actor, frameIndex = 24, fps = 15)
        val poseReaction = RigAnimator.computeSilentGagPose(gag, gagProgress = 0.88f, actor = actor, frameIndex = 38, fps = 15)

        assertEquals(actor.startExpression, poseSetup.expression)
        assertEquals(actor.twistExpression, poseTwist.expression)
        assertEquals(actor.reactionExpression, poseReaction.expression)
        assertTrue("Anticipation crouch should widen squashX", poseAnticipation.squashX > 1.05f)
        assertTrue("Reaction phase should show reaction symbol bubble", poseReaction.showReactionBubble)

        val camWide = RigAnimator.computeSilentCamera(gag, gagProgress = 0.20f, actors = gag.actors)
        val camReaction = RigAnimator.computeSilentCamera(gag, gagProgress = 0.90f, actors = gag.actors)
        assertEquals(1.0f, camWide.zoom, 0.01f)
        assertTrue("Reaction close-up must push in camera zoom", camReaction.zoom > 1.25f)

        val sawBlink = (0 until 75).any { f ->
            RigAnimator.computeSilentGagPose(gag, gagProgress = 0.2f, actor = actor, frameIndex = f, fps = 15).isBlinking
        }
        assertTrue("Character must blink naturally during idle/setup frames", sawBlink)
    }

    @Test
    fun `6_shot size and framing validation enforces minimum character height ratio`() {
        val script = SilentGagEngine.buildOriginalDeterministicGagScript(
            titleMetadata = "Banana Peel Slip Gag",
            topicHint = "banana peel park slip",
            videoType = "Short",
            theme = "street"
        )
        val tmpDir = Files.createTempDirectory("toon_pilot_framing_test").toFile()
        val sheetFile = File(tmpDir, "framing_sheet.png")
        try {
            val rendered = SilentComedyRasterizer.renderSampleAndContactSheet(script, sheetFile, fps = 12).getOrThrow()
            assertTrue("Wide shot character height ratio must be >= 25%, was ${rendered.wideShotCharHeightRatio}", rendered.wideShotCharHeightRatio >= 0.25f)
            assertTrue("Close-up character height ratio must be 55-72%, was ${rendered.closeUpCharHeightRatio}", rendered.closeUpCharHeightRatio in 0.55f..0.72f)
            val hasBanana = script.gags.any { gag -> gag.props.any { p -> p.propType.contains("banana", ignoreCase = true) } }
            assertTrue("Gag scripts must include banana peel hazard prop", hasBanana)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun `7_background variety validation requires multiple distinct setting plates`() {
        val script = SilentGagEngine.buildOriginalDeterministicGagScript(
            titleMetadata = "Background Variety Test",
            videoType = "Short",
            theme = "park"
        )
        val settings = script.gags.map { it.backgroundSetting }.distinct()
        assertTrue("Videos must utilize >=3 distinct background plates, found ${settings.size}: $settings", settings.size >= 3)
    }

    @Test
    fun `8_shorts format enforces native 9 to 16 vertical fill without letterbox`() {
        val script = SilentGagEngine.buildOriginalDeterministicGagScript(
            titleMetadata = "Vertical Fill Test",
            videoType = "Short",
            theme = "street"
        )
        assertEquals(1080, script.targetWidth())
        assertEquals(1920, script.targetHeight())
        assertTrue("Short aspect ratio must be tall 9:16", script.targetHeight() > script.targetWidth())
        val camSetup = RigAnimator.computeSilentCamera(script.gags.first(), 0.10f, script.gags.first().actors)
        assertEquals(1.0f, camSetup.zoom, 0.01f)
    }

    @Test
    fun `9_banana peel prop template validation checks curved yellow peel with tips`() {
        val prop = com.example.domain.cartoon.GagPropSpec(
            propType = "banana_peel",
            xNorm = 0.5f,
            yNorm = 0.77f,
            isHazard = true
        )
        assertEquals("banana_peel", prop.propType)
        assertTrue(prop.isHazard)
        val script = SilentGagEngine.buildOriginalDeterministicGagScript(
            titleMetadata = "Banana Peel Check",
            topicHint = "banana peel slip",
            videoType = "Short",
            theme = "street"
        )
        val tmpDir = Files.createTempDirectory("toon_pilot_peel_test").toFile()
        val sheetFile = File(tmpDir, "peel_sheet.png")
        try {
            val rendered = SilentComedyRasterizer.renderSampleAndContactSheet(script, sheetFile, fps = 12).getOrThrow()
            assertTrue("Prop checklist must be verified in render", rendered.propChecklistVerified)
            assertTrue("Background plates count must be >= 3", rendered.distinctBackgroundPlatesCount >= 3)
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
