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

    fun checkGagOriginality(
        title: String,
        gagSummaries: List<String>,
        pastStories: List<StoryBankEntity>,
        threshold: Double = 0.45
    ): Pair<Boolean, Double> {
        if (pastStories.isEmpty()) return true to 0.0
        val combined = (listOf(title) + gagSummaries).joinToString(" ").trim()
        val combinedTokens = tokenize(combined)
        val titleTokens = tokenize(title)
        val gagTokenSets = gagSummaries.map { tokenize(it) }.filter { it.isNotEmpty() }

        var maxScore = 0.0
        for (story in pastStories) {
            val pastFullTokens = tokenize("${story.topic} ${story.plot} ${story.hook}")
            if (pastFullTokens.isEmpty()) continue

            // 1. Exact/near-duplicate title check
            val pastTitleTokens = tokenize(story.topic)
            if (titleTokens.size >= 2 && pastTitleTokens.isNotEmpty()) {
                val titleUnion = titleTokens.union(pastTitleTokens).size.toDouble()
                val titleJaccard = if (titleUnion > 0) titleTokens.intersect(pastTitleTokens).size.toDouble() / titleUnion else 0.0
                if (titleJaccard > maxScore) maxScore = titleJaccard
            }

            // 2. Whole-script Jaccard & past-story containment ratio
            if (combinedTokens.isNotEmpty()) {
                val inter = combinedTokens.intersect(pastFullTokens).size.toDouble()
                val union = combinedTokens.union(pastFullTokens).size.toDouble()
                val jaccard = if (union > 0) inter / union else 0.0
                val containment = if (pastFullTokens.size >= 4) inter / pastFullTokens.size.toDouble() else 0.0
                maxScore = maxOf(maxScore, jaccard, containment * 0.85)
            }

            // 3. Individual gag similarity against known twists/hooks
            val pastPlotHookTokens = tokenize("${story.plot} ${story.hook}")
            for (gagTokens in gagTokenSets) {
                if (gagTokens.size < 3 || pastPlotHookTokens.isEmpty()) continue
                val inter = gagTokens.intersect(pastPlotHookTokens).size.toDouble()
                val minDenom = minOf(gagTokens.size, pastPlotHookTokens.size).coerceAtLeast(1).toDouble()
                val gagOverlap = inter / minDenom
                if (gagOverlap > maxScore) maxScore = gagOverlap
            }
        }
        return (maxScore < threshold) to maxScore
    }

    private fun tokenize(text: String): Set<String> {
        return text.lowercase()
            .replace(Regex("[^a-z0-9\\s\\u0600-\\u06FF]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length > 2 }
            .toSet()
    }
}
