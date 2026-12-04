package com.example.data.analytics

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.data.local.AppDao
import com.example.data.local.ChannelEntity
import com.example.data.local.ChannelInsightMetricEntity
import com.example.data.local.ChannelSnapshotEntity
import com.example.data.local.LogEntity
import com.example.data.local.VideoStatEntity
import com.example.data.network.QuotaManager
import com.example.data.secure.ApiProvider
import com.example.data.secure.SecurePrefs
import com.example.domain.analyst.AnalystAgent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.time.LocalDate
import java.util.concurrent.TimeUnit

data class AnalyticsSyncOutcome(
    val success: Boolean,
    val publicDataStatus: String,
    val analyticsApiStatus: String,
    val videosUpdated: Int = 0,
    val snapshotsUpdated: Int = 0
)

class ChannelAnalyticsRepository(
    private val context: Context,
    private val dao: AppDao,
    private val securePrefs: SecurePrefs,
    private val quotaManager: QuotaManager
) {
    private val analystAgent = AnalystAgent()
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .build()

    suspend fun syncChannel(channel: ChannelEntity): AnalyticsSyncOutcome = withContext(Dispatchers.IO) {
        if (!isInternetAvailable()) {
            val msg = "Not connected: انٹرنیٹ دستیاب نہیں ہے۔"
            logSafe("WARN", channel.id, msg)
            return@withContext AnalyticsSyncOutcome(false, msg, msg)
        }

        val ytKey = securePrefs.getNextActiveKey(ApiProvider.YOUTUBE.id)?.key.orEmpty()
        val oauthToken = securePrefs.getChannelOAuthToken(channel.id).ifBlank { channel.accessToken.trim() }

        if (ytKey.isBlank() && oauthToken.isBlank()) {
            val msg = "Not connected: YouTube Data API Key اور OAuth Token دونوں موجود نہیں۔ Settings یا Pre-flight میں شامل کریں۔"
            logSafe("WARN", channel.id, msg)
            return@withContext AnalyticsSyncOutcome(false, msg, msg)
        }

        if (!quotaManager.hasQuota(10)) {
            val msg = "YouTube API کوٹہ ختم (${quotaManager.getUsedUnits()}/10,000)۔"
            logSafe("WARN", channel.id, msg)
            return@withContext AnalyticsSyncOutcome(false, msg, msg)
        }

        val todayIso = LocalDate.now().toString()
        var publicStatus = "Skipped"
        var analyticsStatus = "Not connected: OAuth ٹوکن موجود نہیں"
        var publicStats: PublicChannelStats? = null
        var fetchedVideos: List<VideoStatEntity> = emptyList()
        var snapshotsSaved = 0

        // 1. Public YouTube Data API: Channel + Uploads Playlist + Videos
        val targetId = channel.youtubeChannelId.trim()
        if (targetId.isBlank()) {
            publicStatus = "یوٹیوب Channel ID خالی ہے۔"
        } else {
            val channelQueryParam = if (targetId.startsWith("@")) {
                "forHandle=${URLEncoder.encode(targetId, "UTF-8")}"
            } else {
                "id=${URLEncoder.encode(targetId, "UTF-8")}"
            }
            val chUrl = buildDataApiUrl(
                "https://www.googleapis.com/youtube/v3/channels?part=snippet,statistics,contentDetails&$channelQueryParam",
                ytKey
            )
            quotaManager.consumeUnits(1)
            val chResp = executeGet(chUrl, oauthToken, useBearerIfNoKey = ytKey.isBlank())
            if (chResp.first in 200..299) {
                publicStats = YouTubeAnalyticsParser.parsePublicChannelJson(chResp.second)
                if (publicStats != null) {
                    publicStatus = "OK (${publicStats.subscriberCount} subs, ${publicStats.viewCount} views)"
                    if (publicStats.uploadsPlaylistId.isNotBlank() && quotaManager.hasQuota(5)) {
                        val plUrl = buildDataApiUrl(
                            "https://www.googleapis.com/youtube/v3/playlistItems?part=snippet,contentDetails&maxResults=25&playlistId=${URLEncoder.encode(publicStats.uploadsPlaylistId, "UTF-8")}",
                            ytKey
                        )
                        quotaManager.consumeUnits(1)
                        val plResp = executeGet(plUrl, oauthToken, useBearerIfNoKey = ytKey.isBlank())
                        if (plResp.first in 200..299) {
                            val videoIds = YouTubeAnalyticsParser.parsePlaylistVideoIds(plResp.second)
                            if (videoIds.isNotEmpty() && quotaManager.hasQuota(2)) {
                                val vidUrl = buildDataApiUrl(
                                    "https://www.googleapis.com/youtube/v3/videos?part=snippet,statistics,contentDetails&id=${videoIds.joinToString(",")}",
                                    ytKey
                                )
                                quotaManager.consumeUnits(1)
                                val vidResp = executeGet(vidUrl, oauthToken, useBearerIfNoKey = ytKey.isBlank())
                                if (vidResp.first in 200..299) {
                                    fetchedVideos = YouTubeAnalyticsParser.parseVideosStatsJson(channel.id, vidResp.second)
                                    if (fetchedVideos.isNotEmpty()) {
                                        dao.clearVideoStatsForChannel(channel.id)
                                        dao.insertVideoStats(fetchedVideos)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    publicStatus = "چینل '$targetId' YouTube پر نہیں ملا۔"
                }
            } else {
                publicStatus = "Data API HTTP ${chResp.first}: ${securePrefs.redactSecrets(chResp.second.take(160))}"
            }
        }

        // 2. Private YouTube Analytics API v2 (OAuth required)
        val endIso = LocalDate.now().toString()
        val startIso = LocalDate.now().minusDays(90).toString()
        var totalAnalyticsWatchMins = 0.0
        var latestDailyViews = 0L
        var latestDailyWatchMins = 0.0
        var latestAvgDur = 0.0

        if (oauthToken.isNotBlank()) {
            val dailyUrl = "https://youtubeanalytics.googleapis.com/v2/reports?ids=channel%3D%3DMINE&startDate=$startIso&endDate=$endIso&metrics=views,estimatedMinutesWatched,averageViewDuration,subscribersGained,subscribersLost&dimensions=day&sort=day"
            val dailyResp = executeGet(dailyUrl, oauthToken, useBearerIfNoKey = true)
            when {
                dailyResp.first in 200..299 -> {
                    val table = YouTubeAnalyticsParser.parseAnalyticsReportJson(dailyResp.second)
                    val runningSubs = publicStats?.subscriberCount ?: channel.yppProgressSubscribers.toLong()
                    val subsDeltaSum = table.rows.sumOf {
                        val gained = it.getOrNull(4)?.toDoubleOrNull()?.toLong() ?: 0L
                        val lost = it.getOrNull(5)?.toDoubleOrNull()?.toLong() ?: 0L
                        gained - lost
                    }
                    var curSubs = (runningSubs - subsDeltaSum).coerceAtLeast(0L)
                    var runningHours = 0.0

                    table.rows.forEach { row ->
                        val day = row.getOrNull(0).orEmpty()
                        if (day.isNotBlank()) {
                            val dViews = row.getOrNull(1)?.toDoubleOrNull()?.toLong() ?: 0L
                            val dMins = row.getOrNull(2)?.toDoubleOrNull() ?: 0.0
                            val dAvgSec = row.getOrNull(3)?.toDoubleOrNull() ?: 0.0
                            val gained = row.getOrNull(4)?.toDoubleOrNull()?.toLong() ?: 0L
                            val lost = row.getOrNull(5)?.toDoubleOrNull()?.toLong() ?: 0L
                            curSubs = (curSubs + gained - lost).coerceAtLeast(0L)
                            runningHours += dMins / 60.0
                            totalAnalyticsWatchMins += dMins
                            latestDailyViews = dViews
                            latestDailyWatchMins = dMins
                            latestAvgDur = dAvgSec

                            dao.deleteSnapshotByDate(channel.id, day, "ANALYTICS_API")
                            dao.insertSnapshot(
                                ChannelSnapshotEntity(
                                    channelId = channel.id,
                                    dateIso = day,
                                    subscribers = curSubs,
                                    totalViews = publicStats?.viewCount ?: 0L,
                                    videoCount = publicStats?.videoCount ?: fetchedVideos.size,
                                    watchHoursEstimate = runningHours,
                                    shortsViews90d = fetchedVideos.filter { it.isShort }.sumOf { it.views },
                                    dailyViews = dViews,
                                    dailyWatchMinutes = dMins,
                                    avgViewDurationSec = dAvgSec,
                                    source = "ANALYTICS_API"
                                )
                            )
                            snapshotsSaved++
                        }
                    }

                    // Traffic Sources
                    fetchInsightDimension(
                        channelId = channel.id,
                        oauthToken = oauthToken,
                        startIso = startIso,
                        endIso = endIso,
                        category = "TRAFFIC",
                        dimensions = "insightTrafficSourceType",
                        metrics = "views,estimatedMinutesWatched",
                        sort = "-views"
                    )
                    // Demographics
                    fetchInsightDimension(
                        channelId = channel.id,
                        oauthToken = oauthToken,
                        startIso = startIso,
                        endIso = endIso,
                        category = "DEMOGRAPHICS",
                        dimensions = "ageGroup,gender",
                        metrics = "viewerPercentage",
                        sort = "-viewerPercentage"
                    )
                    // Top Countries
                    fetchInsightDimension(
                        channelId = channel.id,
                        oauthToken = oauthToken,
                        startIso = startIso,
                        endIso = endIso,
                        category = "COUNTRY",
                        dimensions = "country",
                        metrics = "views",
                        sort = "-views"
                    )
                    analyticsStatus = "OK (${table.rows.size} days synced)"
                }
                dailyResp.first == 401 || dailyResp.first == 403 -> {
                    analyticsStatus = "Analytics API HTTP ${dailyResp.first}: OAuth yt-analytics.readonly اجازت نہیں یا ٹوکن ختم ہو گیا (دوبارہ Sign-In/Token اپڈیٹ کریں)۔"
                }
                else -> {
                    analyticsStatus = "Analytics API HTTP ${dailyResp.first}: ${securePrefs.redactSecrets(dailyResp.second.take(150))}"
                }
            }
        }

        // 3. Always save today's public snapshot if Data API succeeded
        if (publicStats != null) {
            val shorts90d = fetchedVideos.filter {
                it.isShort && YouTubeAnalyticsParser.isPublishedWithinDays(it.publishedAt, 90L)
            }.sumOf { it.views }.takeIf { it > 0L } ?: fetchedVideos.filter { it.isShort }.sumOf { it.views }

            val watchHrs = if (totalAnalyticsWatchMins > 0.0) {
                totalAnalyticsWatchMins / 60.0
            } else {
                channel.yppProgressWatchHours.toDouble()
            }

            dao.deleteSnapshotByDate(channel.id, todayIso, "DATA_API")
            dao.insertSnapshot(
                ChannelSnapshotEntity(
                    channelId = channel.id,
                    dateIso = todayIso,
                    subscribers = publicStats.subscriberCount,
                    totalViews = publicStats.viewCount,
                    videoCount = publicStats.videoCount,
                    watchHoursEstimate = watchHrs,
                    shortsViews90d = shorts90d,
                    dailyViews = latestDailyViews,
                    dailyWatchMinutes = latestDailyWatchMins,
                    avgViewDurationSec = latestAvgDur,
                    source = "DATA_API"
                )
            )
            snapshotsSaved++

            dao.updateChannel(
                channel.copy(
                    yppProgressSubscribers = publicStats.subscriberCount.toInt(),
                    yppProgressWatchHours = watchHrs.toInt(),
                    yppProgressShortsViews = shorts90d
                )
            )
        }

        // 4. Generate honest daily Urdu AnalystReport from real snapshots + video stats
        val allSnaps = dao.getSnapshotsForChannelOnce(channel.id)
        val allVids = dao.getVideoStatsForChannelOnce(channel.id)
        if (allSnaps.isNotEmpty() || allVids.isNotEmpty()) {
            val report = analystAgent.buildRealDailyReport(channel.id, allSnaps, allVids)
            dao.insertAnalystReport(report)
        }

        val overallSuccess = publicStats != null || snapshotsSaved > 0
        logSafe(
            if (overallSuccess) "INFO" else "WARN",
            channel.id,
            "Analytics sync ch=${channel.id}: DataAPI=[$publicStatus], AnalyticsAPI=[$analyticsStatus]"
        )

        AnalyticsSyncOutcome(
            success = overallSuccess,
            publicDataStatus = publicStatus,
            analyticsApiStatus = analyticsStatus,
            videosUpdated = fetchedVideos.size,
            snapshotsUpdated = snapshotsSaved
        )
    }

    suspend fun fetchVideoRetentionCurve(channel: ChannelEntity, video: VideoStatEntity): Result<List<ChannelInsightMetricEntity>> = withContext(Dispatchers.IO) {
        val oauthToken = securePrefs.getChannelOAuthToken(channel.id).ifBlank { channel.accessToken.trim() }
        if (oauthToken.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Not connected: Retention curve کے لیے YouTube OAuth ٹوکن درکار ہے۔"))
        }
        val endIso = LocalDate.now().toString()
        val startIso = LocalDate.now().minusDays(365).toString()
        val url = "https://youtubeanalytics.googleapis.com/v2/reports?ids=channel%3D%3DMINE&startDate=$startIso&endDate=$endIso&metrics=audienceWatchRatio,relativeRetentionPerformance&dimensions=elapsedVideoTimeRatio&filters=video%3D%3D${video.videoId}&sort=elapsedVideoTimeRatio"
        val resp = executeGet(url, oauthToken, useBearerIfNoKey = true)
        if (resp.first !in 200..299) {
            return@withContext Result.failure(IllegalStateException("Retention API HTTP ${resp.first}: ${securePrefs.redactSecrets(resp.second.take(180))}"))
        }
        val table = YouTubeAnalyticsParser.parseAnalyticsReportJson(resp.second)
        if (table.rows.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("اس ویڈیو کے لیے ابھی Retention Curve ڈیٹا دستیاب نہیں ہے۔"))
        }
        val metrics = table.rows.mapNotNull { r ->
            val pctTimeline = (r.getOrNull(0)?.toDoubleOrNull() ?: return@mapNotNull null) * 100.0
            val watchRatio = (r.getOrNull(1)?.toDoubleOrNull() ?: 0.0) * 100.0
            ChannelInsightMetricEntity(
                channelId = channel.id,
                category = "RETENTION",
                label = "${pctTimeline.toInt()}%",
                valuePrimary = watchRatio,
                valueSecondary = video.durationSeconds * (pctTimeline / 100.0)
            )
        }
        dao.clearInsightsForChannelCategory(channel.id, "RETENTION")
        dao.insertInsightMetrics(metrics)

        // Write drop-off lesson into BrainMemory if significant drop exists
        analystAgent.detectAndSaveDropOffRule(dao, channel.id, video, metrics)
        Result.success(metrics)
    }

    private suspend fun fetchInsightDimension(
        channelId: Long,
        oauthToken: String,
        startIso: String,
        endIso: String,
        category: String,
        dimensions: String,
        metrics: String,
        sort: String
    ) {
        val url = "https://youtubeanalytics.googleapis.com/v2/reports?ids=channel%3D%3DMINE&startDate=$startIso&endDate=$endIso&metrics=$metrics&dimensions=$dimensions&sort=$sort&maxResults=12"
        val resp = executeGet(url, oauthToken, useBearerIfNoKey = true)
        if (resp.first !in 200..299) return
        val table = YouTubeAnalyticsParser.parseAnalyticsReportJson(resp.second)
        if (table.rows.isEmpty()) return

        val dimCount = dimensions.split(",").size
        val entities = table.rows.map { r ->
            val label = (0 until dimCount).joinToString(" • ") { r.getOrNull(it).orEmpty() }
            val v1 = r.getOrNull(dimCount)?.toDoubleOrNull() ?: 0.0
            val v2 = r.getOrNull(dimCount + 1)?.toDoubleOrNull() ?: 0.0
            ChannelInsightMetricEntity(
                channelId = channelId,
                category = category,
                label = label.ifBlank { "Other" },
                valuePrimary = v1,
                valueSecondary = v2
            )
        }
        dao.clearInsightsForChannelCategory(channelId, category)
        dao.insertInsightMetrics(entities)
    }

    private fun buildDataApiUrl(base: String, apiKey: String): String {
        return if (apiKey.isNotBlank()) "$base&key=$apiKey" else base
    }

    private fun executeGet(url: String, oauthToken: String, useBearerIfNoKey: Boolean): Pair<Int, String> {
        return try {
            val req = Request.Builder().url(url).get().apply {
                if (oauthToken.isNotBlank() && useBearerIfNoKey) {
                    addHeader("Authorization", "Bearer $oauthToken")
                }
            }.build()
            client.newCall(req).execute().use { resp ->
                resp.code to (resp.body?.string().orEmpty())
            }
        } catch (e: Exception) {
            0 to (e.localizedMessage ?: e.javaClass.simpleName)
        }
    }

    private fun isInternetAvailable(): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val network = cm?.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun logSafe(level: String, channelId: Long, message: String) {
        try {
            dao.insertLog(
                LogEntity(
                    channelId = channelId,
                    level = level,
                    message = securePrefs.redactSecrets(message)
                )
            )
        } catch (_: Exception) {}
    }
}
