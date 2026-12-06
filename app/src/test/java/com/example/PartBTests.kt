package com.example

import com.example.data.local.AppDatabase
import com.example.data.local.ChannelSnapshotEntity
import com.example.data.local.StoryBankEntity
import com.example.data.local.VideoStatEntity
import com.example.data.network.Snippet
import com.example.data.network.Statistics
import com.example.data.network.VideoItem
import com.example.domain.analyst.AnalystAgent
import com.example.domain.cartoon.CartoonQualityGate
import com.example.domain.cartoon.CharacterPose
import com.example.domain.cartoon.CharacterSpriteLibrary
import com.example.domain.cartoon.EyeExpression
import com.example.domain.cartoon.LipSyncAnalyzer
import com.example.domain.cartoon.MouthViseme
import com.example.domain.cartoon.RigAnimator
import com.example.domain.cartoon.RtlTextHelper
import com.example.domain.cartoon.StoryActorSpec
import com.example.domain.cartoon.SubtitleCue
import com.example.domain.cartoon.UrduStoryEngine
import com.example.domain.research.ViralScoreCalculator
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream

class PartBTests {

    @Test
    fun `1_rtl text helper detects urdu wraps rtl lines and normalizes punctuation`() {
        assertTrue(RtlTextHelper.containsUrduRtl("چچا میاں اور علی کی کہانی"))
        assertFalse(RtlTextHelper.containsUrduRtl("Plain English text 123"))

        val normalized = RtlTextHelper.normalizeUrdu("سچ بولنے سے برکت ہوتی ہے")
        assertTrue("Urdu line should end with Urdu full stop ۔", normalized.endsWith("۔"))

        val wrapped = RtlTextHelper.wrapRtlLines(
            "ایک دن گاؤں میں ننھا علی اور چچا میاں باغ کی طرف جا رہے تھے اور راستے میں ایک بلی ملی",
            maxCharsPerLine = 28
        )
        assertTrue("Long Urdu sentence should wrap into multiple lines", wrapped.size >= 3)
        assertTrue(wrapped.all { it.length <= 28 || !it.contains(" ") })
    }

    @Test
    fun `2_urdu story json deterministic build and round trip parse`() {
        val story = UrduStoryEngine.buildFromScriptDeterministic(
            title = "سچائی کی جیت",
            scriptUrdu = "گاؤں میں علی رہتا تھا۔ علی نے ہمیشہ سچ بولا۔ جنگل میں سب جانور خوش ہو گئے۔",
            videoType = "Short",
            preferredCharacterKeys = listOf("chacha_mian", "ali_kid")
        )

        assertTrue(story.isRtl)
        assertEquals("ur-PK", story.language)
        assertEquals("Short", story.videoType)
        assertTrue(story.scenes.size >= 2)
        assertTrue(story.assetLicenses.isNotEmpty())
        assertTrue(story.assetLicenses.all { it.ownerVerified && it.licenseType == CharacterSpriteLibrary.LICENSE_ORIGINAL })

        val json = UrduStoryEngine.toJsonString(story)
        val parsedRes = UrduStoryEngine.parseStoryJson(json)
        assertTrue("Story JSON round-trip must succeed: ${parsedRes.exceptionOrNull()}", parsedRes.isSuccess)
        val parsed = parsedRes.getOrThrow()
        assertEquals(story.title, parsed.title)
        assertEquals(story.scenes.size, parsed.scenes.size)
        assertEquals(story.characters.toSet(), parsed.characters.toSet())

        val badRes = UrduStoryEngine.parseStoryJson("{ \"title\": \"\", \"scenes\": [] }")
        assertTrue("Empty title/scenes JSON must fail cleanly", badRes.isFailure)
    }

    @Test
    fun `3_character sprite library provides 6 layered rigs with verified licenses`() {
        val rigs = CharacterSpriteLibrary.builtInRigs
        assertEquals(7, rigs.size)
        val expectedKeys = setOf("chacha_mian", "ali_kid", "sara_kid", "sheru_lion", "billo_cat", "mithu_parrot", "original_boy_hero")
        assertEquals(expectedKeys, rigs.map { it.characterKey }.toSet())

        rigs.forEach { rig ->
            assertEquals("Each character rig must define 10 articulated layers", 10, rig.layerNames.size)
            assertEquals(CharacterSpriteLibrary.LICENSE_ORIGINAL, rig.licenseType)
        }

        val licenses = CharacterSpriteLibrary.defaultAssetLicenses(channelId = 7L)
        assertEquals(10, licenses.size) // 7 rigs + audio + bg + sfx
        assertTrue(licenses.all { it.channelId == 7L && it.ownerVerified })
    }

    @Test
    fun `4_rig animator computes walk swing arm gestures blinking and lip sync visemes`() {
        val walker = StoryActorSpec(
            characterKey = "ali_kid",
            xNorm = 0.35f,
            pose = CharacterPose.WALKING,
            emotion = EyeExpression.NORMAL,
            facingRight = true
        )
        val talker = StoryActorSpec(
            characterKey = "chacha_mian",
            xNorm = 0.65f,
            pose = CharacterPose.TALKING,
            emotion = EyeExpression.WISE,
            facingRight = false
        )

        val walkPoses = (0 until 20).map { f ->
            RigAnimator.computeRigPose(f, fps = 15, actor = walker, isSpeaking = false, audioRmsEnvelope = 0f)
        }
        val swingAngles = walkPoses.map { it.walkSwingDeg }.distinct()
        assertTrue("Walking actor should swing legs across frames", swingAngles.size > 5)

        val talkPoses = (0 until 45).map { f ->
            val env = if (f % 3 == 0) 0.02f else if (f % 2 == 0) 0.55f else 0.22f
            RigAnimator.computeRigPose(f, fps = 15, actor = talker, isSpeaking = true, audioRmsEnvelope = env)
        }
        val visemes = talkPoses.map { it.mouthViseme }.toSet()
        assertTrue("Speaking actor must produce multiple mouth visemes", visemes.size >= 3)

        val sawBlink = (0 until 60).any { f ->
            RigAnimator.computeRigPose(f, fps = 15, actor = talker, isSpeaking = false, audioRmsEnvelope = 0f)
                .eyeExpression == EyeExpression.BLINK
        }
        assertTrue("Actor should blink periodically within 4 seconds", sawBlink)
    }

    @Test
    fun `5_lip sync analyzer synthesizes varied speech pcm and decodes stereo 16khz wav`() {
        val pcm = LipSyncAnalyzer.synthesizeSpeechCadencePcm(
            textUrdu = "چچا میاں اور ننھا علی باغ میں جا رہے ہیں",
            durationMs = 4000L,
            pitch = 0.9f,
            sampleRate = 44100
        )
        val envelopes = LipSyncAnalyzer.computeFrameEnvelopes(pcm, sampleRate = 44100, fps = 15)
        assertTrue("Should generate ~60 frame envelopes for 4s at 15fps", envelopes.size in 55..65)

        val visemes = envelopes.mapIndexed { idx, e -> LipSyncAnalyzer.mapRmsToViseme(e, idx) }.toSet()
        assertTrue("Cadenced speech must vary between closed and open mouth shapes", visemes.size >= 2)
        assertTrue("Envelopes must include active loud speech frames", envelopes.maxOrNull()!! > 0.3f)

        // Construct a valid synthetic stereo 16kHz RIFF/WAVE file and decode/resample to 44.1kHz mono
        val srcRate = 16000
        val srcFrames = 1600 // 100ms
        val dataBytes = ByteArray(srcFrames * 4)
        for (i in 0 until srcFrames) {
            val sample = ((kotlin.math.sin(2.0 * Math.PI * 440.0 * i / srcRate) * 12000.0)).toInt()
            // Left channel
            dataBytes[i * 4] = (sample and 0xFF).toByte()
            dataBytes[i * 4 + 1] = ((sample shr 8) and 0xFF).toByte()
            // Right channel
            dataBytes[i * 4 + 2] = (sample and 0xFF).toByte()
            dataBytes[i * 4 + 3] = ((sample shr 8) and 0xFF).toByte()
        }
        val wavBytes = buildWavHeader(srcRate, channels = 2, bitsPerSample = 16, pcmData = dataBytes)
        val decoded = LipSyncAnalyzer.decodeWavToPcm16Mono(wavBytes)
        assertNotNull("Valid WAV must decode cleanly", decoded)
        assertEquals(LipSyncAnalyzer.TARGET_SAMPLE_RATE, decoded!!.sampleRate)
        assertEquals(1, decoded.channels)
        // 100ms at 44100Hz mono 16-bit ≈ 8820 bytes
        assertTrue("Resampled mono PCM size should match 44.1kHz duration", decoded.pcm16Mono.size in 8700..8950)
    }

    @Test
    fun `6_quality gate approves valid cartoon and blocks silent unverified or non rtl assets`() {
        val story = UrduStoryEngine.buildFromScriptDeterministic(
            title = "ایماندار لکڑہارا",
            scriptUrdu = "جنگل میں ایک ایماندار لکڑہارا رہتا تھا۔ سچائی سے ہمیشہ عزت ملتی ہے۔",
            videoType = "Short"
        )
        val pcm = LipSyncAnalyzer.synthesizeSpeechCadencePcm(story.fullNarrationText(), durationMs = 4500L)
        val env = LipSyncAnalyzer.computeFrameEnvelopes(pcm, sampleRate = 44100, fps = 15)
        var cursor = 0L
        val cues = story.scenes.flatMap { sc ->
            sc.dialogues.map { d ->
                val cue = SubtitleCue(sc.sceneNumber, d.speakerKey, d.speakerNameUrdu, d.textUrdu, cursor, cursor + 2000L)
                cursor += 2000L
                cue
            }
        }

        val passReport = CartoonQualityGate.evaluatePreRenderOrAudio(story, pcm, env, cues)
        assertTrue("Valid Urdu cartoon assets must pass Quality Gate: ${passReport.blockingReasonsUrdu}", passReport.passed)
        assertEquals(100, passReport.scoreOutOf100)

        // Block 1: Unverified asset license
        val badLicenseStory = story.copy(
            assetLicenses = story.assetLicenses.map { it.copy(ownerVerified = false) }
        )
        val failLicense = CartoonQualityGate.evaluatePreRenderOrAudio(badLicenseStory, pcm, env, cues)
        assertFalse("Unverified asset license must fail Quality Gate", failLicense.passed)

        // Block 2: Silent PCM audio
        val silentPcm = ByteArray(44100 * 2 * 4) // 4 seconds of zeros
        val silentEnv = LipSyncAnalyzer.computeFrameEnvelopes(silentPcm, 44100, 15)
        val failSilent = CartoonQualityGate.evaluatePreRenderOrAudio(story, silentPcm, silentEnv, cues)
        assertFalse("Silent audio track must fail Quality Gate", failSilent.passed)

        // Block 3: Non-RTL story
        val englishStory = story.copy(
            title = "English Story",
            isRtl = false,
            scenes = story.scenes.map { sc ->
                sc.copy(dialogues = sc.dialogues.map { it.copy(textUrdu = "Only English text here") })
            }
        )
        val failRtl = CartoonQualityGate.evaluatePreRenderOrAudio(englishStory, pcm, env, cues)
        assertFalse("Non-RTL story must fail Quality Gate", failRtl.passed)
    }

    @Test
    fun `7_viral research calculator computes velocity engagement and variety novelty`() {
        val nowMillis = 1_735_000_000_000L
        val publishedIso = java.time.Instant.ofEpochMilli(nowMillis - 10L * 3600_000L).toString() // 10 hours ago

        val pastStories = listOf(
            StoryBankEntity(
                channelId = 1L,
                topic = "Chacha Mian Honest Woodcutter Village Story",
                plot = "Honesty wins",
                hook = "Watch this"
            )
        )

        val duplicateVideo = VideoItem(
            id = "vid_dup",
            snippet = Snippet(
                title = "Chacha Mian Honest Woodcutter Village Story",
                channelTitle = "Kids Studio",
                publishedAt = publishedIso
            ),
            statistics = Statistics(viewCount = "10000", likeCount = "450", commentCount = "50")
        )
        val dupInsight = ViralScoreCalculator.evaluateOutlier(duplicateVideo, pastStories, nowMillis)
        assertEquals(1000.0, dupInsight.viewsPerHour, 1.0)
        assertEquals(5.0, dupInsight.engagementPct, 0.01)
        assertFalse("Duplicate topic must be flagged as non-novel", dupInsight.isNovelTopic)

        val freshVideo = VideoItem(
            id = "vid_fresh",
            snippet = Snippet(
                title = "Billo Cat Learns Sharing Mango Garden",
                channelTitle = "Toon Hub",
                publishedAt = publishedIso
            ),
            statistics = Statistics(viewCount = "25000", likeCount = "1200", commentCount = "50")
        )
        val freshInsight = ViralScoreCalculator.evaluateOutlier(freshVideo, pastStories, nowMillis)
        assertEquals(2500.0, freshInsight.viewsPerHour, 1.0)
        assertEquals(5.0, freshInsight.engagementPct, 0.01)
        assertTrue("Fresh topic must be marked novel", freshInsight.isNovelTopic)
    }

    @Test
    fun `8_real analytics analyst report uses snapshot deltas and honest empty state`() {
        val agent = AnalystAgent()
        val emptyReport = agent.buildRealDailyReport(1L, emptyList(), emptyList())
        assertTrue(emptyReport.summaryUrdu.contains("کوئی حقیقی یوٹیوب ڈیٹا موصول نہیں ہوا"))
        assertEquals(0L, emptyReport.views)
        assertEquals(0L, emptyReport.subsDelta)

        val snaps = listOf(
            ChannelSnapshotEntity(
                channelId = 1L,
                dateIso = "2026-12-04",
                subscribers = 1200,
                totalViews = 50_000,
                videoCount = 20,
                watchHoursEstimate = 410.0,
                shortsViews90d = 30_000,
                dailyViews = 1500,
                dailyWatchMinutes = 600.0,
                avgViewDurationSec = 42.0,
                source = "YOUTUBE_ANALYTICS_API"
            ),
            ChannelSnapshotEntity(
                channelId = 1L,
                dateIso = "2026-12-05",
                subscribers = 1245,
                totalViews = 52_500,
                videoCount = 21,
                watchHoursEstimate = 435.5,
                shortsViews90d = 32_000,
                dailyViews = 2500,
                dailyWatchMinutes = 900.0,
                avgViewDurationSec = 46.0,
                source = "YOUTUBE_ANALYTICS_API"
            )
        )
        val vids = listOf(
            VideoStatEntity(
                channelId = 1L,
                videoId = "abc",
                title = "چچا میاں کا نیا سبق",
                publishedAt = "2026-12-05",
                isShort = true,
                durationSeconds = 45,
                views = 4200,
                likes = 320,
                comments = 18,
                estimatedMinutesWatched = 1800.0,
                avgViewDurationSec = 38.0,
                engagementRatePct = 8.05
            )
        )
        val realReport = agent.buildRealDailyReport(1L, snaps, vids)
        assertEquals(52_500L, realReport.views)
        assertEquals(45L, realReport.subsDelta)
        assertTrue(realReport.summaryUrdu.contains("+45"))
        assertTrue(realReport.whatWorked.contains("چچا میاں کا نیا سبق"))

        // Ensure Room migration 8 -> 9 is defined cleanly
        assertEquals(8, AppDatabase.MIGRATION_8_9.startVersion)
        assertEquals(9, AppDatabase.MIGRATION_8_9.endVersion)
    }

    private fun buildWavHeader(
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int,
        pcmData: ByteArray
    ): ByteArray {
        val out = ByteArrayOutputStream()
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val chunkSize = 36 + pcmData.size

        fun writeIntLe(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
            out.write((v shr 16) and 0xFF)
            out.write((v shr 24) and 0xFF)
        }
        fun writeShortLe(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
        }

        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        writeIntLe(chunkSize)
        out.write("WAVE".toByteArray(Charsets.US_ASCII))
        out.write("fmt ".toByteArray(Charsets.US_ASCII))
        writeIntLe(16) // PCM fmt chunk size
        writeShortLe(1) // PCM format
        writeShortLe(channels)
        writeIntLe(sampleRate)
        writeIntLe(byteRate)
        writeShortLe(blockAlign)
        writeShortLe(bitsPerSample)
        out.write("data".toByteArray(Charsets.US_ASCII))
        writeIntLe(pcmData.size)
        out.write(pcmData)
        return out.toByteArray()
    }
}
