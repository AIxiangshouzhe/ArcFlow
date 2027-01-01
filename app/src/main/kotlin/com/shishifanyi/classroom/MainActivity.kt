package com.shishifanyi.classroom

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.shishifanyi.classroom.ui.MainViewModel
import com.shishifanyi.classroom.ui.screens.GlossaryScreen
import com.shishifanyi.classroom.ui.screens.LiveClassroomScreen
import com.shishifanyi.classroom.ui.screens.SessionDetailScreen
import com.shishifanyi.classroom.ui.screens.SettingsPane
import com.shishifanyi.classroom.ui.screens.SettingsScreen
import com.shishifanyi.classroom.ui.screens.WorkspaceDrawerContent
import com.shishifanyi.classroom.ui.theme.ArcFlowTheme
import com.shishifanyi.classroom.ui.theme.VoltCaptionTheme
import kotlinx.coroutines.launch

private sealed interface WorkspaceDestination {
    data object Live : WorkspaceDestination
    data object Glossary : WorkspaceDestination
    data class Detail(val sessionId: Long) : WorkspaceDestination
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: MainViewModel = viewModel()
            val settings by vm.settings.collectAsStateWithLifecycle()
            val liveState by vm.liveState.collectAsStateWithLifecycle()

            SideEffect {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.isAppearanceLightStatusBars = !settings.cinemaDarkMode
                controller.isAppearanceLightNavigationBars = !settings.cinemaDarkMode
            }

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
                ArcFlowWorkspaceRoot(vm)
            }
        }
    }
}

@Composable
private fun ArcFlowWorkspaceRoot(viewModel: MainViewModel) {
    val colors = ArcFlowTheme.colors
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val snackbarHostState = remember { SnackbarHostState() }

    val toastMsg by viewModel.toastMessage.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val live by viewModel.liveState.collectAsStateWithLifecycle()

    var destination by remember { mutableStateOf<WorkspaceDestination>(WorkspaceDestination.Live) }
    var settingsOpen by remember { mutableStateOf(false) }
    var settingsInitialPane by remember { mutableStateOf(SettingsPane.ASR) }

    LaunchedEffect(toastMsg) {
        toastMsg?.let { msg ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(msg)
            viewModel.clearToast()
        }
    }

    fun openSettings(pane: SettingsPane? = null) {
        settingsInitialPane = pane ?: if (settings.deepgramApiKey.isBlank()) SettingsPane.ASR else settingsInitialPane
        settingsOpen = true
    }

    // Natural mobile Back handling (Drawer -> Settings -> Detail/Glossary -> Live)
    BackHandler(enabled = drawerState.isOpen || settingsOpen || destination != WorkspaceDestination.Live) {
        when {
            drawerState.isOpen -> scope.launch { drawerState.close() }
            settingsOpen -> settingsOpen = false
            destination != WorkspaceDestination.Live -> destination = WorkspaceDestination.Live
        }
    }

    val activeRoute = when (destination) {
        WorkspaceDestination.Live -> "live"
        WorkspaceDestination.Glossary -> "glossary"
        is WorkspaceDestination.Detail -> "detail"
    }
    val activeDetailId = (destination as? WorkspaceDestination.Detail)?.sessionId

    Box(modifier = Modifier.fillMaxSize()) {
        ModalNavigationDrawer(
            drawerState = drawerState,
            gesturesEnabled = !settingsOpen,
            drawerContent = {
                WorkspaceDrawerContent(
                    viewModel = viewModel,
                    activeRoute = activeRoute,
                    activeDetailSessionId = activeDetailId,
                    onNavigateLive = { clearFolder ->
                        if (clearFolder && !live.isRunning) {
                            viewModel.clearLiveCanvas()
                        }
                        destination = WorkspaceDestination.Live
                    },
                    onNavigateGlossary = {
                        destination = WorkspaceDestination.Glossary
                    },
                    onOpenSession = { sid ->
                        destination = WorkspaceDestination.Detail(sid)
                    },
                    onOpenSettings = {
                        openSettings()
                    },
                    onCloseDrawer = {
                        scope.launch { drawerState.close() }
                    }
                )
            }
        ) {
            when (val dest = destination) {
                WorkspaceDestination.Live -> {
                    LiveClassroomScreen(
                        viewModel = viewModel,
                        onOpenDrawer = { scope.launch { drawerState.open() } },
                        onOpenSettings = { pane -> openSettings(pane) },
                        onOpenSessionDetail = { sid -> destination = WorkspaceDestination.Detail(sid) }
                    )
                }

                WorkspaceDestination.Glossary -> {
                    GlossaryScreen(
                        viewModel = viewModel,
                        onOpenDrawer = { scope.launch { drawerState.open() } }
                    )
                }

                is WorkspaceDestination.Detail -> {
                    SessionDetailScreen(
                        sessionId = dest.sessionId,
                        viewModel = viewModel,
                        onOpenDrawer = { scope.launch { drawerState.open() } },
                        onBackToLive = { destination = WorkspaceDestination.Live },
                        onOpenSettings = { pane -> openSettings(pane) },
                        overlaysActive = drawerState.isOpen || settingsOpen
                    )
                }
            }
        }

        // Fullscreen Modal Settings Overlay (matches Web UI tabbed Settings Dialog on mobile)
        AnimatedVisibility(
            visible = settingsOpen,
            enter = slideInVertically(initialOffsetY = { it / 5 }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it / 5 }) + fadeOut()
        ) {
            SettingsScreen(
                viewModel = viewModel,
                initialPane = settingsInitialPane,
                onClose = { settingsOpen = false },
                onBackupRestored = {
                    settingsOpen = false
                    destination = WorkspaceDestination.Live
                }
            )
        }

        // Floating Monochrome Pill Toast (matches Web UI .toast)
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 86.dp, start = 20.dp, end = 20.dp)
        ) { data ->
            Surface(
                shape = CircleShape,
                color = colors.ctaBg,
                contentColor = colors.ctaText,
                shadowElevation = 6.dp
            ) {
                Text(
                    text = data.visuals.message,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp)
                )
            }
        }
    }
}
