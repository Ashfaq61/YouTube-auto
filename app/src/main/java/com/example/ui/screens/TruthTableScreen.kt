package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.domain.diagnostics.FeatureTruthAudit
import com.example.domain.diagnostics.FeatureTruthStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TruthTableScreen(
    onBack: () -> Unit = {}
) {
    val features = remember { FeatureTruthAudit.getAllFeatures() }
    var filterStatus by remember { mutableStateOf<FeatureTruthStatus?>(null) }

    val realCount = remember(features) { features.count { it.status == FeatureTruthStatus.REAL } }
    val partialCount = remember(features) { features.count { it.status == FeatureTruthStatus.PARTIAL } }
    val stubCount = remember(features) { features.count { it.status == FeatureTruthStatus.STUB } }

    val visible = remember(features, filterStatus) {
        if (filterStatus == null) features else features.filter { it.status == filterStatus }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Feature Truth Table (حقیقت چارٹ)") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "ایپ کی ہر خصوصیت کی سچی صورتحال (کوئی فرضی اسٹیٹس نہیں)",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            "REAL: $realCount  •  PARTIAL: $partialCount  •  STUB (آئندہ مراحل): $stubCount",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = filterStatus == null,
                        onClick = { filterStatus = null },
                        label = { Text("ALL (${features.size})") }
                    )
                    FilterChip(
                        selected = filterStatus == FeatureTruthStatus.REAL,
                        onClick = { filterStatus = FeatureTruthStatus.REAL },
                        label = { Text("REAL ($realCount)") }
                    )
                    FilterChip(
                        selected = filterStatus == FeatureTruthStatus.PARTIAL,
                        onClick = { filterStatus = FeatureTruthStatus.PARTIAL },
                        label = { Text("PARTIAL ($partialCount)") }
                    )
                    FilterChip(
                        selected = filterStatus == FeatureTruthStatus.STUB,
                        onClick = { filterStatus = FeatureTruthStatus.STUB },
                        label = { Text("STUB ($stubCount)") }
                    )
                }
            }

            items(visible) { item ->
                val badgeColor = when (item.status) {
                    FeatureTruthStatus.REAL -> MaterialTheme.colorScheme.primary
                    FeatureTruthStatus.PARTIAL -> MaterialTheme.colorScheme.tertiary
                    FeatureTruthStatus.STUB -> MaterialTheme.colorScheme.error
                }
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                item.featureName,
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f)
                            )
                            Badge(containerColor = badgeColor) {
                                Text(item.status.label)
                            }
                        }
                        Text(
                            "فائلیں: ${item.filePaths}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "کیا کام کرتا ہے: ${item.whatWorksUrdu}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            "کیا باقی / نامکمل ہے: ${item.whatIsMissingUrdu}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (item.status == FeatureTruthStatus.STUB) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            }
        }
    }
}
