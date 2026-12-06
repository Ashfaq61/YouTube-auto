package com.example.domain.cartoon

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import com.example.R

/**
 * Renders crisp burned-in RTL Urdu subtitles synced to dialogue timing cues using Noto Nastaliq Urdu.
 */
class UrduSubtitleRenderer(context: Context) {

    private val urduTypeface: Typeface = try {
        ResourcesCompat.getFont(context, R.font.noto_nastaliq_urdu) ?: Typeface.DEFAULT_BOLD
    } catch (_: Exception) {
        Typeface.DEFAULT_BOLD
    }

    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(196, 15, 23, 42)
        style = Paint.Style.FILL
    }

    private val boxBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(220, 255, 202, 40)
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }

    private val speakerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 213, 79)
        typeface = urduTypeface
        textSize = 20f
    }

    private val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = urduTypeface
        textSize = 24f
    }

    private val headerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = urduTypeface
        textSize = 22f
        setShadowLayer(4f, 1f, 2f, Color.BLACK)
    }

    fun drawTitleBanner(canvas: Canvas, width: Int, titleUrdu: String, currentSec: Int, totalSec: Int) {
        val w = width.toFloat()
        val pill = RectF(w * 0.08f, 18f, w * 0.92f, 84f)
        boxPaint.color = Color.argb(150, 0, 0, 0)
        canvas.drawRoundRect(pill, 18f, 18f, boxPaint)

        headerPaint.textSize = (w * 0.036f).coerceIn(18f, 30f)
        val layout = StaticLayout.Builder.obtain(
            "${titleUrdu.take(36)}  •  ${currentSec}s/${totalSec}s",
            0,
            "${titleUrdu.take(36)}  •  ${currentSec}s/${totalSec}s".length,
            headerPaint,
            (pill.width() - 24f).toInt().coerceAtLeast(80)
        )
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_RTL)
            .setMaxLines(1)
            .build()

        canvas.save()
        canvas.translate(pill.left + 12f, pill.top + 8f)
        layout.draw(canvas)
        canvas.restore()
    }

    fun drawActiveSubtitle(canvas: Canvas, width: Int, height: Int, activeCue: SubtitleCue?) {
        if (activeCue == null || activeCue.textUrdu.isBlank()) return
        val w = width.toFloat()
        val h = height.toFloat()
        val maxTextWidth = (w * 0.84f).toInt().coerceAtLeast(160)

        speakerPaint.textSize = (minOf(w, h) * 0.038f).coerceIn(16f, 24f)
        bodyPaint.textSize = (minOf(w, h) * 0.044f).coerceIn(18f, 28f)

        val speakerLabel = "${activeCue.speakerNameUrdu}:"
        val speakerLayout = StaticLayout.Builder.obtain(
            speakerLabel, 0, speakerLabel.length, speakerPaint, maxTextWidth
        )
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(TextDirectionHeuristics.RTL)
            .setMaxLines(1)
            .build()

        val bodyLayout = StaticLayout.Builder.obtain(
            activeCue.textUrdu, 0, activeCue.textUrdu.length, bodyPaint, maxTextWidth
        )
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setTextDirection(TextDirectionHeuristics.RTL)
            .setLineSpacing(2f, 1.15f)
            .setMaxLines(3)
            .build()

        val padH = 20f
        val padV = 12f
        val totalBoxHeight = padV * 2 + speakerLayout.height + bodyLayout.height + 6f
        val bottomY = h - (h * 0.05f)
        val topY = (bottomY - totalBoxHeight).coerceAtLeast(h * 0.55f)
        val rect = RectF(w * 0.05f, topY, w * 0.95f, bottomY)

        boxPaint.color = Color.argb(205, 15, 23, 42)
        canvas.drawRoundRect(rect, 20f, 20f, boxPaint)
        canvas.drawRoundRect(rect, 20f, 20f, boxBorderPaint)

        canvas.save()
        canvas.translate(rect.left + padH, topY + padV)
        speakerLayout.draw(canvas)
        canvas.translate(0f, speakerLayout.height + 4f)
        bodyLayout.draw(canvas)
        canvas.restore()
    }
}
