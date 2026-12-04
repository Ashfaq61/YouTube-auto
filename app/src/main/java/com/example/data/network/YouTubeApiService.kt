package com.example.data.network

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import retrofit2.http.GET
import retrofit2.http.Query

@JsonClass(generateAdapter = true)
data class YouTubeErrorDetail(
    @Json(name = "message") val message: String? = null,
    @Json(name = "domain") val domain: String? = null,
    @Json(name = "reason") val reason: String? = null
)

@JsonClass(generateAdapter = true)
data class YouTubeErrorBody(
    @Json(name = "code") val code: Int? = null,
    @Json(name = "message") val message: String? = null,
    @Json(name = "errors") val errors: List<YouTubeErrorDetail>? = null
)

@JsonClass(generateAdapter = true)
data class YouTubeErrorResponse(
    @Json(name = "error") val error: YouTubeErrorBody? = null
)

@JsonClass(generateAdapter = true)
data class YouTubeSearchResponse(
    @Json(name = "items") val items: List<SearchItem>? = null,
    @Json(name = "nextPageToken") val nextPageToken: String? = null,
    @Json(name = "error") val error: YouTubeErrorBody? = null
)

@JsonClass(generateAdapter = true)
data class SearchItem(
    @Json(name = "id") val id: ResourceId? = null,
    @Json(name = "snippet") val snippet: Snippet? = null
)

@JsonClass(generateAdapter = true)
data class ResourceId(
    @Json(name = "kind") val kind: String? = null,
    @Json(name = "videoId") val videoId: String? = null,
    @Json(name = "channelId") val channelId: String? = null
)

@JsonClass(generateAdapter = true)
data class Snippet(
    @Json(name = "title") val title: String? = null,
    @Json(name = "description") val description: String? = null,
    @Json(name = "publishedAt") val publishedAt: String? = null,
    @Json(name = "channelId") val channelId: String? = null,
    @Json(name = "channelTitle") val channelTitle: String? = null
)

@JsonClass(generateAdapter = true)
data class YouTubeVideoResponse(
    @Json(name = "items") val items: List<VideoItem>? = null,
    @Json(name = "error") val error: YouTubeErrorBody? = null
)

@JsonClass(generateAdapter = true)
data class VideoItem(
    @Json(name = "id") val id: String? = null,
    @Json(name = "statistics") val statistics: Statistics? = null,
    @Json(name = "snippet") val snippet: Snippet? = null
)

@JsonClass(generateAdapter = true)
data class Statistics(
    @Json(name = "viewCount") val viewCount: String? = null,
    @Json(name = "likeCount") val likeCount: String? = null,
    @Json(name = "commentCount") val commentCount: String? = null
)

@JsonClass(generateAdapter = true)
data class YouTubeChannelResponse(
    @Json(name = "items") val items: List<ChannelItem>? = null,
    @Json(name = "error") val error: YouTubeErrorBody? = null
)

@JsonClass(generateAdapter = true)
data class ChannelItem(
    @Json(name = "id") val id: String? = null,
    @Json(name = "snippet") val snippet: Snippet? = null,
    @Json(name = "statistics") val statistics: ChannelStatistics? = null
)

@JsonClass(generateAdapter = true)
data class ChannelStatistics(
    @Json(name = "viewCount") val viewCount: String? = null,
    @Json(name = "subscriberCount") val subscriberCount: String? = null,
    @Json(name = "videoCount") val videoCount: String? = null
)

@JsonClass(generateAdapter = true)
data class YouTubeAnalyticsResponse(
    @Json(name = "kind") val kind: String? = null,
    @Json(name = "rows") val rows: List<List<String>>? = null,
    @Json(name = "error") val error: YouTubeErrorBody? = null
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

    @GET("channels")
    suspend fun getChannels(
        @Query("part") part: String = "snippet,statistics",
        @Query("id") id: String,
        @Query("key") apiKey: String
    ): YouTubeChannelResponse
}
