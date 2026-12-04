package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppDatabase
import com.example.data.local.QueueEntity
import com.example.data.network.QuotaManager
import com.example.data.scheduler.CommunityAgent
import com.example.data.secure.SecurePrefs
import com.example.domain.pipeline.PipelineRunner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class SchedulerViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AppDatabase.getDatabase(application).appDao()
    private val securePrefs = SecurePrefs(application)
    private val quotaManager = QuotaManager(application)
    private val pipelineRunner = PipelineRunner(application, dao, securePrefs, quotaManager)
    private val communityAgent = CommunityAgent()

    private val _uploadStatus = MutableStateFlow("پبلشنگ کے لیے تیار (PipelineRunner فعال)۔")
    val uploadStatus: StateFlow<String> = _uploadStatus.asStateFlow()

    private val _commentResult = MutableStateFlow("ابھی کوئی کمنٹ چیک نہیں ہوا۔")
    val commentResult: StateFlow<String> = _commentResult.asStateFlow()

    fun publishNow(title: String, script: String, isShort: Boolean) {
        val cleanTitle = title.trim()
        val cleanScript = script.trim()
        if (cleanTitle.isEmpty() || cleanScript.isEmpty()) {
            _uploadStatus.value = "براہِ کرم عنوان اور اسکرپٹ دونوں درج کریں۔"
            return
        }
        viewModelScope.launch {
            _uploadStatus.value = "جاب Queue میں شامل ہو رہی ہے اور Pipeline شروع ہو رہی ہے..."
            val channelId = securePrefs.activeChannelId
            val requestedPrivacy = if (securePrefs.reviewMode == SecurePrefs.REVIEW_FULL_AUTO) "public" else "unlisted"
            val jobId = dao.insertQueueReturnId(
                QueueEntity(
                    channelId = channelId,
                    videoType = if (isShort) "Short" else "Long",
                    title = cleanTitle,
                    script = cleanScript,
                    status = "PLANNED",
                    requestedPrivacy = requestedPrivacy,
                    scheduledTime = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis()
                )
            )
            val updatedJob = pipelineRunner.runJob(jobId = jobId, bypassDryRun = false)
            _uploadStatus.value = when {
                updatedJob == null -> "جاب چلائی نہیں جا سکی۔"
                updatedJob.videoId.isNotBlank() ->
                    "کامیاب (${updatedJob.status}): Video ID = ${updatedJob.videoId} • Privacy = ${updatedJob.privacyStatus}"
                updatedJob.errorMessage.isNotBlank() ->
                    "${updatedJob.status}: ${securePrefs.redactSecrets(updatedJob.errorMessage)}"
                else -> "موجودہ اسٹیٹس: ${updatedJob.status}"
            }
        }
    }

    fun testCommentReply(author: String, comment: String) {
        val reply = communityAgent.processComment("preview", author, comment)
        _commentResult.value = if (reply.isSpam) {
            "[لوکل اسپام فلٹر]: Spam detected for $author"
        } else {
            "[لوکل اردو ڈرافٹ]: ${reply.author}: ${reply.replyUrdu}"
        }
    }
}
