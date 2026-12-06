package com.example.domain.cartoon

import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import java.io.File

data class QualityCheckItem(
    val id: String,
    val labelUrdu: String,
    val passed: Boolean,
    val detailUrdu: String,
    val isBlocking: Boolean = true
)

data class QualityGateReport(
    val passed: Boolean,
    val scoreOutOf100: Int,
    val checks: List<QualityCheckItem>,
    val blockingReasonsUrdu: List<String>
)

/**
 * Automated Quality Gate validating RTL Urdu story structure, asset licenses, non-silent lip-sync audio,
 * subtitle cue alignment, and rendered MP4 MediaCodec container integrity.
 */
object CartoonQualityGate {

    /**
     * Pure-JVM story, asset license, and audio/lip-sync validation (runnable in unit tests & on device).
     */
    fun evaluatePreRenderOrAudio(
        story: UrduStoryJson,
        pcmBytes: ByteArray?,
        frameEnvelopes: FloatArray?,
        subtitleCues: List<SubtitleCue>?,
        sampleRate: Int = LipSyncAnalyzer.TARGET_SAMPLE_RATE
    ): QualityGateReport {
        val checks = mutableListOf<QualityCheckItem>()

        // 1. RTL Urdu Story check
        val hasTitleUrdu = RtlTextHelper.containsUrduRtl(story.title)
        val hasDialogueUrdu = story.scenes.flatMap { it.dialogues }.any { RtlTextHelper.containsUrduRtl(it.textUrdu) }
        val sceneCountOk = story.scenes.size >= 2
        val storyPassed = story.isRtl && sceneCountOk && (hasTitleUrdu || hasDialogueUrdu)
        checks.add(
            QualityCheckItem(
                id = "story_rtl_urdu",
                labelUrdu = "1. اردو RTL کہانی اور سینز",
                passed = storyPassed,
                detailUrdu = if (storyPassed) {
                    "معتبر اردو RTL کہانی (${story.scenes.size} سینز، ${story.characters.size} کردار)۔"
                } else {
                    "کہانی میں کم از کم 2 سینز اور مستند اردو RTL مکالمے/عنوان درکار ہیں۔"
                }
            )
        )

        // 2. Asset License Ownership Check
        val usedKeys = story.characters.map { "rig:$it" }
        val recordedMap = story.assetLicenses.associateBy { it.assetKey }
        val missingOrUnverified = usedKeys.filter { key ->
            val rec = recordedMap[key]
            rec == null || !rec.ownerVerified || rec.licenseType.isBlank()
        }
        val licensePassed = missingOrUnverified.isEmpty() && story.assetLicenses.all { it.ownerVerified && it.licenseType.isNotBlank() }
        checks.add(
            QualityCheckItem(
                id = "asset_licenses",
                labelUrdu = "2. اثاثوں اور میوزک کے لائسنس (Ownership)",
                passed = licensePassed,
                detailUrdu = if (licensePassed) {
                    "تمام ${story.assetLicenses.size} اثاثے/رگز لائسنس یافتہ اور تصدیق شدہ ہیں۔"
                } else {
                    "غیر تصدیق شدہ یا بغیر لائسنس اثاثے: ${missingOrUnverified.joinToString(", ")}"
                }
            )
        )

        // 3. Audio non-silent & duration check (if PCM provided)
        if (pcmBytes != null) {
            val samples = pcmBytes.size / 2
            val durationMs = if (sampleRate > 0) (samples * 1000L) / sampleRate else 0L
            var sumSq = 0.0
            for (i in 0 until samples) {
                val lo = pcmBytes[i * 2].toInt() and 0xFF
                val hi = pcmBytes[i * 2 + 1].toInt()
                val s = ((hi shl 8) or lo) / 32768.0
                sumSq += s * s
            }
            val rms = if (samples > 0) kotlin.math.sqrt(sumSq / samples) else 0.0
            val audioPassed = durationMs >= 3000L && rms > 0.005
            checks.add(
                QualityCheckItem(
                    id = "audio_non_silent",
                    labelUrdu = "3. آڈیو ٹریک اور والیوم (Non-Silent)",
                    passed = audioPassed,
                    detailUrdu = if (audioPassed) {
                        "آڈیو فعال ہے (${durationMs / 1000.0}s، RMS ${"%.3f".format(rms)})۔"
                    } else {
                        "آڈیو ٹریک خاموش یا بہت مختصر ہے (${durationMs}ms، RMS ${"%.4f".format(rms)})۔"
                    }
                )
            )
        }

        // 4. Lip-sync viseme variance check
        if (frameEnvelopes != null) {
            val distinctVisemes = frameEnvelopes.mapIndexed { idx, env ->
                LipSyncAnalyzer.mapRmsToViseme(env, idx)
            }.toSet()
            val lipSyncPassed = distinctVisemes.size >= 2
            checks.add(
                QualityCheckItem(
                    id = "lipsync_variance",
                    labelUrdu = "4. لِپ سنک (Lip-Sync Visemes)",
                    passed = lipSyncPassed,
                    detailUrdu = if (lipSyncPassed) {
                        "${distinctVisemes.size} مختلف ہونٹوں کی حرکات (visemes) ہم آہنگ ہیں۔"
                    } else {
                        "آڈیو سے لِپ سنک میں کوئی تبدیلی نہیں ملی۔"
                    }
                )
            )
        }

        // 5. Subtitle alignment check
        if (subtitleCues != null) {
            val expectedDialogues = story.scenes.sumOf { it.dialogues.size }
            val validOrder = subtitleCues.all { it.endMs > it.startMs && it.textUrdu.isNotBlank() }
            val subPassed = (expectedDialogues == 0 || subtitleCues.size >= expectedDialogues) && validOrder
            checks.add(
                QualityCheckItem(
                    id = "subtitle_alignment",
                    labelUrdu = "5. اردو سب ٹائٹلز کی ہم آہنگی",
                    passed = subPassed,
                    detailUrdu = if (subPassed) {
                        "${subtitleCues.size} سب ٹائٹل کیوز بالکل درست وقت پر سیٹ ہیں۔"
                    } else {
                        "سب ٹائٹل کیوز نامکمل یا ٹائم لائن غلط ہے (${subtitleCues.size}/$expectedDialogues)۔"
                    }
                )
            )
        }

        return summarizeReport(checks)
    }

    /**
     * Full on-device verification including MP4 container, Video/Audio MediaExtractor tracks,
     * aspect ratio matching Short (9:16) vs Long (16:9), and distinct visual frames check.
     */
    fun evaluateRenderedMp4(
        mp4File: File,
        story: UrduStoryJson,
        pcmBytes: ByteArray?,
        frameEnvelopes: FloatArray?,
        subtitleCues: List<SubtitleCue>?
    ): QualityGateReport {
        val base = evaluatePreRenderOrAudio(story, pcmBytes, frameEnvelopes, subtitleCues)
        val checks = base.checks.toMutableList()

        if (!mp4File.exists() || mp4File.length() <= 1024L) {
            checks.add(
                QualityCheckItem(
                    id = "mp4_container",
                    labelUrdu = "6. MP4 ویڈیو فائل کی تصدیق",
                    passed = false,
                    detailUrdu = "MP4 فائل موجود نہیں یا خالی ہے (${mp4File.length()} bytes)۔"
                )
            )
            return summarizeReport(checks)
        }

        val retriever = MediaMetadataRetriever()
        var durationMs = 0L
        var width = 0
        var height = 0
        var hasVideoMeta = false
        var hasAudioMeta = false
        var framesDistinct = false

        try {
            retriever.setDataSource(mp4File.absolutePath)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            hasVideoMeta = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes"
            hasAudioMeta = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"

            if (durationMs > 1500L) {
                val bmpStart = retriever.getFrameAtTime(200_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                val bmpMid = retriever.getFrameAtTime((durationMs * 500L), MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (bmpStart != null && bmpMid != null) {
                    framesDistinct = !bitmapsRoughlyIdentical(bmpStart, bmpMid)
                }
            }
        } catch (_: Exception) {
        } finally {
            try { retriever.release() } catch (_: Exception) {}
        }

        val extractor = MediaExtractor()
        var hasVideoTrack = false
        var hasAudioTrack = false
        try {
            extractor.setDataSource(mp4File.absolutePath)
            for (idx in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(idx).getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) hasVideoTrack = true
                if (mime.startsWith("audio/")) hasAudioTrack = true
            }
        } catch (_: Exception) {
        } finally {
            try { extractor.release() } catch (_: Exception) {}
        }

        val isShort = !story.videoType.equals("Long", ignoreCase = true)
        val aspectOk = if (isShort) height > width else width > height

        val containerOk = durationMs >= 3000L && width > 0 && height > 0 && hasVideoMeta && hasAudioMeta && hasVideoTrack && hasAudioTrack && aspectOk
        checks.add(
            QualityCheckItem(
                id = "mp4_container",
                labelUrdu = "6. MP4 ٹریکس اور ریزولوشن (H.264 + AAC)",
                passed = containerOk,
                detailUrdu = if (containerOk) {
                    "MP4 مکمل درست: ${width}x${height}، ${durationMs / 1000.0}s، ${mp4File.length() / 1024} KB"
                } else {
                    "MP4 ناکام: ${width}x${height}، aspectOk=$aspectOk، video=$hasVideoTrack، audio=$hasAudioTrack"
                }
            )
        )

        checks.add(
            QualityCheckItem(
                id = "visual_motion",
                labelUrdu = "7. اینیمیشن حرکت (Non-Frozen Frames)",
                passed = framesDistinct,
                detailUrdu = if (framesDistinct) {
                    "ویڈیو کے فریمز میں حقیقی اینیمیشن اور حرکت پائی گئی۔"
                } else {
                    "انتباہ: فریمز کے درمیان واضح حرکت نہیں ملی۔"
                },
                isBlocking = false
            )
        )

        return summarizeReport(checks)
    }

    /**
     * Pure-JVM validation for Silent 2D Comedy Gag Script, originality, music/SFX licensing,
     * zero-subtitle/voice compliance, and -18 LUFS music + SFX audio mix.
     */
    fun evaluateSilentComedyPreRender(
        script: SilentGagScriptJson,
        audioResult: MixedComedyAudioResult?,
        pastStories: List<com.example.data.local.StoryBankEntity> = emptyList()
    ): QualityGateReport {
        val checks = mutableListOf<QualityCheckItem>()

        // 1. Silent Comedy Mode structure, gag duration 6-15s, zero text-sentence bubbles, valid resolution
        val gagDurationsOk = script.gags.isNotEmpty() && script.gags.all { it.durationSeconds in 6..15 }
        val minTotalSec = if (script.gags.size >= 3) 20 else 6
        val totalSecOk = script.totalDurationSeconds() >= minTotalSec
        val noDialogueOrSubs = script.silentMode && script.disableVoiceAndSubtitles && !script.hasTextSentencesInBubbles()
        val resW = script.targetWidth()
        val resH = script.targetHeight()
        val resolutionSpecOk = (resW == 1080 && resH == 1920) || (resW == 1920 && resH == 1080)
        val distinctPlates = script.gags.map { it.backgroundSetting.lowercase() }.distinct().size
        val plateVarietyOk = if (script.gags.size >= 3) distinctPlates >= 3 else distinctPlates >= 1
        val propChecklistOk = script.gags.all { it.props.isNotEmpty() }
        val structurePassed = gagDurationsOk && totalSecOk && noDialogueOrSubs && resolutionSpecOk && plateVarietyOk && propChecklistOk
        checks.add(
            QualityCheckItem(
                id = "silent_gag_structure",
                labelUrdu = "1. سائلنٹ کامیڈی گیگ اسکرپٹ، بیک گراؤنڈ پلیٹس ($distinctPlates) اور ریزولوشن",
                passed = structurePassed,
                detailUrdu = if (structurePassed) {
                    "${script.gags.size} گیگز (${script.totalDurationSeconds()}s، ${resW}x${resH}، $distinctPlates مختلف بیک گراؤنڈز، تمام پراپس موجود)۔"
                } else {
                    "اسکرپٹ ناکام: gags=${script.gags.size}, plates=$distinctPlates, propsOk=$propChecklistOk, dur=${script.totalDurationSeconds()}s, silent=${script.silentMode}, ${resW}x${resH}"
                }
            )
        )

        // 2. Originality check vs past stories and self-repetition
        val originality = SilentGagEngine.checkOriginality(script, pastStories)
        checks.add(
            QualityCheckItem(
                id = "silent_originality",
                labelUrdu = "2. اصل گیگ اور کاپی سے پاک جانچ",
                passed = originality.isOriginal,
                detailUrdu = originality.reasonUrdu
            )
        )

        // 3. Strict Music & SFX License Check + Character Rig Licenses
        val musicSfxLic = MusicLicenseGuard.verifyAudioLicenses(script.allAudioLicenses())
        val rigKeysOk = script.characters.all { key ->
            script.rigLicenses.any { it.assetKey == "rig:$key" && it.ownerVerified && it.licenseType.isNotBlank() }
        }
        val licensesPassed = musicSfxLic.allowed && rigKeysOk
        checks.add(
            QualityCheckItem(
                id = "music_sfx_licensing",
                labelUrdu = "3. میوزک، SFX اور کردار لائسنس چیک",
                passed = licensesPassed,
                detailUrdu = if (licensesPassed) {
                    "میوزک (${script.musicLicense.licenseType}) + SFX + ${script.characters.size} رگز مکمل لائسنس یافتہ ہیں۔"
                } else {
                    (musicSfxLic.blockedReasons + if (!rigKeysOk) listOf("کردار رگ لائسنس نامکمل ہے۔") else emptyList()).joinToString(" | ")
                }
            )
        )

        // 4. Audio Mix (~-18 LUFS music bed + timestamped SFX peaks, no clipping)
        if (audioResult != null) {
            val musicLevelOk = audioResult.musicRmsDbfs in -26.0..-12.0
            val sfxActiveOk = audioResult.sfxCuesMixedCount > 0 &&
                audioResult.sfxPeakDbfs > audioResult.musicRmsDbfs + 4.0
            val audioPassed = audioResult.licenseCheck.allowed &&
                audioResult.durationMs >= 6000L &&
                !audioResult.clippingDetected &&
                musicLevelOk &&
                sfxActiveOk
            checks.add(
                QualityCheckItem(
                    id = "comedy_audio_mix",
                    labelUrdu = "4. میوزک (-18 LUFS) + SFX آڈیو مکس",
                    passed = audioPassed,
                    detailUrdu = if (audioPassed) {
                        "میوزک ${"%.1f".format(audioResult.musicRmsDbfs)} dBFS، SFX پیک ${"%.1f".format(audioResult.sfxPeakDbfs)} dBFS (${audioResult.sfxCuesMixedCount} cues) — کلپنگ صفر۔"
                    } else {
                        "آڈیو مکس مسئلہ: music=${"%.1f".format(audioResult.musicRmsDbfs)}dBFS, sfx=${"%.1f".format(audioResult.sfxPeakDbfs)}dBFS, cues=${audioResult.sfxCuesMixedCount}, clip=${audioResult.clippingDetected}"
                    }
                )
            )
        }

        return summarizeReport(checks)
    }

    /**
     * Pure-JVM validation of a full headless Silent 2D Comedy render + 4x3 PNG Contact Sheet.
     */
    fun evaluateSilentComedyHeadlessRender(
        script: SilentGagScriptJson,
        renderRes: HeadlessSilentRenderResult,
        pastStories: List<com.example.data.local.StoryBankEntity> = emptyList()
    ): QualityGateReport {
        val base = evaluateSilentComedyPreRender(script, renderRes.audioResult, pastStories)
        val checks = base.checks.toMutableList()

        val resDurOk = renderRes.width == script.targetWidth() &&
            renderRes.height == script.targetHeight() &&
            renderRes.durationMs >= (if (script.gags.size >= 3) 20_000L else 6_000L)
        checks.add(
            QualityCheckItem(
                id = "render_resolution_duration",
                labelUrdu = "5. ویڈیو ریزولوشن اور دورانیہ",
                passed = resDurOk,
                detailUrdu = if (resDurOk) {
                    "${renderRes.width}x${renderRes.height} @ ${renderRes.fps}fps (${renderRes.durationMs / 1000.0}s)"
                } else {
                    "ریزولوشن/دورانیہ غلط: ${renderRes.width}x${renderRes.height}, ${renderRes.durationMs}ms"
                }
            )
        )

        val framingOk = renderRes.wideShotCharHeightRatio >= 0.25f &&
            renderRes.closeUpCharHeightRatio in 0.55f..0.72f
        val visualsOk = renderRes.charactersVisibleInAllSamples &&
            !renderRes.anyBlankFrames &&
            renderRes.expressionTransitionsDetected &&
            renderRes.facialPixelDeltaBetweenExpressions > 1.0 &&
            framingOk
        checks.add(
            QualityCheckItem(
                id = "visual_frames_and_expressions",
                labelUrdu = "6. کردار، شاٹ سائز (Wide>=25%/CU 55-70%) اور چہرے کے تاثرات",
                passed = visualsOk,
                detailUrdu = if (visualsOk) {
                    "تمام ${renderRes.sampledStats.size} فریمز روشن، Wide=${(renderRes.wideShotCharHeightRatio * 100).toInt()}%, Close-up=${(renderRes.closeUpCharHeightRatio * 100).toInt()}%, Δ=${"%.1f".format(renderRes.facialPixelDeltaBetweenExpressions)}۔"
                } else {
                    "بصری/فریمنگ ناکامی: visible=${renderRes.charactersVisibleInAllSamples}, wide=${renderRes.wideShotCharHeightRatio}, close=${renderRes.closeUpCharHeightRatio}, exprChanged=${renderRes.expressionTransitionsDetected}, Δ=${renderRes.facialPixelDeltaBetweenExpressions}"
                }
            )
        )

        val sheetOk = renderRes.contactSheetPng.exists() && renderRes.contactSheetPng.length() > 1024L
        checks.add(
            QualityCheckItem(
                id = "contact_sheet_png",
                labelUrdu = "7. پری ویو کانٹیکٹ شیٹ (PNG)",
                passed = sheetOk,
                detailUrdu = if (sheetOk) {
                    "کانٹیکٹ شیٹ تیار: ${renderRes.contactSheetPng.name} (${renderRes.contactSheetPng.length() / 1024} KB)"
                } else {
                    "کانٹیکٹ شیٹ PNG موجود نہیں یا خالی ہے۔"
                }
            )
        )

        return summarizeReport(checks)
    }

    /**
     * Full on-device Android verification for Silent 2D Comedy MP4 + Contact Sheet PNG.
     */
    fun evaluateSilentComedyMp4(
        mp4File: File,
        contactSheetFile: File,
        script: SilentGagScriptJson,
        audioResult: MixedComedyAudioResult?,
        pastStories: List<com.example.data.local.StoryBankEntity> = emptyList()
    ): QualityGateReport {
        val base = evaluateSilentComedyPreRender(script, audioResult, pastStories)
        val checks = base.checks.toMutableList()

        if (!mp4File.exists() || mp4File.length() <= 1024L) {
            checks.add(
                QualityCheckItem(
                    id = "silent_mp4_container",
                    labelUrdu = "5. MP4 ویڈیو فائل کی تصدیق",
                    passed = false,
                    detailUrdu = "MP4 فائل موجود نہیں یا خالی ہے (${mp4File.length()} bytes)۔"
                )
            )
            return summarizeReport(checks)
        }

        val retriever = MediaMetadataRetriever()
        var durationMs = 0L
        var width = 0
        var height = 0
        var hasVideoMeta = false
        var hasAudioMeta = false
        var framesDistinct = false
        var nonBlankKeyframes = false

        try {
            retriever.setDataSource(mp4File.absolutePath)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            hasVideoMeta = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes"
            hasAudioMeta = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"

            if (durationMs >= 4000L) {
                val bmpSetup = retriever.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                val bmpTwist = retriever.getFrameAtTime((durationMs * 620L), MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                val bmpReact = retriever.getFrameAtTime((durationMs * 880L), MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (bmpSetup != null && bmpTwist != null && bmpReact != null) {
                    framesDistinct = !bitmapsRoughlyIdentical(bmpSetup, bmpTwist) || !bitmapsRoughlyIdentical(bmpTwist, bmpReact)
                    nonBlankKeyframes = bitmapLumaSpread(bmpSetup) >= 20 &&
                        bitmapLumaSpread(bmpTwist) >= 20 &&
                        bitmapLumaSpread(bmpReact) >= 20
                }
            }
        } catch (_: Exception) {
        } finally {
            try { retriever.release() } catch (_: Exception) {}
        }

        val extractor = MediaExtractor()
        var hasVideoTrack = false
        var hasAudioTrack = false
        try {
            extractor.setDataSource(mp4File.absolutePath)
            for (idx in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(idx).getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) hasVideoTrack = true
                if (mime.startsWith("audio/")) hasAudioTrack = true
            }
        } catch (_: Exception) {
        } finally {
            try { extractor.release() } catch (_: Exception) {}
        }

        val expectedW = script.targetWidth()
        val expectedH = script.targetHeight()
        val isExpectedPortrait = expectedH >= expectedW
        val orientationMatches = if (isExpectedPortrait) height > width else width > height
        val dimsOk = (width == expectedW && height == expectedH) ||
            (orientationMatches && minOf(width, height) >= 480 && maxOf(width, height) >= 800)
        val minDurMs = if (script.gags.size >= 3) 18_000L else 5_500L
        val containerOk = durationMs >= minDurMs && dimsOk && hasVideoMeta && hasAudioMeta && hasVideoTrack && hasAudioTrack
        checks.add(
            QualityCheckItem(
                id = "silent_mp4_container",
                labelUrdu = "5. MP4 کنٹینر اور 1080p ریزولوشن",
                passed = containerOk,
                detailUrdu = if (containerOk) {
                    "${width}x${height}، ${durationMs / 1000.0}s، ${mp4File.length() / 1024} KB (H.264 + AAC)"
                } else {
                    "MP4 ناکام: ${width}x${height} (متوقع ${expectedW}x${expectedH}), dur=${durationMs}ms, v=$hasVideoTrack, a=$hasAudioTrack"
                }
            )
        )

        val visualOk = framesDistinct && nonBlankKeyframes
        checks.add(
            QualityCheckItem(
                id = "silent_visual_motion",
                labelUrdu = "6. اینیمیشن حرکت اور نان بلینک فریمز",
                passed = visualOk,
                detailUrdu = if (visualOk) {
                    "کرداروں کے تاثرات اور حرکت واضح طور پر تبدیل ہو رہے ہیں، کوئی فریم خالی نہیں۔"
                } else {
                    "فریمز منجمد یا خالی پائے گئے (distinct=$framesDistinct, nonBlank=$nonBlankKeyframes)۔"
                }
            )
        )

        val sheetOk = contactSheetFile.exists() && contactSheetFile.length() > 1024L
        checks.add(
            QualityCheckItem(
                id = "silent_contact_sheet",
                labelUrdu = "7. پری ویو کانٹیکٹ شیٹ (PNG)",
                passed = sheetOk,
                detailUrdu = if (sheetOk) {
                    "کانٹیکٹ شیٹ محفوظ: ${contactSheetFile.name}"
                } else {
                    "کانٹیکٹ شیٹ فائل تیار نہیں ہو سکی۔"
                }
            )
        )

        return summarizeReport(checks)
    }

    /**
     * Strict Visual Quality Gate for AI Illustrated Production (Z-Image-Turbo + Wan 2.2):
     * - Rejects RIG_SILENT / LEGACY modes or missing provenance metadata
     * - Verifies downloaded PNG/MP4 binaries exist, have valid magic headers, and unique SHA-256 hashes (no reused cached frames)
     * - Rejects flat/primitive solid-color or stick-figure placeholders via pixel richness & edge density analysis
     * - Validates multi-frame / non-static visual progression and -18 LUFS music + SFX
     */
    fun evaluateAiIllustratedProduction(
        script: SilentGagScriptJson,
        modeUsed: String,
        inferenceStatus: String,
        actualImageModelId: String,
        actualVideoModelId: String,
        providerName: String,
        imageFiles: List<File>,
        videoFiles: List<File>,
        contactSheetFile: File,
        audioResult: MixedComedyAudioResult?,
        mp4File: File? = null,
        verifyMp4Container: Boolean = false
    ): QualityGateReport {
        val checks = mutableListOf<QualityCheckItem>()

        // 1. Provenance & Anti-Fallback Integrity
        val provenanceOk = !modeUsed.contains("RIG", ignoreCase = true) &&
            !modeUsed.contains("LEGACY", ignoreCase = true) &&
            modeUsed != "FREE_AI_FAILED" &&
            inferenceStatus == "SUCCEEDED" &&
            actualImageModelId.isNotBlank() &&
            actualVideoModelId.isNotBlank() &&
            providerName.isNotBlank() &&
            providerName != "NONE"

        checks.add(
            QualityCheckItem(
                id = "ai_mode_provenance",
                labelUrdu = "1. AI انجن کی تصدیق (No Legacy Fallback)",
                passed = provenanceOk,
                detailUrdu = if (provenanceOk) {
                    "Mode=$modeUsed • Image=$actualImageModelId • Video=$actualVideoModelId • Provider=$providerName"
                } else {
                    "AI پائپ لائن ناکام یا Legacy Mode کا پتہ چلا (mode=$modeUsed, status=$inferenceStatus, provider=$providerName)۔"
                }
            )
        )

        // 2. Fresh Downloaded Assets & Duplicate Hash Prevention
        val verification = com.example.domain.freeai.AiIllustratedVideoComposer.verifyFreshAiAssets(
            imageFiles = imageFiles,
            videoFiles = videoFiles,
            requireNonPrimitivePixels = true
        )
        checks.add(
            QualityCheckItem(
                id = "ai_assets_fresh_and_unique",
                labelUrdu = "2. تازہ ڈاؤنلوڈ شدہ AI فریمز اور ویڈیو کلپس",
                passed = verification.valid && verification.distinctImageHashes >= 2,
                detailUrdu = if (verification.valid && verification.distinctImageHashes >= 2) {
                    "${verification.distinctImageHashes} منفرد AI تصاویر + ${videoFiles.size} Wan 2.2 ویڈیو کلپس تصدیق شدہ۔"
                } else {
                    (verification.blockingReasons + if (verification.distinctImageHashes < 2) listOf("کم از کم 2 منفرد AI فریمز درکار ہیں") else emptyList()).joinToString(" | ")
                }
            )
        )

        // 3. Reject Flat / Primitive / Stick-Figure Placeholders
        val richnessStats = verification.verifiedAssets.mapNotNull { it.pixelRichness }
        val anyPrimitive = richnessStats.any { it.looksFlatOrPrimitive }
        val richnessOk = verification.valid && !anyPrimitive
        checks.add(
            QualityCheckItem(
                id = "ai_visual_richness",
                labelUrdu = "3. پروفیشنل AI آرٹ معیار (Anti-Stick/Flat Check)",
                passed = richnessOk,
                detailUrdu = if (richnessOk) {
                    val avgBuckets = if (richnessStats.isNotEmpty()) richnessStats.map { it.colorBucketCount }.average().toInt() else 0
                    "رنگوں اور شیڈنگ کی گہرائی تصدیق شدہ (اوسط Color Buckets=$avgBuckets)۔"
                } else {
                    richnessStats.firstOrNull { it.looksFlatOrPrimitive }?.reason
                        ?: verification.blockingReasons.firstOrNull()
                        ?: "تصاویر سادہ یا خالی پائی گئیں۔"
                }
            )
        )

        // 4. Non-Static Animation Proof
        val nonStaticOk = verification.distinctImageHashes >= 2 && videoFiles.any { it.exists() && it.length() > 1024L }
        checks.add(
            QualityCheckItem(
                id = "ai_non_static_motion",
                labelUrdu = "4. متحرک اینیمیشن اور کثیر فریم تبدیلی",
                passed = nonStaticOk,
                detailUrdu = if (nonStaticOk) {
                    "متحرک ویڈیو کلپ + ${verification.distinctImageHashes} مختلف فریمز موجود ہیں۔"
                } else {
                    "جامد تصویر یا ویڈیو کلپ غائب ہے (static frame rejected)۔"
                }
            )
        )

        // 5. -18 LUFS Original Comedy Music + Synced SFX
        if (audioResult != null) {
            val musicLevelOk = audioResult.musicRmsDbfs in -26.0..-12.0
            val sfxActiveOk = audioResult.sfxCuesMixedCount > 0 &&
                audioResult.sfxPeakDbfs > audioResult.musicRmsDbfs + 4.0
            val audioPassed = audioResult.licenseCheck.allowed &&
                audioResult.durationMs >= 6000L &&
                !audioResult.clippingDetected &&
                musicLevelOk &&
                sfxActiveOk
            checks.add(
                QualityCheckItem(
                    id = "comedy_audio_mix",
                    labelUrdu = "5. میوزک (-18 LUFS) + SFX آڈیو مکس",
                    passed = audioPassed,
                    detailUrdu = if (audioPassed) {
                        "میوزک ${"%.1f".format(audioResult.musicRmsDbfs)} dBFS، SFX پیک ${"%.1f".format(audioResult.sfxPeakDbfs)} dBFS (${audioResult.sfxCuesMixedCount} cues)۔"
                    } else {
                        "آڈیو مکس مسئلہ: music=${"%.1f".format(audioResult.musicRmsDbfs)}dBFS, sfx=${"%.1f".format(audioResult.sfxPeakDbfs)}dBFS"
                    }
                )
            )
        }

        // 6. Contact Sheet PNG
        val sheetOk = contactSheetFile.exists() && contactSheetFile.length() > 1024L
        checks.add(
            QualityCheckItem(
                id = "ai_contact_sheet_png",
                labelUrdu = "6. AI کانٹیکٹ شیٹ (PNG)",
                passed = sheetOk,
                detailUrdu = if (sheetOk) {
                    "کانٹیکٹ شیٹ تیار: ${contactSheetFile.name} (${contactSheetFile.length() / 1024} KB)"
                } else {
                    "AI کانٹیکٹ شیٹ موجود نہیں یا خالی ہے۔"
                }
            )
        )

        // 7. On-device Final MP4 Container + Full-Bleed Resolution
        if (verifyMp4Container && mp4File != null) {
            var width = 0
            var height = 0
            var durationMs = 0L
            var hasVideo = false
            var hasAudio = false
            var framesDistinct = false
            if (mp4File.exists() && mp4File.length() > 1024L) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(mp4File.absolutePath)
                    durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    hasVideo = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes"
                    hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
                    if (durationMs >= 2000L) {
                        val b1 = retriever.getFrameAtTime(300_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        val b2 = retriever.getFrameAtTime(durationMs * 600L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        if (b1 != null && b2 != null) {
                            framesDistinct = !bitmapsRoughlyIdentical(b1, b2)
                        }
                    }
                } catch (_: Exception) {
                } finally {
                    try { retriever.release() } catch (_: Exception) {}
                }
            }
            val expectedPortrait = script.targetHeight() >= script.targetWidth()
            val orientationOk = if (expectedPortrait) height > width else width > height
            val mp4Ok = durationMs >= 5_500L && orientationOk && hasVideo && hasAudio && framesDistinct
            checks.add(
                QualityCheckItem(
                    id = "ai_mp4_container",
                    labelUrdu = "7. حتمی AI MP4 کنٹینر (H.264 + AAC)",
                    passed = mp4Ok,
                    detailUrdu = if (mp4Ok) {
                        "${width}x${height}، ${durationMs / 1000.0}s، ${mp4File.length() / 1024} KB، حرکت تصدیق شدہ"
                    } else {
                        "MP4 ناکام: ${width}x${height}، dur=${durationMs}ms، v=$hasVideo، a=$hasAudio، motion=$framesDistinct"
                    }
                )
            )
        }

        return summarizeReport(checks)
    }

    private fun bitmapLumaSpread(bmp: Bitmap): Int {
        var minL = 255
        var maxL = 0
        val stepX = (bmp.width / 16).coerceAtLeast(1)
        val stepY = (bmp.height / 16).coerceAtLeast(1)
        var y = 0
        while (y < bmp.height) {
            var x = 0
            while (x < bmp.width) {
                val p = bmp.getPixel(x, y)
                val l = (((p ushr 16) and 0xFF) + ((p ushr 8) and 0xFF) + (p and 0xFF)) / 3
                if (l < minL) minL = l
                if (l > maxL) maxL = l
                x += stepX
            }
            y += stepY
        }
        return maxL - minL
    }

    private fun bitmapsRoughlyIdentical(a: Bitmap, b: Bitmap): Boolean {
        val w = minOf(a.width, b.width)
        val h = minOf(a.height, b.height)
        if (w <= 0 || h <= 0) return false
        var diffCount = 0
        val stepX = (w / 10).coerceAtLeast(1)
        val stepY = (h / 10).coerceAtLeast(1)
        var x = stepX
        while (x < w) {
            var y = stepY
            while (y < h) {
                if (a.getPixel(x, y) != b.getPixel(x, y)) {
                    diffCount++
                    if (diffCount >= 5) return false
                }
                y += stepY
            }
            x += stepX
        }
        return true
    }

    private fun summarizeReport(checks: List<QualityCheckItem>): QualityGateReport {
        val passedCount = checks.count { it.passed }
        val score = if (checks.isEmpty()) 0 else ((passedCount * 100) / checks.size)
        val blockers = checks.filter { it.isBlocking && !it.passed }.map { "${it.labelUrdu}: ${it.detailUrdu}" }
        return QualityGateReport(
            passed = blockers.isEmpty(),
            scoreOutOf100 = score,
            checks = checks,
            blockingReasonsUrdu = blockers
        )
    }
}

