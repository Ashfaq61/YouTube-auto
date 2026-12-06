package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.AgentSkillEntity
import com.example.ui.viewmodel.Phase7AViewModel
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SkillsScreen(viewModel: Phase7AViewModel) {
    val skills by viewModel.skills.collectAsStateWithLifecycle()
    val proposals by viewModel.proposals.collectAsStateWithLifecycle()
    val instincts by viewModel.instincts.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val enabled = viewModel.isSkillEngineEnabled()

    var editingSkill by remember { mutableStateOf<AgentSkillEntity?>(null) }
    var editedMd by remember { mutableStateOf("") }

    var showImportDialog by remember { mutableStateOf(false) }
    var importUrl by remember { mutableStateOf("https://raw.githubusercontent.com/") }
    var importAgent by remember { mutableStateOf("ScriptAgent") }
    var importSlug by remember { mutableStateOf("custom-urdu-skill") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Skill Engine (اسکل انجن)") },
                actions = {
                    if (enabled) {
                        IconButton(onClick = { showImportDialog = true }) {
                            Icon(Icons.Default.CloudDownload, contentDescription = "Import Skill from URL")
                        }
                    }
                }
            )
        }
    ) { padding ->
        if (!enabled) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("Skill Engine اس وقت Settings میں Feature Flag سے بند ہے۔", style = MaterialTheme.typography.titleMedium)
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            statusMessage?.let { msg ->
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                        Text(msg, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            // Pending Skill Proposals (URL import or Agent A/B proposals)
            val pendingProposals = proposals.filter { it.status == "PendingReview" }
            if (pendingProposals.isNotEmpty()) {
                item {
                    Text("منظوری کے منتظر سکلز (Pending Approval)", style = MaterialTheme.typography.titleMedium)
                }
                items(pendingProposals) { proposal ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("${proposal.skillSlug} • ${proposal.agentName}", style = MaterialTheme.typography.titleSmall)
                            Text("ذریعہ: ${proposal.proposedBy} | ${proposal.abSummary}", style = MaterialTheme.typography.bodySmall)
                            Text(
                                proposal.proposedContentMd.take(400),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { viewModel.approveProposal(proposal) }) {
                                    Text("منظور کریں (Approve)")
                                }
                                OutlinedButton(onClick = { viewModel.rejectProposal(proposal) }) {
                                    Text("مسترد کریں")
                                }
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Security, contentDescription = "Policy Guard")
                                Text("Instinct Memory (صرف ماپے گئے نتائج)", style = MaterialTheme.typography.titleSmall)
                            }
                            OutlinedButton(
                                onClick = { viewModel.rebuildInstinctsFromMeasuredStats() },
                                modifier = Modifier.testTag("refresh_instincts_button")
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("اپڈیٹ")
                            }
                        }
                        Text(
                            "میموری اور ویب ٹیکسٹ صرف ان ٹرسٹڈ تجاویز ہیں — یہ پالیسی، پوسٹنگ یا ${'$'}0 خرچ کی حد خودکار نہیں بدل سکتے۔",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (instincts.isEmpty()) {
                            Text(
                                "No data — ابھی کوئی ماپا گیا ویڈیو ڈیٹا (views / watch time) موجود نہیں۔",
                                style = MaterialTheme.typography.bodySmall
                            )
                        } else {
                            instincts.forEach { inst ->
                                Surface(
                                    tonalElevation = 1.dp,
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            "[${inst.domain}] ${inst.pattern}",
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                        Text(
                                            "Confidence: ${String.format(Locale.US, "%.0f%%", inst.confidence * 100.0)} • ${inst.evidenceSummary}",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("ایجنٹس کی اسکلز (${skills.size})", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(onClick = { showImportDialog = true }) {
                        Text("URL سے امپورٹ")
                    }
                }
            }

            items(skills) { skill ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(skill.title, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${skill.agentName} • v${skill.version} • Channel ${if (skill.channelId == 0L) "All" else skill.channelId}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Switch(
                                checked = skill.enabled,
                                onCheckedChange = { viewModel.toggleSkillEnabled(skill, it) }
                            )
                        }
                        Text(skill.contentMd.take(180) + if (skill.contentMd.length > 180) "..." else "", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                editingSkill = skill
                                editedMd = skill.contentMd
                            }) {
                                Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("ترمیم (Edit)")
                            }
                            if (skill.previousVersionContent.isNotBlank()) {
                                OutlinedButton(onClick = { viewModel.rollbackSkill(skill) }) {
                                    Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("پچھلا ورژن (Rollback)")
                                }
                            }
                        }
                    }
                }
            }
        }

        // Edit Skill Dialog
        val activeEdit = editingSkill
        if (activeEdit != null) {
            AlertDialog(
                onDismissRequest = { editingSkill = null },
                title = { Text("Edit ${activeEdit.skillSlug} (v${activeEdit.version})") },
                text = {
                    OutlinedTextField(
                        value = editedMd,
                        onValueChange = { editedMd = it },
                        label = { Text("SKILL.md Content") },
                        minLines = 6,
                        maxLines = 12,
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        viewModel.editSkill(activeEdit, editedMd)
                        editingSkill = null
                    }) {
                        Text("نیا ورژن محفوظ کریں")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { editingSkill = null }) {
                        Text("منسوخ")
                    }
                }
            )
        }

        // Import Skill URL Dialog (Text-only review; never executes code)
        if (showImportDialog) {
            AlertDialog(
                onDismissRequest = { showImportDialog = false },
                title = { Text("Import Skill (Review Only)") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("محفوظ موڈ: امپورٹ شدہ ٹیکسٹ صرف ہدایات (SKILL.md) کے طور پر پڑھا جائے گا، کوئی کوڈ نہیں چلے گا۔", style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(
                            value = importUrl,
                            onValueChange = { importUrl = it.trim() },
                            label = { Text("HTTPS URL") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = importAgent,
                            onValueChange = { importAgent = it.trim() },
                            label = { Text("Target Agent") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = importSlug,
                            onValueChange = { importSlug = it.trim() },
                            label = { Text("Skill Slug") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        viewModel.importSkillFromUrl(importUrl, 0L, importAgent, importSlug)
                        showImportDialog = false
                    }) {
                        Text("لوڈ کریں")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showImportDialog = false }) {
                        Text("منسوخ")
                    }
                }
            )
        }
    }
}
