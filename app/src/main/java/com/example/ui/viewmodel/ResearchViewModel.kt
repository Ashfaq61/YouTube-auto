package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.network.QuotaManager
import com.example.data.network.VideoItem
import com.example.data.repository.ResearchRepository
import com.example.data.repository.YouTubeApiException
import com.example.data.secure.ApiKeyEntry
import com.example.data.secure.ApiProvider
import com.example.data.secure.SecurePrefs
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.JsonEncodingException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException

class ResearchViewModel(application: Application) : AndroidViewModel(application) {
    private val quotaManager = QuotaManager(application)
    private val securePrefs = SecurePrefs(application)
    private val repository = ResearchRepository(quotaManager)

    private val _outliers = MutableStateFlow<List<Pair<VideoItem, Double>>>(emptyList())
    val outliers: StateFlow<List<Pair<VideoItem, Double>>> = _outliers.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    val usedQuota: Int
        get() = quotaManager.getUsedUnits()

    fun searchTrends(query: String) {
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            try {
                val usableKeys = securePrefs.getKeysForProvider(ApiProvider.YOUTUBE.id)
                    .filter { it.isUsable() }

                if (usableKeys.isEmpty()) {
                    _errorMessage.value = "یوٹیوب API کلید موجود نہیں یا غیر فعال ہے۔ Settings میں درست کلید درج کریں۔"
                    _isLoading.value = false
                    return@launch
                }

                var lastError: Exception? = null
                for (attempt in usableKeys.indices) {
                    val keyEntry = securePrefs.getNextActiveKey(ApiProvider.YOUTUBE.id) ?: break
                    try {
                        val results = repository.fetchOutliers(query, keyEntry.key)
                        securePrefs.reportKeyResult(ApiProvider.YOUTUBE.id, keyEntry.id, ApiKeyEntry.STATUS_OK)
                        _outliers.value = results
                        lastError = null
                        break
                    } catch (e: YouTubeApiException) {
                        lastError = e
                        val msgLower = e.apiMessage.orEmpty().lowercase()
                        val reasonLower = e.reason.orEmpty().lowercase()
                        val isQuota = reasonLower.contains("quota") ||
                            reasonLower.contains("ratelimit") ||
                            msgLower.contains("quota") ||
                            e.httpCode == 429
                        val isKeyInvalid = reasonLower == "keyinvalid" ||
                            msgLower.contains("api key not valid") ||
                            msgLower.contains("keyinvalid") ||
                            e.httpCode == 401

                        if (isQuota) {
                            securePrefs.reportKeyResult(
                                ApiProvider.YOUTUBE.id,
                                keyEntry.id,
                                ApiKeyEntry.STATUS_QUOTA,
                                e.apiMessage.orEmpty()
                            )
                        } else if (isKeyInvalid) {
                            securePrefs.reportKeyResult(
                                ApiProvider.YOUTUBE.id,
                                keyEntry.id,
                                ApiKeyEntry.STATUS_INVALID,
                                e.apiMessage.orEmpty()
                            )
                        } else {
                            break
                        }
                    }
                }

                if (lastError != null) {
                    throw lastError
                }
            } catch (e: YouTubeApiException) {
                _errorMessage.value = formatYouTubeErrorUrdu(e)
            } catch (e: IOException) {
                _errorMessage.value = "نیٹ ورک کی خرابی (Network Error): انٹرنیٹ کنکشن چیک کریں۔\n(${securePrefs.redactSecrets(e.localizedMessage.orEmpty())})"
            } catch (e: JsonDataException) {
                _errorMessage.value = "ڈیٹا پڑھنے میں خرابی (Parse Error): API جواب درست فارمیٹ میں نہیں ہے۔"
            } catch (e: JsonEncodingException) {
                _errorMessage.value = "ڈیٹا فارمیٹ کی خرابی (JSON Parse Error)۔"
            } catch (e: Exception) {
                val safeMsg = securePrefs.redactSecrets(e.localizedMessage ?: "Unknown error")
                _errorMessage.value = "ریسرچ میں خرابی واقع ہوئی:\n$safeMsg"
            } finally {
                _isLoading.value = false
            }
        }
    }

    private fun formatYouTubeErrorUrdu(e: YouTubeApiException): String {
        val codeText = e.httpCode?.let { "HTTP $it" } ?: "API Error"
        val cleanApiMsg = securePrefs.redactSecrets(e.apiMessage.orEmpty())
        val reasonLower = e.reason.orEmpty().lowercase()
        val msgLower = cleanApiMsg.lowercase()

        val urduReason = when {
            reasonLower.contains("quota") || reasonLower.contains("ratelimit") || msgLower.contains("quotaexceeded") || msgLower.contains("quota") || e.httpCode == 429 ->
                "یوٹیوب API کا کوٹہ ختم ہو گیا ہے (Quota Exceeded)۔ Settings میں دوسری کلید شامل کریں یا کل تک انتظار کریں۔"
            reasonLower == "keyinvalid" || msgLower.contains("api key not valid") || msgLower.contains("keyinvalid") || e.httpCode == 400 || e.httpCode == 401 || e.httpCode == 403 ->
                "یوٹیوب API کلید غلط یا غیر مجاز ہے (Invalid API Key)۔ Settings میں کلید چیک کریں۔"
            else ->
                "یوٹیوب API سے ڈیٹا حاصل کرنے میں خرابی پیش آئی۔"
        }

        return buildString {
            appendLine(urduReason)
            appendLine("کوڈ: $codeText${if (!e.reason.isNullOrBlank()) " (${e.reason})" else ""}")
            if (cleanApiMsg.isNotBlank()) {
                append("تفصیل: $cleanApiMsg")
            }
        }.trim()
    }
}
