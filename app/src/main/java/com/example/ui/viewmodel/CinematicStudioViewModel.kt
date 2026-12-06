package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.*
import com.example.domain.cinematic.*
import com.example.domain.universal.UniversalProductionManager
import com.example.domain.universal.ProductionRoutingDecision
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.io.File

class CinematicStudioViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AppDatabase.getDatabase(application).appDao()
    private val renderClient = CinematicRenderClient("http://127.0.0.1:8787")

    val channels: StateFlow<List<ChannelEntity>> = dao.getAllChannels()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val projects: StateFlow<List<CinematicProjectEntity>> = dao.getAllCinematicProjects()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _selectedProject = MutableStateFlow<CinematicProjectEntity?>(null)
    val selectedProject: StateFlow<CinematicProjectEntity?> = _selectedProject.asStateFlow()

    private val _isRendering = MutableStateFlow(false)
    val isRendering: StateFlow<Boolean> = _isRendering.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _contactSheetBitmapPath = MutableStateFlow<String?>(null)
    val contactSheetBitmapPath: StateFlow<String?> = _contactSheetBitmapPath.asStateFlow()

    private val _universalRoutingDecision = MutableStateFlow<ProductionRoutingDecision?>(null)
    val universalRoutingDecision: StateFlow<ProductionRoutingDecision?> = _universalRoutingDecision.asStateFlow()

    fun selectProject(project: CinematicProjectEntity?) {
        _selectedProject.value = project
        _contactSheetBitmapPath.value = project?.contactSheetPath?.takeIf { it.isNotBlank() }
    }

    fun routePrompt(prompt: String) {
        _universalRoutingDecision.value = UniversalProductionManager.routeRequest(prompt)
    }

    fun createNewProject(channelId: Long, title: String, genreId: String, lookId: String) {
        viewModelScope.launch {
            _isRendering.value = true
            _statusMessage.value = "Creating cinematic project & research notes..."
            try {
                val genre = CinematicGenre.fromId(genreId)
                val look = CinematicVisualLook.fromId(lookId)
                val scriptJson = CinematicResearchAgent.generateDefaultScript(title, genre)
                val projDir = File(getApplication<Application>().filesDir, "cinematic_${System.currentTimeMillis()}")
                CinematicProjectExporter.exportProjectBundle(projDir, title, scriptJson, look.id)

                val entity = CinematicProjectEntity(
                    channelId = channelId,
                    title = title,
                    genreMode = genre.id,
                    visualLook = look.id,
                    scriptJson = scriptJson,
                    beatsMd = "# Beat Table\nPending linter review.",
                    factNotesMd = "- Verified archival source records.",
                    renderPreset = "draft",
                    status = "CREATED",
                    localProjectDir = projDir.absolutePath,
                    outputMp4Path = "",
                    contactSheetPath = "",
                    srtPath = "",
                    creditsPath = File(projDir, "credits.md").absolutePath
                )
                val id = dao.insertCinematicProject(entity)
                val created = dao.getCinematicProjectById(id)
                selectProject(created)
                _statusMessage.value = "Project created successfully."
            } catch (e: Exception) {
                _statusMessage.value = "Failed creating project: ${e.localizedMessage}"
            } finally {
                _isRendering.value = false
            }
        }
    }

    fun updateScriptJson(project: CinematicProjectEntity, newScript: String) {
        viewModelScope.launch {
            val linter = CinematicResearchAgent.lintScript(newScript)
            val updated = project.copy(
                scriptJson = newScript,
                beatsMd = if (linter.isValid) "# Beat Table\nValidated OK." else "# Beat Table Linter Warnings:\n" + linter.warnings.joinToString("\n- "),
                updatedAt = System.currentTimeMillis()
            )
            dao.updateCinematicProject(updated)
            if (_selectedProject.value?.id == updated.id) {
                _selectedProject.value = updated
            }
        }
    }

    fun renderCinematicDraft(project: CinematicProjectEntity, narrationMode: String, renderPreset: String) {
        viewModelScope.launch {
            _isRendering.value = true
            _statusMessage.value = "Communicating with Python Skia/FFmpeg render engine..."
            try {
                // Ensure bundle files are up to date
                val projDir = File(project.localProjectDir)
                CinematicProjectExporter.exportProjectBundle(projDir, project.title, project.scriptJson, project.visualLook)

                val res = renderClient.renderProject(
                    projectDir = projDir,
                    mode = renderPreset,
                    size = if (renderPreset == "draft") "1280x720" else "1920x1080",
                    narrationMode = narrationMode
                )

                if (res.ok) {
                    val updated = project.copy(
                        renderPreset = renderPreset,
                        status = "DRAFT_RENDERED",
                        outputMp4Path = res.mp4Path,
                        contactSheetPath = res.contactSheetPath,
                        srtPath = res.srtPath,
                        creditsPath = res.creditsPath,
                        updatedAt = System.currentTimeMillis()
                    )
                    dao.updateCinematicProject(updated)
                    selectProject(updated)
                    _statusMessage.value = "Cinematic render completed successfully! MP4: ${File(res.mp4Path).name}"
                } else {
                    _statusMessage.value = "Render failed: ${res.error}\n(Make sure python server is running or check local setup)"
                }
            } catch (e: Exception) {
                _statusMessage.value = "Render execution exception: ${e.localizedMessage}"
            } finally {
                _isRendering.value = false
            }
        }
    }

    fun pushToApprovalQueue(project: CinematicProjectEntity) {
        viewModelScope.launch {
            if (project.outputMp4Path.isBlank()) {
                _statusMessage.value = "Render MP4 before pushing to approval queue."
                return@launch
            }
            dao.insertQueue(
                QueueEntity(
                    channelId = project.channelId,
                    videoType = "Short",
                    title = project.title,
                    script = project.scriptJson,
                    status = "PENDING_APPROVAL",
                    requestedPrivacy = "unlisted",
                    outputFilePath = project.outputMp4Path,
                    renderModeUsed = "CINEMATIC_FILM"
                )
            )
            _statusMessage.value = "Project pushed to YouTube Approval Queue successfully!"
        }
    }
}
