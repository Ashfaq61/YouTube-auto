package com.example.data.network

import retrofit2.http.GET
import retrofit2.http.Query

data class YouTubeSearchResponse(
    val items: List<SearchItem>?
)

data class SearchItem(
    val id: ResourceId?,
    val snippet: Snippet?
)

data class ResourceId(
    val videoId: String?
)

data class Snippet(
    val title: String?,
    val description: String?,
    val publishedAt: String?,
    val channelTitle: String?
)

data class YouTubeVideoResponse(
    val items: List<VideoItem>?
)

data class VideoItem(
    val id: String,
    val statistics: Statistics?,
    val snippet: Snippet?
)

data class Statistics(
    val viewCount: String?,
    val likeCount: String?,
    val commentCount: String?
)

interface YouTubeApiService {
    @GET("search")
    suspend fun searchVideos(
        @Query("part") part: String = "snippet",
        @Query("q") query: String,
        @Query("type") type: String = "video",
        @Query("regionCode") regionCode: String = "PK",
        @Query("relevanceLanguage") language: String = "ur",
        @Query("maxResults") maxResults: Int = 20,
        @Query("key") apiKey: String
    ): YouTubeSearchResponse

    @GET("videos")
    suspend fun getVideos(
        @Query("part") part: String = "snippet,statistics",
        @Query("id") id: String,
        @Query("key") apiKey: String
    ): YouTubeVideoResponse
}
