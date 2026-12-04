package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.AppDatabase
import com.example.data.secure.SecurePrefs
import com.example.domain.diagnostics.PreflightEngine

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogsScreen() {
    val context = LocalContext.current
    val dao = remember { AppDatabase.getDatabase(context).appDao() }
    val securePrefs = remember { SecurePrefs(context) }
    val logs by dao.getRecentLogs().collectAsState(initial = emptyList())
    var selectedLevel by remember { mutableStateOf("ALL") }

    val filteredLogs = remember(logs, selectedLevel) {
        if (selectedLevel == "ALL") logs else logs.filter { it.level.equals(selectedLevel, ignoreCase = true) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("System Logs (لاگز)") },
                actions = {
                    IconButton(
                        onClick = {
                            val text = filteredLogs.joinToString("\n") { row ->
                                "[${PreflightEngine.formatTime(row.timestamp)}] [${row.level}] [ch=${row.channelId}] ${securePrefs.redactSecrets(row.message)}"
                            }.ifBlank { "No logs recorded." }
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("Toon Pilot Logs", text))
                            Toast.makeText(context, "لاگز کاپی ہو گئے (keys redacted)", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.testTag("copy_logs_button")
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy Logs")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("ALL", "INFO", "WARN", "ERROR").forEach { level ->
                    FilterChip(
                        selected = selectedLevel == level,
                        onClick = { selectedLevel = level },
                        label = { Text(level) }
                    )
                }
            }

            if (filteredLogs.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Inbox, contentDescription = null, modifier = Modifier.size(40.dp))
                        Text(
                            "ابھی کوئی لاگ موجود نہیں۔",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            "جب پائپ لائن، API کالز یا ٹیسٹ چلیں گے تو اصل لاگز (keys redacted) یہاں نظر آئیں گے۔",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filteredLogs, key = { it.id }) { log ->
                        val isError = log.level.equals("ERROR", ignoreCase = true)
                        val isWarn = log.level.equals("WARN", ignoreCase = true)
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = when {
                                    isError -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f)
                                    isWarn -> MaterialTheme.colorScheme.secondaryContainer
                                    else -> MaterialTheme.colorScheme.surfaceVariant
                                }
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        "[${log.level}] • Channel ${log.channelId}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        PreflightEngine.formatTime(log.timestamp),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                                Text(
                                    securePrefs.redactSecrets(log.message),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
