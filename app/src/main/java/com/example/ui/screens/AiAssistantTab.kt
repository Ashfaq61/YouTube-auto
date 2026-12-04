package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.insights.YouTubeInsightsParser
import com.example.ui.viewmodel.InsightsTools9BViewModel

@Composable
fun AiAssistantTab(
    viewModel: InsightsTools9BViewModel,
    onConfirmAnalyzeChannel: (String) -> Unit,
    onConfirmGenerateTitles: (String) -> Unit,
    onConfirmCreateReport: () -> Unit
) {
    val messages by viewModel.assistantMessages.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    var input by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "AI Assistant (Room-Grounded)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "اردو، English اور Roman Urdu میں اصل Room ڈیٹا سے حوالوں (citations) کے ساتھ جوابات۔",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (messages.isNotEmpty()) {
                IconButton(onClick = { viewModel.clearAssistantChat() }) {
                    Icon(Icons.Default.DeleteSweep, contentDescription = "Clear Chat")
                }
            }
        }

        // Quick Prompts
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                "میرے چینل کا موجودہ خلاصہ بتائیں",
                "Which data is missing in my analytics?",
                "Meri agli video ke liye titles suggest karo",
                "Weekly report banao"
            ).forEach { quick ->
                SuggestionChip(
                    onClick = { input = quick },
                    label = { Text(quick, maxLines = 1) }
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (messages.isEmpty()) {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "اپنا سوال پوچھیں — اسسٹنٹ آپ کے Channels، Video Stats، Analytics Snapshots، Competitor Reports اور Pipeline Jobs دیکھ کر حوالوں کے ساتھ جواب دے گا، اور کوئی کارروائی آپ کی تصدیق کے بغیر نہیں کرے گا۔",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            } else {
                items(messages) { msg ->
                    val isUser = msg.role == "user"
                    val citations = YouTubeInsightsParser.deserializeStrings(msg.citationsJson)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                    ) {
                        Card(
                            modifier = Modifier.widthIn(max = 330.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isUser) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                }
                            )
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    msg.content,
                                    style = MaterialTheme.typography.bodySmall
                                )

                                if (!isUser && msg.providerUsed.isNotBlank()) {
                                    Text(
                                        "Provider: ${msg.providerUsed}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }

                                if (!isUser && citations.isNotEmpty()) {
                                    Text(
                                        "Citations: ${citations.joinToString(" • ")}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                if (!isUser && msg.suggestedActionType.isNotBlank()) {
                                    val actionLabel = when (msg.suggestedActionType) {
                                        "ANALYZE_CHANNEL" -> "Confirm: Analyze this channel"
                                        "GENERATE_TITLES" -> "Confirm: Generate titles in SEO Engine"
                                        "CREATE_REPORT" -> "Confirm: Create Weekly Report"
                                        else -> ""
                                    }
                                    if (actionLabel.isNotBlank()) {
                                        Button(
                                            onClick = {
                                                when (msg.suggestedActionType) {
                                                    "ANALYZE_CHANNEL" -> onConfirmAnalyzeChannel(msg.suggestedActionPayload)
                                                    "GENERATE_TITLES" -> onConfirmGenerateTitles(msg.suggestedActionPayload)
                                                    "CREATE_REPORT" -> onConfirmCreateReport()
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(actionLabel)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                label = { Text("Urdu / English / Roman Urdu") },
                singleLine = false,
                maxLines = 3,
                modifier = Modifier
                    .weight(1f)
                    .testTag("assistant_chat_input")
            )
            FilledIconButton(
                onClick = {
                    val q = input
                    input = ""
                    viewModel.sendAssistantMessage(q)
                },
                enabled = !isBusy && input.isNotBlank(),
                modifier = Modifier
                    .size(48.dp)
                    .testTag("assistant_send_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
            }
        }
    }
}
