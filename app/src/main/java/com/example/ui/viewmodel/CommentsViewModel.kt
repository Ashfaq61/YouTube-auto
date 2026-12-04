package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppDatabase
import com.example.data.local.ChannelEntity
import com.example.data.local.LogEntity
import com.example.data.network.CouncilService
import com.example.data.network.QuotaManager
import com.example.data.scheduler.CommunityAgent
import com.example.data.scheduler.YouTubeCommentItem
import com.example.data.secure.ApiProvider
import com.example.data.secure.SecurePrefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class CommentsViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AppDatabase.getDatabase(application).appDao()
    val securePrefs = SecurePrefs(application)
    private val quotaManager = QuotaManager(application)
    private val councilService = CouncilService(application)
    private val communityAgent = CommunityAgent(application)

    val channels: StateFlow<List<ChannelEntity>> = dao.getAllChannels().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val _selectedChannelId = MutableStateFlow(securePrefs.activeChannelId)
    val selectedChannelId: StateFlow<Long> = _selectedChannelId.asStateFlow()

    private val _comments = MutableStateFlow<List<YouTubeCommentItem>>(emptyList())
    val comments: StateFlow<List<YouTubeCommentItem>> = _comments.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _quotaUsed = MutableStateFlow(quotaManager.getUsedUnits())
    val quotaUsed: StateFlow<Int> = _quotaUsed.asStateFlow()

    private val _repliesToday = MutableStateFlow(0)
    val repliesToday: StateFlow<Int> = _repliesToday.asStateFlow()

    val dailyCap: Int = CommunityAgent.DEFAULT_DAILY_REPLY_CAP

    fun selectChannel(channelId: Long) {
        _selectedChannelId.value = channelId
        securePrefs.activeChannelId = channelId
        _repliesToday.value = communityAgent.getRepliesPostedToday(channelId)
        _quotaUsed.value = quotaManager.getUsedUnits()
    }

    fun refreshQuotaAndCap(channelId: Long) {
        _quotaUsed.value = quotaManager.getUsedUnits()
        _repliesToday.value = communityAgent.getRepliesPostedToday(channelId)
    }

    fun fetchComments(channel: ChannelEntity?) {
        if (channel == null || _isLoading.value) return
        selectChannel(channel.id)
        viewModelScope.launch {
            _isLoading.value = true
            _statusBanner.value = "YouTube سے تازہ تبصرے لوڈ ہو رہے ہیں..."
            try {
                val ytKey = securePrefs.getNextActiveKey(ApiProvider.YOUTUBE.id)?.key.orEmpty()
                val oauth = securePrefs.getChannelOAuthToken(channel.id).ifBlank { channel.accessToken.trim() }
                val res = communityAgent.fetchChannelComments(channel, ytKey, oauth, quotaManager, securePrefs)
                if (res.isSuccess) {
                    val items = res.getOrThrow()
                    _comments.value = items
                    _statusBanner.value = if (items.isEmpty()) {
                        "اس چینل پر ابھی کوئی عوامی کمنٹ موجود نہیں۔"
                    } else {
                        "${items.size} تبصرے لوڈ ہو گئے۔"
                    }
                } else {
                    _statusBanner.value = res.exceptionOrNull()?.localizedMessage ?: "تبصرے لوڈ نہیں ہو سکے۔"
                }
            } finally {
                _isLoading.value = false
                refreshQuotaAndCap(channel.id)
            }
        }
    }

    fun updateDraft(commentId: String, newDraft: String) {
        _comments.value = _comments.value.map {
            if (it.commentId == commentId) it.copy(draftReply = newDraft) else it
        }
    }

    fun generateAiDraft(comment: YouTubeCommentItem) {
        viewModelScope.launch {
            val draft = communityAgent.draftAiReply(comment.author, comment.text, councilService)
            updateDraft(comment.commentId, draft)
        }
    }

    fun postReply(channel: ChannelEntity?, item: YouTubeCommentItem) {
        if (channel == null) return
        viewModelScope.launch {
            val oauth = securePrefs.getChannelOAuthToken(channel.id).ifBlank { channel.accessToken.trim() }
            val res = communityAgent.postReplyToYouTube(
                channelId = channel.id,
                parentCommentId = item.commentId,
                replyText = item.draftReply,
                oauthToken = oauth,
                quotaManager = quotaManager,
                securePrefs = securePrefs,
                dailyCap = dailyCap
            )
            if (res.isSuccess) {
                _comments.value = _comments.value.map {
                    if (it.commentId == item.commentId) it.copy(postedStatus = "Reply Posted (${res.getOrThrow()})") else it
                }
                _statusBanner.value = "${item.author} کو جواب کامیابی سے پوسٹ ہو گیا۔"
                try {
                    dao.insertLog(LogEntity(channelId = channel.id, level = "INFO", message = "Comment reply posted to ${item.author}"))
                } catch (_: Exception) {}
            } else {
                val err = res.exceptionOrNull()?.localizedMessage ?: "Reply failed"
                _comments.value = _comments.value.map {
                    if (it.commentId == item.commentId) it.copy(postedStatus = err) else it
                }
                _statusBanner.value = err
            }
            refreshQuotaAndCap(channel.id)
        }
    }

    fun autoReplyNonSpamBatch(channel: ChannelEntity?) {
        if (channel == null || _isLoading.value) return
        viewModelScope.launch {
            _isLoading.value = true
            var posted = 0
            try {
                val oauth = securePrefs.getChannelOAuthToken(channel.id).ifBlank { channel.accessToken.trim() }
                val targets = _comments.value.filter {
                    !it.isSpam && it.replyCount == 0 && !it.postedStatus.startsWith("Reply Posted")
                }.take(3)
                if (targets.isEmpty()) {
                    _statusBanner.value = "خودکار جواب کے لیے کوئی نیا غیر اسپام کمنٹ باقی نہیں۔"
                } else {
                    for (item in targets) {
                        val res = communityAgent.postReplyToYouTube(
                            channelId = channel.id,
                            parentCommentId = item.commentId,
                            replyText = item.draftReply,
                            oauthToken = oauth,
                            quotaManager = quotaManager,
                            securePrefs = securePrefs,
                            dailyCap = dailyCap
                        )
                        if (res.isSuccess) {
                            posted++
                            _comments.value = _comments.value.map {
                                if (it.commentId == item.commentId) it.copy(postedStatus = "Reply Posted") else it
                            }
                        } else {
                            _statusBanner.value = res.exceptionOrNull()?.localizedMessage
                            break
                        }
                    }
                    if (posted > 0) {
                        _statusBanner.value = "Auto-Reply: $posted تبصروں پر جواب پوسٹ ہو گیا (روزانہ حد: ${communityAgent.getRepliesPostedToday(channel.id)}/$dailyCap)۔"
                    }
                }
            } finally {
                _isLoading.value = false
                refreshQuotaAndCap(channel.id)
            }
        }
    }
}
