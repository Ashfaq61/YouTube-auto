package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppDatabase
import com.example.data.local.QueueEntity
import com.example.data.production.ProductionPipeline
import com.example.data.production.Scene
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class ProductionViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AppDatabase.getDatabase(application).appDao()
    private val pipeline = ProductionPipeline()

    private val _scenes = MutableStateFlow<List<Scene>>(emptyList())
    val scenes: StateFlow<List<Scene>> = _scenes.asStateFlow()

    private val _isProducing = MutableStateFlow(false)
    val isProducing: StateFlow<Boolean> = _isProducing.asStateFlow()

    fun generateScenes(script: String) {
        viewModelScope.launch {
            _isProducing.value = true
            val parsedScenes = pipeline.breakdownScriptToScenes(script)
            _scenes.value = parsedScenes
            _isProducing.value = false
        }
    }

    fun repairScene(sceneNumber: Int, newPrompt: String) {
        val current = _scenes.value.toMutableList()
        val index = current.indexOfFirst { it.sceneNumber == sceneNumber }
        if (index != -1) {
            current[index] = current[index].copy(visualPrompt = newPrompt)
            _scenes.value = current
        }
    }
}
