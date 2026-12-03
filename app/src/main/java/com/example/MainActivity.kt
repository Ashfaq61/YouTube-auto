package com.example.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.secure.SecurePrefs
import com.example.ui.screens.*
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.AgentsViewModel
import com.example.ui.viewmodel.ChannelViewModel
import com.example.ui.viewmodel.CouncilViewModel
import com.example.ui.viewmodel.ProductionViewModel
import com.example.ui.viewmodel.ResearchViewModel
import com.example.ui.viewmodel.SchedulerViewModel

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
        val securePrefs = SecurePrefs(applicationContext)

        setContent {
            MyApplicationTheme {
                MainAppContent(channelViewModel, researchViewModel, councilViewModel, agentsViewModel, productionViewModel, schedulerViewModel, securePrefs)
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
