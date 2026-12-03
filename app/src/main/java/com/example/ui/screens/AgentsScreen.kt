package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.data.local.StoryBankEntity
import com.example.ui.viewmodel.AgentsViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentsScreen(viewModel: AgentsViewModel) {
    var topicInput by remember { mutableStateOf("صادق کسان اور جادوگر") }
    var scriptInput by remember { mutableStateOf("ایک دفعہ کا ذکر ہے ایک کسان تھا جو بہت ایماندار تھا۔") }
    var hookInput by remember { mutableStateOf("کیا آپ جانتے ہیں کہ ایمانداری کا انعام کیا ہوتا ہے؟") }
    
    val auditResult by viewModel.auditResult.collectAsState()

    val agents = listOf(
        "1. CEO Brain (Orchestrator)",
        "2. NicheScout",
        "3. TrendHunter",
        "4. StoryWriter (StoryBank integrated)",
        "5. ScriptAgent (Urdu Hook & Pacing)",
        "6. CharacterSceneAgent (2D Cartoon consistency)",
        "7. VoiceAgent (Urdu TTS)",
        "8. EditorAgent (Media3 Subtitles & Audio)",
        "9. SEOAgent (Urdu/Roman SEO)",
        "10. ThumbnailAgent",
        "11. SchedulerAgent",
        "12. CommunityAgent (Auto-reply in Urdu)",
        "13. AnalystAgent",
        "14. ComplianceAgent (Anti-template & safety)",
        "15. UpgradeAgent",
        "16. MonetizationAgent (YPP tracker)"
    )

    Scaffold(
        topBar = { TopAppBar(title = { Text("16 Urdu Sub-Agents & Variety Engine (ایجنٹس)") }) }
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
                        Text("Variety & Compliance Sandbox", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = topicInput,
                            onValueChange = { topicInput = it },
                            label = { Text("Story Topic") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = hookInput,
                            onValueChange = { hookInput = it },
                            label = { Text("First 2s Hook (Urdu)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = {
                                viewModel.testVarietyAndCompliance(1L, topicInput, scriptInput, hookInput, emptyList())
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Run Variety & Compliance Audit")
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Audit Result:", style = MaterialTheme.typography.titleSmall)
                        Text(auditResult, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            item {
                Text("Sub-Agents List", style = MaterialTheme.typography.titleMedium)
            }

            items(agents) { agentName ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(agentName, style = MaterialTheme.typography.bodyLarge)
                        Badge { Text("Active") }
                    }
                }
            }
        }
    }
}
