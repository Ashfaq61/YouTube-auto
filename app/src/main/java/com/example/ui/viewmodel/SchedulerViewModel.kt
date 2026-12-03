package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppDatabase
import com.example.data.local.QueueEntity
import com.example.data.network.QuotaManager
import com.example.data.scheduler.CommunityAgent
import com.example.data.scheduler.UploadManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class SchedulerViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AppDatabase.getDatabase(application).appDao()
    private val quotaManager = QuotaManager(application)
    private val uploadManager = UploadManager(quotaManager)
    private val communityAgent = CommunityAgent()

    private val _uploadStatus = MutableStateFlow<String>("Ready to publish.")
    val uploadStatus: StateFlow<String> = _uploadStatus.asStateFlow()

    private val _commentResult = MutableStateFlow<String>("No comments processed yet.")
    val commentResult: StateFlow<String> = _commentResult.asStateFlow()

    fun publishNow(title: String, script: String, isShort: Boolean) {
        viewModelScope.launch {
            _uploadStatus.value = "Uploading to YouTube (Quota check)..."
            val result = uploadManager.uploadVideo(title, script, listOf("urdu", "cartoon"), isShort)
            _uploadStatus.value = result.message
        }
    }

    fun testCommentReply(author: String, comment: String) {
        val reply = communityAgent.processComment("c1", author, comment)
        _commentResult.value = if (reply.isSpam) {
            "Spam detected & hidden for author: $author"
        } else {
            "Replied to ${reply.author}: ${reply.replyUrdu}"
        }
    }
}
