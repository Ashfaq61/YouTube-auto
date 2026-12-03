package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.network.QuotaManager
import com.example.data.network.VideoItem
import com.example.data.repository.ResearchRepository
import com.example.data.secure.SecurePrefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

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
                val apiKey = securePrefs.getApiKey("youtube")
                if (apiKey.isBlank()) {
                    _errorMessage.value = "YouTube API Key is missing in Settings. Enter key to fetch live outliers."
                    _isLoading.value = false
                    return@launch
                }
                val results = repository.fetchOutliers(query, apiKey)
                _outliers.value = results
            } catch (e: Exception) {
                _errorMessage.value = e.localizedMessage ?: "Failed to fetch YouTube trends"
            } finally {
                _isLoading.value = false
            }
        }
    }
}
