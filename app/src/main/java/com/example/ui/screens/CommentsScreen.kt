package com.example.ui.screens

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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.viewmodel.CommentsViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentsScreen(viewModel: CommentsViewModel) {
    val channels by viewModel.channels.collectAsState()
    val selectedChannelId by viewModel.selectedChannelId.collectAsState()
    val comments by viewModel.comments.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val statusBanner by viewModel.statusBanner.collectAsState()
    val quotaUsed by viewModel.quotaUsed.collectAsState()
    val repliesToday by viewModel.repliesToday.collectAsState()

    val activeChannel = channels.firstOrNull { it.id == selectedChannelId } ?: channels.firstOrNull()
    LaunchedEffect(activeChannel?.id) {
        if (activeChannel != null) {
            viewModel.refreshQuotaAndCap(activeChannel.id)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Comments & Moderation (تبصرے)") },
                actions = {
                    IconButton(
                        onClick = { viewModel.fetchComments(activeChannel) },
                        enabled = !isLoading && activeChannel != null,
                        modifier = Modifier.testTag("fetch_comments_button")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Fetch Comments")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (channels.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(channels) { ch ->
                        FilterChip(
                            selected = activeChannel?.id == ch.id,
                            onClick = { viewModel.selectChannel(ch.id) },
                            label = { Text(ch.name) }
                        )
                    }
                }
            }

            // Quota & Daily Reply Cap Card
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("API Quota: $quotaUsed / 10,000", style = MaterialTheme.typography.labelLarge)
                        Text(
                            "آج کے ریپلائی: $repliesToday / ${viewModel.dailyCap}",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                    Text(
                        "کمنٹ پڑھنا = 1 یونٹ • ریپلائی پوسٹ کرنا = 50 یونٹس (روزانہ زیادہ سے زیادہ ${viewModel.dailyCap} محفوظ جواب)۔",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { viewModel.fetchComments(activeChannel) },
                    enabled = !isLoading && activeChannel != null,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Forum, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("تبصرے لوڈ کریں")
                }
                FilledTonalButton(
                    onClick = { viewModel.autoReplyNonSpamBatch(activeChannel) },
                    enabled = !isLoading && activeChannel != null && comments.isNotEmpty(),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Auto-Reply (3)")
                }
            }

            if (!statusBanner.isNullOrBlank()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        statusBanner.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            if (activeChannel == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("پہلے Channels اسکرین میں چینل شامل کریں۔", style = MaterialTheme.typography.bodyMedium)
                }
            } else if (comments.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Comment, contentDescription = null, modifier = Modifier.size(40.dp))
                        Text("ابھی کوئی کمنٹ لوڈ نہیں ہوا۔", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "'تبصرے لوڈ کریں' دبائیں (UC... چینل آئی ڈی + YouTube Key یا OAuth ٹوکن درکار ہے)۔",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(comments, key = { it.commentId }) { item ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(item.author, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                    Badge(
                                        containerColor = if (item.isSpam) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.primaryContainer
                                        }
                                    ) {
                                        Text(if (item.isSpam) "SPAM" else "👍 ${item.likeCount}")
                                    }
                                }
                                Text(item.text, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "Video: ${item.videoId} • Replies: ${item.replyCount}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                if (!item.isSpam) {
                                    OutlinedTextField(
                                        value = item.draftReply,
                                        onValueChange = { viewModel.updateDraft(item.commentId, it) },
                                        label = { Text("اردو جواب (Draft)") },
                                        modifier = Modifier.fillMaxWidth(),
                                        minLines = 2
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = { viewModel.generateAiDraft(item) },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("AI Draft")
                                        }
                                        Button(
                                            onClick = { viewModel.postReply(activeChannel, item) },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("Post (50u)")
                                        }
                                    }
                                }

                                if (item.postedStatus.isNotBlank()) {
                                    Text(
                                        item.postedStatus,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (item.postedStatus.startsWith("Reply Posted")) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.error
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
