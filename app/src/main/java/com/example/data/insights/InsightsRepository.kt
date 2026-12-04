package com.example.data.insights

import android.content.Context
import com.example.data.analytics.YouTubeAnalyticsParser
import com.example.data.local.AppDao
import com.example.data.local.CompetitorReportEntity
import com.example.data.local.LogEntity
import com.example.data.local.VideoIntelligenceEntity
import com.example.data.local.WatchlistChannelEntity
import com.example.data.local.WatchlistSnapshotEntity
import com.example.data.network.CouncilService
import com.example.data.network.QuotaManager
import com.example.data.secure.ApiKeyEntry
import com.example.data.secure.ApiProvider
import com.example.data.secure.SecurePrefs
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.LocalDate
import java.util.concurrent.TimeUnit

data class CompetitorAnalysisOutput(
    val report: CompetitorReportEntity,
    val comparisons: List<CompetitorComparisonRow>,
    val trendingVideos: List<AnalyzedVideoDetail>,
    val searchTopicVideos: List<AnalyzedVideoDetail>,
    val opportunities: List<ContentOpportunityItem>
)

class InsightsRepository(
    private val context: Context,
    private val dao: AppDao,
    private val securePrefs: SecurePrefs,
    private val quotaManager: QuotaManager,
    private val councilService: CouncilService = CouncilService(context)
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .build()

    private val moshi: Moshi = Moshi.Builder().build()
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    )

    private fun nextYoutubeKey(): ApiKeyEntry? = securePrefs.getNextActiveKey(ApiProvider.YOUTUBE.id)

    private suspend fun executeYouTubeGet(urlBuilder: (apiKey: String) -> String, quotaCost: Int): Result<String> {
        val entry = nextYoutubeKey()
            ?: return Result.failure(
                IllegalStateException("Not connected: Settings & Keys میں فعال YouTube Data API Key موجود نہیں۔")
            )
        if (!quotaManager.hasQuota(quotaCost)) {
            return Result.failure(
                IllegalStateException("YouTube API کوٹہ ناکافی ہے (${quotaManager.getUsedUnits()}/${QuotaManager.DAILY_LIMIT} یونٹس استعمال ہو چکے)۔")
            )
        }

        val url = urlBuilder(entry.key.trim())
        val req = Request.Builder().url(url).get().build()
        quotaManager.consumeUnits(quotaCost)

        return try {
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val safeBody = securePrefs.redactSecrets(raw.take(280))
                    val nextStatus = when {
                        resp.code == 429 || raw.contains("quotaExceeded", ignoreCase = true) -> ApiKeyEntry.STATUS_QUOTA
                        resp.code == 400 || resp.code == 401 || resp.code == 403 -> ApiKeyEntry.STATUS_INVALID
                        else -> ApiKeyEntry.STATUS_COOLDOWN
                    }
                    securePrefs.reportKeyResult(ApiProvider.YOUTUBE.id, entry.id, nextStatus, "HTTP ${resp.code}: $safeBody")
                    Result.failure(IllegalStateException("YouTube API ناکام (HTTP ${resp.code}): $safeBody"))
                } else {
                    securePrefs.reportKeyResult(ApiProvider.YOUTUBE.id, entry.id, ApiKeyEntry.STATUS_OK, "HTTP ${resp.code}")
                    Result.success(raw)
                }
            }
        } catch (e: Exception) {
            val safeMsg = securePrefs.redactSecrets(e.localizedMessage ?: e.javaClass.simpleName)
            Result.failure(IllegalStateException("نیٹ ورک ایرر: $safeMsg"))
        }
    }

    suspend fun analyzeChannelAndSave(
        workspaceChannelId: Long,
        rawInput: String,
        saveToWatchlist: Boolean = true,
        markCompetitor: Boolean = false
    ): Result<WatchlistChannelEntity> = withContext(Dispatchers.IO) {
        val parsed = YouTubeInsightsParser.parseChannelInput(rawInput)
            ?: return@withContext Result.failure(
                IllegalArgumentException("براہِ کرم درست چینل URL، @handle یا UC... ID درج کریں۔")
            )

        val channelJsonRes = resolveChannelJson(parsed)
        if (channelJsonRes.isFailure) {
            return@withContext Result.failure(channelJsonRes.exceptionOrNull()!!)
        }

        val info = YouTubeInsightsParser.parseChannelDetailsJson(channelJsonRes.getOrThrow())
            ?: return@withContext Result.failure(
                IllegalStateException("YouTube پر یہ چینل نہیں ملا (${parsed.value})۔")
            )

        val recentVideosRaw = if (info.uploadsPlaylistId.isNotBlank()) {
            fetchRecentUploadsFromPlaylist(info.uploadsPlaylistId, maxItems = 35).getOrElse { emptyList() }
        } else {
            emptyList()
        }

        val (medianViews, scoredVideos) = YouTubeInsightsParser.attachOutlierScores(recentVideosRaw)
        val avgViews = if (scoredVideos.isNotEmpty()) scoredVideos.map { it.views }.average() else 0.0
        val freqPerWeek = YouTubeInsightsParser.computeUploadFrequencyPerWeek(scoredVideos)
        val shortsCount = scoredVideos.count { it.isShort }
        val longCount = scoredVideos.count { !it.isShort }
        val now = System.currentTimeMillis()

        val existing = dao.getWatchlistByYoutubeId(workspaceChannelId, info.youtubeChannelId)
        val entity = WatchlistChannelEntity(
            id = existing?.id ?: 0L,
            channelId = workspaceChannelId,
            youtubeChannelId = info.youtubeChannelId,
            handle = info.handle,
            inputQuery = rawInput.trim(),
            title = info.title,
            description = info.description,
            thumbnailUrl = info.thumbnailUrl,
            country = info.country,
            publishedAt = info.publishedAt,
            uploadsPlaylistId = info.uploadsPlaylistId,
            subscriberCount = info.subscriberCount,
            viewCount = info.viewCount,
            videoCount = info.videoCount,
            avgViewsPerVideo = avgViews,
            medianViews = medianViews,
            uploadFrequencyPerWeek = freqPerWeek,
            shortsCount = shortsCount,
            longCount = longCount,
            isCompetitor = markCompetitor || (existing?.isCompetitor == true),
            recentVideosJson = YouTubeInsightsParser.serializeVideos(scoredVideos),
            lastSyncedAt = now
        )

        if (saveToWatchlist) {
            val savedId = if (existing == null) {
                dao.insertWatchlistChannel(entity)
            } else {
                dao.updateWatchlistChannel(entity)
                existing.id
            }

            val todayIso = LocalDate.now().toString()
            dao.deleteWatchlistSnapshotForDate(workspaceChannelId, info.youtubeChannelId, todayIso)
            dao.insertWatchlistSnapshot(
                WatchlistSnapshotEntity(
                    channelId = workspaceChannelId,
                    watchlistId = savedId,
                    youtubeChannelId = info.youtubeChannelId,
                    dateIso = todayIso,
                    subscriberCount = info.subscriberCount,
                    viewCount = info.viewCount,
                    videoCount = info.videoCount,
                    capturedAt = now
                )
            )
            Result.success(entity.copy(id = savedId))
        } else {
            Result.success(entity)
        }
    }

    private suspend fun resolveChannelJson(parsed: ParsedChannelInput): Result<String> {
        val part = "snippet,statistics,contentDetails"
        val enc = URLEncoder.encode(parsed.value, "UTF-8")

        val directRes = when (parsed.kind) {
            ChannelInputKind.CHANNEL_ID -> executeYouTubeGet({ key ->
                "https://www.googleapis.com/youtube/v3/channels?part=$part&id=$enc&key=$key"
            }, quotaCost = 1)

            ChannelInputKind.HANDLE -> {
                val handleParam = URLEncoder.encode(parsed.value.let { if (it.startsWith("@")) it else "@$it" }, "UTF-8")
                executeYouTubeGet({ key ->
                    "https://www.googleapis.com/youtube/v3/channels?part=$part&forHandle=$handleParam&key=$key"
                }, quotaCost = 1)
            }

            ChannelInputKind.USERNAME -> executeYouTubeGet({ key ->
                "https://www.googleapis.com/youtube/v3/channels?part=$part&forUsername=$enc&key=$key"
            }, quotaCost = 1)

            ChannelInputKind.CUSTOM_NAME -> {
                val asHandle = URLEncoder.encode("@${parsed.value.removePrefix("@")}", "UTF-8")
                executeYouTubeGet({ key ->
                    "https://www.googleapis.com/youtube/v3/channels?part=$part&forHandle=$asHandle&key=$key"
                }, quotaCost = 1)
            }
        }

        if (directRes.isFailure) return directRes
        val directBody = directRes.getOrThrow()
        if (YouTubeInsightsParser.parseChannelDetailsJson(directBody) != null) {
            return Result.success(directBody)
        }

        // Fallback for legacy /c/ or /user/ custom URLs using search.list?type=channel
        if (parsed.kind == ChannelInputKind.CUSTOM_NAME || parsed.kind == ChannelInputKind.USERNAME || parsed.kind == ChannelInputKind.HANDLE) {
            val searchRes = executeYouTubeGet({ key ->
                "https://www.googleapis.com/youtube/v3/search?part=snippet&type=channel&maxResults=1&q=$enc&key=$key"
            }, quotaCost = 100)
            if (searchRes.isFailure) return searchRes
            val foundId = extractFirstChannelIdFromSearch(searchRes.getOrThrow())
                ?: return Result.failure(IllegalStateException("چینل تلاش کرنے پر کوئی نتیجہ نہیں ملا (${parsed.value})۔"))
            return executeYouTubeGet({ key ->
                "https://www.googleapis.com/youtube/v3/channels?part=$part&id=${URLEncoder.encode(foundId, "UTF-8")}&key=$key"
            }, quotaCost = 1)
        }

        return Result.success(directBody)
    }

    private fun extractFirstChannelIdFromSearch(rawJson: String): String? {
        return try {
            val root = mapAdapter.fromJson(rawJson) ?: return null
            val items = root["items"] as? List<*> ?: return null
            val first = items.firstOrNull() as? Map<*, *> ?: return null
            val idMap = first["id"] as? Map<*, *>
            val snippet = first["snippet"] as? Map<*, *>
            (idMap?.get("channelId") ?: snippet?.get("channelId"))?.toString()?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun fetchRecentUploadsFromPlaylist(uploadsPlaylistId: String, maxItems: Int = 35): Result<List<AnalyzedVideoDetail>> {
        val plRes = executeYouTubeGet({ key ->
            "https://www.googleapis.com/youtube/v3/playlistItems?part=contentDetails,snippet&maxResults=${maxItems.coerceIn(1, 50)}&playlistId=${URLEncoder.encode(uploadsPlaylistId, "UTF-8")}&key=$key"
        }, quotaCost = 1)
        if (plRes.isFailure) return Result.failure(plRes.exceptionOrNull()!!)

        val ids = YouTubeAnalyticsParser.parsePlaylistVideoIds(plRes.getOrThrow())
        if (ids.isEmpty()) return Result.success(emptyList())

        val joined = ids.take(50).joinToString(",")
        val vidsRes = executeYouTubeGet({ key ->
            "https://www.googleapis.com/youtube/v3/videos?part=snippet,statistics,contentDetails&id=${URLEncoder.encode(joined, "UTF-8")}&key=$key"
        }, quotaCost = 1)
        if (vidsRes.isFailure) return Result.failure(vidsRes.exceptionOrNull()!!)

        return Result.success(YouTubeInsightsParser.parseDetailedVideosJson(vidsRes.getOrThrow()))
    }

    suspend fun analyzeVideoAndSave(
        workspaceChannelId: Long,
        rawVideoUrlOrId: String
    ): Result<VideoIntelligenceEntity> = withContext(Dispatchers.IO) {
        val videoId = YouTubeInsightsParser.parseVideoId(rawVideoUrlOrId)
            ?: return@withContext Result.failure(
                IllegalArgumentException("درست یوٹیوب ویڈیو URL (watch / youtu.be / shorts) یا 11 حروف کا ID درج کریں۔")
            )

        val vidsRes = executeYouTubeGet({ key ->
            "https://www.googleapis.com/youtube/v3/videos?part=snippet,statistics,contentDetails&id=${URLEncoder.encode(videoId, "UTF-8")}&key=$key"
        }, quotaCost = 1)
        if (vidsRes.isFailure) return@withContext Result.failure(vidsRes.exceptionOrNull()!!)

        val detail = YouTubeInsightsParser.parseDetailedVideosJson(vidsRes.getOrThrow()).firstOrNull()
            ?: return@withContext Result.failure(IllegalStateException("YouTube پر ویڈیو $videoId نہیں ملی (ممکن ہے private یا deleted ہو)۔"))

        val audit = YouTubeInsightsParser.evaluateVideoSeo(detail)
        val existing = dao.getVideoIntelligenceByVideoId(workspaceChannelId, detail.videoId)
        val entity = VideoIntelligenceEntity(
            id = existing?.id ?: 0L,
            channelId = workspaceChannelId,
            videoId = detail.videoId,
            videoChannelId = detail.videoChannelId,
            title = detail.title,
            description = detail.description,
            tagsJson = YouTubeInsightsParser.serializeStrings(detail.tags),
            categoryId = detail.categoryId,
            durationSeconds = detail.durationSeconds,
            publishedAt = detail.publishedAt,
            thumbnailUrl = detail.thumbnailUrl,
            views = detail.views,
            likes = detail.likes,
            comments = detail.comments,
            engagementRatePct = detail.engagementRatePct,
            viewsPerHour = detail.viewsPerHour,
            seoScore = audit.totalScore,
            seoAuditJson = YouTubeInsightsParser.serializeSeoChecks(audit.checks),
            aiSuggestionsJson = existing?.aiSuggestionsJson.orEmpty(),
            analyzedAt = System.currentTimeMillis()
        )

        val savedId = if (existing == null) {
            dao.insertVideoIntelligence(entity)
        } else {
            dao.updateVideoIntelligence(entity)
            existing.id
        }
        Result.success(entity.copy(id = savedId))
    }

    suspend fun generateAiSuggestionsForVideo(item: VideoIntelligenceEntity): Result<AiVideoSuggestions> = withContext(Dispatchers.IO) {
        val currentTags = YouTubeInsightsParser.deserializeStrings(item.tagsJson).joinToString(", ")
        val prompt = """
            Analyze this YouTube video metadata and produce SEO improvements in JSON ONLY (no markdown fences):
            Title: ${item.title}
            Description: ${item.description.take(800)}
            Tags: $currentTags
            DurationSec: ${item.durationSeconds}
            Current SEO Score: ${item.seoScore}/100

            Return exact JSON object with keys:
            {
              "titles": ["5 improved click-worthy titles mixing Urdu/English/Roman Urdu"],
              "improvedDescription": "strong 150-char hook + summary + chapters suggestion + CTA",
              "keywordsUrdu": ["5 Urdu keywords"],
              "keywordsEnglish": ["5 English keywords"],
              "keywordsRomanUrdu": ["5 Roman Urdu keywords"],
              "hashtags": ["#tag1", "#tag2", "#tag3", "#tag4"],
              "thumbnailConcept": "clear 2D cartoon visual composition + 3-word high contrast Urdu/English text"
            }
        """.trimIndent()

        val aiRes = councilService.generateText(
            prompt = prompt,
            systemPrompt = "You are a YouTube SEO strategist for Urdu/English/Roman-Urdu animation channels. Output valid JSON only."
        )
        if (aiRes.isFailure) {
            return@withContext Result.failure(aiRes.exceptionOrNull()!!)
        }

        val gen = aiRes.getOrThrow()
        val parsed = parseAiSuggestions(gen.text, gen.providerLabel)
        val updated = item.copy(aiSuggestionsJson = YouTubeInsightsParser.serializeAiSuggestions(parsed))
        dao.updateVideoIntelligence(updated)
        Result.success(parsed)
    }

    private fun parseAiSuggestions(raw: String, providerLabel: String): AiVideoSuggestions {
        val cleaned = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start >= 0 && end > start) {
            try {
                val obj = JSONObject(cleaned.substring(start, end + 1))
                return AiVideoSuggestions(
                    providerUsed = providerLabel,
                    titles = obj.optStringList("titles"),
                    improvedDescription = obj.optString("improvedDescription", ""),
                    keywordsUrdu = obj.optStringList("keywordsUrdu"),
                    keywordsEnglish = obj.optStringList("keywordsEnglish"),
                    keywordsRomanUrdu = obj.optStringList("keywordsRomanUrdu"),
                    hashtags = obj.optStringList("hashtags"),
                    thumbnailConcept = obj.optString("thumbnailConcept", ""),
                    rawText = raw
                )
            } catch (_: Exception) {}
        }
        return AiVideoSuggestions(
            providerUsed = providerLabel,
            titles = raw.lines().map { it.trim() }.filter { it.isNotBlank() }.take(5),
            improvedDescription = raw.take(600),
            rawText = raw
        )
    }

    suspend fun applyVideoMetadataUpdate(
        workspaceChannelId: Long,
        video: VideoIntelligenceEntity,
        newTitle: String,
        newDescription: String,
        newTags: List<String>
    ): Result<String> = withContext(Dispatchers.IO) {
        val token = securePrefs.getChannelOAuthToken(workspaceChannelId)
        if (token.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Not connected: اپنی ویڈیو اپڈیٹ کرنے کے لیے Channels اسکرین میں OAuth Sign-In (youtube.force-ssl scope) درکار ہے۔")
            )
        }
        if (!quotaManager.hasQuota(50)) {
            return@withContext Result.failure(
                IllegalStateException("YouTube API کوٹہ ناکافی ہے (videos.update کے لیے 50 یونٹس درکار ہیں)۔")
            )
        }

        val payload = JSONObject().apply {
            put("id", video.videoId)
            put("snippet", JSONObject().apply {
                put("title", newTitle.trim().take(100))
                put("description", newDescription.trim())
                put("categoryId", video.categoryId.ifBlank { "1" })
                if (newTags.isNotEmpty()) {
                    put("tags", JSONArray(newTags.take(30)))
                }
            })
        }.toString()

        val req = Request.Builder()
            .url("https://www.googleapis.com/youtube/v3/videos?part=snippet")
            .addHeader("Authorization", "Bearer $token")
            .put(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        quotaManager.consumeUnits(50)
        return@withContext try {
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val safe = securePrefs.redactSecrets(body.take(280))
                    Result.failure(IllegalStateException("videos.update ناکام (HTTP ${resp.code}): $safe"))
                } else {
                    dao.updateVideoIntelligence(
                        video.copy(
                            title = newTitle.trim().take(100),
                            description = newDescription.trim(),
                            tagsJson = YouTubeInsightsParser.serializeStrings(newTags),
                            analyzedAt = System.currentTimeMillis()
                        )
                    )
                    Result.success("ویڈیو میٹاڈیٹا کامیابی سے YouTube پر اپڈیٹ ہو گیا (HTTP ${resp.code})!")
                }
            }
        } catch (e: Exception) {
            val safe = securePrefs.redactSecrets(e.localizedMessage ?: e.javaClass.simpleName)
            Result.failure(IllegalStateException("اپڈیٹ ایرر: $safe"))
        }
    }

    suspend fun runCompetitorAnalysis(
        workspaceChannelId: Long,
        competitors: List<WatchlistChannelEntity>,
        regionCode: String,
        categoryId: String,
        topicQuery: String
    ): Result<CompetitorAnalysisOutput> = withContext(Dispatchers.IO) {
        val cleanRegion = regionCode.trim().uppercase().ifBlank { "PK" }.take(2)
        val cleanCat = categoryId.trim()

        val mostPopularRes = executeYouTubeGet({ key ->
            val catPart = if (cleanCat.isNotBlank()) "&videoCategoryId=${URLEncoder.encode(cleanCat, "UTF-8")}" else ""
            "https://www.googleapis.com/youtube/v3/videos?part=snippet,statistics,contentDetails&chart=mostPopular&regionCode=$cleanRegion&maxResults=20$catPart&key=$key"
        }, quotaCost = 1)
        if (mostPopularRes.isFailure) {
            return@withContext Result.failure(mostPopularRes.exceptionOrNull()!!)
        }
        val trendingVideos = YouTubeInsightsParser.parseDetailedVideosJson(mostPopularRes.getOrThrow())

        val searchTopicVideos = if (topicQuery.trim().isNotBlank()) {
            val qEnc = URLEncoder.encode(topicQuery.trim(), "UTF-8")
            val searchRes = executeYouTubeGet({ key ->
                "https://www.googleapis.com/youtube/v3/search?part=snippet&type=video&regionCode=$cleanRegion&maxResults=12&order=viewCount&q=$qEnc&key=$key"
            }, quotaCost = 100)
            if (searchRes.isSuccess) {
                val ids = extractVideoIdsFromSearch(searchRes.getOrThrow())
                if (ids.isNotEmpty()) {
                    val details = executeYouTubeGet({ key ->
                        "https://www.googleapis.com/youtube/v3/videos?part=snippet,statistics,contentDetails&id=${ids.joinToString(",")}&key=$key"
                    }, quotaCost = 1)
                    details.getOrNull()?.let { YouTubeInsightsParser.parseDetailedVideosJson(it) } ?: emptyList()
                } else emptyList()
            } else emptyList()
        } else emptyList()

        val comparisonRows = competitors.map { comp ->
            val info = AnalyzedChannelInfo(
                youtubeChannelId = comp.youtubeChannelId,
                handle = comp.handle,
                title = comp.title,
                subscriberCount = comp.subscriberCount,
                viewCount = comp.viewCount,
                videoCount = comp.videoCount
            )
            val vids = YouTubeInsightsParser.deserializeVideos(comp.recentVideosJson)
            YouTubeInsightsParser.buildCompetitorComparisonRow(info, vids)
        }

        val allCompetitorVids = competitors.flatMap { YouTubeInsightsParser.deserializeVideos(it.recentVideosJson) }
        val opportunities = YouTubeInsightsParser.findContentOpportunities(
            competitorVideos = allCompetitorVids,
            trendingVideos = trendingVideos + searchTopicVideos
        )

        val md = buildString {
            appendLine("# Competitor & Opportunity Report ($cleanRegion)")
            appendLine("Competitors compared: ${competitors.size} | Trending fetched: ${trendingVideos.size} | Opportunities: ${opportunities.size}")
            appendLine()
            appendLine("## Competitor Comparison")
            comparisonRows.forEach { r ->
                appendLine("- **${r.title}**: Subs=${r.subscribers}, AvgViews=${r.avgViewsPerVideo.toLong()}, Freq=${"%.1f".format(r.uploadFrequencyPerWeek)}/wk, BestWindow=${r.bestPublishHourWindow}, Patterns(Q=${r.questionTitlePct}%, Num=${r.numberTitlePct}%, Curiosity=${r.curiosityTitlePct}%)")
            }
            appendLine()
            appendLine("## Content Opportunities (Pattern-Based, No Copying)")
            opportunities.forEach { o ->
                appendLine("- **${o.keyword}** (${o.outlierVideoCount} outliers, avg ${o.avgViews} views): ${o.patternNoteUrdu}")
                o.sourceVideoUrls.forEach { url -> appendLine("  - Source: $url") }
            }
        }

        val reportEntity = CompetitorReportEntity(
            channelId = workspaceChannelId,
            regionCode = cleanRegion,
            categoryId = cleanCat,
            competitorIdsJson = YouTubeInsightsParser.serializeStrings(competitors.map { it.youtubeChannelId }),
            comparisonSummaryJson = YouTubeInsightsParser.serializeComparisonRows(comparisonRows),
            opportunitiesJson = YouTubeInsightsParser.serializeOpportunities(opportunities),
            trendingSummaryJson = YouTubeInsightsParser.serializeVideos((trendingVideos + searchTopicVideos).take(25)),
            reportMarkdown = md,
            createdAt = System.currentTimeMillis()
        )
        val savedId = dao.insertCompetitorReport(reportEntity)

        try {
            dao.insertLog(
                LogEntity(
                    channelId = workspaceChannelId,
                    level = "INFO",
                    message = "Competitor report saved (#$savedId): ${competitors.size} channels, ${opportunities.size} opportunities ($cleanRegion)"
                )
            )
        } catch (_: Exception) {}

        Result.success(
            CompetitorAnalysisOutput(
                report = reportEntity.copy(id = savedId),
                comparisons = comparisonRows,
                trendingVideos = trendingVideos,
                searchTopicVideos = searchTopicVideos,
                opportunities = opportunities
            )
        )
    }

    private fun extractVideoIdsFromSearch(rawJson: String): List<String> {
        return try {
            val root = mapAdapter.fromJson(rawJson) ?: return emptyList()
            val items = root["items"] as? List<*> ?: return emptyList()
            items.mapNotNull { raw ->
                val item = raw as? Map<*, *> ?: return@mapNotNull null
                val idMap = item["id"] as? Map<*, *>
                idMap?.get("videoId")?.toString()?.takeIf { it.isNotBlank() }
            }.distinct()
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun JSONObject.optStringList(key: String): List<String> {
        val arr = optJSONArray(key) ?: return emptyList()
        val list = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val v = arr.optString(i, "").trim()
            if (v.isNotEmpty()) list.add(v)
        }
        return list
    }
}
