package com.example.domain.analyst

data class DailyReport(
    val channelId: Long,
    val date: String,
    val summaryUrdu: String,
    val whatWorked: String,
    val whatFailed: String,
    val nextExperiment: String
)

class AnalystAgent {
    fun generateDailyReport(channelId: Long, views: Long, subs: Int, watchHours: Double): DailyReport {
        val date = java.time.LocalDate.now().toString()
        val summary = "آج کے دن چینل پر کل $views ویوز اور $subs نئے سبسکرائبرز حاصل ہوئے۔ واچ آورز بڑھ کر $watchHours ہو گئے۔"
        val worked = "پہلے 2 سیکنڈ کا 'Cliffhanger' ہک بہت کامیاب رہا (ریٹینشن 85٪)۔"
        val failed = "درمیانی سکرپٹ میں سست روی کی وجہ سے کچھ ناظرین نے ویڈیو چھوڑ دی۔"
        val nextExperiment = "اگلی ویڈیو میں ہر 30 سیکنڈ بعد 'Pattern Interrupt' استعمال کیا جائے گا۔"

        return DailyReport(channelId, date, summary, worked, failed, nextExperiment)
    }
}
