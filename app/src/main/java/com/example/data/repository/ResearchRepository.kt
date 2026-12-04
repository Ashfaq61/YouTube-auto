package com.example.data.repository

import com.example.data.network.QuotaManager
import com.example.data.network.VideoItem
import com.example.data.network.YouTubeApiService
import com.example.data.network.YouTubeErrorBody
import com.example.data.network.YouTubeErrorResponse
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.TimeUnit

class YouTubeApiException(
    val httpCode: Int?,
    val reason: String?,
    val apiMessage: String?
) : Exception(apiMessage ?: "YouTube API Error ($httpCode)")

class ResearchRepository(private val quotaManager: QuotaManager) {

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val retrofit: Retrofit = Retrofit.Builder()
        .baseUrl("https://www.googleapis.com/youtube/v3/")
        .client(okHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()

    private val api: YouTubeApiService = retrofit.create(YouTubeApiService::class.java)

    private fun redactKey(text: String?, apiKey: String): String {
        var result = text.orEmpty()
        if (apiKey.isNotBlank()) {
            result = result.replace(apiKey, "••••REDACTED")
        }
        return result.replace(Regex("AIza[0-9A-Za-z_-]{20,}"), "AIza••••REDACTED")
    }

    private fun throwIfBodyHasError(error: YouTubeErrorBody?, apiKey: String) {
        if (error != null) {
            val reason = error.errors?.firstOrNull()?.reason
            val cleanMsg = redactKey(error.message, apiKey)
            throw YouTubeApiException(error.code, reason, cleanMsg)
        }
    }

    private fun parseHttpException(e: HttpException, apiKey: String): YouTubeApiException {
        val code = e.code()
        val rawBody = try { e.response()?.errorBody()?.string() } catch (_: Exception) { null }
        if (!rawBody.isNullOrBlank()) {
            try {
                val adapter = moshi.adapter(YouTubeErrorResponse::class.java)
                val parsed = adapter.fromJson(rawBody)
                val err = parsed?.error
                if (err != null) {
                    val reason = err.errors?.firstOrNull()?.reason
                    val cleanMsg = redactKey(err.message, apiKey)
                    return YouTubeApiException(err.code ?: code, reason, cleanMsg)
                }
            } catch (_: Exception) {
                // Fallback to raw snippet if JSON parsing of error body fails
            }
            return YouTubeApiException(code, null, redactKey(rawBody.take(250), apiKey))
        }
        return YouTubeApiException(code, null, redactKey(e.message(), apiKey))
    }

    suspend fun fetchOutliers(query: String, apiKey: String): List<Pair<VideoItem, Double>> {
        val cleanKey = apiKey.trim()
        if (!quotaManager.hasQuota(100)) {
            throw YouTubeApiException(429, "quotaExceeded", "Local daily quota limit reached (10,000 units)")
        }

        val searchResponse = try {
            quotaManager.consumeUnits(100) // search.list costs 100 units
            api.searchVideos(query = query, apiKey = cleanKey)
        } catch (e: HttpException) {
            throw parseHttpException(e, cleanKey)
        }

        throwIfBodyHasError(searchResponse.error, cleanKey)

        val videoIds = searchResponse.items
            ?.mapNotNull { it.id?.videoId }
            ?.filter { it.isNotBlank() }
            ?.joinToString(",")
            ?: return emptyList()

        if (videoIds.isBlank()) return emptyList()

        if (!quotaManager.hasQuota(1)) {
            throw YouTubeApiException(429, "quotaExceeded", "Local daily quota limit reached")
        }

        val videoResponse = try {
            quotaManager.consumeUnits(1) // videos.list costs 1 unit
            api.getVideos(id = videoIds, apiKey = cleanKey)
        } catch (e: HttpException) {
            throw parseHttpException(e, cleanKey)
        }

        throwIfBodyHasError(videoResponse.error, cleanKey)

        val items = videoResponse.items ?: emptyList()
        return items.map { video ->
            val views = video.statistics?.viewCount?.toDoubleOrNull() ?: 0.0
            val score = views / 24.0
            Pair(video, score)
        }.sortedByDescending { it.second }
    }
}
