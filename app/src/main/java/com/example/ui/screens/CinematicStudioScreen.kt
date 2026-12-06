package com.example.ui.screens

import android.content.Intent
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.domain.cinematic.*
import com.example.ui.viewmodel.CinematicStudioViewModel
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CinematicStudioScreen(viewModel: CinematicStudioViewModel) {
    val context = LocalContext.current
    val channels by viewModel.channels.collectAsState()
    val projects by viewModel.projects.collectAsState()
    val selectedProject by viewModel.selectedProject.collectAsState()
    val isRendering by viewModel.isRendering.collectAsState()
    val statusMessage by viewModel.statusMessage.collectAsState()
    val routingDecision by viewModel.universalRoutingDecision.collectAsState()

    var showNewDialog by remember { mutableStateOf(false) }
    var newTitleInput by remember { mutableStateOf("Twelve Seconds of Flight") }
    var selectedGenre by remember { mutableStateOf(CinematicGenre.HISTORICAL) }
    var selectedLook by remember { mutableStateOf(CinematicVisualLook.WALL) }
    var selectedNarrationMode by remember { mutableStateOf("en") }
    var selectedRenderPreset by remember { mutableStateOf("draft") }
    var selectedChannelId by remember(channels) { mutableLongStateOf(channels.firstOrNull()?.id ?: 1L) }

    var universalPromptInput by remember { mutableStateOf("Create a historical documentary about the Wright Brothers") }
    var scriptEditText by remember(selectedProject?.id) { mutableStateOf(selectedProject?.scriptJson ?: "") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Cinematic Film Studio (سینیمیٹک فلم اسٹوڈیو)") },
                actions = {
                    IconButton(
                        onClick = { showNewDialog = true },
                        modifier = Modifier.testTag("new_cinematic_project_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "New Cinematic Project")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Status Message Card
            if (!statusMessage.isNullOrBlank()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                        modifier = Modifier.fillMaxWidth().testTag("cinematic_status_card")
                    ) {
                        Text(
                            statusMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            // Universal Production Manager Router Tester
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().testTag("universal_router_card"),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f))
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Universal Video Production Manager", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Intelligently routes requests between Cinematic Film Engine, AI Cartoon, Silent Comedy, and Web Browser.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = universalPromptInput,
                            onValueChange = { universalPromptInput = it },
                            label = { Text("Video Production Prompt / Request") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = { viewModel.routePrompt(universalPromptInput) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Route, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Route Request (انجین منتخب کریں)")
                        }
                        routingDecision?.let { dec ->
                            Text(
                                "Target Engine: ${dec.targetEngine.displayName}\nReason: ${dec.reason}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            // Project Selector
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Cinematic Projects (${projects.size})", style = MaterialTheme.typography.titleMedium)
                            Button(onClick = { showNewDialog = true }) {
                                Text("New Project")
                            }
                        }
                        if (projects.isEmpty()) {
                            Text(
                                "No projects yet. Tap '+' or 'New Project' to start a historical documentary, explainer, or founder story.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(projects) { proj ->
                                    FilterChip(
                                        selected = selectedProject?.id == proj.id,
                                        onClick = { viewModel.selectProject(proj) },
                                        label = { Text(proj.title) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Active Project Workspace
            if (selectedProject != null) {
                val proj = selectedProject!!
                item {
                    Card(modifier = Modifier.fillMaxWidth().testTag("active_project_workspace_card")) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(proj.title, style = MaterialTheme.typography.titleLarge)
                            Text(
                                "Genre: ${proj.genreMode} • Visual Look: ${proj.visualLook} • Status: ${proj.status}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary
                            )

                            // Narration Mode Selector
                            Text("Narration & Audio Mode:", style = MaterialTheme.typography.labelMedium)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(listOf("en" to "English TTS", "ur" to "Urdu TTS", "roman_ur" to "Roman Urdu", "silent" to "Silent (No Voice)")) { (modeKey, modeLabel) ->
                                    FilterChip(
                                        selected = selectedNarrationMode == modeKey,
                                        onClick = { selectedNarrationMode = modeKey },
                                        label = { Text(modeLabel) }
                                    )
                                }
                            }

                            // Render Preset Selector
                            Text("Render Preset:", style = MaterialTheme.typography.labelMedium)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(listOf("draft" to "Draft (720p)", "final" to "Final (1080p HQ)", "low_mem" to "Low-Memory")) { (presetKey, presetLabel) ->
                                    FilterChip(
                                        selected = selectedRenderPreset == presetKey,
                                        onClick = { selectedRenderPreset = presetKey },
                                        label = { Text(presetLabel) }
                                    )
                                }
                            }

                            // Script JSON Editor & Linter
                            Text("Script JSON & Beat Linter:", style = MaterialTheme.typography.labelMedium)
                            OutlinedTextField(
                                value = scriptEditText,
                                onValueChange = {
                                    scriptEditText = it
                                    viewModel.updateScriptJson(proj, it)
                                },
                                minLines = 5,
                                maxLines = 10,
                                modifier = Modifier.fillMaxWidth()
                            )

                            Text(
                                proj.beatsMd,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            // Render & Queue Action Buttons
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { viewModel.renderCinematicDraft(proj, selectedNarrationMode, selectedRenderPreset) },
                                    enabled = !isRendering,
                                    modifier = Modifier.weight(1f).testTag("render_cinematic_button")
                                ) {
                                    Icon(Icons.Default.Movie, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (isRendering) "Rendering Skia..." else "Render Cinematic MP4")
                                }
                                OutlinedButton(
                                    onClick = { viewModel.pushToApprovalQueue(proj) },
                                    enabled = proj.outputMp4Path.isNotBlank() && !isRendering,
                                    modifier = Modifier.weight(1f).testTag("push_approval_queue_button")
                                ) {
                                    Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Push to Queue")
                                }
                            }
                        }
                    }
                }

                // Contact Sheet & Video Preview
                if (proj.contactSheetPath.isNotBlank()) {
                    item {
                        val sheetFile = File(proj.contactSheetPath)
                        if (sheetFile.exists() && sheetFile.length() > 0L) {
                            val bmp = remember(sheetFile.absolutePath, sheetFile.lastModified()) {
                                BitmapFactory.decodeFile(sheetFile.absolutePath)
                            }
                            if (bmp != null) {
                                Card(modifier = Modifier.fillMaxWidth().testTag("cinematic_contact_sheet_card")) {
                                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("Cinematic Contact Sheet Preview (12-Frame Strip)", style = MaterialTheme.typography.titleSmall)
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = "Cinematic Contact Sheet",
                                            modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp),
                                            contentScale = ContentScale.Fit
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (proj.outputMp4Path.isNotBlank()) {
                    item {
                        val mp4File = File(proj.outputMp4Path)
                        if (mp4File.exists()) {
                            Card(
                                modifier = Modifier.fillMaxWidth().testTag("cinematic_mp4_output_card"),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f))
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Rendered MP4 Ready!", style = MaterialTheme.typography.titleMedium)
                                    Text("${mp4File.name} (${mp4File.length() / 1024} KB)", style = MaterialTheme.typography.bodySmall)
                                    OutlinedButton(
                                        onClick = {
                                            try {
                                                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", mp4File)
                                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                                    setDataAndType(uri, "video/mp4")
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                                context.startActivity(Intent.createChooser(intent, "Play Cinematic MP4"))
                                            } catch (_: Exception) {}
                                        }
                                    ) {
                                        Icon(Icons.Default.PlayCircle, contentDescription = null)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Play Rendered MP4")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewDialog) {
        AlertDialog(
            onDismissRequest = { showNewDialog = false },
            title = { Text("New Cinematic Film Project") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newTitleInput,
                        onValueChange = { newTitleInput = it },
                        label = { Text("Project Title") },
                        singleLine = true
                    )
                    Text("Genre Mode:", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(CinematicGenre.entries) { g ->
                            FilterChip(
                                selected = selectedGenre == g,
                                onClick = { selectedGenre = g },
                                label = { Text(g.displayName) }
                            )
                        }
                    }
                    Text("Visual Look Style:", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(CinematicVisualLook.entries) { l ->
                            FilterChip(
                                selected = selectedLook == l,
                                onClick = { selectedLook = l },
                                label = { Text(l.displayName) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showNewDialog = false
                        viewModel.createNewProject(selectedChannelId, newTitleInput, selectedGenre.id, selectedLook.id)
                    }
                ) {
                    Text("Create Project")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
