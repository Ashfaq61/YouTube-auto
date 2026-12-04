package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppDatabase
import com.example.data.local.CouncilSessionEntity
import com.example.data.network.CouncilService
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class CouncilViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AppDatabase.getDatabase(application).appDao()
    private val councilService = CouncilService(application)

    val sessions: StateFlow<List<CouncilSessionEntity>> = dao.getAllCouncilSessions().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    fun consult(topic: String) {
        viewModelScope.launch {
            val (verdict, details) = councilService.consultCouncil(topic)
            val session = CouncilSessionEntity(
                topic = topic,
                judgeVerdict = verdict,
                actionTaken = details
            )
            dao.insertCouncilSession(session)
        }
    }
}
