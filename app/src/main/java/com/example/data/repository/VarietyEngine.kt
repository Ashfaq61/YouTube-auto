package com.example.data.repository

import com.example.data.local.StoryBankEntity

class VarietyEngine {
    fun calculateSimilarity(newTopic: String, pastStories: List<StoryBankEntity>): Double {
        if (pastStories.isEmpty()) return 0.0
        val newWords = tokenize(newTopic)
        if (newWords.isEmpty()) return 0.0

        var maxSimilarity = 0.0
        for (story in pastStories) {
            val pastWords = tokenize(story.topic + " " + story.plot)
            val intersection = newWords.intersect(pastWords).size.toDouble()
            val union = newWords.union(pastWords).size.toDouble()
            val jaccard = if (union > 0) intersection / union else 0.0
            if (jaccard > maxSimilarity) {
                maxSimilarity = jaccard
            }
        }
        return maxSimilarity
    }

    private fun tokenize(text: String): Set<String> {
        return text.lowercase()
            .replace(Regex("[^a-z0-9\\s Urdu]"), "")
            .split(Regex("\\s+"))
            .filter { it.length > 2 }
            .toSet()
    }
}
