package com.example.domain.cartoon

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import com.example.domain.freeai.AiIllustratedVideoComposer
import com.example.domain.freeai.AiProductionExecutionResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import kotlin.math.sin

data class CartoonRenderResult(
    val mp4File: File,
    val totalFrames: Int,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val fps: Int,
    val audioProviderLabel: String,
    val qualityGate: QualityGateReport
)

data class SilentComedyRenderResult(
    val mp4File: File,
    val contactSheetFile: File,
    val totalFrames: Int,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val fps: Int,
    val audioSummary: MixedComedyAudioResult?,
    val qualityGate: QualityGateReport,
    val modeUsed: String = "RIG_SILENT",
    val fallbackReason: String = ""
)

/**
 * Full on-device 2D Cartoon MP4 renderer combining:
 * - Layered parallax backgrounds + 10-layer character rigs (RigAnimator + LayeredCartoonCanvasDrawer)
 * - Silent 2D Comedy Mode (1080x1920 / 1920x1080, procedural -18 LUFS music + SFX, contact sheet PNG, NO TTS/subtitles)
 * - Legacy Urdu TTS + lip-sync mode (when explicitly selected)
 * - Hardware/Platform H.264 AVC + AAC MP4 muxing via MediaCodec + MediaMuxer
 * - CartoonQualityGate enforcement
 */
class CartoonRenderer(private val context: Context) {

    private val voiceEngine = UrduVoiceLipSyncEngine(context)
    private val drawer = LayeredCartoonCanvasDrawer()
    private val subtitleRenderer = UrduSubtitleRenderer(context)

    /**
     * Composes genuine AI-generated PNG keyframes (Z-Image-Turbo) + Wan 2.2 MP4 frames
     * with -18 LUFS original music + synchronized SFX into full-bleed H.264/AAC MP4.
     * Strictly NEVER invokes LayeredCartoonCanvasDrawer, RigAnimator, or SilentComedyRasterizer.
     */
    suspend fun renderAiIllustratedMp4(
        script: SilentGagScriptJson,
        aiExecution: AiProductionExecutionResult,
        outputMp4File: File,
        contactSheetFile: File,
        workDir: File,
        fps: Int = 18,
        onProgress: suspend (percent: Int, stageUrdu: String) -> Unit = { _, _ -> }
    ): SilentComedyRenderResult = withContext(Dispatchers.IO) {
        workDir.mkdirs()
        outputMp4File.parentFile?.mkdirs()
        contactSheetFile.parentFile?.mkdirs()

        val width = script.targetWidth()
        val height = script.targetHeight()
        val allImages = listOfNotNull(aiExecution.characterSheetFile) +
            aiExecution.backgroundPlateFiles +
            aiExecution.sceneKeyframeFiles
        val allVideos = aiExecution.generatedVideoFiles

        onProgress(5, "AI تصاویر اور Wan 2.2 ویڈیو کلپس کی تصدیق ہو رہی ہے...")
        val preMix = ComedyAudioMixer.synthesizeAndMix(script)
        val audioResult = preMix.getOrNull()

        if (!aiExecution.success || audioResult == null) {
            val failedGate = CartoonQualityGate.evaluateAiIllustratedProduction(
                script = script,
                modeUsed = aiExecution.modeUsed.ifBlank { "FREE_AI_FAILED" },
                inferenceStatus = aiExecution.inferenceStatus,
                actualImageModelId = aiExecution.actualImageModelId,
                actualVideoModelId = aiExecution.actualVideoModelId,
                providerName = aiExecution.providerName,
                imageFiles = allImages,
                videoFiles = allVideos,
                contactSheetFile = contactSheetFile,
                audioResult = audioResult,
                mp4File = null,
                verifyMp4Container = false
            )
            return@withContext SilentComedyRenderResult(
                mp4File = outputMp4File,
                contactSheetFile = contactSheetFile,
                totalFrames = 0,
                durationMs = 0L,
                width = width,
                height = height,
                fps = fps,
                audioSummary = audioResult,
                qualityGate = failedGate,
                modeUsed = "FREE_AI_FAILED",
                fallbackReason = aiExecution.errorReason.ifBlank { preMix.exceptionOrNull()?.localizedMessage ?: "AI production failed" }
            )
        }

        // Decode downloaded AI video motion frames + high-res AI keyframe PNGs
        onProgress(15, "AI کی فریمز اور Wan 2.2 فریمز لوڈ ہو رہے ہیں...")
        val decodedVideoFrames = extractFramesFromAiVideoClips(allVideos, maxFramesPerClip = 24)
        val decodedKeyframes = (aiExecution.sceneKeyframeFiles + aiExecution.backgroundPlateFiles + listOfNotNull(aiExecution.characterSheetFile))
            .mapNotNull { file ->
                try { BitmapFactory.decodeFile(file.absolutePath) } catch (_: Exception) { null }
            }
        val visualPool = (decodedVideoFrames + decodedKeyframes).filter { it.width > 0 && it.height > 0 }

        if (visualPool.isEmpty()) {
            val failGate = CartoonQualityGate.evaluateAiIllustratedProduction(
                script = script,
                modeUsed = "FREE_AI_FAILED",
                inferenceStatus = "FAILED_DECODE",
                actualImageModelId = aiExecution.actualImageModelId,
                actualVideoModelId = aiExecution.actualVideoModelId,
                providerName = aiExecution.providerName,
                imageFiles = allImages,
                videoFiles = allVideos,
                contactSheetFile = contactSheetFile,
                audioResult = audioResult,
                mp4File = null,
                verifyMp4Container = false
            )
            return@withContext SilentComedyRenderResult(
                mp4File = outputMp4File,
                contactSheetFile = contactSheetFile,
                totalFrames = 0,
                durationMs = 0L,
                width = width,
                height = height,
                fps = fps,
                audioSummary = audioResult,
                qualityGate = failGate,
                modeUsed = "FREE_AI_FAILED",
                fallbackReason = "Unable to decode any AI-generated PNG or MP4 frames via Android BitmapFactory/MediaMetadataRetriever."
            )
        }

        // Build 4x3 Contact Sheet PNG strictly from actual AI frames
        onProgress(24, "AI کانٹیکٹ شیٹ (4x3 PNG) تیار ہو رہی ہے...")
        writeAiContactSheetBitmap(visualPool, contactSheetFile, isPortrait = height >= width)

        val pcmFile = File(workDir, "ai_audio_${outputMp4File.nameWithoutExtension}.pcm")
        val tempVideo = File(workDir, "ai_vid_${outputMp4File.name}")
        val tempAudio = File(workDir, "ai_aud_${outputMp4File.name}")
        pcmFile.writeBytes(audioResult.pcm16Mono)

        val totalFrames = ((audioResult.durationMs / 1000.0) * fps).toInt().coerceAtLeast(fps * 6)
        var actualWidth = width
        var actualHeight = height

        try {
            val candidates = buildVideoSizeCandidates(width, height)
            var lastErr: Exception? = null
            var encodedPair: Pair<Int, Int>? = null
            for ((w, h) in candidates) {
                try {
                    tempVideo.delete()
                    val bitRate = if (w >= 1080 || h >= 1080) 3_200_000 else 1_800_000
                    encodeAiIllustratedFramesVideo(
                        visualFrames = visualPool,
                        outFile = tempVideo,
                        width = w,
                        height = h,
                        fps = fps,
                        bitRate = bitRate,
                        totalFrames = totalFrames
                    ) { pct ->
                        onProgress(28 + ((pct * 52) / 100), "AI کارٹون کمپوزیشن: $pct%")
                    }
                    encodedPair = w to h
                    break
                } catch (e: Exception) {
                    lastErr = e
                    try { tempVideo.delete() } catch (_: Exception) {}
                }
            }
            if (encodedPair == null) {
                throw lastErr ?: IllegalStateException("AI video MediaCodec encode failed.")
            }
            actualWidth = encodedPair.first
            actualHeight = encodedPair.second

            onProgress(84, "AAC آڈیو (-18 LUFS میوزک + SFX) مکسنگ جاری ہے...")
            encodeAudioAac(pcmFile, tempAudio, audioResult.sampleRate)
            muxVideoAndAudio(tempVideo, tempAudio, outputMp4File)
        } finally {
            try { tempVideo.delete() } catch (_: Exception) {}
            try { tempAudio.delete() } catch (_: Exception) {}
            try { pcmFile.delete() } catch (_: Exception) {}
        }

        onProgress(95, "Strict AI Quality Gate جانچ جاری ہے...")
        val quality = CartoonQualityGate.evaluateAiIllustratedProduction(
            script = script,
            modeUsed = aiExecution.modeUsed,
            inferenceStatus = aiExecution.inferenceStatus,
            actualImageModelId = aiExecution.actualImageModelId,
            actualVideoModelId = aiExecution.actualVideoModelId,
            providerName = aiExecution.providerName,
            imageFiles = allImages,
            videoFiles = allVideos,
            contactSheetFile = contactSheetFile,
            audioResult = audioResult,
            mp4File = outputMp4File,
            verifyMp4Container = true
        )

        onProgress(100, if (quality.passed) "AI Illustrated MP4 مکمل اور منظور!" else "AI Quality Gate نے مسئلہ پکڑا")

        SilentComedyRenderResult(
            mp4File = outputMp4File,
            contactSheetFile = contactSheetFile,
            totalFrames = totalFrames,
            durationMs = audioResult.durationMs,
            width = actualWidth,
            height = actualHeight,
            fps = fps,
            audioSummary = audioResult,
            qualityGate = quality,
            modeUsed = if (quality.passed) aiExecution.modeUsed else "FREE_AI_FAILED",
            fallbackReason = if (quality.passed) "" else quality.blockingReasonsUrdu.joinToString(" | ")
        )
    }

    private fun extractFramesFromAiVideoClips(videoFiles: List<File>, maxFramesPerClip: Int): List<Bitmap> {
        val out = mutableListOf<Bitmap>()
        videoFiles.forEach { file ->
            if (!file.exists() || file.length() <= 1024L) return@forEach
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.absolutePath)
                val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                if (durMs > 0L) {
                    val count = maxFramesPerClip.coerceAtLeast(8)
                    for (i in 0 until count) {
                        val timeUs = ((i.toLong() * durMs * 1000L) / count).coerceAtLeast(0L)
                        retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)?.let { bmp ->
                            out.add(bmp)
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { retriever.release() } catch (_: Exception) {}
            }
        }
        return out
    }

    private fun writeAiContactSheetBitmap(frames: List<Bitmap>, outFile: File, isPortrait: Boolean) {
        val tileW = if (isPortrait) 180 else 320
        val tileH = if (isPortrait) 320 else 180
        val sheet = Bitmap.createBitmap(tileW * 4, tileH * 3, Bitmap.Config.ARGB_8888)
        val c = Canvas(sheet)
        c.drawColor(Color.rgb(16, 20, 29))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        for (slot in 0 until 12) {
            val bmp = frames[(slot * frames.size) / 12]
            val col = slot % 4
            val row = slot / 4
            val x0 = col * tileW
            val y0 = row * tileH
            val matrix = computeCenterCropMatrix(bmp.width, bmp.height, tileW, tileH, 1.0f, 0f, 0f)
            c.save()
            c.translate(x0.toFloat(), y0.toFloat())
            c.clipRect(0, 0, tileW, tileH)
            c.drawBitmap(bmp, matrix, paint)
            c.restore()
        }
        FileOutputStream(outFile).use { fos ->
            sheet.compress(Bitmap.CompressFormat.PNG, 95, fos)
        }
        sheet.recycle()
    }

    private fun computeCenterCropMatrix(
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int,
        zoom: Float,
        panX: Float,
        panY: Float
    ): Matrix {
        val baseScale = maxOf(dstW.toFloat() / srcW.coerceAtLeast(1), dstH.toFloat() / srcH.coerceAtLeast(1))
        val scale = baseScale * zoom
        val dx = (dstW - srcW * scale) * 0.5f + panX
        val dy = (dstH - srcH * scale) * 0.5f + panY
        return Matrix().apply {
            setScale(scale, scale)
            postTranslate(dx, dy)
        }
    }

    private suspend fun encodeAiIllustratedFramesVideo(
        visualFrames: List<Bitmap>,
        outFile: File,
        width: Int,
        height: Int,
        fps: Int,
        bitRate: Int,
        totalFrames: Int,
        onFrameProgress: suspend (Int) -> Unit
    ) {
        var codec: MediaCodec? = null
        var codecStarted = false
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var videoSamplesWritten = 0
        var lastPtsUs = -1L
        var completedCleanly = false

        try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val inputSurface = codec.createInputSurface()
            codec.start()
            codecStarted = true

            var outputFormat: MediaFormat? = null
            var trackIndex = -1
            val bufferInfo = MediaCodec.BufferInfo()
            val sampleInfo = MediaCodec.BufferInfo()
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

            fun drainVideo(endOfStream: Boolean) {
                if (endOfStream) codec.signalEndOfInputStream()
                var eosIdleLoops = 0
                while (true) {
                    val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) break
                            if (++eosIdleLoops > 400) break
                            Thread.sleep(5)
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (outputFormat == null) outputFormat = codec.outputFormat
                        }
                        outIdx >= 0 -> {
                            eosIdleLoops = 0
                            val buf = codec.getOutputBuffer(outIdx)
                            val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                            if (buf != null && !isConfig && bufferInfo.size > 0) {
                                val fmt = outputFormat ?: codec.outputFormat.also { outputFormat = it }
                                if (!muxerStarted) {
                                    muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { m ->
                                        trackIndex = m.addTrack(fmt)
                                        m.start()
                                    }
                                    muxerStarted = true
                                }
                                val targetPtsUs = (videoSamplesWritten.toLong() * 1_000_000L) / fps.coerceAtLeast(1)
                                val safePtsUs = if (targetPtsUs > lastPtsUs) targetPtsUs else lastPtsUs + 1L
                                lastPtsUs = safePtsUs
                                buf.position(bufferInfo.offset)
                                buf.limit(bufferInfo.offset + bufferInfo.size)
                                val cleanFlags = bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv()
                                sampleInfo.set(bufferInfo.offset, bufferInfo.size, safePtsUs, cleanFlags)
                                muxer!!.writeSampleData(trackIndex, buf, sampleInfo)
                                videoSamplesWritten++
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                }
            }

            val framesPerBeat = (totalFrames / visualFrames.size.coerceAtLeast(1)).coerceAtLeast(1)
            for (frame in 0 until totalFrames) {
                val segIdx = (frame / framesPerBeat).coerceIn(0, visualFrames.lastIndex)
                val nextIdx = (segIdx + 1).coerceAtMost(visualFrames.lastIndex)
                val segProgress = (frame % framesPerBeat).toFloat() / framesPerBeat.toFloat()
                val bmpA = visualFrames[segIdx]
                val bmpB = visualFrames[nextIdx]

                val zoom = 1.03f + 0.08f * segProgress
                val panX = (sin(frame * 0.08) * width * 0.015).toFloat()
                val panY = (sin(frame * 0.05) * height * 0.010).toFloat()

                val canvas = inputSurface.lockCanvas(null)
                try {
                    canvas.drawColor(Color.BLACK)
                    paint.alpha = 255
                    canvas.drawBitmap(bmpA, computeCenterCropMatrix(bmpA.width, bmpA.height, width, height, zoom, panX, panY), paint)
                    if (segIdx != nextIdx && segProgress > 0.78f) {
                        val fadeAlpha = (((segProgress - 0.78f) / 0.22f) * 255f).toInt().coerceIn(0, 255)
                        paint.alpha = fadeAlpha
                        canvas.drawBitmap(bmpB, computeCenterCropMatrix(bmpB.width, bmpB.height, width, height, 1.03f, -panX, panY), paint)
                    }
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas)
                }

                drainVideo(false)
                if (frame % fps == 0) {
                    onFrameProgress(((frame * 100) / totalFrames).coerceIn(1, 99))
                }
            }
            drainVideo(true)

            if (!muxerStarted || videoSamplesWritten <= 0) {
                throw IllegalStateException("AI Illustrated video encoder produced 0 frames.")
            }
            muxerStarted = false
            muxer!!.stop()
            completedCleanly = true
        } finally {
            if (codecStarted) try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            if (muxerStarted) {
                muxerStarted = false
                if (videoSamplesWritten > 0) try { muxer?.stop() } catch (_: Exception) {}
            }
            try { muxer?.release() } catch (_: Exception) {}
            if (!completedCleanly) try { outFile.delete() } catch (_: Exception) {}
        }
    }

    suspend fun renderSilentComedyMp4(
        script: SilentGagScriptJson,
        pastStories: List<com.example.data.local.StoryBankEntity>,
        outputMp4File: File,
        contactSheetFile: File,
        workDir: File,
        fps: Int = 15,
        modeUsed: String = "RIG_SILENT",
        fallbackReason: String = "",
        onProgress: suspend (percent: Int, stageUrdu: String) -> Unit = { _, _ -> }
    ): SilentComedyRenderResult = withContext(Dispatchers.IO) {
        workDir.mkdirs()
        outputMp4File.parentFile?.mkdirs()
        contactSheetFile.parentFile?.mkdirs()

        val width = script.targetWidth()
        val height = script.targetHeight()

        onProgress(5, "میوزک لائسنس اور اصل گیگ اسکرپٹ کی تصدیق ہو رہی ہے...")
        val preMix = ComedyAudioMixer.synthesizeAndMix(script)
        if (preMix.isFailure) {
            val failedReport = CartoonQualityGate.evaluateSilentComedyPreRender(script, null, pastStories)
            onProgress(100, failedReport.blockingReasonsUrdu.firstOrNull() ?: "میوزک لائسنس چیک ناکام")
            return@withContext SilentComedyRenderResult(
                mp4File = outputMp4File,
                contactSheetFile = contactSheetFile,
                totalFrames = 0,
                durationMs = 0L,
                width = width,
                height = height,
                fps = fps,
                audioSummary = null,
                qualityGate = failedReport
            )
        }
        val audioResult = preMix.getOrThrow()

        val preGate = CartoonQualityGate.evaluateSilentComedyPreRender(script, audioResult, pastStories)
        if (!preGate.passed) {
            onProgress(100, preGate.blockingReasonsUrdu.firstOrNull() ?: "Quality Gate نے رینڈر بلاک کر دیا")
            return@withContext SilentComedyRenderResult(
                mp4File = outputMp4File,
                contactSheetFile = contactSheetFile,
                totalFrames = 0,
                durationMs = audioResult.durationMs,
                width = width,
                height = height,
                fps = fps,
                audioSummary = audioResult,
                qualityGate = preGate
            )
        }

        val pcmFile = File(workDir, "silent_${outputMp4File.nameWithoutExtension}.pcm")
        pcmFile.writeBytes(audioResult.pcm16Mono)

        onProgress(18, "پری ویو کانٹیکٹ شیٹ (PNG) تیار ہو رہی ہے...")
        SilentComedyRasterizer.renderSampleAndContactSheet(
            script = script,
            contactSheetFile = contactSheetFile,
            fps = 12,
            modeUsed = modeUsed,
            fallbackReason = fallbackReason
        )

        val tempVideo = File(workDir, "vid_silent_${outputMp4File.name}")
        val tempAudio = File(workDir, "aud_silent_${outputMp4File.name}")
        val totalFrames = ((audioResult.durationMs / 1000.0) * fps).toInt().coerceAtLeast(fps * 6)

        var actualWidth = width
        var actualHeight = height

        onProgress(28, "سائلنٹ 2D کامیڈی رگز (${width}x${height}) رینڈر ہو رہے ہیں...")
        try {
            val encodedDims = encodeSilentComedyVideoWithFallback(
                script = script,
                durationMs = audioResult.durationMs,
                outFile = tempVideo,
                requestedWidth = width,
                requestedHeight = height,
                fps = fps,
                totalFrames = totalFrames,
                onFrameProgress = { pct ->
                    onProgress(28 + ((pct * 52) / 100), "سائلنٹ کامیڈی رینڈرنگ: $pct%")
                }
            )
            actualWidth = encodedDims.first
            actualHeight = encodedDims.second
            onProgress(84, "AAC آڈیو (-18 LUFS میوزک + SFX) مکسنگ جاری ہے...")
            encodeAudioAac(pcmFile, tempAudio, audioResult.sampleRate)
            muxVideoAndAudio(tempVideo, tempAudio, outputMp4File)
        } finally {
            try { tempVideo.delete() } catch (_: Exception) {}
            try { tempAudio.delete() } catch (_: Exception) {}
            try { pcmFile.delete() } catch (_: Exception) {}
        }

        onProgress(95, "Quality Gate حتمی جانچ جاری ہے...")
        val quality = CartoonQualityGate.evaluateSilentComedyMp4(
            mp4File = outputMp4File,
            contactSheetFile = contactSheetFile,
            script = script,
            audioResult = audioResult,
            pastStories = pastStories
        )

        onProgress(100, if (quality.passed) "سائلنٹ 2D کامیڈی ویڈیو مکمل اور منظور!" else "Quality Gate میں مسئلہ ملا")

        SilentComedyRenderResult(
            mp4File = outputMp4File,
            contactSheetFile = contactSheetFile,
            totalFrames = totalFrames,
            durationMs = audioResult.durationMs,
            width = actualWidth,
            height = actualHeight,
            fps = fps,
            audioSummary = audioResult,
            qualityGate = quality,
            modeUsed = modeUsed,
            fallbackReason = fallbackReason
        )
    }

    private suspend fun encodeSilentComedyVideoWithFallback(
        script: SilentGagScriptJson,
        durationMs: Long,
        outFile: File,
        requestedWidth: Int,
        requestedHeight: Int,
        fps: Int,
        totalFrames: Int,
        onFrameProgress: suspend (Int) -> Unit
    ): Pair<Int, Int> {
        val candidates = buildVideoSizeCandidates(requestedWidth, requestedHeight)
        var lastError: Exception? = null
        for ((w, h) in candidates) {
            try {
                outFile.delete()
                val bitRate = if (w >= 1080 || h >= 1080) 2_400_000 else 1_400_000
                encodeSilentComedyVideo(
                    script = script,
                    durationMs = durationMs,
                    outFile = outFile,
                    width = w,
                    height = h,
                    fps = fps,
                    bitRate = bitRate,
                    totalFrames = totalFrames,
                    onFrameProgress = onFrameProgress
                )
                return w to h
            } catch (e: Exception) {
                lastError = e
                try { outFile.delete() } catch (_: Exception) {}
            }
        }
        throw lastError ?: IllegalStateException("Silent Comedy ویڈیو انکوڈنگ ناکام ہو گئی۔")
    }

    private fun buildVideoSizeCandidates(requestedWidth: Int, requestedHeight: Int): List<Pair<Int, Int>> {
        val isPortrait = requestedHeight >= requestedWidth
        val fallbackPool = if (isPortrait) {
            listOf(
                requestedWidth to requestedHeight,
                720 to 1280,
                576 to 1024,
                480 to 848
            )
        } else {
            listOf(
                requestedWidth to requestedHeight,
                1280 to 720,
                1024 to 576,
                848 to 480
            )
        }.distinct()

        val probeCodec = try {
            MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        } catch (_: Exception) {
            null
        }
        val videoCaps = try {
            probeCodec?.codecInfo?.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)?.videoCapabilities
        } catch (_: Exception) {
            null
        } finally {
            try { probeCodec?.release() } catch (_: Exception) {}
        }

        if (videoCaps == null) return fallbackPool
        val supported = fallbackPool.filter { (w, h) ->
            try {
                videoCaps.isSizeSupported(w, h)
            } catch (_: Exception) {
                true
            }
        }
        return if (supported.isNotEmpty()) supported else listOf(fallbackPool.last())
    }

    private suspend fun encodeSilentComedyVideo(
        script: SilentGagScriptJson,
        durationMs: Long,
        outFile: File,
        width: Int,
        height: Int,
        fps: Int,
        bitRate: Int,
        totalFrames: Int,
        onFrameProgress: suspend (Int) -> Unit
    ) {
        var codec: MediaCodec? = null
        var codecStarted = false
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var videoSamplesWritten = 0
        var lastPtsUs = -1L
        var completedCleanly = false

        val gagUnitSum = script.gags.sumOf { it.durationSeconds.coerceIn(6, 15) }.coerceAtLeast(6)
        val gagWindows = mutableListOf<Triple<GagBeatSpec, Long, Long>>()
        var accMs = 0L
        script.gags.forEachIndexed { index, gag ->
            val shareMs = if (index == script.gags.lastIndex) {
                durationMs - accMs
            } else {
                (durationMs * gag.durationSeconds.coerceIn(6, 15)) / gagUnitSum
            }
            gagWindows.add(Triple(gag, accMs, accMs + shareMs))
            accMs += shareMs
        }

        try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val inputSurface = codec.createInputSurface()
            codec.start()
            codecStarted = true

            var outputFormat: MediaFormat? = null
            var trackIndex = -1
            val bufferInfo = MediaCodec.BufferInfo()
            val sampleInfo = MediaCodec.BufferInfo()

            fun drainVideo(endOfStream: Boolean) {
                if (endOfStream) codec.signalEndOfInputStream()
                var eosIdleLoops = 0
                while (true) {
                    val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) break
                            if (++eosIdleLoops > 400) break
                            Thread.sleep(5)
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (outputFormat == null) {
                                outputFormat = codec.outputFormat
                            }
                        }
                        outIdx >= 0 -> {
                            eosIdleLoops = 0
                            val buf = codec.getOutputBuffer(outIdx)
                            val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                            if (buf != null && !isConfig && bufferInfo.size > 0) {
                                val fmt = outputFormat ?: codec.outputFormat.also { outputFormat = it }
                                if (!muxerStarted) {
                                    muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { m ->
                                        trackIndex = m.addTrack(fmt)
                                        m.start()
                                    }
                                    muxerStarted = true
                                }
                                val targetPtsUs = (videoSamplesWritten.toLong() * 1_000_000L) / fps.coerceAtLeast(1)
                                val safePtsUs = if (targetPtsUs > lastPtsUs) targetPtsUs else lastPtsUs + 1L
                                lastPtsUs = safePtsUs

                                buf.position(bufferInfo.offset)
                                buf.limit(bufferInfo.offset + bufferInfo.size)
                                val cleanFlags = bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv()
                                sampleInfo.set(bufferInfo.offset, bufferInfo.size, safePtsUs, cleanFlags)
                                muxer!!.writeSampleData(trackIndex, buf, sampleInfo)
                                videoSamplesWritten++
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                }
            }

            for (frame in 0 until totalFrames) {
                val frameMs = (frame * 1000L) / fps
                val activeWindow = gagWindows.firstOrNull { frameMs in it.second..it.third } ?: gagWindows.last()
                val gag = activeWindow.first
                val gagDur = (activeWindow.third - activeWindow.second).coerceAtLeast(1L)
                val gagProgress = ((frameMs - activeWindow.second).toFloat() / gagDur.toFloat()).coerceIn(0f, 1f)

                val canvas: Canvas = inputSurface.lockCanvas(null)
                try {
                    // Strictly NO subtitles, NO dialogue, NO title banner text on screen
                    drawer.drawSilentComedyScene(
                        canvas = canvas,
                        width = width,
                        height = height,
                        gag = gag,
                        gagProgress = gagProgress,
                        frameIndex = frame,
                        fps = fps
                    )
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas)
                }

                drainVideo(false)
                if (frame % fps == 0) {
                    onFrameProgress(((frame * 100) / totalFrames).coerceIn(1, 99))
                }
            }
            drainVideo(true)

            if (!muxerStarted || videoSamplesWritten <= 0) {
                throw IllegalStateException("Silent video encoder produced 0 frames (${width}x${height}).")
            }
            muxerStarted = false
            muxer!!.stop()
            completedCleanly = true
        } finally {
            if (codecStarted) {
                try { codec?.stop() } catch (_: Exception) {}
            }
            try { codec?.release() } catch (_: Exception) {}
            if (muxerStarted) {
                muxerStarted = false
                if (videoSamplesWritten > 0) {
                    try { muxer?.stop() } catch (_: Exception) {}
                }
            }
            try { muxer?.release() } catch (_: Exception) {}
            if (!completedCleanly) {
                try { outFile.delete() } catch (_: Exception) {}
            }
        }
    }

    suspend fun renderCartoonMp4(
        story: UrduStoryJson,
        outputMp4File: File,
        workDir: File,
        fps: Int = 15,
        onProgress: suspend (percent: Int, stageUrdu: String) -> Unit = { _, _ -> }
    ): CartoonRenderResult = withContext(Dispatchers.IO) {
        workDir.mkdirs()
        outputMp4File.parentFile?.mkdirs()

        val pcmFile = File(workDir, "master_${outputMp4File.nameWithoutExtension}.pcm")
        onProgress(5, "اردو آواز اور لِپ سنک تیار ہو رہا ہے...")

        val audio = voiceEngine.synthesizeStoryAudio(story, pcmFile, fps)
        val pcmBytes = pcmFile.readBytes()

        val isShort = !story.videoType.equals("Long", ignoreCase = true)
        val width = if (isShort) 480 else 848
        val height = if (isShort) 848 else 480

        val tempVideo = File(workDir, "vid_${outputMp4File.name}")
        val tempAudio = File(workDir, "aud_${outputMp4File.name}")

        onProgress(20, "2D کردار رگز اور اردو سب ٹائٹلز رینڈر ہو رہے ہیں...")

        val totalDurationSec = (audio.totalDurationMs / 1000.0).coerceAtLeast(3.0)
        val totalFrames = (totalDurationSec * fps).toInt().coerceAtLeast(fps * 3)

        try {
            encodeCartoonVideo(
                story = story,
                audio = audio,
                outFile = tempVideo,
                width = width,
                height = height,
                fps = fps,
                totalFrames = totalFrames,
                onFrameProgress = { pct ->
                    onProgress(20 + ((pct * 60) / 100), "ویڈیو رینڈرنگ: $pct%")
                }
            )
            onProgress(82, "AAC آڈیو انکوڈنگ اور MP4 مکسنگ جاری ہے...")
            encodeAudioAac(pcmFile, tempAudio, audio.sampleRate)
            muxVideoAndAudio(tempVideo, tempAudio, outputMp4File)
        } finally {
            try { tempVideo.delete() } catch (_: Exception) {}
            try { tempAudio.delete() } catch (_: Exception) {}
            try { pcmFile.delete() } catch (_: Exception) {}
        }

        onProgress(95, "Quality Gate جانچ جاری ہے...")
        val quality = CartoonQualityGate.evaluateRenderedMp4(
            mp4File = outputMp4File,
            story = story,
            pcmBytes = pcmBytes,
            frameEnvelopes = audio.frameEnvelopes,
            subtitleCues = audio.subtitleCues
        )

        onProgress(100, if (quality.passed) "کارٹون ویڈیو مکمل اور منظور!" else "Quality Gate میں مسئلہ ملا")

        CartoonRenderResult(
            mp4File = outputMp4File,
            totalFrames = totalFrames,
            durationMs = audio.totalDurationMs,
            width = width,
            height = height,
            fps = fps,
            audioProviderLabel = audio.providerLabel,
            qualityGate = quality
        )
    }

    private suspend fun encodeCartoonVideo(
        story: UrduStoryJson,
        audio: SynthesizedCartoonAudio,
        outFile: File,
        width: Int,
        height: Int,
        fps: Int,
        totalFrames: Int,
        onFrameProgress: suspend (Int) -> Unit
    ) {
        var codec: MediaCodec? = null
        var codecStarted = false
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var videoSamplesWritten = 0
        var lastPtsUs = -1L
        var completedCleanly = false

        // Precompute scene time windows across totalDurationMs
        val sceneUnitSum = story.scenes.sumOf { it.durationSeconds.coerceAtLeast(2) }.coerceAtLeast(1)
        val sceneWindows = mutableListOf<Triple<StorySceneSpec, Long, Long>>()
        var accMs = 0L
        story.scenes.forEachIndexed { index, scene ->
            val shareMs = if (index == story.scenes.lastIndex) {
                audio.totalDurationMs - accMs
            } else {
                (audio.totalDurationMs * scene.durationSeconds.coerceAtLeast(2)) / sceneUnitSum
            }
            sceneWindows.add(Triple(scene, accMs, accMs + shareMs))
            accMs += shareMs
        }

        try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, 950_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val inputSurface = codec.createInputSurface()
            codec.start()
            codecStarted = true

            var outputFormat: MediaFormat? = null
            var trackIndex = -1
            val bufferInfo = MediaCodec.BufferInfo()
            val sampleInfo = MediaCodec.BufferInfo()

            fun drainVideo(endOfStream: Boolean) {
                if (endOfStream) codec.signalEndOfInputStream()
                var eosIdleLoops = 0
                while (true) {
                    val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) break
                            if (++eosIdleLoops > 400) break
                            Thread.sleep(5)
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (outputFormat == null) {
                                outputFormat = codec.outputFormat
                            }
                        }
                        outIdx >= 0 -> {
                            eosIdleLoops = 0
                            val buf = codec.getOutputBuffer(outIdx)
                            val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                            if (buf != null && !isConfig && bufferInfo.size > 0) {
                                val fmt = outputFormat ?: codec.outputFormat.also { outputFormat = it }
                                if (!muxerStarted) {
                                    muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { m ->
                                        trackIndex = m.addTrack(fmt)
                                        m.start()
                                    }
                                    muxerStarted = true
                                }
                                val targetPtsUs = (videoSamplesWritten.toLong() * 1_000_000L) / fps.coerceAtLeast(1)
                                val safePtsUs = if (targetPtsUs > lastPtsUs) targetPtsUs else lastPtsUs + 1L
                                lastPtsUs = safePtsUs

                                buf.position(bufferInfo.offset)
                                buf.limit(bufferInfo.offset + bufferInfo.size)
                                val cleanFlags = bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv()
                                sampleInfo.set(bufferInfo.offset, bufferInfo.size, safePtsUs, cleanFlags)
                                muxer!!.writeSampleData(trackIndex, buf, sampleInfo)
                                videoSamplesWritten++
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                }
            }

            val totalSec = (audio.totalDurationMs / 1000L).toInt().coerceAtLeast(1)

            for (frame in 0 until totalFrames) {
                val frameMs = (frame * 1000L) / fps
                val activeCue = audio.subtitleCues.firstOrNull { frameMs in it.startMs..it.endMs }
                val activeWindow = sceneWindows.firstOrNull { frameMs in it.second..it.third } ?: sceneWindows.last()
                val scene = activeWindow.first
                val sceneDur = (activeWindow.third - activeWindow.second).coerceAtLeast(1L)
                val sceneProgress = ((frameMs - activeWindow.second).toFloat() / sceneDur.toFloat()).coerceIn(0f, 1f)
                val rms = audio.frameEnvelopes.getOrElse(frame) { 0f }

                val canvas: Canvas = inputSurface.lockCanvas(null)
                try {
                    drawer.drawSceneBackdrop(canvas, width, height, scene, sceneProgress)

                    scene.actors.forEach { actor ->
                        val rig = CharacterSpriteLibrary.findRig(actor.characterKey)
                        val isSpeaking = activeCue?.speakerKey == actor.characterKey ||
                            (activeCue != null && scene.actors.size == 1)
                        val pose = RigAnimator.computeRigPose(
                            frameIndex = frame,
                            fps = fps,
                            actor = actor,
                            isSpeaking = isSpeaking,
                            audioRmsEnvelope = rms
                        )
                        drawer.drawCharacterRig(canvas, width, height, rig, pose, actor.scale)
                    }

                    subtitleRenderer.drawTitleBanner(
                        canvas = canvas,
                        width = width,
                        titleUrdu = story.title,
                        currentSec = ((frameMs / 1000L) + 1).toInt().coerceAtMost(totalSec),
                        totalSec = totalSec
                    )
                    subtitleRenderer.drawActiveSubtitle(canvas, width, height, activeCue)
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas)
                }

                drainVideo(false)
                if (frame % fps == 0) {
                    onFrameProgress(((frame * 100) / totalFrames).coerceIn(1, 99))
                }
            }
            drainVideo(true)

            if (!muxerStarted || videoSamplesWritten <= 0) {
                throw IllegalStateException("Cartoon video encoder produced 0 frames.")
            }
            muxerStarted = false
            muxer!!.stop()
            completedCleanly = true
        } finally {
            if (codecStarted) {
                try { codec?.stop() } catch (_: Exception) {}
            }
            try { codec?.release() } catch (_: Exception) {}
            if (muxerStarted) {
                muxerStarted = false
                if (videoSamplesWritten > 0) {
                    try { muxer?.stop() } catch (_: Exception) {}
                }
            }
            try { muxer?.release() } catch (_: Exception) {}
            if (!completedCleanly) {
                try { outFile.delete() } catch (_: Exception) {}
            }
        }
    }

    private fun encodeAudioAac(pcmFile: File, outFile: File, sampleRate: Int) {
        val rawBytes = pcmFile.readBytes()
        val validByteLen = rawBytes.size - (rawBytes.size % 2)
        if (validByteLen < 2) {
            throw IllegalStateException("PCM audio file empty (${rawBytes.size} bytes).")
        }
        var codec: MediaCodec? = null
        var codecStarted = false
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var audioSamplesWritten = 0
        var lastPtsUs = -1L
        var completedCleanly = false

        try {
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 64_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
            }
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            codecStarted = true

            var outputFormat: MediaFormat? = null
            var trackIndex = -1
            val bufferInfo = MediaCodec.BufferInfo()
            val sampleInfo = MediaCodec.BufferInfo()
            var offset = 0
            var totalSamplesFed = 0L
            var inputDone = false
            var outputDone = false
            var idleSpinCount = 0

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            inBuf.clear()
                            var chunkSize = minOf(inBuf.capacity(), validByteLen - offset)
                            chunkSize -= (chunkSize % 2)
                            if (chunkSize > 0) {
                                inBuf.put(rawBytes, offset, chunkSize)
                                val ptsUs = (totalSamplesFed * 1_000_000L) / sampleRate
                                codec.queueInputBuffer(inIdx, 0, chunkSize, ptsUs, 0)
                                offset += chunkSize
                                totalSamplesFed += chunkSize / 2
                            } else {
                                val ptsUs = (totalSamplesFed * 1_000_000L) / sampleRate
                                codec.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 5_000L)
                when {
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (inputDone && ++idleSpinCount > 400) break
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (outputFormat == null) {
                            outputFormat = codec.outputFormat
                        }
                    }
                    outIdx >= 0 -> {
                        idleSpinCount = 0
                        val outBuf = codec.getOutputBuffer(outIdx)
                        val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        if (outBuf != null && !isConfig && bufferInfo.size > 0) {
                            val fmt = outputFormat ?: codec.outputFormat.also { outputFormat = it }
                            if (!muxerStarted) {
                                muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { m ->
                                    trackIndex = m.addTrack(fmt)
                                    m.start()
                                }
                                muxerStarted = true
                            }
                            val safePtsUs = if (bufferInfo.presentationTimeUs > lastPtsUs) {
                                bufferInfo.presentationTimeUs
                            } else {
                                lastPtsUs + 1L
                            }
                            lastPtsUs = safePtsUs

                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            val cleanFlags = bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv()
                            sampleInfo.set(bufferInfo.offset, bufferInfo.size, safePtsUs, cleanFlags)
                            muxer!!.writeSampleData(trackIndex, outBuf, sampleInfo)
                            audioSamplesWritten++
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }

            if (!muxerStarted || audioSamplesWritten <= 0) {
                throw IllegalStateException("AAC audio encoder produced 0 samples.")
            }
            muxerStarted = false
            muxer!!.stop()
            completedCleanly = true
        } finally {
            if (codecStarted) {
                try { codec?.stop() } catch (_: Exception) {}
            }
            try { codec?.release() } catch (_: Exception) {}
            if (muxerStarted) {
                muxerStarted = false
                if (audioSamplesWritten > 0) {
                    try { muxer?.stop() } catch (_: Exception) {}
                }
            }
            try { muxer?.release() } catch (_: Exception) {}
            if (!completedCleanly) {
                try { outFile.delete() } catch (_: Exception) {}
            }
        }
    }

    private fun muxVideoAndAudio(videoFile: File, audioFile: File, outputFile: File) {
        val vidEx = MediaExtractor()
        val audEx = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var totalWritten = 0
        var completedCleanly = false

        try {
            vidEx.setDataSource(videoFile.absolutePath)
            audEx.setDataSource(audioFile.absolutePath)

            val vidSrcTrack = (0 until vidEx.trackCount).firstOrNull { idx ->
                vidEx.getTrackFormat(idx).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/")
            } ?: throw IllegalStateException("Video temp file has no video track.")

            val audSrcTrack = (0 until audEx.trackCount).firstOrNull { idx ->
                audEx.getTrackFormat(idx).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")
            } ?: throw IllegalStateException("Audio temp file has no audio track.")

            vidEx.selectTrack(vidSrcTrack)
            audEx.selectTrack(audSrcTrack)

            val vidBuf = ByteBuffer.allocate(512 * 1024)
            val audBuf = ByteBuffer.allocate(128 * 1024)
            var vidSize = vidEx.readSampleData(vidBuf, 0)
            if (vidSize <= 0) {
                throw IllegalStateException("Video temp file contains 0 samples.")
            }
            var audSize = audEx.readSampleData(audBuf, 0)
            if (audSize <= 0) {
                throw IllegalStateException("Audio temp file contains 0 samples.")
            }

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val vidMuxTrack = muxer.addTrack(vidEx.getTrackFormat(vidSrcTrack))
            val audMuxTrack = muxer.addTrack(audEx.getTrackFormat(audSrcTrack))
            muxer.start()
            muxerStarted = true

            val info = MediaCodec.BufferInfo()
            var lastVidPtsUs = -1L
            var lastAudPtsUs = -1L

            // Interleave samples in presentation timestamp order
            while (vidSize > 0 || audSize > 0) {
                val vidTime = if (vidSize > 0) vidEx.sampleTime.coerceAtLeast(0L) else Long.MAX_VALUE
                val audTime = if (audSize > 0) audEx.sampleTime.coerceAtLeast(0L) else Long.MAX_VALUE

                if (vidTime <= audTime) {
                    val safePts = if (vidTime > lastVidPtsUs) vidTime else lastVidPtsUs + 1L
                    lastVidPtsUs = safePts
                    val cleanFlags = vidEx.sampleFlags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv()
                    info.set(0, vidSize, safePts, cleanFlags)
                    vidBuf.position(0)
                    vidBuf.limit(vidSize)
                    muxer.writeSampleData(vidMuxTrack, vidBuf, info)
                    totalWritten++
                    vidEx.advance()
                    vidBuf.clear()
                    vidSize = vidEx.readSampleData(vidBuf, 0)
                } else {
                    val safePts = if (audTime > lastAudPtsUs) audTime else lastAudPtsUs + 1L
                    lastAudPtsUs = safePts
                    val cleanFlags = audEx.sampleFlags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv()
                    info.set(0, audSize, safePts, cleanFlags)
                    audBuf.position(0)
                    audBuf.limit(audSize)
                    muxer.writeSampleData(audMuxTrack, audBuf, info)
                    totalWritten++
                    audEx.advance()
                    audBuf.clear()
                    audSize = audEx.readSampleData(audBuf, 0)
                }
            }

            if (totalWritten <= 0) {
                throw IllegalStateException("Combined A/V muxer wrote 0 samples.")
            }
            muxerStarted = false
            muxer.stop()
            completedCleanly = true
        } finally {
            try { vidEx.release() } catch (_: Exception) {}
            try { audEx.release() } catch (_: Exception) {}
            if (muxerStarted) {
                muxerStarted = false
                if (totalWritten > 0) {
                    try { muxer?.stop() } catch (_: Exception) {}
                }
            }
            try { muxer?.release() } catch (_: Exception) {}
            if (!completedCleanly) {
                try { outputFile.delete() } catch (_: Exception) {}
            }
        }
    }
}
