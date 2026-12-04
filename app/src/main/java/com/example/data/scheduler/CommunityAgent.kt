package com.example.data.scheduler

import android.content.Context
import com.example.data.local.ChannelEntity
import com.example.data.network.CouncilService
import com.example.data.network.QuotaManager
import com.example.data.secure.SecurePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import org.json.JSONObject
import java.net.URLEncoder
import java.time.LocalDate
import java.util.concurrent.TimeUnit

data class YouTubeCommentItem(
    val commentId: String,
    val threadId: String,
    val videoId: String,
    val author: String,
    val text: String,
    val publishedAt: String,
    val likeCount: Int,
    val replyCount: Int,
    val isSpam: Boolean,
    val draftReply: String,
    val postedStatus: String = ""
)

class CommunityAgent(private val context: Context? = null) {

    data class CommentReply(
        val commentId: String,
        val author: String,
        val originalComment: String,
        val replyUrdu: String,
        val isSpam: Boolean
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    fun processComment(commentId: String, author: String, text: String): CommentReply {
        val lower = text.lowercase()
        val isSpam = lower.contains("subscribe to my channel") ||
            lower.contains("free money") ||
            lower.contains("http://") ||
            lower.contains("https://") ||
            lower.contains("whatsapp me") ||
            lower.contains("t.me/")

        val reply = if (isSpam) {
            ""
        } else {
            "بہت شکریہ ${author.take(24)}! آپ کے پیارے تبصرے کا شکریہ۔ اگلی اردو کارٹون کہانی جلد آ رہی ہے۔"
        }

        return CommentReply(commentId, author, text, reply, isSpam)
    }

    fun getRepliesPostedToday(channelId: Long): Int {
        val appCtx = context ?: return 0
        val prefs = appCtx.getSharedPreferences("toon_pilot_comments_cap", Context.MODE_PRIVATE)
        val today = LocalDate.now().toString()
        val savedDate = prefs.getString("date_$channelId", "")
        return if (savedDate == today) prefs.getInt("count_$channelId", 0) else 0
    }

    fun incrementRepliesPostedToday(channelId: Long) {
        val appCtx = context ?: return
        val prefs = appCtx.getSharedPreferences("toon_pilot_comments_cap", Context.MODE_PRIVATE)
        val today = LocalDate.now().toString()
        val current = getRepliesPostedToday(channelId)
        prefs.edit()
            .putString("date_$channelId", today)
            .putInt("count_$channelId", current + 1)
            .apply()
    }

    suspend fun fetchChannelComments(
        channel: ChannelEntity,
        apiKey: String,
        oauthToken: String,
        quotaManager: QuotaManager,
        securePrefs: SecurePrefs? = null
    ): Result<List<YouTubeCommentItem>> = withContext(Dispatchers.IO) {
        val ytChannelId = channel.youtubeChannelId.trim()
        if (ytChannelId.isBlank()) {
            return@withContext Result.failure(IllegalStateException("چینل کا YouTube Channel ID خالی ہے۔"))
        }
        val cleanKey = apiKey.trim()
        val cleanToken = oauthToken.trim()
        if (cleanKey.isBlank() && cleanToken.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Not connected: YouTube Data API Key یا OAuth Token موجود نہیں۔")
            )
        }
        if (!quotaManager.hasQuota(2)) {
            return@withContext Result.failure(IllegalStateException("YouTube API کوٹہ ختم (${quotaManager.getUsedUnits()}/10,000)۔"))
        }

        val url = if (ytChannelId.startsWith("UC")) {
            val base = "https://www.googleapis.com/youtube/v3/commentThreads?part=snippet&maxResults=25&order=time&allThreadsRelatedToChannelId=${URLEncoder.encode(ytChannelId, "UTF-8")}"
            if (cleanKey.isNotBlank()) "$base&key=$cleanKey" else base
        } else {
            return@withContext Result.failure(
                IllegalStateException("commentThreads کے لیے UC... سے شروع ہونے والا اصل YouTube Channel ID درکار ہے۔")
            )
        }

        quotaManager.consumeUnits(1)
        val reqBuilder = Request.Builder().url(url).get()
        if (cleanToken.isNotBlank() && cleanKey.isBlank()) {
            reqBuilder.addHeader("Authorization", "Bearer $cleanToken")
        }

        return@withContext try {
            client.newCall(reqBuilder.build()).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val safe = securePrefs?.redactSecrets(raw.take(220)) ?: raw.take(220)
                    Result.failure(IllegalStateException("commentThreads.list HTTP ${resp.code}: $safe"))
                } else {
                    Result.success(parseCommentThreadsJson(raw))
                }
            }
        } catch (e: Exception) {
            val safe = securePrefs?.redactSecrets(e.localizedMessage ?: e.javaClass.simpleName)
                ?: (e.localizedMessage ?: e.javaClass.simpleName)
            Result.failure(IllegalStateException(safe))
        }
    }

    fun parseCommentThreadsJson(rawJson: String): List<YouTubeCommentItem> {
        return try {
            val adapter = Moshi.Builder().build().adapter<Map<String, Any?>>(
                Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
            )
            val root = adapter.fromJson(rawJson) ?: return emptyList()
            val items = root["items"] as? List<*> ?: return emptyList()
            val list = mutableListOf<YouTubeCommentItem>()
            for (rawThread in items) {
                val thread = rawThread as? Map<*, *> ?: continue
                val threadId = thread["id"]?.toString().orEmpty()
                val snippet = thread["snippet"] as? Map<*, *> ?: continue
                val videoId = snippet["videoId"]?.toString().orEmpty()
                val replyCount = (snippet["totalReplyCount"] as? Number)?.toInt()
                    ?: snippet["totalReplyCount"]?.toString()?.toIntOrNull() ?: 0
                val topLevel = snippet["topLevelComment"] as? Map<*, *> ?: continue
                val commentId = topLevel["id"]?.toString()?.takeIf { it.isNotBlank() } ?: threadId
                val cSnippet = topLevel["snippet"] as? Map<*, *> ?: continue
                val author = cSnippet["authorDisplayName"]?.toString()?.takeIf { it.isNotBlank() } ?: "Viewer"
                val text = cSnippet["textOriginal"]?.toString()
                    ?: cSnippet["textDisplay"]?.toString()
                    ?: ""
                val publishedAt = cSnippet["publishedAt"]?.toString().orEmpty()
                val likes = (cSnippet["likeCount"] as? Number)?.toInt()
                    ?: cSnippet["likeCount"]?.toString()?.toIntOrNull() ?: 0
                val localCheck = processComment(commentId, author, text)
                list.add(
                    YouTubeCommentItem(
                        commentId = commentId,
                        threadId = threadId,
                        videoId = videoId,
                        author = author,
                        text = text,
                        publishedAt = publishedAt,
                        likeCount = likes,
                        replyCount = replyCount,
                        isSpam = localCheck.isSpam,
                        draftReply = localCheck.replyUrdu
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun draftAiReply(author: String, commentText: String, councilService: CouncilService): String {
        val aiRes = councilService.generateText(
            prompt = "Viewer '$author' commented on our Urdu kids 2D-cartoon YouTube video: \"$commentText\". Write one short, kind, family-friendly reply in Urdu (max 25 words).",
            systemPrompt = "You are a polite Urdu kids cartoon channel host. Reply briefly in natural Urdu."
        )
        return if (aiRes.isSuccess) {
            aiRes.getOrThrow().text.trim().take(240)
        } else {
            processComment("draft", author, commentText).replyUrdu
        }
    }

    suspend fun postReplyToYouTube(
        channelId: Long,
        parentCommentId: String,
        replyText: String,
        oauthToken: String,
        quotaManager: QuotaManager,
        securePrefs: SecurePrefs? = null,
        dailyCap: Int = DEFAULT_DAILY_REPLY_CAP
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanText = replyText.trim()
        if (cleanText.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("جواب خالی ہے۔"))
        }
        val usedToday = getRepliesPostedToday(channelId)
        if (usedToday >= dailyCap) {
            return@withContext Result.failure(
                IllegalStateException("روزانہ ریپلائی کی حد مکمل ہو گئی ($usedToday/$dailyCap)۔ اسپام سے بچاؤ کے لیے مزید جواب کل بھیجیں۔")
            )
        }
        val cleanToken = oauthToken.trim()
        if (cleanToken.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Not connected: کمنٹ پوسٹ کرنے کے لیے OAuth Token (youtube.force-ssl scope) درکار ہے۔")
            )
        }
        if (!quotaManager.hasQuota(50)) {
            return@withContext Result.failure(
                IllegalStateException("کوٹہ ناکافی: comments.insert کے لیے 50 یونٹس درکار ہیں۔")
            )
        }

        val payload = JSONObject().apply {
            put("snippet", JSONObject().apply {
                put("parentId", parentCommentId)
                put("textOriginal", cleanText)
            })
        }.toString()

        val req = Request.Builder()
            .url("https://www.googleapis.com/youtube/v3/comments?part=snippet")
            .addHeader("Authorization", "Bearer $cleanToken")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        return@withContext try {
            quotaManager.consumeUnits(50)
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val safe = securePrefs?.redactSecrets(raw.take(220)) ?: raw.take(220)
                    Result.failure(IllegalStateException("comments.insert HTTP ${resp.code}: $safe"))
                } else {
                    incrementRepliesPostedToday(channelId)
                    val postedId = try { JSONObject(raw).optString("id", "ok") } catch (_: Exception) { "ok" }
                    Result.success(postedId)
                }
            }
        } catch (e: Exception) {
            val safe = securePrefs?.redactSecrets(e.localizedMessage ?: e.javaClass.simpleName)
                ?: (e.localizedMessage ?: e.javaClass.simpleName)
            Result.failure(IllegalStateException(safe))
        }
    }

    companion object {
        const val DEFAULT_DAILY_REPLY_CAP = 15
    }
}
