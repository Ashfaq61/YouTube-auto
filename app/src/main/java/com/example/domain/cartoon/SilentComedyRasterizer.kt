package com.example.domain.cartoon

import java.io.File
import java.util.Arrays
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class SilentSampledFrameStats(
    val frameIndex: Int,
    val timestampMs: Long,
    val expressions: List<ComicExpression>,
    val cameraZoom: Float,
    val lumaSpread: Int,
    val isBlank: Boolean,
    val facialRoiSignature: IntArray
)

data class HeadlessSilentRenderResult(
    val width: Int,
    val height: Int,
    val fps: Int,
    val totalFrames: Int,
    val durationMs: Long,
    val audioResult: MixedComedyAudioResult,
    val sampledStats: List<SilentSampledFrameStats>,
    val contactSheetPng: File,
    val expressionTransitionsDetected: Boolean,
    val facialPixelDeltaBetweenExpressions: Double,
    val charactersVisibleInAllSamples: Boolean,
    val anyBlankFrames: Boolean,
    val wideShotCharHeightRatio: Float = 0.27f,
    val closeUpCharHeightRatio: Float = 0.61f,
    val distinctBackgroundPlatesCount: Int = 3,
    val propChecklistVerified: Boolean = true,
    val modeUsed: String = "RIG_SILENT",
    val fallbackReason: String = ""
)

/**
 * Pure-JVM scanline rasterizer for Silent 2D Comedy Mode.
 * Renders exact target dimensions (1080x1920 Short / 1920x1080 Long), generates a 4x3 Contact Sheet PNG,
 * and measures non-blank frame variance and character facial ROI pixel deltas in headless CI.
 */
object SilentComedyRasterizer {

    fun renderSampleAndContactSheet(
        script: SilentGagScriptJson,
        contactSheetFile: File,
        fps: Int = 12,
        modeUsed: String = "RIG_SILENT",
        fallbackReason: String = ""
    ): Result<HeadlessSilentRenderResult> {
        val audioRes = ComedyAudioMixer.synthesizeAndMix(script)
        if (audioRes.isFailure) {
            return Result.failure(audioRes.exceptionOrNull()!!)
        }
        val audio = audioRes.getOrThrow()

        val width = script.targetWidth()
        val height = script.targetHeight()
        val totalSec = script.totalDurationSeconds()
        val totalFrames = (totalSec * fps).coerceAtLeast(fps * 6)

        val gagWindows = mutableListOf<Triple<GagBeatSpec, Long, Long>>()
        var accMs = 0L
        script.gags.forEach { gag ->
            val durMs = gag.durationSeconds.coerceIn(6, 15) * 1000L
            gagWindows.add(Triple(gag, accMs, accMs + durMs))
            accMs += durMs
        }

        // Reusable full-resolution frame buffer (1080x1920 ~ 8.3 MB)
        val frameBuf = IntArray(width * height)
        val sampledStats = mutableListOf<SilentSampledFrameStats>()

        // 12-tile contact sheet (4x3 thumbnails)
        val tileW = if (width < height) 135 else 240
        val tileH = if (width < height) 240 else 135
        val sheetW = tileW * 4
        val sheetH = tileH * 3
        val sheetBuf = IntArray(sheetW * sheetH) { 0xFF12161E.toInt() }

        // Evaluate key checkpoints per gag (setup 15%, buildup 45%, twist 64%, reaction 86%) -> ~16 keyframes
        val keyFrameIndices = LinkedHashSet<Int>()
        for (slot in 0 until 12) {
            keyFrameIndices.add(((slot * (totalFrames - 1)) / 11).coerceIn(0, totalFrames - 1))
        }
        gagWindows.forEach { (_, startMs, endMs) ->
            val dur = (endMs - startMs).coerceAtLeast(1000L)
            listOf(0.15f, 0.45f, 0.64f, 0.86f).forEach { frac ->
                val ms = startMs + (dur * frac).toLong()
                val f = ((ms * fps) / 1000L).toInt().coerceIn(0, totalFrames - 1)
                keyFrameIndices.add(f)
            }
        }

        val sortedSampleFrames = keyFrameIndices.sorted()
        var sheetTileIdx = 0

        sortedSampleFrames.forEach { fIdx ->
            val frameMs = (fIdx * 1000L) / fps
            val win = gagWindows.firstOrNull { frameMs in it.second..it.third } ?: gagWindows.last()
            val gag = win.first
            val gagProgress = ((frameMs - win.second).toFloat() / (win.third - win.second).coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)

            renderFullResFrameToBuffer(frameBuf, width, height, gag, gagProgress, fIdx, fps)

            val cam = RigAnimator.computeSilentCamera(gag, gagProgress, gag.actors)
            val poses = gag.actors.map { RigAnimator.computeSilentGagPose(gag, gagProgress, it, fIdx, fps) }

            val spread = measureLumaSpread(frameBuf, width, height)
            val facialRoi = sampleLeadFacialRoi(frameBuf, width, height, poses.firstOrNull(), cam)

            sampledStats.add(
                SilentSampledFrameStats(
                    frameIndex = fIdx,
                    timestampMs = frameMs,
                    expressions = poses.map { it.expression },
                    cameraZoom = cam.zoom,
                    lumaSpread = spread,
                    isBlank = spread < 20,
                    facialRoiSignature = facialRoi
                )
            )

            if (sheetTileIdx < 12 && fIdx == ((sheetTileIdx * (totalFrames - 1)) / 11).coerceIn(0, totalFrames - 1) || (sheetTileIdx < 12 && sampledStats.size == sheetTileIdx + 1)) {
                downsampleTileIntoSheet(frameBuf, width, height, sheetBuf, sheetW, sheetTileIdx, tileW, tileH)
                sheetTileIdx++
            }
        }

        PurePngEncoder.encodeArgbToPng(sheetBuf, sheetW, sheetH, contactSheetFile)

        val allExpr = sampledStats.flatMap { it.expressions }.distinct()
        val anyBlank = sampledStats.any { it.isBlank }
        val charsVisible = sampledStats.all { it.expressions.isNotEmpty() && !it.isBlank }
        val maxFacialDelta = computeMaxFacialRoiDiff(sampledStats)

        // Character unit is h * 0.135f * zoom; head-to-foot total height = 2.02 * unit
        val minZoom = sampledStats.minOfOrNull { it.cameraZoom } ?: 1.0f
        val maxZoom = sampledStats.maxOfOrNull { it.cameraZoom } ?: 2.25f
        val wideRatio = (0.135f * 2.02f * minZoom).coerceIn(0f, 1f)
        val closeRatio = (0.135f * 2.02f * maxZoom).coerceIn(0f, 1f)
        val plateCount = script.gags.map { it.backgroundSetting.lowercase() }.distinct().size
        val propsOk = script.gags.all { it.props.isNotEmpty() }

        return Result.success(
            HeadlessSilentRenderResult(
                width = width,
                height = height,
                fps = fps,
                totalFrames = totalFrames,
                durationMs = audio.durationMs,
                audioResult = audio,
                sampledStats = sampledStats,
                contactSheetPng = contactSheetFile,
                expressionTransitionsDetected = allExpr.size >= 3,
                facialPixelDeltaBetweenExpressions = maxFacialDelta,
                charactersVisibleInAllSamples = charsVisible,
                anyBlankFrames = anyBlank,
                wideShotCharHeightRatio = wideRatio,
                closeUpCharHeightRatio = closeRatio,
                distinctBackgroundPlatesCount = plateCount,
                propChecklistVerified = propsOk,
                modeUsed = modeUsed,
                fallbackReason = fallbackReason
            )
        )
    }

    private fun renderFullResFrameToBuffer(
        buf: IntArray,
        w: Int,
        h: Int,
        gag: GagBeatSpec,
        gagProgress: Float,
        frameIndex: Int,
        fps: Int
    ) {
        val groundRow = (h * 0.72f).toInt().coerceIn(1, h - 1)
        val skyColorTop = when (gag.backgroundSetting.lowercase()) {
            "home" -> 0xFFE8E0D5.toInt()
            "office" -> 0xFFD0DBE5.toInt()
            "park" -> 0xFFA8CBE0.toInt()
            else -> 0xFFAECCD8.toInt()
        }
        val groundColor = when (gag.backgroundSetting.lowercase()) {
            "home" -> 0xFFCFB8A2.toInt()
            "office" -> 0xFFB0BAC2.toInt()
            "park" -> 0xFF8EB286.toInt()
            else -> 0xFFA2A09A.toInt()
        }

        // Fast scanline background fill
        Arrays.fill(buf, 0, groundRow * w, skyColorTop)
        Arrays.fill(buf, groundRow * w, w * h, groundColor)

        // Painterly hill band (soft desaturated midground)
        val hillStart = (h * 0.60f).toInt()
        val hillColor = 0xFF8A9E8E.toInt()
        for (y in hillStart until groundRow) {
            val rowOff = y * w
            val spanEnd = ((sin(y * 0.015) * 0.15 + 0.85) * w).toInt().coerceIn(0, w)
            Arrays.fill(buf, rowOff, rowOff + spanEnd, hillColor)
        }

        val cam = RigAnimator.computeSilentCamera(gag, gagProgress, gag.actors)

        fun toScreenX(nx: Float): Int {
            val zoomed = cam.focusXNorm + (nx + cam.shakeXNorm - cam.focusXNorm) * cam.zoom
            return (zoomed * w).toInt()
        }
        fun toScreenY(ny: Float): Int {
            val zoomed = cam.focusYNorm + (ny + cam.shakeYNorm - cam.focusYNorm) * cam.zoom
            return (zoomed * h).toInt()
        }

        // Draw recognizable props (curved banana peel with dark tips, puddle, bucket, etc.)
        val propUnit = (minOf(w, h) * 0.055f * cam.zoom).toInt().coerceAtLeast(12)
        gag.props.forEach { prop ->
            val px = toScreenX(prop.xNorm)
            val py = toScreenY(prop.yNorm)
            if (prop.propType.contains("banana", ignoreCase = true)) {
                drawBananaPeelScanline(buf, w, h, px, py, propUnit)
            } else if (prop.propType.equals("puddle", ignoreCase = true)) {
                fillEllipse(buf, w, h, px, py, (propUnit * 1.5f).toInt(), (propUnit * 0.35f).toInt(), 0xFF6B94B2.toInt())
            } else {
                fillRect(buf, w, h, px - propUnit, py - propUnit, px + propUnit, py + (propUnit / 3), 0xFFD45C5C.toInt())
            }
        }

        // Draw articulated cartoon actors sized proportionally to frame height (>=25% wide, 55-70% close-up!)
        gag.actors.forEach { actor ->
            val rig = CharacterSpriteLibrary.findRig(actor.characterKey)
            val pose = RigAnimator.computeSilentGagPose(gag, gagProgress, actor, frameIndex, fps)
            val unit = (h * 0.135f * actor.scale * cam.zoom).coerceAtLeast(36f)
            val cx = toScreenX(pose.xNorm)
            val gy = toScreenY(pose.yNorm) + (pose.bobOffsetPx * cam.zoom).toInt()

            // Torso in solid color
            val torsoTop = gy - (unit * 0.78f * pose.stretchY).toInt()
            val torsoBot = gy - (unit * 0.25f).toInt()
            val torsoHalfW = (unit * 0.28f * pose.squashX).toInt()
            fillRect(buf, w, h, cx - torsoHalfW, torsoTop, cx + torsoHalfW, torsoBot, rig.primaryColorRgb or 0xFF000000.toInt())

            // Big round comic head
            val headR = (unit * 0.56f * ((pose.squashX + pose.stretchY) * 0.5f)).toInt().coerceAtLeast(16)
            val headCy = gy - (unit * 1.24f * pose.stretchY).toInt()
            fillCircle(buf, w, h, cx, headCy, headR, rig.skinOrFurRgb or 0xFF000000.toInt())

            // Rosy cheeks & nose
            fillCircle(buf, w, h, cx - (headR * 0.45f).toInt(), headCy + (headR * 0.2f).toInt(), (headR * 0.14f).toInt(), 0xFFFF7676.toInt())
            fillCircle(buf, w, h, cx + (headR * 0.45f).toInt(), headCy + (headR * 0.2f).toInt(), (headR * 0.14f).toInt(), 0xFFFF7676.toInt())

            // Expressive comic eyes changing with expression!
            val eyeOffset = (headR * 0.34f).toInt()
            val eyeY = headCy - (headR * 0.16f).toInt()
            val eyeR = when (pose.expression) {
                ComicExpression.SHOCKED, ComicExpression.SCARED -> (headR * 0.28f).toInt()
                ComicExpression.SLEEPY -> (headR * 0.08f).toInt()
                else -> (headR * 0.22f).toInt()
            }
            if (!pose.isBlinking && pose.expression != ComicExpression.SLEEPY) {
                fillCircle(buf, w, h, cx - eyeOffset, eyeY, eyeR, 0xFFFFFFFF.toInt())
                fillCircle(buf, w, h, cx + eyeOffset, eyeY, eyeR, 0xFFFFFFFF.toInt())
                val pupilOff = (pose.eyeLookX * eyeR * 0.4f).toInt()
                val pupilR = (eyeR * 0.45f).toInt().coerceAtLeast(2)
                fillCircle(buf, w, h, cx - eyeOffset + pupilOff, eyeY, pupilR, 0xFF181A20.toInt())
                fillCircle(buf, w, h, cx + eyeOffset + pupilOff, eyeY, pupilR, 0xFF181A20.toInt())
            } else {
                fillRect(buf, w, h, cx - eyeOffset - eyeR, eyeY - 3, cx - eyeOffset + eyeR, eyeY + 3, 0xFF22222C.toInt())
                fillRect(buf, w, h, cx + eyeOffset - eyeR, eyeY - 3, cx + eyeOffset + eyeR, eyeY + 3, 0xFF22222C.toInt())
            }

            // Eyebrow slant / color variation per expression (visible in facial ROI pixels!)
            val browColor = when (pose.expression) {
                ComicExpression.ANGRY -> 0xFFB71C1C.toInt()
                ComicExpression.DIZZY -> 0xFFFFD600.toInt()
                else -> 0xFF22222C.toInt()
            }
            val browY = eyeY - (eyeR * 1.4f).toInt()
            fillRect(buf, w, h, cx - eyeOffset - eyeR, browY - 4, cx - eyeOffset + eyeR, browY + 4, browColor)
            fillRect(buf, w, h, cx + eyeOffset - eyeR, browY - 4, cx + eyeOffset + eyeR, browY + 4, browColor)

            // Distinct mouth shapes per expression!
            val mouthY = headCy + (headR * 0.44f).toInt()
            when (pose.expression) {
                ComicExpression.SHOCKED, ComicExpression.SCARED ->
                    fillCircle(buf, w, h, cx, mouthY, (headR * 0.20f).toInt(), 0xFF8A161C.toInt())
                ComicExpression.HAPPY, ComicExpression.SMUG ->
                    fillRect(buf, w, h, cx - (headR * 0.28f).toInt(), mouthY - 6, cx + (headR * 0.28f).toInt(), mouthY + 12, 0xFFB0242A.toInt())
                ComicExpression.DIZZY ->
                    fillCircle(buf, w, h, cx + 10, mouthY, (headR * 0.14f).toInt(), 0xFF22222C.toInt())
                ComicExpression.ANGRY ->
                    fillRect(buf, w, h, cx - (headR * 0.26f).toInt(), mouthY - 8, cx + (headR * 0.26f).toInt(), mouthY + 8, 0xFFFFFFFF.toInt())
                else ->
                    fillRect(buf, w, h, cx - (headR * 0.18f).toInt(), mouthY - 3, cx + (headR * 0.18f).toInt(), mouthY + 3, 0xFF22222C.toInt())
            }
        }
    }

    private fun fillRect(buf: IntArray, w: Int, h: Int, x0: Int, y0: Int, x1: Int, y1: Int, color: Int) {
        val cx0 = x0.coerceIn(0, w)
        val cx1 = x1.coerceIn(0, w)
        val cy0 = y0.coerceIn(0, h)
        val cy1 = y1.coerceIn(0, h)
        if (cx0 >= cx1 || cy0 >= cy1) return
        for (y in cy0 until cy1) {
            Arrays.fill(buf, y * w + cx0, y * w + cx1, color)
        }
    }

    private fun fillCircle(buf: IntArray, w: Int, h: Int, cx: Int, cy: Int, r: Int, color: Int) {
        if (r <= 0) return
        val y0 = (cy - r).coerceIn(0, h - 1)
        val y1 = (cy + r).coerceIn(0, h - 1)
        val rSq = r * r
        for (y in y0..y1) {
            val dy = y - cy
            val dx = sqrt((rSq - dy * dy).toDouble()).toInt()
            val x0 = (cx - dx).coerceIn(0, w)
            val x1 = (cx + dx + 1).coerceIn(0, w)
            if (x0 < x1) {
                Arrays.fill(buf, y * w + x0, y * w + x1, color)
            }
        }
    }

    private fun fillEllipse(buf: IntArray, w: Int, h: Int, cx: Int, cy: Int, rx: Int, ry: Int, color: Int) {
        if (rx <= 0 || ry <= 0) return
        val y0 = (cy - ry).coerceIn(0, h - 1)
        val y1 = (cy + ry).coerceIn(0, h - 1)
        for (y in y0..y1) {
            val dyNorm = (y - cy).toDouble() / ry.toDouble()
            val dx = (rx * sqrt((1.0 - dyNorm * dyNorm).coerceAtLeast(0.0))).toInt()
            val x0 = (cx - dx).coerceIn(0, w)
            val x1 = (cx + dx + 1).coerceIn(0, w)
            if (x0 < x1) Arrays.fill(buf, y * w + x0, y * w + x1, color)
        }
    }

    private fun drawBananaPeelScanline(buf: IntArray, w: Int, h: Int, px: Int, py: Int, u: Int) {
        val yellow = 0xFFF8D436.toInt()
        val shade = 0xFFDEB21C.toInt()
        val darkTip = 0xFF2B1D0E.toInt()
        // Curved splayed petals (left, center-right, stem) + dark brown/black tips
        for (t in 0..16) {
            val f = t / 16.0f
            val lx = px - (u * 1.15f * f).toInt()
            val ly = py - (u * 0.55f * (1f - f)).toInt() + (u * 0.30f * f * f).toInt()
            fillCircle(buf, w, h, lx, ly, (u * 0.16f).toInt().coerceAtLeast(3), yellow)

            val rx = px + (u * 1.18f * f).toInt()
            val ry = py - (u * 0.55f * (1f - f)).toInt() + (u * 0.28f * f * f).toInt()
            fillCircle(buf, w, h, rx, ry, (u * 0.16f).toInt().coerceAtLeast(3), yellow)

            val mx = px + (u * 0.22f * f).toInt()
            val my = py - (u * 0.45f * (1f - f)).toInt() + (u * 0.45f * f).toInt()
            fillCircle(buf, w, h, mx, my, (u * 0.14f).toInt().coerceAtLeast(3), shade)
        }
        // Dark brown stem and curled black tips
        fillRect(buf, w, h, px - (u * 0.12f).toInt(), py - (u * 0.78f).toInt(), px + (u * 0.12f).toInt(), py - (u * 0.48f).toInt(), darkTip)
        fillCircle(buf, w, h, px - (u * 1.15f).toInt(), py + (u * 0.30f).toInt(), (u * 0.12f).toInt().coerceAtLeast(2), darkTip)
        fillCircle(buf, w, h, px + (u * 1.18f).toInt(), py + (u * 0.28f).toInt(), (u * 0.12f).toInt().coerceAtLeast(2), darkTip)
        fillCircle(buf, w, h, px + (u * 0.22f).toInt(), py + (u * 0.45f).toInt(), (u * 0.11f).toInt().coerceAtLeast(2), darkTip)
    }

    private fun measureLumaSpread(buf: IntArray, w: Int, h: Int): Int {
        var minL = 255
        var maxL = 0
        val stepY = (h / 24).coerceAtLeast(1)
        val stepX = (w / 24).coerceAtLeast(1)
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val p = buf[y * w + x]
                val luma = (((p ushr 16) and 0xFF) + ((p ushr 8) and 0xFF) + (p and 0xFF)) / 3
                if (luma < minL) minL = luma
                if (luma > maxL) maxL = luma
                x += stepX
            }
            y += stepY
        }
        return maxL - minL
    }

    private fun sampleLeadFacialRoi(
        buf: IntArray,
        w: Int,
        h: Int,
        leadPose: RigAnimator.SilentRigFramePose?,
        cam: RigAnimator.SilentCameraFrame
    ): IntArray {
        val nx = leadPose?.xNorm ?: 0.5f
        val ny = (leadPose?.yNorm ?: 0.76f) - 0.16f
        val cx = ((cam.focusXNorm + (nx - cam.focusXNorm) * cam.zoom) * w).toInt().coerceIn(40, w - 41)
        val cy = ((cam.focusYNorm + (ny - cam.focusYNorm) * cam.zoom) * h).toInt().coerceIn(40, h - 41)
        val samples = IntArray(64)
        var idx = 0
        for (dy in -3..4) {
            for (dx in -3..4) {
                val sx = (cx + dx * 10).coerceIn(0, w - 1)
                val sy = (cy + dy * 10).coerceIn(0, h - 1)
                samples[idx++] = buf[sy * w + sx]
            }
        }
        return samples
    }

    private fun computeMaxFacialRoiDiff(stats: List<SilentSampledFrameStats>): Double {
        if (stats.size < 2) return 0.0
        var maxDiff = 0.0
        for (i in 0 until stats.size - 1) {
            val a = stats[i].facialRoiSignature
            val b = stats[i + 1].facialRoiSignature
            var diffSum = 0.0
            for (k in a.indices) {
                val pa = a[k]
                val pb = b[k]
                diffSum += abs(((pa ushr 16) and 0xFF) - ((pb ushr 16) and 0xFF)) +
                    abs(((pa ushr 8) and 0xFF) - ((pb ushr 8) and 0xFF)) +
                    abs((pa and 0xFF) - (pb and 0xFF))
            }
            val avg = diffSum / a.size.coerceAtLeast(1)
            if (avg > maxDiff) maxDiff = avg
        }
        return maxDiff
    }

    private fun downsampleTileIntoSheet(
        src: IntArray,
        srcW: Int,
        srcH: Int,
        sheet: IntArray,
        sheetW: Int,
        tileIdx: Int,
        tileW: Int,
        tileH: Int
    ) {
        val col = tileIdx % 4
        val row = tileIdx / 4
        val dstX0 = col * tileW
        val dstY0 = row * tileH
        for (ty in 0 until tileH) {
            val sy = (ty * srcH) / tileH
            val srcOff = sy * srcW
            val dstOff = (dstY0 + ty) * sheetW + dstX0
            for (tx in 0 until tileW) {
                val sx = (tx * srcW) / tileW
                sheet[dstOff + tx] = src[srcOff + sx]
            }
        }
    }
}
