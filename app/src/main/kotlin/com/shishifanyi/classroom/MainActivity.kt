package com.shishifanyi.classroom

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.shishifanyi.classroom.ui.MainViewModel
import com.shishifanyi.classroom.ui.screens.GlossaryScreen
import com.shishifanyi.classroom.ui.screens.HistoryScreen
import com.shishifanyi.classroom.ui.screens.LiveClassroomScreen
import com.shishifanyi.classroom.ui.screens.SessionDetailScreen
import com.shishifanyi.classroom.ui.screens.SettingsScreen
import com.shishifanyi.classroom.ui.theme.VoltCaptionTheme

private sealed class TabRoute(val route: String, val label: String, val icon: ImageVector) {
    data object Live : TabRoute("live", "课堂", Icons.Default.Mic)
    data object Glossary : TabRoute("glossary", "术语库", Icons.Default.Book)
    data object History : TabRoute("history", "历史", Icons.Default.History)
    data object Settings : TabRoute("settings", "设置", Icons.Default.Settings)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: MainViewModel = viewModel()
            val settings by vm.settings.collectAsStateWithLifecycle()
            val liveState by vm.liveState.collectAsStateWithLifecycle()

            // Keep screen on during live lecture when enabled
            DisposableEffect(settings.keepScreenOn, liveState.isRunning) {
                if (settings.keepScreenOn && liveState.isRunning) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
                onDispose {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            VoltCaptionTheme(darkTheme = settings.cinemaDarkMode) {
                VoltCaptionRoot(vm)
            }
        }
    }
}

@Composable
private fun VoltCaptionRoot(viewModel: MainViewModel) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val toastMsg by viewModel.toastMessage.collectAsStateWithLifecycle()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route

    val tabs = remember { listOf(TabRoute.Live, TabRoute.Glossary, TabRoute.History, TabRoute.Settings) }
    val showBottomBar = tabs.any { it.route == currentRoute }

    LaunchedEffect(toastMsg) {
        toastMsg?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearToast()
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(TabRoute.Live.route) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
            NavHost(navController = navController, startDestination = TabRoute.Live.route) {
                composable(TabRoute.Live.route) {
                    LiveClassroomScreen(
                        viewModel = viewModel,
                        onNavigateSettings = {
                            navController.navigate(TabRoute.Settings.route) {
                                popUpTo(TabRoute.Live.route) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    )
                }
                composable(TabRoute.Glossary.route) {
                    GlossaryScreen(viewModel = viewModel)
                }
                composable(TabRoute.History.route) {
                    HistoryScreen(
                        viewModel = viewModel,
                        onOpenSession = { sessionId ->
                            navController.navigate("session/$sessionId")
                        }
                    )
                }
                composable(TabRoute.Settings.route) {
                    SettingsScreen(viewModel = viewModel)
                }
                composable(
                    route = "session/{sessionId}",
                    arguments = listOf(navArgument("sessionId") { type = NavType.LongType })
                ) { entry ->
                    val sid = entry.arguments?.getLong("sessionId") ?: return@composable
                    SessionDetailScreen(
                        sessionId = sid,
                        viewModel = viewModel,
                        onBack = { navController.popBackStack() }
                    )
                }
            }
        }
    }
}
