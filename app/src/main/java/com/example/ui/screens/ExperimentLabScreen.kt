package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.ui.viewmodel.Phase7AViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExperimentLabScreen(viewModel: Phase7AViewModel) {
    val experiments by viewModel.experiments.collectAsState()
    val postMortems by viewModel.postMortems.collectAsState()
    val statusMessage by viewModel.statusMessage.collectAsState()
    val enabled = viewModel.isExperimentLabEnabled()

    var evergreenPct by remember { mutableIntStateOf(viewModel.getEvergreenTarget()) }
    var showNewExpDialog by remember { mutableStateOf(false) }
    var expType by remember { mutableStateOf("Hook") }
    var hypothesis by remember { mutableStateOf("سوالیہ ہک 2-سیکنڈ میں بہتر ریٹینشن دے گا") }
    var varA by remember { mutableStateOf("کیا آپ جانتے ہیں؟") }
    var varB by remember { mutableStateOf("اس صندوق میں کیا تھا؟") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Experiment Lab (تجربات لیب)") },
                actions = {
                    if (enabled) {
                        IconButton(onClick = { showNewExpDialog = true }) {
                            Icon(Icons.Default.Add, contentDescription = "New Experiment")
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
                Text("Experiment Lab اس وقت Settings میں Feature Flag سے بند ہے۔", style = MaterialTheme.typography.titleMedium)
            }
            return@Scaffold
        }

        val (_, mixAdvice) = viewModel.recommendMix(postMortems)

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

            // Content Mix Policy Card (70% Evergreen / 30% Trend)
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Content Mix Policy ($evergreenPct% Evergreen / ${100 - evergreenPct}% Trend)", style = MaterialTheme.typography.titleSmall)
                        Slider(
                            value = evergreenPct.toFloat(),
                            onValueChange = {
                                evergreenPct = it.toInt()
                                viewModel.setEvergreenTarget(evergreenPct)
                            },
                            valueRange = 0f..100f
                        )
                        Text(mixAdvice, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            // Win Replication / 7-day Post-Mortem Quick Runner
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Win Replication (7-Day Post-Mortem)", style = MaterialTheme.typography.titleSmall)
                        Text("کامیاب ویڈیو خودکار سیریز کی اگلی قسط اور شارٹ کٹ ڈاؤن بناتی ہے؛ ناکام ویڈیو کی وجہ BrainMemory میں درج ہوتی ہے۔", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    viewModel.runPostMortem(1L, "چالاک لومڑی کی کہانی", "Evergreen", 5400L, 64.0)
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Simulate Winner")
                            }
                            OutlinedButton(
                                onClick = {
                                    viewModel.runPostMortem(1L, "پرانا شہر کا راز", "Trend", 220L, 32.0)
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Simulate Loser")
                            }
                        }
                    }
                }
            }

            // Multi-Armed Bandit Experiments
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Bandit Experiments (${experiments.size})", style = MaterialTheme.typography.titleMedium)
                    FilledTonalButton(onClick = { showNewExpDialog = true }) {
                        Icon(Icons.Default.Science, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("نیا تجربہ")
                    }
                }
            }

            items(experiments) { exp ->
                val banditPick = viewModel.getBanditPick(exp)
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("${exp.experimentType} • ${exp.contentPillar}", style = MaterialTheme.typography.titleSmall)
                            Badge { Text(exp.status) }
                        }
                        Text("مفروضہ: ${exp.hypothesis}", style = MaterialTheme.typography.bodySmall)
                        Text("A: ${exp.variantA} (${exp.impressionsA} imp | ${exp.metricValueA}%)", style = MaterialTheme.typography.bodySmall)
                        Text("B: ${exp.variantB} (${exp.impressionsB} imp | ${exp.metricValueB}%)", style = MaterialTheme.typography.bodySmall)
                        Text("Bandit اگلا انتخاب: Variant $banditPick", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        if (exp.winnerNote.isNotBlank()) {
                            Text(exp.winnerNote, style = MaterialTheme.typography.bodySmall)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                viewModel.recordImpressionsAndEvaluate(exp, 200, 62.0, 200, 54.0)
                            }) {
                                Text("+200 Imp (Guardrail Test)")
                            }
                            Button(onClick = {
                                viewModel.recordImpressionsAndEvaluate(exp, 350, 68.0, 350, 52.0)
                            }) {
                                Text("+350 Imp (Declare)")
                            }
                        }
                    }
                }
            }

            if (postMortems.isNotEmpty()) {
                item {
                    Text("پوسٹ مارٹم ریکارڈز (${postMortems.size})", style = MaterialTheme.typography.titleMedium)
                }
                items(postMortems) { pm ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text("${pm.videoTitle} (${pm.outcome})", style = MaterialTheme.typography.titleSmall)
                            Text("Views: ${pm.views7Day} | Retention: ${pm.retentionPct}%", style = MaterialTheme.typography.bodySmall)
                            Text(pm.probableCauseOrAction, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        if (showNewExpDialog) {
            AlertDialog(
                onDismissRequest = { showNewExpDialog = false },
                title = { Text("نیا Bandit تجربہ") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = expType, onValueChange = { expType = it }, label = { Text("Type (Hook/Title/Thumbnail/PublishSlot)") })
                        OutlinedTextField(value = hypothesis, onValueChange = { hypothesis = it }, label = { Text("Hypothesis (مفروضہ)") })
                        OutlinedTextField(value = varA, onValueChange = { varA = it }, label = { Text("Variant A") })
                        OutlinedTextField(value = varB, onValueChange = { varB = it }, label = { Text("Variant B") })
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        viewModel.createExperiment(1L, expType, hypothesis, varA, varB, "Evergreen")
                        showNewExpDialog = false
                    }) {
                        Text("شروع کریں")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showNewExpDialog = false }) {
                        Text("منسوخ")
                    }
                }
            )
        }
    }
}
