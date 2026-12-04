package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Message
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.ui.viewmodel.SchedulerViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SchedulerScreen(
    viewModel: SchedulerViewModel,
    onOpenComments: () -> Unit = {}
) {
    var titleInput by remember { mutableStateOf("بہت پیاری کہانی | Urdu Moral Story") }
    var commentInput by remember { mutableStateOf("بہت زبردست کہانی تھی! اگلی ویڈیو کب آئے گی؟") }

    val uploadStatus by viewModel.uploadStatus.collectAsState()
    val commentResult by viewModel.commentResult.collectAsState()

    Scaffold(
        topBar = { TopAppBar(title = { Text("Scheduler, Upload & Community (شیڈول)") }) }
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
                        Text("Autonomous YouTube Upload Manager", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = titleInput,
                            onValueChange = { titleInput = it },
                            label = { Text("Video Title") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = { viewModel.publishNow(titleInput, "ایک پیاری چڑیا اور خرگوش کی اخلاقی کہانی", true) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.CloudUpload, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Pipeline سے Short بنا کر چلائیں")
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Status: $uploadStatus", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Community Agent & YouTube Comments", style = MaterialTheme.typography.titleMedium)
                        FilledTonalButton(
                            onClick = onOpenComments,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Forum, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("حقیقی YouTube تبصرے اسکرین کھولیں")
                        }
                        OutlinedTextField(
                            value = commentInput,
                            onValueChange = { commentInput = it },
                            label = { Text("لوکل اسپام فلٹر ٹیسٹ") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedButton(
                            onClick = { viewModel.testCommentReply("احمد خان", commentInput) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Message, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("لوکل اسپام اور اردو ڈرافٹ چیک")
                        }
                        Text("Result: $commentResult", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
