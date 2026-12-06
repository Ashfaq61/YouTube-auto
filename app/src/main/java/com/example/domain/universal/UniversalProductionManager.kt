package com.example.domain.universal

enum class ProductionEngineTarget(val id: String, val displayName: String) {
    CINEMATIC_FILM("cinematic_film", "Cinematic Film Engine (Moh4696/cinematic-skill)"),
    AI_CARTOON("ai_cartoon", "AI Cartoon Engine (Z-Image / Wan)"),
    SILENT_2D_COMEDY("silent_2d_comedy", "Silent 2D Comedy Studio"),
    AI_WEB_BROWSER("ai_web_browser", "AI Web Browser (Video Web Discovery)"),
    FFMPEG_UNIVERSAL("ffmpeg_universal", "FFmpeg Universal Renderer");

    companion object {
        fun routePrompt(prompt: String): ProductionEngineTarget {
            val lower = prompt.lowercase()
            return when {
                lower.contains("history") || lower.contains("documentary") || lower.contains("true crime") ||
                    lower.contains("explainer") || lower.contains("map") || lower.contains("founder") ||
                    lower.contains("wright") || lower.contains("biography") || lower.contains("science") ||
                    lower.contains("product launch") || lower.contains("cinematic") ->
                    CINEMATIC_FILM
                lower.contains("ai image") || lower.contains("ai cartoon") || lower.contains("wan") ||
                    lower.contains("z-image") || lower.contains("flux") || lower.contains("illustrat") ->
                    AI_CARTOON
                lower.contains("banana") || lower.contains("slapstick") || lower.contains("cartoon") ||
                    lower.contains("comedy") || lower.contains("gag") || lower.contains("mishap") ->
                    SILENT_2D_COMEDY
                lower.contains("website") || lower.contains("browser") || lower.contains("url") ||
                    lower.contains("search site") || lower.contains("discover") ->
                    AI_WEB_BROWSER
                else -> CINEMATIC_FILM
            }
        }
    }
}

data class ProductionRoutingDecision(
    val targetEngine: ProductionEngineTarget,
    val reason: String,
    val estimatedCostUsd: Double = 0.0
)

object UniversalProductionManager {
    fun routeRequest(prompt: String): ProductionRoutingDecision {
        val target = ProductionEngineTarget.routePrompt(prompt)
        val reason = when (target) {
            ProductionEngineTarget.CINEMATIC_FILM -> "Matched historical/documentary/explainer keywords -> routing to Cinematic Film Studio (Skia multi-plane vector corkboard + maps + Python renderer)."
            ProductionEngineTarget.SILENT_2D_COMEDY -> "Matched slapstick/comedy/banana keywords -> routing to Silent 2D Comedy Studio."
            ProductionEngineTarget.AI_CARTOON -> "Matched AI illustration/animation keywords -> routing to AI Cartoon Engine (Z-Image + Wan)."
            ProductionEngineTarget.AI_WEB_BROWSER -> "Matched website discovery/browser keywords -> routing to AI Web Browser."
            ProductionEngineTarget.FFMPEG_UNIVERSAL -> "Matched universal A/V assembly request -> routing to FFmpeg Universal Renderer."
        }
        return ProductionRoutingDecision(targetEngine = target, reason = reason, estimatedCostUsd = 0.0)
    }
}
