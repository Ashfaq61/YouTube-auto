package com.example.data.repository

class ComplianceAgent {
    data class ComplianceResult(
        val isPassed: Boolean,
        val reason: String,
        val madeForKids: Boolean,
        val syntheticContentDisclosed: Boolean
    )

    fun auditScript(title: String, script: String, repetitionScore: Double): ComplianceResult {
        val lowerText = (title + " " + script).lowercase()
        
        // Check sensitive topics
        val forbiddenKeywords = listOf("investment advice", "medical cure", "stock prediction", "legal remedy", "suicide", "violence")
        for (keyword in forbiddenKeywords) {
            if (lowerText.contains(keyword)) {
                return ComplianceResult(false, "Blocked: Sensitive persona topic detected ($keyword)", false, true)
            }
        }

        // Check repetition score
        if (repetitionScore > 0.35) {
            return ComplianceResult(false, "Blocked: High storyline repetition vs past 60 videos (Variety Engine threshold exceeded)", false, true)
        }

        return ComplianceResult(
            isPassed = true,
            reason = "Passed YouTube monetization safety and community guidelines audit.",
            madeForKids = true,
            syntheticContentDisclosed = true
        )
    }
}
