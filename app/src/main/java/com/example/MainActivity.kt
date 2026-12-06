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
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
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
    object Pipeline : Screen("pipeline?filter={filter}", "Pipeline", Icons.Default.Timeline) {
        fun buildRoute(filter: String = "ALL") = "pipeline?filter=$filter"
    }
    object Scheduler : Screen("scheduler", "Scheduler", Icons.Default.Schedule)
    object Council : Screen("council", "Council", Icons.Default.Groups)
    object Analytics : Screen("analytics", "Analytics", Icons.Default.Insights)
    object Agents : Screen("agents", "Agents", Icons.Default.SmartToy)
    object Settings : Screen("settings", "Settings", Icons.Default.Settings)
    object Logs : Screen("logs", "Logs", Icons.Default.List)
    object Skills : Screen("skills", "Skills", Icons.Default.Extension)
    object ExperimentLab : Screen("experiment_lab", "Lab", Icons.Default.Science)
    object Preflight : Screen("preflight", "Pre-flight", Icons.Default.FactCheck)
    object TruthTable : Screen("truth_table", "Truth", Icons.Default.VerifiedUser)
    object Comments : Screen("comments", "Comments", Icons.Default.Forum)
    object InsightsTools : Screen("insights_tools", "Insights & Tools", Icons.Default.AutoAwesome)
    object PostingHealth : Screen("posting_health", "Posting Health", Icons.Default.CloudUpload)
    object Clips : Screen("clips", "Clips", Icons.Default.ContentCut)
    object AiWebOperator : Screen("ai_web_operator", "AI Web Browser", Icons.Default.Language)
    object CinematicStudio : Screen("cinematic_studio", "Cinematic Studio", Icons.Default.VideoCameraBack)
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
        var dashboardViewModel: DashboardViewModel? = null
        var pipelineViewModel: PipelineViewModel? = null
        var analyticsViewModel: AnalyticsViewModel? = null
        var commentsViewModel: CommentsViewModel? = null
        var insightsToolsViewModel: InsightsToolsViewModel? = null
        var insightsTools9BViewModel: InsightsTools9BViewModel? = null
        var insightsTools9CViewModel: InsightsTools9CViewModel? = null
        var postingHealthViewModel: PostingHealthViewModel? = null
        var clipsViewModel: ClipsViewModel? = null
        var aiWebOperatorViewModel: AiWebOperatorViewModel? = null
        var cinematicStudioViewModel: CinematicStudioViewModel? = null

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
            dashboardViewModel = provider[DashboardViewModel::class.java]
            pipelineViewModel = provider[PipelineViewModel::class.java]
            analyticsViewModel = provider[AnalyticsViewModel::class.java]
            commentsViewModel = provider[CommentsViewModel::class.java]
            insightsToolsViewModel = provider[InsightsToolsViewModel::class.java]
            insightsTools9BViewModel = provider[InsightsTools9BViewModel::class.java]
            insightsTools9CViewModel = provider[InsightsTools9CViewModel::class.java]
            postingHealthViewModel = provider[PostingHealthViewModel::class.java]
            clipsViewModel = provider[ClipsViewModel::class.java]
            aiWebOperatorViewModel = provider[AiWebOperatorViewModel::class.java]
            cinematicStudioViewModel = provider[CinematicStudioViewModel::class.java]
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
                            onCopy = { copyLogToClipboard(context, crashLog ?: "") },
                            onShare = { shareLogText(context, crashLog ?: "") },
                            onSafeMode = {
                                try { crashFile.delete() } catch (_: Exception) {}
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
                        phase7AViewModel != null &&
                        dashboardViewModel != null &&
                        pipelineViewModel != null &&
                        analyticsViewModel != null &&
                        commentsViewModel != null &&
                        insightsToolsViewModel != null &&
                        insightsTools9BViewModel != null &&
                        insightsTools9CViewModel != null &&
                        postingHealthViewModel != null &&
                        clipsViewModel != null &&
                        aiWebOperatorViewModel != null &&
                        cinematicStudioViewModel != null -> {
                        MainAppContent(
                            channelViewModel = channelViewModel,
                            researchViewModel = researchViewModel,
                            councilViewModel = councilViewModel,
                            agentsViewModel = agentsViewModel,
                            productionViewModel = productionViewModel,
                            schedulerViewModel = schedulerViewModel,
                            phase7AViewModel = phase7AViewModel,
                            dashboardViewModel = dashboardViewModel,
                            pipelineViewModel = pipelineViewModel,
                            analyticsViewModel = analyticsViewModel,
                            commentsViewModel = commentsViewModel,
                            insightsToolsViewModel = insightsToolsViewModel,
                            insightsTools9BViewModel = insightsTools9BViewModel,
                            insightsTools9CViewModel = insightsTools9CViewModel,
                            postingHealthViewModel = postingHealthViewModel,
                            clipsViewModel = clipsViewModel,
                            aiWebOperatorViewModel = aiWebOperatorViewModel,
                            cinematicStudioViewModel = cinematicStudioViewModel,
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
    dashboardViewModel: DashboardViewModel,
    pipelineViewModel: PipelineViewModel,
    analyticsViewModel: AnalyticsViewModel,
    commentsViewModel: CommentsViewModel,
    insightsToolsViewModel: InsightsToolsViewModel,
    insightsTools9BViewModel: InsightsTools9BViewModel,
    insightsTools9CViewModel: InsightsTools9CViewModel,
    postingHealthViewModel: PostingHealthViewModel,
    clipsViewModel: ClipsViewModel,
    aiWebOperatorViewModel: AiWebOperatorViewModel,
    cinematicStudioViewModel: CinematicStudioViewModel,
    securePrefs: SecurePrefs,
    onOpenDebugReport: (() -> Unit)? = null
) {
    val navController = rememberNavController()
    var showOverflowMenu by remember { mutableStateOf(false) }

    val bottomItems = listOf(
        Screen.Dashboard,
        Screen.Pipeline,
        Screen.AiWebOperator,
        Screen.Channels,
        Screen.Research,
        Screen.Analytics
    )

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
                    IconButton(onClick = { navController.navigate(Screen.PostingHealth.route) }) {
                        Icon(Icons.Default.CloudUpload, contentDescription = "Posting Health")
                    }
                    IconButton(onClick = { navController.navigate(Screen.InsightsTools.route) }) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = "Insights & Tools")
                    }
                    IconButton(onClick = { navController.navigate(Screen.Preflight.route) }) {
                        Icon(Icons.Default.FactCheck, contentDescription = "Pre-flight Diagnostics")
                    }
                    IconButton(onClick = { navController.navigate(Screen.TruthTable.route) }) {
                        Icon(Icons.Default.VerifiedUser, contentDescription = "Feature Truth Table")
                    }
                    IconButton(onClick = { navController.navigate(Screen.Settings.route) }) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                    Box {
                        IconButton(onClick = { showOverflowMenu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "More Screens")
                        }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false }
                        ) {
                            listOf(
                                Screen.CinematicStudio,
                                Screen.AiWebOperator,
                                Screen.Clips,
                                Screen.PostingHealth,
                                Screen.InsightsTools,
                                Screen.Comments,
                                Screen.Production,
                                Screen.Scheduler,
                                Screen.Council,
                                Screen.Agents,
                                Screen.Skills,
                                Screen.ExperimentLab,
                                Screen.Logs
                            ).forEach { dest ->
                                DropdownMenuItem(
                                    text = { Text(dest.title) },
                                    leadingIcon = { Icon(dest.icon, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        navController.navigate(dest.route)
                                    }
                                )
                            }
                        }
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                val navBackStackEntry by navController.currentBackStackEntryAsState()
                val currentRoute = navBackStackEntry?.destination?.route
                bottomItems.forEach { screen ->
                    val targetRoute = if (screen == Screen.Pipeline) Screen.Pipeline.buildRoute("ALL") else screen.route
                    val isSelected = if (screen == Screen.Pipeline) {
                        currentRoute?.startsWith("pipeline") == true
                    } else {
                        currentRoute == screen.route
                    }
                    val navLabel = if (screen == Screen.AiWebOperator) "AI Web Browser" else screen.title
                    NavigationBarItem(
                        icon = { Icon(screen.icon, contentDescription = screen.title) },
                        label = {
                            Text(
                                navLabel,
                                maxLines = 1,
                                softWrap = false,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        },
                        selected = isSelected,
                        onClick = {
                            navController.navigate(targetRoute) {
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
                    viewModel = dashboardViewModel,
                    onOpenSettings = { navController.navigate(Screen.Settings.route) },
                    onOpenPreflight = { navController.navigate(Screen.Preflight.route) },
                    onOpenPipeline = { filter ->
                        pipelineViewModel.selectJob(null)
                        navController.navigate(Screen.Pipeline.buildRoute(filter))
                    },
                    onOpenTruthTable = { navController.navigate(Screen.TruthTable.route) }
                )
            }
            composable(
                route = Screen.Pipeline.route,
                arguments = listOf(navArgument("filter") {
                    type = NavType.StringType
                    defaultValue = "ALL"
                })
            ) { backStackEntry ->
                val filter = backStackEntry.arguments?.getString("filter") ?: "ALL"
                PipelineScreen(
                    viewModel = pipelineViewModel,
                    initialFilter = filter,
                    onOpenTruthTable = { navController.navigate(Screen.TruthTable.route) }
                )
            }
            composable(Screen.TruthTable.route) {
                TruthTableScreen(onBack = { navController.popBackStack() })
            }
            composable(Screen.Channels.route) { ChannelsScreen(channelViewModel) }
            composable(Screen.Research.route) { ResearchScreen(researchViewModel) }
            composable(Screen.Production.route) { ProductionScreen(productionViewModel) }
            composable(Screen.Scheduler.route) {
                SchedulerScreen(
                    viewModel = schedulerViewModel,
                    onOpenComments = { navController.navigate(Screen.Comments.route) }
                )
            }
            composable(Screen.Comments.route) { CommentsScreen(commentsViewModel) }
            composable(Screen.InsightsTools.route) {
                InsightsToolsScreen(
                    viewModel = insightsToolsViewModel,
                    viewModel9B = insightsTools9BViewModel,
                    viewModel9C = insightsTools9CViewModel,
                    onOpenSettings = { navController.navigate(Screen.Settings.route) }
                )
            }
            composable(Screen.Council.route) { CouncilScreen(councilViewModel) }
            composable(Screen.Analytics.route) { AnalyticsScreen(analyticsViewModel) }
            composable(Screen.Agents.route) { AgentsScreen(agentsViewModel) }
            composable(Screen.Skills.route) { SkillsScreen(phase7AViewModel) }
            composable(Screen.ExperimentLab.route) { ExperimentLabScreen(phase7AViewModel) }
            composable(Screen.Preflight.route) {
                PreflightScreen(
                    viewModel = dashboardViewModel,
                    onBack = { navController.popBackStack() },
                    onOpenSettings = { navController.navigate(Screen.Settings.route) },
                    onOpenChannels = { navController.navigate(Screen.Channels.route) },
                    onOpenJobInPipeline = { jobId ->
                        pipelineViewModel.selectJob(jobId)
                        navController.navigate(Screen.Pipeline.buildRoute("ALL"))
                    }
                )
            }
            composable(Screen.Settings.route) {
                SettingsScreen(
                    securePrefs = securePrefs,
                    onOpenApiDiagnostics = {
                        insightsToolsViewModel.selectTab(6)
                        navController.navigate(Screen.InsightsTools.route)
                    }
                )
            }
            composable(Screen.PostingHealth.route) {
                PostingHealthScreen(
                    viewModel = postingHealthViewModel,
                    onBack = { navController.popBackStack() },
                    onOpenPipelineJob = { jobId ->
                        pipelineViewModel.selectJob(jobId)
                        navController.navigate(Screen.Pipeline.buildRoute("ALL"))
                    }
                )
            }
            composable(Screen.Clips.route) {
                ClipsScreen(
                    viewModel = clipsViewModel,
                    onOpenSettings = { navController.navigate(Screen.Settings.route) }
                )
            }
            composable(Screen.AiWebOperator.route) {
                AiWebOperatorScreen(
                    viewModel = aiWebOperatorViewModel,
                    onOpenPostingHealth = { navController.navigate(Screen.PostingHealth.route) }
                )
            }
            composable(Screen.CinematicStudio.route) {
                CinematicStudioScreen(viewModel = cinematicStudioViewModel)
            }
            composable(Screen.Logs.route) { LogsScreen() }
        }
    }
}
