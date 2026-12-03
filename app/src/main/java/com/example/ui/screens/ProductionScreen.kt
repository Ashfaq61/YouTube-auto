package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.ui.viewmodel.ProductionViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProductionScreen(viewModel: ProductionViewModel) {
    var scriptInput by remember { mutableStateOf("ایک دفعہ کا ذکر ہے کہ ایک جنگل میں ایک شیر رہتا تھا۔ وہ بہت رحم دل تھا۔ اس نے ہر جانور کی مدد کی۔") }
    val scenes by viewModel.scenes.collectAsState()
    val isProducing by viewModel.isProducing.collectAsState()

    Scaffold(
        topBar = { TopAppBar(title = { Text("Production & Scene Repair (پروڈکشن)") }) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Script to 2D Cartoon Pipeline", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = scriptInput,
                            onValueChange = { scriptInput = it },
                            label = { Text("Urdu Script") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = { viewModel.generateScenes(scriptInput) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Breakdown Script & Render Scenes")
                        }
                    }
                }
            }

            if (isProducing) {
                item {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }

            item {
                Text("Scene Breakdown (${scenes.size} Scenes)", style = MaterialTheme.typography.titleMedium)
            }

            items(scenes) { scene ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Scene ${scene.sceneNumber} (${scene.durationSeconds}s)", style = MaterialTheme.typography.titleSmall)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("Narration: ${scene.narrationUrdu}", style = MaterialTheme.typography.bodyMedium)
                        Text("Visual: ${scene.visualPrompt}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = {
                                viewModel.repairScene(scene.sceneNumber, "Repaired: " + scene.visualPrompt)
                            }
                        ) {
                            Icon(Icons.Default.Build, contentDescription = null)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Repair Scene (ڈائریکٹ ایڈٹ)")
                        }
                    }
                }
            }
        }
    }
}
