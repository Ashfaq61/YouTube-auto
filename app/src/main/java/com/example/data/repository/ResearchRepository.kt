package com.example.data.repository

import com.example.data.network.QuotaManager
import com.example.data.network.YouTubeApiService
import com.example.data.network.VideoItem
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

class ResearchRepository(private val quotaManager: QuotaManager) {
    private val retrofit = Retrofit.Builder()
        .baseUrl("https://www.googleapis.com/youtube/v3/")
        .addConverterFactory(MoshiConverterFactory.create())
        .build()

    private val api = retrofit.create(YouTubeApiService::class.java)

    suspend fun fetchOutliers(query: String, apiKey: String): List<Pair<VideoItem, Double>> {
        if (!quotaManager.hasQuota(100)) {
            throw Exception("YouTube API daily quota limit reached (10,000 units)")
        }

        quotaManager.consumeUnits(100) // search.list costs 100 units
        val searchResponse = api.searchVideos(query = query, apiKey = apiKey)
        val videoIds = searchResponse.items?.mapNotNull { it.id?.videoId }?.joinToString(",") ?: return emptyList()

        if (videoIds.isBlank()) return emptyList()

        if (!quotaManager.hasQuota(1)) {
            throw Exception("YouTube API daily quota limit reached")
        }
        quotaManager.consumeUnits(1) // videos.list costs 1 unit
        val videoResponse = api.getVideos(id = videoIds, apiKey = apiKey)

        val items = videoResponse.items ?: emptyList()
        return items.map { video ->
            val views = video.statistics?.viewCount?.toDoubleOrNull() ?: 0.0
            // Simple views per hour heuristic
            val score = views / 24.0 // placeholder hours
            Pair(video, score)
        }.sortedByDescending { it.second }
    }
}
