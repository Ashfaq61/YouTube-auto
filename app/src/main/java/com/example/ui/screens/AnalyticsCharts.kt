package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.example.data.local.ChannelInsightMetricEntity
import com.example.data.local.ChannelSnapshotEntity
import com.example.data.local.VideoStatEntity

@Composable
fun ViewsTrendLineChart(
    snapshots: List<ChannelSnapshotEntity>,
    showWatchHours: Boolean,
    modifier: Modifier = Modifier
) {
    val lineColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.tertiary
    val gridColor = MaterialTheme.colorScheme.outlineVariant

    val series = snapshots.map { snap ->
        if (showWatchHours) {
            snap.dateIso to (snap.dailyWatchMinutes.takeIf { it > 0.0 }?.div(60.0) ?: snap.watchHoursEstimate)
        } else {
            snap.dateIso to (snap.dailyViews.takeIf { it > 0L }?.toDouble() ?: snap.totalViews.toDouble())
        }
    }

    if (series.isEmpty()) {
        Box(modifier = modifier.fillMaxWidth().height(160.dp)) {
            Text(
                "چارٹ کے لیے ابھی کوئی اسنیپ شاٹ موجود نہیں — اوپر 'Sync Now' دبائیں۔",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    val minVal = series.minOf { it.second }.toFloat()
    val maxVal = series.maxOf { it.second }.toFloat().coerceAtLeast(minVal + 1f)
    val activeColor = if (showWatchHours) secondaryColor else lineColor

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                "Max: ${"%.1f".format(maxVal)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "${series.first().first} → ${series.last().first} (${series.size} pts)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(170.dp)
        ) {
            val w = size.width
            val h = size.height
            val padX = 12f
            val padY = 14f
            val usableW = (w - padX * 2).coerceAtLeast(1f)
            val usableH = (h - padY * 2).coerceAtLeast(1f)

            for (i in 0..3) {
                val y = padY + usableH * (i / 3f)
                drawLine(color = gridColor, start = Offset(padX, y), end = Offset(w - padX, y), strokeWidth = 1.5f)
            }

            if (series.size == 1) {
                val cy = padY + usableH * 0.5f
                drawCircle(color = activeColor, radius = 10f, center = Offset(w / 2f, cy))
            } else {
                val points = series.mapIndexed { idx, pair ->
                    val x = padX + usableW * (idx.toFloat() / (series.size - 1))
                    val norm = ((pair.second.toFloat() - minVal) / (maxVal - minVal)).coerceIn(0f, 1f)
                    val y = padY + usableH * (1f - norm)
                    Offset(x, y)
                }

                val fillPath = Path().apply {
                    moveTo(points.first().x, h - padY)
                    points.forEach { lineTo(it.x, it.y) }
                    lineTo(points.last().x, h - padY)
                    close()
                }
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(activeColor.copy(alpha = 0.28f), Color.Transparent)
                    )
                )

                val strokePath = Path().apply {
                    points.forEachIndexed { idx, p ->
                        if (idx == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
                    }
                }
                drawPath(
                    path = strokePath,
                    color = activeColor,
                    style = Stroke(width = 5f, cap = StrokeCap.Round)
                )

                points.forEach { pt ->
                    drawCircle(color = activeColor, radius = 5f, center = pt)
                }
            }
        }
    }
}

@Composable
fun ShortsVsLongSplitChart(
    videos: List<VideoStatEntity>,
    modifier: Modifier = Modifier
) {
    val shortsViews = videos.filter { it.isShort }.sumOf { it.views }
    val longViews = videos.filter { !it.isShort }.sumOf { it.views }
    val total = (shortsViews + longViews).coerceAtLeast(1L)
    val shortsRatio = shortsViews.toFloat() / total.toFloat()
    val longRatio = longViews.toFloat() / total.toFloat()

    val shortColor = MaterialTheme.colorScheme.primary
    val longColor = MaterialTheme.colorScheme.tertiary

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (videos.isEmpty()) {
            Text(
                "Shorts بمقابلہ Long ڈیٹا کے لیے پہلے چینل Sync کریں۔",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Text(
                "Shorts (${videos.count { it.isShort }}): $shortsViews views • Long (${videos.count { !it.isShort }}): $longViews views",
                style = MaterialTheme.typography.bodySmall
            )
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
            ) {
                val w = size.width
                val h = size.height
                val shortW = (w * shortsRatio).coerceIn(0f, w)
                val longW = (w * longRatio).coerceIn(0f, w - shortW)

                drawRoundRect(
                    color = shortColor,
                    topLeft = Offset.Zero,
                    size = Size(shortW, h),
                    cornerRadius = CornerRadius(12f, 12f)
                )
                if (longW > 0f) {
                    drawRoundRect(
                        color = longColor,
                        topLeft = Offset(shortW, 0f),
                        size = Size(longW, h),
                        cornerRadius = CornerRadius(12f, 12f)
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Shorts: ${(shortsRatio * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = shortColor)
                Text("Long: ${(longRatio * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = longColor)
            }
        }
    }
}

@Composable
fun RetentionCurveCanvas(
    points: List<ChannelInsightMetricEntity>,
    modifier: Modifier = Modifier
) {
    val curveColor = MaterialTheme.colorScheme.secondary
    val gridColor = MaterialTheme.colorScheme.outlineVariant

    if (points.size < 2) {
        Text(
            "Retention Curve ڈیٹا موجود نہیں۔",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(140.dp)
    ) {
        val w = size.width
        val h = size.height
        val pad = 10f
        val usableW = (w - pad * 2).coerceAtLeast(1f)
        val usableH = (h - pad * 2).coerceAtLeast(1f)
        val maxPct = points.maxOf { it.valuePrimary }.toFloat().coerceAtLeast(100f)

        drawLine(gridColor, Offset(pad, pad), Offset(w - pad, pad), 1f)
        drawLine(gridColor, Offset(pad, h - pad), Offset(w - pad, h - pad), 1f)

        val path = Path()
        points.forEachIndexed { idx, item ->
            val x = pad + usableW * (idx.toFloat() / (points.size - 1))
            val norm = (item.valuePrimary.toFloat() / maxPct).coerceIn(0f, 1f)
            val y = pad + usableH * (1f - norm)
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color = curveColor, style = Stroke(width = 4.5f, cap = StrokeCap.Round))
    }
}

@Composable
fun HorizontalInsightBars(
    items: List<ChannelInsightMetricEntity>,
    emptyMessageUrdu: String
) {
    if (items.isEmpty()) {
        Text(
            emptyMessageUrdu,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    } else {
        val maxVal = items.maxOf { it.valuePrimary }.coerceAtLeast(1.0)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items.take(8).forEach { metric ->
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(metric.label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        Text(
                            "${"%.1f".format(metric.valuePrimary)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    LinearProgressIndicator(
                        progress = { (metric.valuePrimary / maxVal).toFloat().coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
