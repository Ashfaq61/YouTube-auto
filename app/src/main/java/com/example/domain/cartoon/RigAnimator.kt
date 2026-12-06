package com.example.domain.cartoon

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

data class ComputedRigPose(
    val xNorm: Float,
    val yNorm: Float,
    val bobOffsetPx: Float,
    val walkSwingDeg: Float,
    val frontArmDeg: Float,
    val backArmDeg: Float,
    val headTiltDeg: Float,
    val breathScale: Float,
    val mouthViseme: MouthViseme,
    val eyeExpression: EyeExpression,
    val shadowScale: Float,
    val facingRight: Boolean
)

/**
 * Pure JVM rig & lip-sync frame solver (zero Android dependencies inside computeRigPose).
 */
object RigAnimator {

    fun computeRigPose(
        frameIndex: Int,
        fps: Int,
        actor: StoryActorSpec,
        isSpeaking: Boolean,
        audioRmsEnvelope: Float
    ): ComputedRigPose {
        val sec = frameIndex.toFloat() / fps.coerceAtLeast(1).toFloat()

        // Breathing idle motion
        val breathScale = 1.0f + 0.02f * sin(2.0 * PI * 0.45 * sec).toFloat()

        // Walk cycle or jump bounce
        val walkSwingDeg = when (actor.pose) {
            CharacterPose.WALKING -> sin(2.0 * PI * 2.0 * sec).toFloat() * 24f
            CharacterPose.JUMPING -> sin(2.0 * PI * 2.5 * sec).toFloat() * 18f
            else -> 0f
        }

        val bobOffsetPx = when (actor.pose) {
            CharacterPose.JUMPING -> -abs(sin(2.0 * PI * 2.5 * sec)).toFloat() * 36f
            CharacterPose.WALKING -> -abs(sin(2.0 * PI * 4.0 * sec)).toFloat() * 8f
            CharacterPose.TALKING -> if (isSpeaking) -abs(sin(2.0 * PI * 3.0 * sec)).toFloat() * 4f else 0f
            else -> 0f
        }

        val xDrift = if (actor.pose == CharacterPose.WALKING) {
            val dir = if (actor.facingRight) 1f else -1f
            (actor.xNorm + dir * 0.04f * sin(2.0 * PI * 0.2 * sec).toFloat()).coerceIn(0.14f, 0.86f)
        } else {
            actor.xNorm
        }

        val frontArmDeg = when {
            isSpeaking -> -28f + sin(2.0 * PI * 2.6 * sec).toFloat() * 22f
            actor.pose == CharacterPose.WAVING -> -110f + sin(2.0 * PI * 3.0 * sec).toFloat() * 28f
            actor.pose == CharacterPose.WALKING -> -walkSwingDeg * 0.85f
            else -> 8f * sin(2.0 * PI * 0.45 * sec).toFloat()
        }

        val backArmDeg = when {
            actor.pose == CharacterPose.WALKING -> walkSwingDeg * 0.85f
            isSpeaking -> 12f + sin(2.0 * PI * 1.8 * sec).toFloat() * 10f
            else -> -6f * sin(2.0 * PI * 0.45 * sec).toFloat()
        }

        val headTiltDeg = if (isSpeaking) {
            sin(2.0 * PI * 1.4 * sec).toFloat() * 6f
        } else {
            sin(2.0 * PI * 0.3 * sec).toFloat() * 2.5f
        }

        // Natural blinking ~every 3.2 seconds for ~2 frames
        val blinkPhase = ((sec * 10f).toInt() + actor.characterKey.hashCode().and(0x1F)) % 32
        val eyeExpr = if (blinkPhase in 0..1) {
            EyeExpression.BLINK
        } else {
            actor.emotion
        }

        val viseme = if (isSpeaking) {
            LipSyncAnalyzer.mapRmsToViseme(audioRmsEnvelope, frameIndex)
        } else {
            if (actor.emotion == EyeExpression.HAPPY) MouthViseme.SMILE else MouthViseme.CLOSED
        }

        val shadowScale = (1.0f - (abs(bobOffsetPx) / 140f)).coerceIn(0.55f, 1.0f)

        return ComputedRigPose(
            xNorm = xDrift,
            yNorm = actor.yNorm,
            bobOffsetPx = bobOffsetPx,
            walkSwingDeg = walkSwingDeg,
            frontArmDeg = frontArmDeg,
            backArmDeg = backArmDeg,
            headTiltDeg = headTiltDeg,
            breathScale = breathScale,
            mouthViseme = viseme,
            eyeExpression = eyeExpr,
            shadowScale = shadowScale,
            facingRight = actor.facingRight
        )
    }

    data class SilentRigFramePose(
        val xNorm: Float,
        val yNorm: Float,
        val bobOffsetPx: Float,
        val squashX: Float,
        val stretchY: Float,
        val bodyRotationDeg: Float,
        val walkSwingDeg: Float,
        val frontArmDeg: Float,
        val backArmDeg: Float,
        val headTiltDeg: Float,
        val eyeLookX: Float,
        val eyeLookY: Float,
        val isBlinking: Boolean,
        val expression: ComicExpression,
        val showReactionBubble: Boolean,
        val reactionBubbleSymbol: String,
        val dizzyOrbitDeg: Float,
        val shadowScale: Float,
        val facingRight: Boolean
    )

    data class SilentCameraFrame(
        val zoom: Float,
        val focusXNorm: Float,
        val focusYNorm: Float,
        val shakeXNorm: Float,
        val shakeYNorm: Float
    )

    fun resolveExpressionForProgress(actor: GagActorKeySpec, gagProgress: Float): ComicExpression {
        return when {
            gagProgress < 0.50f -> actor.startExpression
            gagProgress < 0.74f -> actor.twistExpression
            else -> actor.reactionExpression
        }
    }

    fun computeSilentCamera(gag: GagBeatSpec, gagProgress: Float, actors: List<GagActorKeySpec>): SilentCameraFrame {
        val lead = actors.firstOrNull()
        val targetX = lead?.let {
            it.startXNorm + (it.endXNorm - it.startXNorm) * (gagProgress / 0.55f).coerceIn(0f, 1f)
        } ?: 0.5f
        val targetY = (lead?.yNorm ?: 0.76f) - 0.16f

        // 4-shot comedy cadence (cut/zoom every 1.5-3.7s):
        // Wide Establishing (1.0x -> ~28% char height), Medium Action (1.48x -> ~41%),
        // Notice/Impact Close-up #1 (2.05x -> ~57%), Reaction/Dizzy Close-up #2 (2.25x -> ~63%)
        val zoom = when {
            gagProgress < 0.28f -> 1.0f
            gagProgress < 0.52f -> 1.48f
            gagProgress < 0.72f -> 2.05f
            gag.cameraReaction == CameraShot.PUSH_IN_REACTION || gag.cameraReaction == CameraShot.SHAKE_IMPACT -> {
                val t = ((gagProgress - 0.72f) / 0.18f).coerceIn(0f, 1f)
                val eased = t * t * (3f - 2f * t)
                2.05f + 0.20f * eased
            }
            else -> 2.18f
        }

        // Camera impact shake during slapstick twist (0.56..0.72)
        val inImpact = gagProgress in 0.56f..0.72f
        val shakeAmp = if (inImpact) {
            val decay = 1f - ((gagProgress - 0.56f) / 0.16f)
            0.018f * decay
        } else 0f
        val shakeX = if (inImpact) sin(gagProgress * 120.0).toFloat() * shakeAmp else 0f
        val shakeY = if (inImpact) sin(gagProgress * 165.0 + 1.1).toFloat() * shakeAmp else 0f

        return SilentCameraFrame(
            zoom = zoom,
            focusXNorm = targetX.coerceIn(0.25f, 0.75f),
            focusYNorm = targetY.coerceIn(0.25f, 0.75f),
            shakeXNorm = shakeX,
            shakeYNorm = shakeY
        )
    }

    fun computeSilentGagPose(
        gag: GagBeatSpec,
        gagProgress: Float,
        actor: GagActorKeySpec,
        frameIndex: Int,
        fps: Int
    ): SilentRigFramePose {
        val sec = frameIndex.toFloat() / fps.coerceAtLeast(1).toFloat()
        val expr = resolveExpressionForProgress(actor, gagProgress)

        // Position travel across Setup + BuildUp (0.0 -> 0.58)
        val moveT = (gagProgress / 0.58f).coerceIn(0f, 1f)
        var xNorm = actor.startXNorm + (actor.endXNorm - actor.startXNorm) * moveT
        var bobPx = 0f
        var squashX = 1.0f
        var stretchY = 1.0f
        var rotDeg = 0f
        var walkSwing = 0f
        var frontArm = 10f
        var backArm = -8f
        var headTilt = 0f

        when {
            gagProgress < 0.34f -> {
                // Setup: energetic comic walk / tiptoe
                val freq = if (actor.action == GagActionType.RUN_CHASE) 3.4 else 2.1
                walkSwing = sin(2.0 * PI * freq * sec).toFloat() * 26f
                bobPx = -abs(sin(2.0 * PI * freq * sec)).toFloat() * 14f
                frontArm = -walkSwing * 0.9f
                backArm = walkSwing * 0.9f
                headTilt = sin(2.0 * PI * 0.9 * sec).toFloat() * 5f
            }
            gagProgress < 0.54f -> {
                // Anticipation crouch just before slapstick gag hits!
                val antiT = ((gagProgress - 0.34f) / 0.20f).coerceIn(0f, 1f)
                val crouch = sin(antiT * PI).toFloat()
                squashX = 1.0f + 0.16f * crouch
                stretchY = 1.0f - 0.14f * crouch
                walkSwing = sin(2.0 * PI * 1.5 * sec).toFloat() * 12f
                frontArm = -35f * crouch
                headTilt = -10f * crouch
            }
            gagProgress < 0.74f -> {
                // Twist / Slapstick impact with squash & stretch, slip/fall/bounce overshoot!
                val twistT = ((gagProgress - 0.54f) / 0.20f).coerceIn(0f, 1f)
                when (actor.action) {
                    GagActionType.SLIP_FALL -> {
                        val arc = sin(twistT * PI).toFloat()
                        bobPx = -arc * 78f
                        rotDeg = -twistT * 76f
                        stretchY = 1.0f + 0.18f * arc
                        squashX = 1.0f - 0.12f * arc
                        frontArm = -135f * arc
                        backArm = 110f * arc
                    }
                    GagActionType.BOUNCE, GagActionType.LEAP_SHOCK -> {
                        val leap = abs(sin(twistT * PI * 2.0)).toFloat()
                        bobPx = -leap * 84f
                        stretchY = 1.0f + 0.22f * leap
                        squashX = 1.0f - 0.16f * leap
                        frontArm = -140f
                        backArm = -125f
                    }
                    else -> {
                        val jolt = sin(twistT * PI * 3.0).toFloat()
                        squashX = 1.0f + 0.18f * abs(jolt)
                        stretchY = 1.0f - 0.15f * abs(jolt)
                        headTilt = jolt * 18f
                        frontArm = -110f + jolt * 25f
                    }
                }
            }
            else -> {
                // Reaction close-up with overshoot spring settle
                val reactT = ((gagProgress - 0.74f) / 0.26f).coerceIn(0f, 1f)
                val settle = kotlin.math.exp(-reactT * 5.0).toFloat() * sin(reactT * 18.0).toFloat()
                squashX = 1.0f + 0.14f * settle
                stretchY = 1.0f - 0.12f * settle
                rotDeg = if (actor.action == GagActionType.SLIP_FALL) -20f * (1f - reactT) else 0f
                headTilt = when (expr) {
                    ComicExpression.DIZZY -> sin(sec * 12.0).toFloat() * 14f
                    ComicExpression.ANGRY -> -12f
                    ComicExpression.SMUG -> 8f
                    else -> 5f * settle
                }
                frontArm = if (expr == ComicExpression.HAPPY || expr == ComicExpression.SMUG) -118f else -42f
                backArm = if (expr == ComicExpression.SCARED || expr == ComicExpression.SHOCKED) -95f else 18f
                xNorm = actor.endXNorm
            }
        }

        // Dynamic eye look toward nearest hazard/partner
        val eyeLookX = (actor.eyeLookX + 0.22f * sin(sec * 2.2).toFloat()).coerceIn(-0.85f, 0.85f)
        val eyeLookY = if (gagProgress in 0.45f..0.72f) 0.35f else actor.eyeLookY

        val blinkPhase = ((sec * 10f).toInt() + actor.characterKey.hashCode().and(0x1F)) % 34
        val isBlinking = (blinkPhase in 0..1) && gagProgress < 0.72f

        val showBubble = gagProgress >= 0.68f && actor.reactionBubble.isNotBlank() &&
            SilentGagEngine.isValidReactionBubble(actor.reactionBubble)

        val shadowScale = (1.0f - (abs(bobPx) / 160f)).coerceIn(0.45f, 1.0f)

        return SilentRigFramePose(
            xNorm = xNorm.coerceIn(0.08f, 0.92f),
            yNorm = actor.yNorm,
            bobOffsetPx = bobPx,
            squashX = squashX.coerceIn(0.75f, 1.35f),
            stretchY = stretchY.coerceIn(0.75f, 1.35f),
            bodyRotationDeg = rotDeg,
            walkSwingDeg = walkSwing,
            frontArmDeg = frontArm,
            backArmDeg = backArm,
            headTiltDeg = headTilt,
            eyeLookX = eyeLookX,
            eyeLookY = eyeLookY,
            isBlinking = isBlinking,
            expression = expr,
            showReactionBubble = showBubble,
            reactionBubbleSymbol = actor.reactionBubble,
            dizzyOrbitDeg = (sec * 360f) % 360f,
            shadowScale = shadowScale,
            facingRight = actor.facingRight
        )
    }
}

/**
 * Draws layered 2D scenes and 10-layer articulated cartoon character rigs onto an Android Canvas.
 */
class LayeredCartoonCanvasDrawer {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(34, 34, 44)
        style = Paint.Style.STROKE
        strokeWidth = 3f
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }

    fun drawSceneBackdrop(
        canvas: Canvas,
        width: Int,
        height: Int,
        scene: StorySceneSpec,
        sceneProgress: Float
    ) {
        val w = width.toFloat()
        val h = height.toFloat()

        // 1. Sky gradient by timeOfDay
        val (topColor, bottomColor) = when (scene.timeOfDay.lowercase()) {
            "night" -> Color.rgb(12, 18, 48) to Color.rgb(34, 48, 92)
            "sunset" -> Color.rgb(123, 31, 162) to Color.rgb(255, 138, 101)
            else -> Color.rgb(56, 152, 236) to Color.rgb(179, 229, 252)
        }
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(0f, 0f, 0f, h * 0.75f, topColor, bottomColor, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        // Camera parallax offset
        val panX = when (scene.cameraMotion) {
            "pan_left" -> -sceneProgress * w * 0.08f
            "zoom_in" -> 0f
            else -> sin(sceneProgress * PI).toFloat() * w * 0.02f
        }

        // 2. Celestial body + drifting clouds / stars
        if (scene.timeOfDay.equals("night", ignoreCase = true)) {
            paint.color = Color.rgb(255, 245, 157)
            canvas.drawCircle(w * 0.78f + panX * 0.2f, h * 0.16f, w * 0.06f, paint)
            paint.color = Color.WHITE
            for (i in 0..14) {
                val sx = ((i * 97) % 100) / 100f * w
                val sy = ((i * 53) % 45) / 100f * h
                val twinkle = 2f + 2f * abs(sin((sceneProgress * 4 + i) * PI)).toFloat()
                canvas.drawCircle(sx, sy, twinkle, paint)
            }
        } else {
            paint.color = Color.rgb(255, 213, 79)
            canvas.drawCircle(w * 0.80f + panX * 0.25f, h * 0.16f, w * 0.08f, paint)
            // Clouds
            paint.color = Color.argb(220, 255, 255, 255)
            drawCloud(canvas, ((w * 0.22f + sceneProgress * w * 0.15f) % (w + 120f)) - 60f, h * 0.14f, w * 0.12f)
            drawCloud(canvas, ((w * 0.62f + sceneProgress * w * 0.10f) % (w + 120f)) - 60f, h * 0.22f, w * 0.09f)
        }

        // 3. Distant hills (parallax layer)
        val hillColor = when (scene.setting.lowercase()) {
            "forest" -> Color.rgb(46, 125, 50)
            "night_sky" -> Color.rgb(27, 38, 68)
            else -> Color.rgb(102, 187, 106)
        }
        paint.color = hillColor
        val hillPath = Path().apply {
            moveTo(0f, h * 0.72f)
            quadTo(w * 0.25f + panX * 0.5f, h * 0.54f, w * 0.55f + panX * 0.5f, h * 0.68f)
            quadTo(w * 0.82f + panX * 0.5f, h * 0.56f, w, h * 0.66f)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        canvas.drawPath(hillPath, paint)

        // 4. Ground foreground
        paint.color = when (scene.setting.lowercase()) {
            "home" -> Color.rgb(215, 204, 200)
            "school" -> Color.rgb(224, 224, 224)
            "night_sky" -> Color.rgb(38, 50, 56)
            else -> Color.rgb(76, 175, 80)
        }
        canvas.drawRect(0f, h * 0.70f, w, h, paint)

        // 5. Setting props (trees, village house, school board, or room window)
        drawSettingProps(canvas, w, h, scene.setting, panX)
    }

    private fun drawCloud(canvas: Canvas, cx: Float, cy: Float, radius: Float) {
        canvas.drawCircle(cx, cy, radius * 0.55f, paint)
        canvas.drawCircle(cx - radius * 0.45f, cy + radius * 0.1f, radius * 0.42f, paint)
        canvas.drawCircle(cx + radius * 0.45f, cy + radius * 0.1f, radius * 0.45f, paint)
    }

    private fun drawSettingProps(canvas: Canvas, w: Float, h: Float, setting: String, panX: Float) {
        when (setting.lowercase()) {
            "forest" -> {
                drawCartoonTree(canvas, w * 0.16f + panX, h * 0.70f, h * 0.22f)
                drawCartoonTree(canvas, w * 0.84f + panX, h * 0.71f, h * 0.25f)
            }
            "school" -> {
                // Classroom wall & green chalkboard
                paint.color = Color.rgb(255, 248, 225)
                canvas.drawRect(0f, 0f, w, h * 0.70f, paint)
                paint.color = Color.rgb(121, 85, 72)
                canvas.drawRoundRect(RectF(w * 0.15f, h * 0.16f, w * 0.85f, h * 0.50f), 14f, 14f, paint)
                paint.color = Color.rgb(27, 94, 32)
                canvas.drawRect(w * 0.18f, h * 0.19f, w * 0.82f, h * 0.47f, paint)
            }
            "home" -> {
                // Warm room backdrop + window
                paint.color = Color.rgb(255, 243, 224)
                canvas.drawRect(0f, 0f, w, h * 0.70f, paint)
                paint.color = Color.rgb(129, 212, 250)
                canvas.drawRect(w * 0.62f, h * 0.20f, w * 0.86f, h * 0.44f, paint)
                canvas.drawRect(w * 0.62f, h * 0.20f, w * 0.86f, h * 0.44f, outlinePaint)
            }
            else -> {
                // Village house + tree
                drawCartoonTree(canvas, w * 0.15f + panX, h * 0.70f, h * 0.20f)
                val hx = w * 0.76f + panX
                val hy = h * 0.70f
                val hw = w * 0.18f
                val hh = h * 0.14f
                paint.color = Color.rgb(255, 224, 178)
                canvas.drawRect(hx - hw / 2f, hy - hh, hx + hw / 2f, hy, paint)
                canvas.drawRect(hx - hw / 2f, hy - hh, hx + hw / 2f, hy, outlinePaint)
                paint.color = Color.rgb(216, 67, 21)
                val roof = Path().apply {
                    moveTo(hx - hw * 0.62f, hy - hh)
                    lineTo(hx, hy - hh * 1.65f)
                    lineTo(hx + hw * 0.62f, hy - hh)
                    close()
                }
                canvas.drawPath(roof, paint)
                canvas.drawPath(roof, outlinePaint)
            }
        }
    }

    private fun drawCartoonTree(canvas: Canvas, baseX: Float, baseY: Float, treeHeight: Float) {
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(109, 76, 65)
        canvas.drawRect(baseX - treeHeight * 0.09f, baseY - treeHeight * 0.55f, baseX + treeHeight * 0.09f, baseY, paint)
        paint.color = Color.rgb(56, 142, 60)
        canvas.drawCircle(baseX, baseY - treeHeight * 0.72f, treeHeight * 0.34f, paint)
        paint.color = Color.rgb(76, 175, 80)
        canvas.drawCircle(baseX - treeHeight * 0.18f, baseY - treeHeight * 0.58f, treeHeight * 0.24f, paint)
        canvas.drawCircle(baseX + treeHeight * 0.18f, baseY - treeHeight * 0.58f, treeHeight * 0.24f, paint)
    }

    fun drawCharacterRig(
        canvas: Canvas,
        width: Int,
        height: Int,
        rig: CharacterSpriteRig,
        pose: ComputedRigPose,
        scaleFactor: Float = 1.0f
    ) {
        val baseUnit = minOf(width, height) * 0.14f * scaleFactor
        val cx = width * pose.xNorm
        val groundY = height * pose.yNorm
        val bodyY = groundY + pose.bobOffsetPx

        canvas.save()
        // Flip horizontally if facing left
        if (!pose.facingRight) {
            canvas.scale(-1f, 1f, cx, groundY)
        }

        // Layer 1: Shadow
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(75, 0, 0, 0)
        val sw = baseUnit * 0.72f * pose.shadowScale
        val sh = baseUnit * 0.18f * pose.shadowScale
        canvas.drawOval(RectF(cx - sw, groundY - sh * 0.4f, cx + sw, groundY + sh), paint)

        // Layer 2: Back Arm / Animal Tail
        if (rig.isAnimal) {
            canvas.save()
            canvas.rotate(pose.backArmDeg * 1.4f, cx - baseUnit * 0.32f, bodyY - baseUnit * 0.35f)
            paint.color = rig.primaryColorRgb
            canvas.drawRoundRect(
                RectF(cx - baseUnit * 0.85f, bodyY - baseUnit * 0.42f, cx - baseUnit * 0.25f, bodyY - baseUnit * 0.25f),
                12f, 12f, paint
            )
            canvas.restore()
        } else {
            drawArm(canvas, cx - baseUnit * 0.32f, bodyY - baseUnit * 0.72f, baseUnit, pose.backArmDeg, rig.primaryColorRgb, rig.skinOrFurRgb)
        }

        // Layer 3: Legs
        drawLeg(canvas, cx - baseUnit * 0.18f, bodyY - baseUnit * 0.32f, baseUnit, pose.walkSwingDeg, rig.secondaryColorRgb)
        drawLeg(canvas, cx + baseUnit * 0.18f, bodyY - baseUnit * 0.32f, baseUnit, -pose.walkSwingDeg, rig.secondaryColorRgb)

        // Layer 4: Torso / Outfit
        canvas.save()
        canvas.scale(1.0f, pose.breathScale, cx, bodyY - baseUnit * 0.3f)
        paint.color = rig.primaryColorRgb
        val torsoRect = RectF(cx - baseUnit * 0.38f, bodyY - baseUnit * 0.85f, cx + baseUnit * 0.38f, bodyY - baseUnit * 0.24f)
        canvas.drawRoundRect(torsoRect, baseUnit * 0.22f, baseUnit * 0.22f, paint)
        canvas.drawRoundRect(torsoRect, baseUnit * 0.22f, baseUnit * 0.22f, outlinePaint)

        // Secondary waistcoat / dupatta / fur belly
        paint.color = rig.secondaryColorRgb
        val innerRect = RectF(cx - baseUnit * 0.22f, bodyY - baseUnit * 0.80f, cx + baseUnit * 0.22f, bodyY - baseUnit * 0.30f)
        canvas.drawRoundRect(innerRect, baseUnit * 0.14f, baseUnit * 0.14f, paint)
        canvas.restore()

        // Layer 5..10: Head Group (rotates with headTiltDeg)
        val headCx = cx
        val headCy = bodyY - baseUnit * 1.18f
        val headR = baseUnit * 0.42f
        canvas.save()
        canvas.rotate(pose.headTiltDeg, headCx, bodyY - baseUnit * 0.85f)

        // Animal mane or ears behind head
        if (rig.outfitStyle == "FUR_MANE") {
            paint.color = rig.primaryColorRgb
            canvas.drawCircle(headCx, headCy, headR * 1.28f, paint)
            canvas.drawCircle(headCx, headCy, headR * 1.28f, outlinePaint)
        } else if (rig.isAnimal) {
            paint.color = rig.primaryColorRgb
            canvas.drawCircle(headCx - headR * 0.70f, headCy - headR * 0.72f, headR * 0.32f, paint)
            canvas.drawCircle(headCx + headR * 0.70f, headCy - headR * 0.72f, headR * 0.32f, paint)
        }

        // Layer 5: Head base
        paint.color = rig.skinOrFurRgb
        canvas.drawCircle(headCx, headCy, headR, paint)
        canvas.drawCircle(headCx, headCy, headR, outlinePaint)

        // Layer 6: White Beard for elder
        if (rig.characterKey == "chacha_mian") {
            paint.color = Color.WHITE
            val beard = Path().apply {
                moveTo(headCx - headR * 0.65f, headCy + headR * 0.15f)
                quadTo(headCx, headCy + headR * 1.35f, headCx + headR * 0.65f, headCy + headR * 0.15f)
                close()
            }
            canvas.drawPath(beard, paint)
            canvas.drawPath(beard, outlinePaint)
        }

        // Layer 7: Eyes & Eyebrows
        drawEyes(canvas, headCx, headCy - headR * 0.12f, headR, pose.eyeExpression)

        // Layer 8: Lip-Sync Mouth Viseme (or beak for parrot)
        drawMouthViseme(canvas, headCx, headCy + headR * 0.36f, headR, pose.mouthViseme, rig.characterKey == "mithu_parrot")

        // Layer 10: Headgear
        drawHeadgear(canvas, headCx, headCy, headR, rig)

        canvas.restore()

        // Layer 9: Front Arm (gestures when speaking)
        if (!rig.isAnimal) {
            drawArm(canvas, cx + baseUnit * 0.32f, bodyY - baseUnit * 0.72f, baseUnit, pose.frontArmDeg, rig.primaryColorRgb, rig.skinOrFurRgb)
        }

        canvas.restore()
    }

    private fun drawArm(canvas: Canvas, pivotX: Float, pivotY: Float, unit: Float, deg: Float, sleeveColor: Int, handColor: Int) {
        canvas.save()
        canvas.rotate(deg, pivotX, pivotY)
        paint.style = Paint.Style.FILL
        paint.color = sleeveColor
        val armRect = RectF(pivotX - unit * 0.10f, pivotY, pivotX + unit * 0.10f, pivotY + unit * 0.44f)
        canvas.drawRoundRect(armRect, 10f, 10f, paint)
        canvas.drawRoundRect(armRect, 10f, 10f, outlinePaint)
        paint.color = handColor
        canvas.drawCircle(pivotX, pivotY + unit * 0.46f, unit * 0.09f, paint)
        canvas.restore()
    }

    private fun drawLeg(canvas: Canvas, pivotX: Float, pivotY: Float, unit: Float, deg: Float, trouserColor: Int) {
        canvas.save()
        canvas.rotate(deg, pivotX, pivotY)
        paint.style = Paint.Style.FILL
        paint.color = trouserColor
        val legRect = RectF(pivotX - unit * 0.11f, pivotY, pivotX + unit * 0.11f, pivotY + unit * 0.34f)
        canvas.drawRoundRect(legRect, 8f, 8f, paint)
        canvas.drawRoundRect(legRect, 8f, 8f, outlinePaint)
        paint.color = Color.rgb(62, 39, 35)
        canvas.drawOval(RectF(pivotX - unit * 0.13f, pivotY + unit * 0.28f, pivotX + unit * 0.18f, pivotY + unit * 0.40f), paint)
        canvas.restore()
    }

    private fun drawEyes(canvas: Canvas, cx: Float, cy: Float, headR: Float, expr: EyeExpression) {
        val eyeOffsetX = headR * 0.32f
        val eyeR = headR * 0.19f
        if (expr == EyeExpression.BLINK) {
            paint.color = Color.rgb(34, 34, 44)
            paint.strokeWidth = 4f
            canvas.drawLine(cx - eyeOffsetX - eyeR, cy, cx - eyeOffsetX + eyeR, cy, paint)
            canvas.drawLine(cx + eyeOffsetX - eyeR, cy, cx + eyeOffsetX + eyeR, cy, paint)
            return
        }

        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        canvas.drawCircle(cx - eyeOffsetX, cy, eyeR, paint)
        canvas.drawCircle(cx + eyeOffsetX, cy, eyeR, paint)
        paint.color = Color.rgb(25, 25, 35)
        val pupilR = if (expr == EyeExpression.SURPRISED) eyeR * 0.42f else eyeR * 0.58f
        canvas.drawCircle(cx - eyeOffsetX + 2f, cy, pupilR, paint)
        canvas.drawCircle(cx + eyeOffsetX + 2f, cy, pupilR, paint)
        // Shine highlight
        paint.color = Color.WHITE
        canvas.drawCircle(cx - eyeOffsetX, cy - pupilR * 0.4f, pupilR * 0.3f, paint)
        canvas.drawCircle(cx + eyeOffsetX, cy - pupilR * 0.4f, pupilR * 0.3f, paint)
    }

    private fun drawMouthViseme(canvas: Canvas, cx: Float, cy: Float, headR: Float, viseme: MouthViseme, isBeak: Boolean) {
        if (isBeak) {
            paint.style = Paint.Style.FILL
            paint.color = Color.rgb(255, 111, 0)
            val gap = when (viseme) {
                MouthViseme.WIDE_OPEN -> headR * 0.20f
                MouthViseme.O_SHAPE, MouthViseme.SMALL_OPEN -> headR * 0.12f
                else -> headR * 0.03f
            }
            val upper = Path().apply {
                moveTo(cx - headR * 0.15f, cy - headR * 0.05f)
                lineTo(cx + headR * 0.32f, cy)
                lineTo(cx - headR * 0.15f, cy + headR * 0.06f)
                close()
            }
            canvas.drawPath(upper, paint)
            if (gap > headR * 0.05f) {
                paint.color = Color.rgb(183, 28, 28)
                canvas.drawCircle(cx + headR * 0.02f, cy + gap * 0.5f, gap * 0.6f, paint)
            }
            return
        }

        paint.style = Paint.Style.FILL
        when (viseme) {
            MouthViseme.CLOSED -> {
                paint.color = Color.rgb(140, 45, 45)
                canvas.drawLine(cx - headR * 0.18f, cy, cx + headR * 0.18f, cy, outlinePaint)
            }
            MouthViseme.SMILE -> {
                paint.color = Color.rgb(183, 28, 28)
                canvas.drawArc(RectF(cx - headR * 0.24f, cy - headR * 0.10f, cx + headR * 0.24f, cy + headR * 0.18f), 0f, 180f, true, paint)
            }
            MouthViseme.SMALL_OPEN -> {
                paint.color = Color.rgb(183, 28, 28)
                canvas.drawOval(RectF(cx - headR * 0.15f, cy - headR * 0.06f, cx + headR * 0.15f, cy + headR * 0.10f), paint)
            }
            MouthViseme.O_SHAPE -> {
                paint.color = Color.rgb(160, 20, 20)
                canvas.drawCircle(cx, cy + headR * 0.04f, headR * 0.14f, paint)
            }
            MouthViseme.WIDE_OPEN -> {
                paint.color = Color.rgb(160, 20, 20)
                canvas.drawOval(RectF(cx - headR * 0.22f, cy - headR * 0.08f, cx + headR * 0.22f, cy + headR * 0.18f), paint)
                paint.color = Color.WHITE
                canvas.drawRect(cx - headR * 0.14f, cy - headR * 0.07f, cx + headR * 0.14f, cy - headR * 0.01f, paint)
            }
        }
    }

    private fun drawHeadgear(canvas: Canvas, headCx: Float, headCy: Float, headR: Float, rig: CharacterSpriteRig) {
        paint.style = Paint.Style.FILL
        when (rig.headgearStyle.uppercase()) {
            "PAGRI" -> {
                paint.color = rig.secondaryColorRgb
                canvas.drawRoundRect(RectF(headCx - headR * 1.05f, headCy - headR * 1.15f, headCx + headR * 1.05f, headCy - headR * 0.35f), 20f, 20f, paint)
                canvas.drawRoundRect(RectF(headCx - headR * 1.05f, headCy - headR * 1.15f, headCx + headR * 1.05f, headCy - headR * 0.35f), 20f, 20f, outlinePaint)
            }
            "TOPI" -> {
                paint.color = rig.primaryColorRgb
                canvas.drawArc(RectF(headCx - headR * 0.92f, headCy - headR * 1.18f, headCx + headR * 0.92f, headCy - headR * 0.25f), 180f, 180f, true, paint)
            }
            "BOW" -> {
                paint.color = rig.secondaryColorRgb
                canvas.drawCircle(headCx - headR * 0.55f, headCy - headR * 0.85f, headR * 0.24f, paint)
                canvas.drawCircle(headCx - headR * 0.25f, headCy - headR * 0.92f, headR * 0.20f, paint)
            }
            "CREST" -> {
                paint.color = rig.secondaryColorRgb
                canvas.drawCircle(headCx, headCy - headR * 1.02f, headR * 0.22f, paint)
            }
        }
    }

    /**
     * Renders an entire Silent 2D Comedy frame with painterly desaturated backdrop,
     * camera push-in / impact shake, props, 10-layer comic character rigs (9 expressions,
     * squash & stretch, eyelids, nose, cheeks), and optional zero-text symbol bubbles.
     */
    fun drawSilentComedyScene(
        canvas: Canvas,
        width: Int,
        height: Int,
        gag: GagBeatSpec,
        gagProgress: Float,
        frameIndex: Int,
        fps: Int
    ) {
        val cam = RigAnimator.computeSilentCamera(gag, gagProgress, gag.actors)
        val w = width.toFloat()
        val h = height.toFloat()

        canvas.save()
        canvas.translate(cam.shakeXNorm * w, cam.shakeYNorm * h)
        if (cam.zoom > 1.001f) {
            canvas.scale(cam.zoom, cam.zoom, cam.focusXNorm * w, cam.focusYNorm * h)
        }

        drawPainterlyBackdrop(canvas, w, h, gag.backgroundSetting, gagProgress)

        gag.props.forEach { prop ->
            drawComicProp(canvas, w, h, prop, gagProgress)
        }

        gag.actors.forEach { actorSpec ->
            val rig = CharacterSpriteLibrary.findRig(actorSpec.characterKey)
            val pose = RigAnimator.computeSilentGagPose(gag, gagProgress, actorSpec, frameIndex, fps)
            drawSilentComedyCharacterRig(canvas, w, h, rig, pose, actorSpec.scale)
        }

        canvas.restore()
    }

    private fun drawPainterlyBackdrop(
        canvas: Canvas,
        w: Float,
        h: Float,
        setting: String,
        progress: Float
    ) {
        val (skyTop, skyBot, groundColor, hillColor) = when (setting.lowercase()) {
            "home" -> listOf(
                Color.rgb(232, 224, 213),
                Color.rgb(244, 236, 224),
                Color.rgb(203, 184, 162),
                Color.rgb(218, 206, 192)
            )
            "office" -> listOf(
                Color.rgb(208, 219, 229),
                Color.rgb(227, 234, 240),
                Color.rgb(176, 186, 194),
                Color.rgb(193, 204, 214)
            )
            "park" -> listOf(
                Color.rgb(168, 203, 224),
                Color.rgb(217, 233, 227),
                Color.rgb(142, 178, 134),
                Color.rgb(118, 154, 118)
            )
            else -> listOf( // desaturated warm storybook street
                Color.rgb(174, 201, 222),
                Color.rgb(226, 230, 224),
                Color.rgb(162, 160, 154),
                Color.rgb(138, 158, 142)
            )
        }

        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(0f, 0f, 0f, h * 0.76f, skyTop, skyBot, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        // Soft painterly texture clouds / watercolor blotches
        paint.color = Color.argb(70, 255, 255, 255)
        drawCloud(canvas, w * (0.20f + progress * 0.08f), h * 0.16f, w * 0.16f)
        drawCloud(canvas, w * (0.72f - progress * 0.05f), h * 0.24f, w * 0.12f)

        // Muted midground hill / wall band
        paint.color = hillColor
        val hill = Path().apply {
            moveTo(0f, h * 0.72f)
            quadTo(w * 0.30f, h * 0.58f, w * 0.60f, h * 0.67f)
            quadTo(w * 0.85f, h * 0.60f, w, h * 0.69f)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        canvas.drawPath(hill, paint)

        // Setting silhouettes in soft muted tones
        if (setting.equals("street", ignoreCase = true)) {
            paint.color = Color.rgb(216, 198, 176)
            canvas.drawRect(w * 0.06f, h * 0.42f, w * 0.28f, h * 0.72f, paint)
            paint.color = Color.rgb(198, 184, 172)
            canvas.drawRect(w * 0.74f, h * 0.38f, w * 0.94f, h * 0.72f, paint)
            // Soft curb stripe
            paint.color = Color.rgb(186, 182, 174)
            canvas.drawRect(0f, h * 0.70f, w, h * 0.74f, paint)
        } else if (setting.equals("office", ignoreCase = true)) {
            paint.color = Color.rgb(164, 178, 190)
            canvas.drawRect(w * 0.14f, h * 0.22f, w * 0.44f, h * 0.46f, paint)
            canvas.drawRect(w * 0.56f, h * 0.22f, w * 0.86f, h * 0.46f, paint)
        } else if (setting.equals("park", ignoreCase = true)) {
            drawCartoonTree(canvas, w * 0.14f, h * 0.72f, h * 0.22f)
            drawCartoonTree(canvas, w * 0.86f, h * 0.72f, h * 0.24f)
        }

        // Foreground floor
        paint.color = groundColor
        canvas.drawRect(0f, h * 0.72f, w, h, paint)
    }

    private fun drawComicProp(canvas: Canvas, w: Float, h: Float, prop: GagPropSpec, progress: Float) {
        val px = w * prop.xNorm
        val py = h * prop.yNorm
        val u = minOf(w, h) * 0.06f * prop.scale
        paint.style = Paint.Style.FILL
        when (prop.propType.lowercase()) {
            "banana_peel" -> {
                // Curved 3-petal yellow banana peel with dark stem & brown/black tips
                val yellowMain = Color.rgb(248, 212, 54)
                val yellowShade = Color.rgb(222, 178, 28)
                val tipDark = Color.rgb(48, 30, 14)

                val leftPetal = Path().apply {
                    moveTo(px - u * 0.1f, py - u * 0.55f)
                    quadTo(px - u * 0.75f, py - u * 0.2f, px - u * 1.15f, py + u * 0.28f)
                    quadTo(px - u * 0.55f, py + u * 0.15f, px - u * 0.05f, py - u * 0.25f)
                    close()
                }
                val rightPetal = Path().apply {
                    moveTo(px + u * 0.1f, py - u * 0.55f)
                    quadTo(px + u * 0.75f, py - u * 0.2f, px + u * 1.18f, py + u * 0.26f)
                    quadTo(px + u * 0.55f, py + u * 0.16f, px + u * 0.05f, py - u * 0.25f)
                    close()
                }
                val midPetal = Path().apply {
                    moveTo(px - u * 0.14f, py - u * 0.45f)
                    quadTo(px - u * 0.10f, py + u * 0.15f, px + u * 0.18f, py + u * 0.42f)
                    quadTo(px + u * 0.34f, py + u * 0.10f, px + u * 0.14f, py - u * 0.45f)
                    close()
                }
                paint.color = yellowShade
                canvas.drawPath(midPetal, paint)
                canvas.drawPath(midPetal, outlinePaint)
                paint.color = yellowMain
                canvas.drawPath(leftPetal, paint)
                canvas.drawPath(leftPetal, outlinePaint)
                canvas.drawPath(rightPetal, paint)
                canvas.drawPath(rightPetal, outlinePaint)

                // Dark stem & curled black peel tips
                paint.color = tipDark
                canvas.drawRoundRect(RectF(px - u * 0.14f, py - u * 0.76f, px + u * 0.14f, py - u * 0.45f), 4f, 4f, paint)
                canvas.drawCircle(px - u * 1.12f, py + u * 0.25f, u * 0.11f, paint)
                canvas.drawCircle(px + u * 1.15f, py + u * 0.23f, u * 0.11f, paint)
                canvas.drawCircle(px + u * 0.18f, py + u * 0.40f, u * 0.10f, paint)
            }
            "puddle" -> {
                paint.color = Color.rgb(112, 146, 168)
                canvas.drawOval(RectF(px - u * 1.6f, py - u * 0.28f, px + u * 1.6f, py + u * 0.34f), paint)
                paint.color = Color.rgb(178, 212, 232)
                canvas.drawOval(RectF(px - u * 0.9f, py - u * 0.12f, px + u * 0.5f, py + u * 0.10f), paint)
            }
            "paint_bucket", "flower_pot" -> {
                paint.color = if (prop.propType == "paint_bucket") Color.rgb(212, 92, 92) else Color.rgb(184, 114, 78)
                val lift = if (progress in 0.54f..0.70f) -sin(((progress - 0.54f) / 0.16f) * PI).toFloat() * u * 1.4f else 0f
                val r = RectF(px - u * 0.7f, py - u * 1.1f + lift, px + u * 0.7f, py + lift)
                canvas.drawRoundRect(r, 8f, 8f, paint)
                canvas.drawRoundRect(r, 8f, 8f, outlinePaint)
            }
            else -> {
                paint.color = Color.rgb(166, 134, 98)
                val r = RectF(px - u * 0.9f, py - u * 0.7f, px + u * 0.9f, py)
                canvas.drawRoundRect(r, 10f, 10f, paint)
                canvas.drawRoundRect(r, 10f, 10f, outlinePaint)
            }
        }
    }

    fun drawSilentComedyCharacterRig(
        canvas: Canvas,
        w: Float,
        h: Float,
        rig: CharacterSpriteRig,
        pose: RigAnimator.SilentRigFramePose,
        scaleFactor: Float
    ) {
        // Height-proportional unit ensures >=25% frame height in wide shots (1.0x) and 55-70% in close-ups
        val baseUnit = h * 0.135f * scaleFactor
        val cx = w * pose.xNorm
        val groundY = h * pose.yNorm
        val bodyY = groundY + pose.bobOffsetPx

        canvas.save()
        // Shadow stays on ground
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(65, 0, 0, 0)
        canvas.drawOval(
            RectF(cx - baseUnit * 0.65f * pose.shadowScale, groundY - baseUnit * 0.1f, cx + baseUnit * 0.65f * pose.shadowScale, groundY + baseUnit * 0.18f),
            paint
        )

        canvas.translate(cx, groundY)
        canvas.rotate(pose.bodyRotationDeg)
        canvas.scale(
            (if (pose.facingRight) 1f else -1f) * pose.squashX,
            pose.stretchY
        )
        canvas.translate(-cx, -groundY)

        // Thin rubber-hose back arm & legs
        drawThinLimb(canvas, cx - baseUnit * 0.24f, bodyY - baseUnit * 0.68f, baseUnit * 0.48f, pose.backArmDeg, rig.skinOrFurRgb)
        drawThinLimb(canvas, cx - baseUnit * 0.14f, bodyY - baseUnit * 0.30f, baseUnit * 0.32f, pose.walkSwingDeg, rig.secondaryColorRgb)
        drawThinLimb(canvas, cx + baseUnit * 0.14f, bodyY - baseUnit * 0.30f, baseUnit * 0.32f, -pose.walkSwingDeg, rig.secondaryColorRgb)

        // Solid-color clothes torso (smaller relative to big round comic head!)
        paint.color = rig.primaryColorRgb
        val torso = RectF(cx - baseUnit * 0.28f, bodyY - baseUnit * 0.78f, cx + baseUnit * 0.28f, bodyY - baseUnit * 0.25f)
        canvas.drawRoundRect(torso, baseUnit * 0.18f, baseUnit * 0.18f, paint)
        canvas.drawRoundRect(torso, baseUnit * 0.18f, baseUnit * 0.18f, outlinePaint)

        // Big round comic head!
        val headCx = cx
        val headCy = bodyY - baseUnit * 1.24f
        val headR = baseUnit * 0.56f
        canvas.save()
        canvas.rotate(pose.headTiltDeg, headCx, bodyY - baseUnit * 0.78f)

        paint.color = rig.skinOrFurRgb
        canvas.drawCircle(headCx, headCy, headR, paint)
        canvas.drawCircle(headCx, headCy, headR, outlinePaint)

        // Rosy cheeks & exaggerated round nose
        paint.color = Color.argb(115, 255, 118, 118)
        canvas.drawCircle(headCx - headR * 0.50f, headCy + headR * 0.22f, headR * 0.16f, paint)
        canvas.drawCircle(headCx + headR * 0.50f, headCy + headR * 0.22f, headR * 0.16f, paint)
        paint.color = rig.noseTintRgb
        canvas.drawOval(RectF(headCx - headR * 0.14f, headCy + headR * 0.02f, headCx + headR * 0.18f, headCy + headR * 0.24f), paint)
        canvas.drawOval(RectF(headCx - headR * 0.14f, headCy + headR * 0.02f, headCx + headR * 0.18f, headCy + headR * 0.24f), outlinePaint)

        drawComicEyesAndEyelids(canvas, headCx, headCy - headR * 0.16f, headR, pose)
        drawComicMouth(canvas, headCx, headCy + headR * 0.45f, headR, pose.expression)
        drawHeadgear(canvas, headCx, headCy, headR, rig)

        canvas.restore()

        // Front thin limb
        drawThinLimb(canvas, cx + baseUnit * 0.24f, bodyY - baseUnit * 0.68f, baseUnit * 0.48f, pose.frontArmDeg, rig.skinOrFurRgb)
        canvas.restore()

        // Dizzy stars or zero-text reaction bubble above character
        if (pose.expression == ComicExpression.DIZZY) {
            paint.color = Color.rgb(255, 214, 64)
            for (sIdx in 0..2) {
                val ang = Math.toRadians((pose.dizzyOrbitDeg + sIdx * 120f).toDouble())
                val sx = cx + kotlin.math.cos(ang).toFloat() * baseUnit * 0.55f
                val sy = bodyY - baseUnit * 1.92f + kotlin.math.sin(ang).toFloat() * baseUnit * 0.14f
                canvas.drawCircle(sx, sy, baseUnit * 0.09f, paint)
            }
        }
        if (pose.showReactionBubble && pose.reactionBubbleSymbol.isNotBlank()) {
            drawSymbolOnlyBubble(canvas, cx + baseUnit * 0.65f, bodyY - baseUnit * 1.85f, baseUnit * 0.36f, pose.reactionBubbleSymbol)
        }
    }

    private fun drawThinLimb(canvas: Canvas, px: Float, py: Float, len: Float, deg: Float, colorRgb: Int) {
        canvas.save()
        canvas.rotate(deg, px, py)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = len * 0.18f
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = Color.rgb(34, 34, 44)
        canvas.drawLine(px, py, px, py + len, paint)
        paint.strokeWidth = len * 0.13f
        paint.color = colorRgb
        canvas.drawLine(px, py, px, py + len, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(px, py + len, len * 0.12f, paint)
        canvas.restore()
    }

    private fun drawComicEyesAndEyelids(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        headR: Float,
        pose: RigAnimator.SilentRigFramePose
    ) {
        val eyeOffsetX = headR * 0.34f
        val eyeR = headR * 0.24f
        val expr = pose.expression

        if (pose.isBlinking || expr == ComicExpression.SLEEPY) {
            paint.style = Paint.Style.STROKE
            paint.color = Color.rgb(34, 34, 44)
            paint.strokeWidth = 5f
            canvas.drawArc(RectF(cx - eyeOffsetX - eyeR, cy - eyeR * 0.3f, cx - eyeOffsetX + eyeR, cy + eyeR * 0.4f), 0f, 180f, false, paint)
            canvas.drawArc(RectF(cx + eyeOffsetX - eyeR, cy - eyeR * 0.3f, cx + eyeOffsetX + eyeR, cy + eyeR * 0.4f), 0f, 180f, false, paint)
            paint.style = Paint.Style.FILL
            return
        }

        // Large cartoon sclera
        val scaleY = if (expr == ComicExpression.SHOCKED || expr == ComicExpression.SCARED) 1.25f else 1.0f
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        canvas.drawOval(RectF(cx - eyeOffsetX - eyeR, cy - eyeR * scaleY, cx - eyeOffsetX + eyeR, cy + eyeR * scaleY), paint)
        canvas.drawOval(RectF(cx + eyeOffsetX - eyeR, cy - eyeR * scaleY, cx + eyeOffsetX + eyeR, cy + eyeR * scaleY), paint)
        canvas.drawOval(RectF(cx - eyeOffsetX - eyeR, cy - eyeR * scaleY, cx - eyeOffsetX + eyeR, cy + eyeR * scaleY), outlinePaint)
        canvas.drawOval(RectF(cx + eyeOffsetX - eyeR, cy - eyeR * scaleY, cx + eyeOffsetX + eyeR, cy + eyeR * scaleY), outlinePaint)

        // Pupils looking in target direction
        val shiftX = pose.eyeLookX * eyeR * 0.42f
        val shiftY = pose.eyeLookY * eyeR * 0.35f
        val pupilR = when (expr) {
            ComicExpression.SCARED, ComicExpression.SHOCKED -> eyeR * 0.32f
            else -> eyeR * 0.54f
        }
        paint.color = Color.rgb(22, 24, 32)
        canvas.drawCircle(cx - eyeOffsetX + shiftX, cy + shiftY, pupilR, paint)
        canvas.drawCircle(cx + eyeOffsetX + shiftX, cy + shiftY, pupilR, paint)

        // Half eyelid for SMUG or ANGRY
        if (expr == ComicExpression.SMUG || expr == ComicExpression.ANGRY) {
            paint.color = Color.rgb(245, 210, 175)
            canvas.drawArc(RectF(cx - eyeOffsetX - eyeR, cy - eyeR, cx - eyeOffsetX + eyeR, cy + eyeR * 0.2f), 180f, 180f, true, paint)
            canvas.drawArc(RectF(cx + eyeOffsetX - eyeR, cy - eyeR, cx + eyeOffsetX + eyeR, cy + eyeR * 0.2f), 180f, 180f, true, paint)
        }

        // Expressive eyebrows
        paint.style = Paint.Style.STROKE
        paint.color = Color.rgb(34, 34, 44)
        paint.strokeWidth = 5f
        when (expr) {
            ComicExpression.ANGRY -> {
                canvas.drawLine(cx - eyeOffsetX - eyeR, cy - eyeR * 1.2f, cx - eyeOffsetX + eyeR * 0.8f, cy - eyeR * 0.75f, paint)
                canvas.drawLine(cx + eyeOffsetX - eyeR * 0.8f, cy - eyeR * 0.75f, cx + eyeOffsetX + eyeR, cy - eyeR * 1.2f, paint)
            }
            ComicExpression.SAD -> {
                canvas.drawLine(cx - eyeOffsetX - eyeR, cy - eyeR * 0.8f, cx - eyeOffsetX + eyeR * 0.8f, cy - eyeR * 1.25f, paint)
                canvas.drawLine(cx + eyeOffsetX - eyeR * 0.8f, cy - eyeR * 1.25f, cx + eyeOffsetX + eyeR, cy - eyeR * 0.8f, paint)
            }
            ComicExpression.SHOCKED, ComicExpression.SCARED -> {
                canvas.drawArc(RectF(cx - eyeOffsetX - eyeR, cy - eyeR * 1.7f, cx - eyeOffsetX + eyeR, cy - eyeR * 1.1f), 180f, 180f, false, paint)
                canvas.drawArc(RectF(cx + eyeOffsetX - eyeR, cy - eyeR * 1.7f, cx + eyeOffsetX + eyeR, cy - eyeR * 1.1f), 180f, 180f, false, paint)
            }
            else -> {
                canvas.drawLine(cx - eyeOffsetX - eyeR * 0.7f, cy - eyeR * 1.2f, cx - eyeOffsetX + eyeR * 0.7f, cy - eyeR * 1.25f, paint)
                canvas.drawLine(cx + eyeOffsetX - eyeR * 0.7f, cy - eyeR * 1.25f, cx + eyeOffsetX + eyeR * 0.7f, cy - eyeR * 1.2f, paint)
            }
        }
        paint.style = Paint.Style.FILL
    }

    private fun drawComicMouth(canvas: Canvas, cx: Float, cy: Float, headR: Float, expr: ComicExpression) {
        paint.style = Paint.Style.FILL
        when (expr) {
            ComicExpression.HAPPY, ComicExpression.SMUG -> {
                paint.color = Color.rgb(176, 36, 42)
                canvas.drawArc(RectF(cx - headR * 0.28f, cy - headR * 0.14f, cx + headR * 0.28f, cy + headR * 0.20f), 0f, 180f, true, paint)
            }
            ComicExpression.SHOCKED, ComicExpression.SCARED -> {
                paint.color = Color.rgb(138, 22, 28)
                canvas.drawOval(RectF(cx - headR * 0.18f, cy - headR * 0.14f, cx + headR * 0.18f, cy + headR * 0.20f), paint)
            }
            ComicExpression.SAD -> {
                paint.style = Paint.Style.STROKE
                paint.color = Color.rgb(34, 34, 44)
                paint.strokeWidth = 5f
                canvas.drawArc(RectF(cx - headR * 0.22f, cy - headR * 0.04f, cx + headR * 0.22f, cy + headR * 0.24f), 180f, 180f, false, paint)
                paint.style = Paint.Style.FILL
            }
            ComicExpression.ANGRY -> {
                paint.color = Color.rgb(164, 28, 32)
                canvas.drawRoundRect(RectF(cx - headR * 0.26f, cy - headR * 0.08f, cx + headR * 0.26f, cy + headR * 0.12f), 8f, 8f, paint)
                paint.color = Color.WHITE
                canvas.drawRect(cx - headR * 0.20f, cy - headR * 0.04f, cx + headR * 0.20f, cy + headR * 0.04f, paint)
            }
            ComicExpression.DIZZY -> {
                paint.style = Paint.Style.STROKE
                paint.color = Color.rgb(34, 34, 44)
                paint.strokeWidth = 5f
                canvas.drawArc(RectF(cx - headR * 0.20f, cy - headR * 0.06f, cx, cy + headR * 0.12f), 0f, 180f, false, paint)
                canvas.drawArc(RectF(cx, cy - headR * 0.06f, cx + headR * 0.20f, cy + headR * 0.12f), 180f, 180f, false, paint)
                paint.style = Paint.Style.FILL
            }
            else -> {
                canvas.drawLine(cx - headR * 0.18f, cy, cx + headR * 0.18f, cy, outlinePaint)
            }
        }
    }

    private fun drawSymbolOnlyBubble(canvas: Canvas, bx: Float, by: Float, radius: Float, symbol: String) {
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        canvas.drawCircle(bx, by, radius, paint)
        canvas.drawCircle(bx, by, radius, outlinePaint)
        paint.color = if (symbol.contains("💢")) Color.rgb(211, 47, 47) else Color.rgb(33, 33, 45)
        paint.textSize = radius * 1.15f
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText(symbol.take(2), bx, by + radius * 0.38f, paint)
        paint.textAlign = Paint.Align.LEFT
    }
}
