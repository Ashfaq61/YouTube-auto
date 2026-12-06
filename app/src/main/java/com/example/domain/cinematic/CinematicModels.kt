package com.example.domain.cinematic

enum class CinematicGenre(val id: String, val displayName: String) {
    HISTORICAL("historical", "Historical Documentary"),
    TRUE_CRIME("true_crime", "True Crime Documentary"),
    SCIENCE_TECH("science_tech", "Science & Tech Explainer"),
    BUSINESS("business", "Business Documentary"),
    FOUNDER("founder", "Founder & Brand Story"),
    PRODUCT_LAUNCH("product_launch", "Product Launch Film"),
    MAPS("maps", "Animated Geography & Maps"),
    EDUCATIONAL("educational", "Educational Video"),
    YOUTUBE_STORY("youtube_story", "Cinematic YouTube Storytelling");

    companion object {
        fun fromId(id: String): CinematicGenre = entries.find { it.id == id } ?: HISTORICAL
    }
}

enum class CinematicVisualLook(val id: String, val displayName: String) {
    WALL("wall", "True Stories (Dark Cork)"),
    SLATE("slate", "Business & Politics (Slate)"),
    CHARCOAL("charcoal", "Neutral Black (Charcoal)"),
    PAPER("paper", "Light Desk (Paper)"),
    STUDIO("studio", "Products & Explainers (Studio)"),
    BLUEPRINT("blueprint", "Engineering & Science (Blueprint)"),
    NIGHT("night", "Tech & Space (Night Glow)");

    companion object {
        fun fromId(id: String): CinematicVisualLook = entries.find { it.id == id } ?: WALL
    }
}

enum class WorkflowStep(val stepNumber: Int, val title: String) {
    RESEARCH(1, "1. Research & Fact Notes"),
    SCRIPT(2, "2. Script Generation"),
    BEATS(3, "3. Beat Table Linter"),
    APPROVAL_1(4, "4. User Approval Gate"),
    VISUAL_STYLE(5, "5. Visual Style Selection"),
    ASSETS(6, "6. Asset Collection & License Check"),
    NARRATION(7, "7. Narration Generation & TTS"),
    SCENE(8, "8. Scene Construction"),
    DRAFT_30S(9, "9. 30-Second Draft Render"),
    CONTACT_SHEET(10, "10. Preview Contact Sheet"),
    APPROVAL_2(11, "11. User Review Gate"),
    FINAL_RENDER(12, "12. Final High-Res Rendering"),
    AUDIO_MIX(13, "13. Audio Mixing & Ducking"),
    CAPTIONS(14, "14. Captions & SRT Generation"),
    INSPECTION(15, "15. Quality Gate Inspection"),
    EXPORT(16, "16. Export MP4 & Queue Push");
}

data class CinematicRenderRequest(
    val title: String,
    val genre: String,
    val look: String,
    val scriptJson: String,
    val renderPreset: String, // draft, final, low_mem
    val narrationMode: String, // en, ur, roman_ur, silent
    val t0: Double? = null,
    val t1: Double? = null
)

data class CinematicRenderResponse(
    val ok: Boolean,
    val projectDir: String,
    val mp4Path: String,
    val contactSheetPath: String,
    val srtPath: String,
    val creditsPath: String,
    val error: String = ""
)
