package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.ChannelEntity
import com.example.data.local.PipelineStepEntity
import com.example.data.secure.ApiProvider
import com.example.domain.diagnostics.PreflightEngine
import com.example.ui.viewmodel.DashboardViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onOpenSettings: () -> Unit = {},
    onOpenPreflight: () -> Unit = {},
    onOpenPipeline: (filter: String) -> Unit = {},
    onOpenTruthTable: () -> Unit = {}
) {
    val channels by viewModel.channels.collectAsState()
    val allJobs by viewModel.allQueueJobs.collectAsState()
    val allSteps by viewModel.allPipelineSteps.collectAsState()
    val audits by viewModel.complianceAudits.collectAsState()
    val quotaUsed by viewModel.quotaUsed.collectAsState()
    val quotaUpdatedAt by viewModel.quotaUpdatedAt.collectAsState()
    val selectedChannelId by viewModel.selectedChannelId.collectAsState()

    val securePrefs = viewModel.securePrefs
    val activeChannel: ChannelEntity? = channels.firstOrNull { it.id == selectedChannelId } ?: channels.firstOrNull()

    LaunchedEffect(Unit) {
        viewModel.refreshDashboard()
    }

    val queueCounts = remember(allJobs) { viewModel.computeTodayQueueCounts(allJobs) }
    val brokenProviders = remember(quotaUsed, channels) { securePrefs.getBrokenProvidersWarning() }
    val allUsableAiKeys = remember(quotaUsed, channels) {
        ApiProvider.entries.filter { it.isAiProvider }
            .flatMap { securePrefs.getKeysForProvider(it.id) }
            .count { it.isUsable() }
    }
    val usableYtKeys = remember(quotaUsed, channels) {
        securePrefs.getKeysForProvider(ApiProvider.YOUTUBE.id).count { it.isUsable() }
    }
    val hasGoogleToken = remember(activeChannel, quotaUsed) {
        activeChannel != null && securePrefs.hasValidChannelOAuthToken(
            activeChannel.id,
            activeChannel.accessToken,
            activeChannel.tokenExpiry
        )
    }

    val lastLiveJob = remember(allJobs) {
        allJobs.firstOrNull { PreflightEngine.normalizeStatus(it.status) == "LIVE" }
    }
    val lastFailedJob = remember(allJobs) {
        allJobs.firstOrNull { PreflightEngine.isFailedStatus(it.status) }
    }
    val latestFailedStep = remember(allSteps) {
        allSteps.firstOrNull { it.status == PipelineStepEntity.STATUS_FAILED }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header Banner
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Toon Pilot - CEO Brain", style = MaterialTheme.typography.titleLarge)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("Autonomous Urdu 2D-Cartoon Channel Manager", style = MaterialTheme.typography.bodyMedium)
                    }
                    IconButton(
                        onClick = { viewModel.refreshDashboard() },
                        modifier = Modifier.testTag("refresh_dashboard_button")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh Dashboard")
                    }
                }
            }
        }

        // Key Health Warning
        if (brokenProviders.isNotEmpty() || (allUsableAiKeys == 0 && usableYtKeys == 0)) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "⚠️ Key Health Warning",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = if (brokenProviders.isNotEmpty()) {
                                    "کوئی فعال key کام نہیں کر رہی: ${brokenProviders.joinToString(", ")}"
                                } else {
                                    "کوئی فعال API key موجود نہیں؛ Settings میں کلید شامل کریں۔"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        TextButton(onClick = onOpenSettings) {
                            Text("Settings")
                        }
                    }
                }
            }
        }

        // Last Post + Why Not Posted Line & Quick Diagnostics Actions
        item {
            val reviewStatus = if (securePrefs.globalKillSwitch) {
                "Kill Switch ON"
            } else {
                "Review: ${securePrefs.reviewMode}"
            }
            val tokenStatus = if (hasGoogleToken) "Token OK" else "Token Missing"
            val keyStatus = "AI:$allUsableAiKeys | YT:$usableYtKeys"

            val lastPostSummary = if (lastLiveJob != null) {
                val ts = lastLiveJob.updatedAt.takeIf { it > 0L } ?: lastLiveJob.scheduledTime
                "آخری پوسٹ: ${PreflightEngine.formatTime(ts)} (${lastLiveJob.title})"
            } else {
                "آخری پوسٹ: ابھی تک کوئی ویڈیو پوسٹ نہیں ہوئی"
            }

            val whyNotPosted = when {
                latestFailedStep != null -> {
                    val safeErr = viewModel.redact(latestFailedStep.errorMessage.ifBlank { "وجہ درج نہیں" })
                    "آخری ناکام مرحلہ [${latestFailedStep.step}]: $safeErr"
                }
                lastFailedJob != null -> {
                    val safeErr = viewModel.redact(lastFailedJob.errorMessage.ifBlank { "وجہ درج نہیں" })
                    "آخری ناکامی: $safeErr"
                }
                activeChannel == null -> "کوئی چینل شامل نہیں ہے"
                !hasGoogleToken -> "Google OAuth اپلوڈ ٹوکن موجود نہیں"
                securePrefs.globalKillSwitch -> "Global Kill Switch آن ہے"
                securePrefs.reviewMode != com.example.data.secure.SecurePrefs.REVIEW_FULL_AUTO ->
                    "Review Mode (${securePrefs.reviewMode}) فعال ہے"
                allUsableAiKeys == 0 -> "کوئی فعال AI کلید دستیاب نہیں"
                else -> "تمام بنیادی سیٹنگز فعال ہیں"
            }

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
                        Text(lastPostSummary, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Icon(
                            if (lastFailedJob != null || !hasGoogleToken) Icons.Default.WarningAmber else Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = if (lastFailedJob != null || !hasGoogleToken) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        )
                    }
                    Text(
                        "وجہ / اسٹیٹس: $whyNotPosted • [$tokenStatus | $keyStatus | $reviewStatus]",
                        style = MaterialTheme.typography.bodySmall
                    )
                    val latestPostActivityTs = maxOf(
                        lastLiveJob?.let { it.updatedAt.takeIf { u -> u > 0L } ?: it.scheduledTime } ?: 0L,
                        lastFailedJob?.let { it.updatedAt.takeIf { u -> u > 0L } ?: it.scheduledTime } ?: 0L
                    )
                    Text(
                        "آخری اپڈیٹ: ${PreflightEngine.formatTime(latestPostActivityTs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onOpenPreflight,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("open_preflight_button")
                        ) {
                            Icon(Icons.Default.FactCheck, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Pre-flight چیک")
                        }
                        OutlinedButton(
                            onClick = { onOpenPipeline("ALL") },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("open_pipeline_button")
                        ) {
                            Icon(Icons.Default.Timeline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Pipeline")
                        }
                    }
                    TextButton(
                        onClick = onOpenTruthTable,
                        modifier = Modifier
                            .align(Alignment.End)
                            .testTag("dashboard_truth_table_button")
                    ) {
                        Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Feature Truth Table (حقیقت چارٹ)")
                    }
                }
            }
        }

        // Active Channel Card
        item {
            Text(
                "Active Channel: ${activeChannel?.name ?: "کوئی چینل موجود نہیں"}",
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(modifier = Modifier.height(8.dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (activeChannel != null) {
                        Text("Niche: ${activeChannel.niche}", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Posting Plan: ${activeChannel.postingPlanShorts} Shorts/day, ${activeChannel.postingPlanLong} Long/week",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text("Status: ${activeChannel.status}", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "آخری اپڈیٹ: ${PreflightEngine.formatTime(activeChannel.createdAt)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            "ابھی کوئی چینل شامل نہیں کیا گیا۔ Channels ٹیب میں جا کر پہلا چینل شامل کریں۔",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            "آخری اپڈیٹ: ابھی کوئی ڈیٹا نہیں",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Today's Queue (Real Room Counts -> Tap opens filtered Pipeline screen) & API Quota (Real QuotaManager)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Card(
                    modifier = Modifier
                        .weight(1.0f)
                        .clickable {
                            onOpenPipeline(if (queueCounts.totalToday > 0) "TODAY" else "ALL")
                        }
                        .testTag("today_queue_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.Videocam, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Today's Queue", style = MaterialTheme.typography.titleSmall)
                        }
                        if (queueCounts.totalToday == 0) {
                            Text(
                                "آج کوئی جاب کیو میں نہیں ہے",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (allJobs.isNotEmpty()) {
                                Text("کل محفوظ جابز: ${allJobs.size}", style = MaterialTheme.typography.labelSmall)
                            }
                        } else {
                            Text("PLANNED: ${queueCounts.planned}", style = MaterialTheme.typography.bodySmall)
                            Text("RENDERING: ${queueCounts.rendering}", style = MaterialTheme.typography.bodySmall)
                            Text("UPLOADING: ${queueCounts.uploading}", style = MaterialTheme.typography.bodySmall)
                            Text("LIVE: ${queueCounts.live}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            Text(
                                "FAILED: ${queueCounts.failed}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (queueCounts.failed > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            "Pipeline کھولنے کے لیے ٹیپ کریں (${allJobs.size})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            "آخری اپڈیٹ: ${PreflightEngine.formatTime(queueCounts.lastUpdatedAt)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Card(
                    modifier = Modifier
                        .weight(1.0f)
                        .testTag("api_quota_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("API Quota", style = MaterialTheme.typography.titleSmall)
                        }
                        Text(
                            "$quotaUsed / 10,000",
                            style = MaterialTheme.typography.titleMedium
                        )
                        LinearProgressIndicator(
                            progress = { (quotaUsed / 10000f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            if (quotaUsed == 0) {
                                "آج ابھی کوئی یونٹ خرچ نہیں ہوا"
                            } else {
                                "باقی یونٹس: ${(10000 - quotaUsed).coerceAtLeast(0)}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "آخری اپڈیٹ: ${PreflightEngine.formatTime(quotaUpdatedAt)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Variety & Compliance Engine (Real Room ComplianceAuditEntity)
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("compliance_card")
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Verified, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Variety & Compliance Engine", style = MaterialTheme.typography.titleMedium)
                    }
                    if (audits.isEmpty()) {
                        Text(
                            "Abhi koi script check nahi hui",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "جب کوئی اسکرپٹ یا ٹیسٹ آڈٹ چلے گا تو یہاں پاس/مسترد تعداد اور similarity اسکور نظر آئے گا۔",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            "آخری اپڈیٹ: ابھی کوئی چیک نہیں ہوا",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        val passedCount = audits.count { it.passed }
                        val rejectedCount = audits.size - passedCount
                        val latest = audits.first()
                        Text(
                            "چیک شدہ اسکرپٹس: ${audits.size} | پاس: $passedCount | مسترد: $rejectedCount",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            "آخری اسکرپٹ (${latest.title}): Similarity ${(latest.similarityScore * 100).toInt()}% • ${if (latest.passed) "PASS" else "REJECTED"}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            viewModel.redact(latest.reason),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "آخری چیک: ${PreflightEngine.formatTime(latest.checkedAt)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
