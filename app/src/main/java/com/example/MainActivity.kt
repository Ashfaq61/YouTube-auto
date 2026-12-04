package com.example

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.secure.SecurePrefs
import com.example.ui.screens.*
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.*
import java.io.File

sealed class Screen(val route: String, val title: String, val icon: ImageVector) {
    object Dashboard : Screen("dashboard", "Dashboard", Icons.Default.Home)
    object Channels : Screen("channels", "Channels", Icons.Default.Subscriptions)
    object Research : Screen("research", "Research", Icons.Default.Search)
    object Production : Screen("production", "Production", Icons.Default.Movie)
    object Scheduler : Screen("scheduler", "Scheduler", Icons.Default.Schedule)
    object Council : Screen("council", "Council", Icons.Default.Groups)
    object Analytics : Screen("analytics", "Analytics", Icons.Default.Insights)
    object Agents : Screen("agents", "Agents", Icons.Default.SmartToy)
    object Settings : Screen("settings", "Settings", Icons.Default.Settings)
    object Logs : Screen("logs", "Logs", Icons.Default.List)
    object Skills : Screen("skills", "Skills", Icons.Default.Extension)
    object ExperimentLab : Screen("experiment_lab", "Lab", Icons.Default.Science)
}

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        var startupException: Throwable? = null
        var securePrefs: SecurePrefs? = null
        var channelViewModel: ChannelViewModel? = null
        var researchViewModel: ResearchViewModel? = null
        var councilViewModel: CouncilViewModel? = null
        var agentsViewModel: AgentsViewModel? = null
        var productionViewModel: ProductionViewModel? = null
        var schedulerViewModel: SchedulerViewModel? = null
        var phase7AViewModel: Phase7AViewModel? = null

        val crashFile = File(filesDir, "crash_log.txt")
        val initialCrashLog = try {
            if (crashFile.exists()) crashFile.readText() else null
        } catch (_: Exception) {
            null
        }

        try {
            StartupTracker.markStepStarted(this, "MainActivity.SecurePrefs")
            securePrefs = SecurePrefs(applicationContext)
            StartupTracker.markStepResult("MainActivity.SecurePrefs", securePrefs.isEncrypted, securePrefs.initError ?: "Ready")

            StartupTracker.markStepStarted(this, "MainActivity.ViewModels")
            val provider = ViewModelProvider(this)
            channelViewModel = provider[ChannelViewModel::class.java]
            researchViewModel = provider[ResearchViewModel::class.java]
            councilViewModel = provider[CouncilViewModel::class.java]
            agentsViewModel = provider[AgentsViewModel::class.java]
            productionViewModel = provider[ProductionViewModel::class.java]
            schedulerViewModel = provider[SchedulerViewModel::class.java]
            phase7AViewModel = provider[Phase7AViewModel::class.java]
            StartupTracker.markStepResult("MainActivity.ViewModels", true, "All ViewModels ready")
        } catch (t: Throwable) {
            Log.e("MainActivity", "Error during MainActivity init", t)
            startupException = t
            StartupTracker.markStepResult("MainActivity.Init", false, t.localizedMessage ?: "Init error")
        }

        setContent {
            MyApplicationTheme {
                var crashLog by remember { mutableStateOf(initialCrashLog) }
                var initError by remember { mutableStateOf(startupException?.let { buildThrowableText(it) }) }
                var showDebugStartupReport by remember { mutableStateOf(BuildConfig.DEBUG && initialCrashLog == null) }
                val context = LocalContext.current

                // Request POST_NOTIFICATIONS on Android 13+ safely
                val notificationPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { _ -> }

                LaunchedEffect(Unit) {
                    try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) == PackageManager.PERMISSION_GRANTED
                            if (!granted) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                    } catch (_: Exception) {}
                }

                when {
                    crashLog != null -> {
                        CrashErrorScreen(
                            logText = crashLog ?: "",
                            onCopy = {
                                copyLogToClipboard(context, crashLog ?: "")
                            },
                            onShare = {
                                shareLogText(context, crashLog ?: "")
                            },
                            onSafeMode = {
                                try {
                                    crashFile.delete()
                                } catch (_: Exception) {}
                                StartupTracker.isSafeMode = true
                                crashLog = null
                            }
                        )
                    }

                    initError != null -> {
                        CrashErrorScreen(
                            logText = initError ?: "",
                            onCopy = { copyLogToClipboard(context, initError ?: "") },
                            onShare = { shareLogText(context, initError ?: "") },
                            onSafeMode = {
                                StartupTracker.isSafeMode = true
                                initError = null
                            }
                        )
                    }

                    showDebugStartupReport -> {
                        DebugStartupReportScreen(
                            steps = StartupTracker.steps,
                            onContinue = { showDebugStartupReport = false }
                        )
                    }

                    securePrefs != null &&
                        channelViewModel != null &&
                        researchViewModel != null &&
                        councilViewModel != null &&
                        agentsViewModel != null &&
                        productionViewModel != null &&
                        schedulerViewModel != null &&
                        phase7AViewModel != null -> {
                        MainAppContent(
                            channelViewModel = channelViewModel,
                            researchViewModel = researchViewModel,
                            councilViewModel = councilViewModel,
                            agentsViewModel = agentsViewModel,
                            productionViewModel = productionViewModel,
                            schedulerViewModel = schedulerViewModel,
                            phase7AViewModel = phase7AViewModel,
                            securePrefs = securePrefs,
                            onOpenDebugReport = if (BuildConfig.DEBUG) {
                                { showDebugStartupReport = true }
                            } else null
                        )
                    }

                    else -> {
                        CrashErrorScreen(
                            logText = "One or more core components failed to initialize.\nLast Step: ${StartupTracker.getLastStep(context)}",
                            onCopy = { copyLogToClipboard(context, "Init incomplete at ${StartupTracker.getLastStep(context)}") },
                            onShare = { shareLogText(context, "Init incomplete at ${StartupTracker.getLastStep(context)}") },
                            onSafeMode = { StartupTracker.isSafeMode = true }
                        )
                    }
                }
            }
        }
    }

    private fun buildThrowableText(t: Throwable): String {
        return "${t.javaClass.name}: ${t.localizedMessage}\n\n${t.stackTraceToString()}"
    }

    private fun copyLogToClipboard(context: Context, text: String) {
        try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText("Toon Pilot Crash Log", text)
            clipboard.setPrimaryClip(clip)
            Toast.makeText(context, "لاگ کاپی ہو گیا!", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {}
    }

    private fun shareLogText(context: Context, text: String) {
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Toon Pilot Crash Log")
                putExtra(Intent.EXTRA_TEXT, text)
            }
            context.startActivity(Intent.createChooser(intent, "شیئر کریں"))
        } catch (_: Exception) {}
    }
}

@Composable
fun CrashErrorScreen(logText: String, onCopy: () -> Unit, onShare: () -> Unit, onSafeMode: () -> Unit) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.errorContainer) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "🚨 ٹوون پائلٹ میں خرابی واقع ہوئی (Crash Detected)",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Text(
                "پچھلی بار ایپ کرش ہو گئی تھی۔ درج ذیل لاگ چیک کریں:",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer
            )

            Card(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                LazyColumn(modifier = Modifier.padding(12.dp)) {
                    item {
                        Text(logText, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(onClick = onCopy, modifier = Modifier.weight(1f)) {
                    Text("کاپی کریں (Copy)")
                }
                Button(onClick = onShare, modifier = Modifier.weight(1f)) {
                    Text("شیئر کریں (Share)")
                }
            }

            Button(
                onClick = onSafeMode,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Text("سیف موڈ میں کھولیں (Safe Mode)")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebugStartupReportScreen(steps: List<StartupStepResult>, onContinue: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Startup Report (Debug)") })
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "ہر اسٹارٹ اپ مرحلے کی صورتحال (PASS / FAIL):",
                style = MaterialTheme.typography.titleMedium
            )

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(steps) { step ->
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (step.passed) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.errorContainer
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(step.stepName, style = MaterialTheme.typography.titleSmall)
                                Badge {
                                    Text(if (step.passed) "PASS" else "FAIL")
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(step.detail, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            Button(
                onClick = onContinue,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("ایپ کھولیں (Continue to Toon Pilot)")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAppContent(
    channelViewModel: ChannelViewModel,
    researchViewModel: ResearchViewModel,
    councilViewModel: CouncilViewModel,
    agentsViewModel: AgentsViewModel,
    productionViewModel: ProductionViewModel,
    schedulerViewModel: SchedulerViewModel,
    phase7AViewModel: Phase7AViewModel,
    securePrefs: SecurePrefs,
    onOpenDebugReport: (() -> Unit)? = null
) {
    val navController = rememberNavController()
    val items = listOf(
        Screen.Dashboard,
        Screen.Channels,
        Screen.Research,
        Screen.Production,
        Screen.Scheduler,
        Screen.Council,
        Screen.Analytics,
        Screen.Agents,
        Screen.Skills,
        Screen.ExperimentLab,
        Screen.Settings,
        Screen.Logs
    )
    val channels by channelViewModel.channels.collectAsState(initial = emptyList())

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(if (StartupTracker.isSafeMode) "Toon Pilot (Safe Mode)" else "Toon Pilot")
                },
                actions = {
                    if (onOpenDebugReport != null) {
                        IconButton(onClick = onOpenDebugReport) {
                            Icon(Icons.Default.BugReport, contentDescription = "Startup Report")
                        }
                    }
                    IconButton(onClick = { navController.navigate(Screen.Skills.route) }) {
                        Icon(Icons.Default.Extension, contentDescription = "Skills")
                    }
                    IconButton(onClick = { navController.navigate(Screen.ExperimentLab.route) }) {
                        Icon(Icons.Default.Science, contentDescription = "Experiment Lab")
                    }
                    IconButton(onClick = { navController.navigate(Screen.Agents.route) }) {
                        Icon(Icons.Default.SmartToy, contentDescription = "Agents")
                    }
                    IconButton(onClick = { navController.navigate(Screen.Settings.route) }) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                val navBackStackEntry by navController.currentBackStackEntryAsState()
                val currentRoute = navBackStackEntry?.destination?.route
                items.take(5).forEach { screen ->
                    NavigationBarItem(
                        icon = { Icon(screen.icon, contentDescription = screen.title) },
                        label = { Text(screen.title) },
                        selected = currentRoute == screen.route,
                        onClick = {
                            navController.navigate(screen.route) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    )
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Screen.Dashboard.route,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(Screen.Dashboard.route) {
                DashboardScreen(
                    channels = channels,
                    securePrefs = securePrefs,
                    onOpenSettings = { navController.navigate(Screen.Settings.route) }
                )
            }
            composable(Screen.Channels.route) { ChannelsScreen(channelViewModel) }
            composable(Screen.Research.route) { ResearchScreen(researchViewModel) }
            composable(Screen.Production.route) { ProductionScreen(productionViewModel) }
            composable(Screen.Scheduler.route) { SchedulerScreen(schedulerViewModel) }
            composable(Screen.Council.route) { CouncilScreen(councilViewModel) }
            composable(Screen.Analytics.route) { AnalyticsScreen() }
            composable(Screen.Agents.route) { AgentsScreen(agentsViewModel) }
            composable(Screen.Skills.route) { SkillsScreen(phase7AViewModel) }
            composable(Screen.ExperimentLab.route) { ExperimentLabScreen(phase7AViewModel) }
            composable(Screen.Settings.route) { SettingsScreen(securePrefs) }
            composable(Screen.Logs.route) { LogsScreen() }
        }
    }
}
