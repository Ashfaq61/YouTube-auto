package com.example.domain.reports

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.data.local.SavedReportEntity
import java.io.File
import java.io.FileOutputStream

object PdfReportExporter {

    private const val PAGE_WIDTH = 595   // A4 pt @ 72dpi
    private const val PAGE_HEIGHT = 842
    private const val MARGIN_X = 40f
    private const val MARGIN_TOP = 44f
    private const val MARGIN_BOTTOM = 44f

    fun exportReportToPdf(context: Context, report: SavedReportEntity): Result<File> {
        return try {
            val reportsDir = File(context.filesDir, "reports").apply { mkdirs() }
            val safeName = "toon_pilot_${report.reportType.lowercase()}_${report.id}_${System.currentTimeMillis()}.pdf"
            val outFile = File(reportsDir, safeName)

            val urduTypeface: Typeface = try {
                ResourcesCompat.getFont(context, R.font.noto_nastaliq_urdu) ?: Typeface.DEFAULT
            } catch (_: Exception) {
                Typeface.DEFAULT
            }

            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(22, 50, 92)
                textSize = 15f
                typeface = Typeface.create(urduTypeface, Typeface.BOLD)
            }
            val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(30, 30, 30)
                textSize = 11.5f
                typeface = urduTypeface
            }
            val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.GRAY
                textSize = 9f
                typeface = Typeface.DEFAULT
            }

            val contentWidth = (PAGE_WIDTH - MARGIN_X * 2).toInt()
            val document = PdfDocument()

            var pageNum = 1
            var page = document.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
            var canvas = page.canvas
            var cursorY = MARGIN_TOP

            fun startNextPage() {
                canvas.drawText("Toon Pilot Report — Page $pageNum", MARGIN_X, PAGE_HEIGHT - 18f, footerPaint)
                document.finishPage(page)
                pageNum++
                page = document.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create())
                canvas = page.canvas
                cursorY = MARGIN_TOP
            }

            fun drawShapedBlock(text: String, paint: TextPaint, extraSpacing: Float) {
                if (text.isBlank()) {
                    cursorY += 8f
                    return
                }
                val layout = StaticLayout.Builder
                    .obtain(text, 0, text.length, paint, contentWidth)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_RTL)
                    .setLineSpacing(2f, 1.15f)
                    .setIncludePad(true)
                    .build()

                if (cursorY + layout.height > PAGE_HEIGHT - MARGIN_BOTTOM) {
                    startNextPage()
                }
                canvas.save()
                canvas.translate(MARGIN_X, cursorY)
                layout.draw(canvas)
                canvas.restore()
                cursorY += layout.height + extraSpacing
            }

            // Title & Summary header
            drawShapedBlock(report.title, titlePaint, 8f)
            if (report.summaryUrdu.isNotBlank()) {
                drawShapedBlock(report.summaryUrdu, bodyPaint, 10f)
            }

            // Render every line cleanly with FIRSTSTRONG_RTL shaping
            report.bodyMarkdown.lines().forEach { rawLine ->
                val cleanLine = rawLine.replace("**", "").trimEnd()
                val isHeading = cleanLine.startsWith("#")
                val stripped = cleanLine.trimStart('#', ' ')
                if (isHeading) {
                    drawShapedBlock(stripped, titlePaint, 6f)
                } else {
                    drawShapedBlock(stripped, bodyPaint, 3f)
                }
            }

            canvas.drawText("Toon Pilot Report — Page $pageNum", MARGIN_X, PAGE_HEIGHT - 18f, footerPaint)
            document.finishPage(page)

            FileOutputStream(outFile).use { fos ->
                document.writeTo(fos)
            }
            document.close()
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun exportReportToCsvFile(context: Context, report: SavedReportEntity): Result<File> {
        return try {
            val reportsDir = File(context.filesDir, "reports").apply { mkdirs() }
            val safeName = "toon_pilot_${report.reportType.lowercase()}_${report.id}_${System.currentTimeMillis()}.csv"
            val outFile = File(reportsDir, safeName)
            outFile.writeText(report.csvContent)
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
