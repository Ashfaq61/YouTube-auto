package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppDatabase
import com.example.data.local.ChannelEntity
import com.example.data.secure.SecurePrefs
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ChannelViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AppDatabase.getDatabase(application).appDao()
    private val securePrefs = SecurePrefs(application)

    val channels: StateFlow<List<ChannelEntity>> = dao.getAllChannels().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    var globalKillSwitch: Boolean
        get() = securePrefs.globalKillSwitch
        set(value) {
            securePrefs.globalKillSwitch = value
        }

    fun addChannel(name: String, youtubeChannelId: String, niche: String, voiceStyle: String, shortsPerDay: Int, longPerWeek: Int) {
        viewModelScope.launch {
            val channel = ChannelEntity(
                name = name,
                youtubeChannelId = youtubeChannelId,
                niche = niche,
                voiceStyle = voiceStyle,
                postingPlanShorts = shortsPerDay,
                postingPlanLong = longPerWeek
            )
            dao.insertChannel(channel)
        }
    }

    fun updateChannelStatus(channel: ChannelEntity, newStatus: String) {
        viewModelScope.launch {
            dao.updateChannel(channel.copy(status = newStatus))
        }
    }

    fun deleteChannel(channel: ChannelEntity) {
        viewModelScope.launch {
            dao.deleteChannel(channel)
        }
    }
}
