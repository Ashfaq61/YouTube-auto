package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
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
}

class MainActivity : ComponentActivity() {
    private val channelViewModel: ChannelViewModel by viewModels()
    private val researchViewModel: ResearchViewModel by viewModels()
    private val councilViewModel: CouncilViewModel by viewModels()
    private val agentsViewModel: AgentsViewModel by viewModels()
    private val productionViewModel: ProductionViewModel by viewModels()
    private val schedulerViewModel: SchedulerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            val securePrefs = SecurePrefs(applicationContext)
            val crashFile = File(filesDir, "crash_log.txt")
            val initialCrashLog = if (crashFile.exists()) crashFile.readText() else null

            setContent {
                MyApplicationTheme {
                    var crashLog by remember { mutableStateOf(initialCrashLog) }
                    val context = LocalContext.current

                    if (crashLog != null) {
                        CrashErrorScreen(
                            logText = crashLog ?: "",
                            onCopy = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val clip = ClipData.newPlainText("Toon Pilot Crash Log", crashLog)
                                clipboard.setPrimaryClip(clip)
                                Toast.makeText(context, "لاگ کاپی ہو گیا!", Toast.LENGTH_SHORT).show()
                            },
                            onShare = {
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "Toon Pilot Crash Log")
                                    putExtra(Intent.EXTRA_TEXT, crashLog)
                                }
                                context.startActivity(Intent.createChooser(intent, "شیئر کریں"))
                            },
                            onSafeMode = {
                                try {
                                    crashFile.delete()
                                } catch (_: Exception) {}
                                crashLog = null
                            }
                        )
                    } else {
                        MainAppContent(
                            channelViewModel,
                            researchViewModel,
                            councilViewModel,
                            agentsViewModel,
                            productionViewModel,
                            schedulerViewModel,
                            securePrefs
                        )
                    }
                }
            }
        } catch (e: Exception) {
            setContent {
                MyApplicationTheme {
                    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.errorContainer) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("ایپ کے آغاز میں خرابی (Startup Crash)", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onErrorContainer)
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(e.localizedMessage ?: "Unknown startup error", color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CrashErrorScreen(logText: String, onCopy: () -> Unit, onShare: () -> Unit, onSafeMode: () -> Unit) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.errorContainer) {
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("🚨 ٹوون پائلٹ میں خرابی واقع ہوئی (Crash Detected)", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onErrorContainer)
            Text("پچھلی بار ایپ کرش ہو گئی تھی۔ درج ذیل لاگ چیک کریں:", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)

            Card(
                modifier = Modifier.weight(1f).fillMaxWidth(),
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
                    Text("کاپی کریں")
                }
                Button(onClick = onShare, modifier = Modifier.weight(1f)) {
                    Text("شیئر کریں")
                }
            }

            Button(
                onClick = onSafeMode,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Text("سیف موڈ میں کھولیں (Dismiss & Launch)")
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
    securePrefs: SecurePrefs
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
        Screen.Settings,
        Screen.Logs
    )
    val channels by channelViewModel.channels.collectAsState(initial = emptyList())

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Toon Pilot") })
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
            composable(Screen.Dashboard.route) { DashboardScreen(channels) }
            composable(Screen.Channels.route) { ChannelsScreen(channelViewModel) }
            composable(Screen.Research.route) { ResearchScreen(researchViewModel) }
            composable(Screen.Production.route) { ProductionScreen(productionViewModel) }
            composable(Screen.Scheduler.route) { SchedulerScreen(schedulerViewModel) }
            composable(Screen.Council.route) { CouncilScreen(councilViewModel) }
            composable(Screen.Analytics.route) { AnalyticsScreen() }
            composable(Screen.Agents.route) { AgentsScreen(agentsViewModel) }
            composable(Screen.Settings.route) { SettingsScreen(securePrefs) }
            composable(Screen.Logs.route) { LogsScreen() }
        }
    }
}
