package com.example.domain.experiments

import com.example.data.local.AppDao
import com.example.data.local.BrainMemoryEntity
import com.example.data.local.ExperimentEntity
import com.example.data.local.QueueEntity
import com.example.data.local.VideoPostMortemEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

class ExperimentLab(private val dao: AppDao) {

    /**
     * Epsilon-greedy multi-armed bandit selection between Variant A and Variant B.
     */
    fun selectVariant(experiment: ExperimentEntity): String {
        if (experiment.impressionsA < 50) return "A"
        if (experiment.impressionsB < 50) return "B"
        val explore = (System.currentTimeMillis() % 10) < 2 // 20% exploration
        return if (explore) {
            if (experiment.impressionsA <= experiment.impressionsB) "A" else "B"
        } else {
            if (experiment.metricValueA >= experiment.metricValueB) "A" else "B"
        }
    }

    /**
     * Statistical guardrail: never declare a winner before minSampleThreshold impressions on BOTH variants.
     */
    fun evaluateWithGuardrail(experiment: ExperimentEntity): ExperimentEntity {
        val threshold = experiment.minSampleThreshold.coerceAtLeast(100)
        if (experiment.impressionsA < threshold || experiment.impressionsB < threshold) {
            return experiment.copy(
                status = "Inconclusive",
                winnerNote = "گارڈ ریل: کم از کم $threshold امپریشنز درکار ہیں (A=${experiment.impressionsA}, B=${experiment.impressionsB})۔"
            )
        }

        val diff = experiment.metricValueA - experiment.metricValueB
        if (abs(diff) < 1.5) {
            return experiment.copy(
                status = "Inconclusive",
                winnerNote = "دونوں ویریئنٹس کے نتائج تقریباً برابر ہیں (فرق < 1.5٪)۔"
            )
        }

        return if (diff > 0) {
            experiment.copy(
                status = "WinnerA",
                winnerNote = "ویریئنٹ A جیت گیا (${experiment.metricValueA}% بمقابلہ ${experiment.metricValueB}%)۔"
            )
        } else {
            experiment.copy(
                status = "WinnerB",
                winnerNote = "ویریئنٹ B جیت گیا (${experiment.metricValueB}% بمقابلہ ${experiment.metricValueA}%)۔"
            )
        }
    }

    /**
     * 7-Day Post-Mortem & Win Replication:
     * Winners spawn a Series follow-up + Shorts cut-down in Queue.
     * Losers log probable cause into BrainMemory.
     */
    suspend fun run7DayPostMortem(
        channelId: Long,
        videoTitle: String,
        contentType: String,
        views7Day: Long,
        retentionPct: Double
    ): VideoPostMortemEntity = withContext(Dispatchers.IO) {
        val isWinner = retentionPct >= 55.0 && views7Day >= 1000L
        val outcome = if (isWinner) "Winner" else "Loser"

        val note = if (isWinner) {
            dao.insertQueue(
                QueueEntity(
                    channelId = channelId,
                    videoType = "Long",
                    title = "$videoTitle - حصہ 2 (Series Follow-up)",
                    script = "ونر ویڈیو '$videoTitle' کی کامیابی پر مبنی اگلی قسط کا نیا زاویہ۔"
                )
            )
            dao.insertQueue(
                QueueEntity(
                    channelId = channelId,
                    videoType = "Short",
                    title = "$videoTitle (ہائی لائٹ شارٹ)",
                    script = "اصل لانگ ویڈیو سے منفرد 2-سیکنڈ ہک کے ساتھ شارٹ کٹ ڈاؤن۔"
                )
            )
            "کامیاب ویڈیو! سیریز کی اگلی قسط اور ایک شارٹ کٹ ڈاؤن خودکار Queue میں شامل کر دی گئی۔"
        } else {
            val cause = if (retentionPct < 40.0) {
                "ابتدائی 2 سیکنڈ کا ہک کمزور تھا (Retention: $retentionPct%)"
            } else {
                "تھمب نیل یا ٹائٹل CTR کم رہا (Views: $views7Day)"
            }
            dao.insertMemory(
                BrainMemoryEntity(
                    channelId = channelId,
                    lesson = "ناکامی کی وجہ ($videoTitle): $cause",
                    category = "Retention"
                )
            )
            "ممکنہ وجہ BrainMemory میں محفوظ کر دی گئی: $cause"
        }

        val postMortem = VideoPostMortemEntity(
            channelId = channelId,
            videoTitle = videoTitle,
            contentType = contentType,
            views7Day = views7Day,
            retentionPct = retentionPct,
            outcome = outcome,
            probableCauseOrAction = note
        )
        val id = dao.insertPostMortem(postMortem)
        postMortem.copy(id = id)
    }

    /**
     * Checks 70% Evergreen / 30% Trend configurable mix policy and recommends next pillar.
     */
    fun recommendNextContentPillar(
        postMortems: List<VideoPostMortemEntity>,
        targetEvergreenPct: Int
    ): Pair<String, String> {
        if (postMortems.isEmpty()) {
            return "Evergreen" to "شروع میں Evergreen (سدا بہار) کہانی تجویز کی جاتی ہے (ہدف: $targetEvergreenPct%)۔"
        }
        val evergreenCount = postMortems.count { it.contentType == "Evergreen" }
        val actualPct = (evergreenCount * 100) / postMortems.size
        return if (actualPct < targetEvergreenPct) {
            "Evergreen" to "موجودہ Evergreen تناسب $actualPct% ہے (ہدف $targetEvergreenPct%) — اگلی ویڈیو Evergreen بنائیں۔"
        } else {
            "Trend" to "Evergreen تناسب $actualPct% پورا ہے — اگلی ویڈیو Trend-based (موجودہ ٹرینڈ) پر بنائیں۔"
        }
    }
}
