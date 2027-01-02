package com.example

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import com.example.ui.components.MenuconfigDialog
import com.example.ui.viewmodel.MenuPhase
import com.example.ui.components.isKeyboardTakingRoom
import com.example.ui.components.UpdateNotice
import com.example.ui.components.CloneDialog
import com.example.ui.components.GitDialog
import com.example.data.local.EspProjectEntity
import com.example.git.GitViewModel
import androidx.compose.ui.platform.LocalConfiguration
import android.content.Intent
import android.os.Bundle
import com.example.ui.components.isShortWindow
import androidx.compose.foundation.layout.height
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel as composeViewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.compose.foundation.layout.Column
import com.example.domain.ServerStatus
import com.example.engine.Engine
import com.example.engine.EngineSheet
import com.example.engine.startEngine
import com.example.ui.components.BuildPanelSheet
import com.example.ui.components.FirstStepsState
import com.example.ui.components.ServerAssistantSheet
import com.example.ui.components.ServerStatusBar
import com.example.ui.screens.EditorScreen
import com.example.ui.screens.FlasherScreen
import com.example.ui.screens.MonitorScreen
import com.example.ui.screens.ProjectsScreen
import com.example.ui.screens.ToolsScreen
import com.example.ui.theme.IdfStudioTheme
import com.example.ui.viewmodel.AppDestination
import com.example.ui.viewmodel.MainViewModel
import kotlinx.coroutines.launch

private data class NavItem(
    val destination: AppDestination,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val navItems = listOf(
    NavItem(AppDestination.PROJECTS, R.string.nav_projects, Icons.Rounded.Folder, Icons.Outlined.Folder),
    NavItem(AppDestination.EDITOR, R.string.nav_editor, Icons.Rounded.Code, Icons.Outlined.Code),
    NavItem(AppDestination.MONITOR, R.string.nav_monitor, Icons.Rounded.Terminal, Icons.Outlined.Terminal),
    NavItem(AppDestination.FLASHER, R.string.nav_flasher, Icons.Rounded.FlashOn, Icons.Outlined.FlashOn),
    NavItem(AppDestination.TOOLS, R.string.nav_tools, Icons.Rounded.Build, Icons.Outlined.Build)
)

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels {
        MainViewModel.Factory((application as IdfStudioApp).container)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        viewModel.reloadLastBuildFolderIfNeeded(contentResolver)
        handleLaunchIntent(intent)
        setContent {
            val darkTheme by viewModel.darkTheme.collectAsStateWithLifecycle()
            // System icons follow the app's theme, which may differ from the phone's.
            LaunchedEffect(darkTheme) {
                val clear = android.graphics.Color.TRANSPARENT
                val bars = if (darkTheme) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
            }
            IdfStudioTheme(darkTheme = darkTheme) {
                IdfStudioAppShell(viewModel = viewModel, darkTheme = darkTheme)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Con el entorno ya instalado, abrir la app basta para poder compilar.
        if (Engine.bundled(this) && Engine.installed(this) && !Engine.stoppedByUser &&
            (Engine.state == Engine.State.STOPPED || Engine.state == Engine.State.ERROR)
        ) {
            startEngine(this)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLaunchIntent(intent)
    }

    private fun handleLaunchIntent(intent: Intent?) {
        if (intent?.action == android.hardware.usb.UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            val device = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(android.hardware.usb.UsbManager.EXTRA_DEVICE, android.hardware.usb.UsbDevice::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(android.hardware.usb.UsbManager.EXTRA_DEVICE)
            }
            viewModel.onUsbAttachIntent(device)
        } else {
            viewModel.usbManager.refreshDevices()
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun IdfStudioAppShell(
    viewModel: MainViewModel,
    darkTheme: Boolean
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: AppDestination.PROJECTS.route

    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val fileCounts by viewModel.allFilesCounts.collectAsStateWithLifecycle()
    val activeProject by viewModel.activeProject.collectAsStateWithLifecycle()
    val activeFiles by viewModel.activeProjectFiles.collectAsStateWithLifecycle()
    val editorState by viewModel.editorState.collectAsStateWithLifecycle()
    val usbDevices by viewModel.usbDevices.collectAsStateWithLifecycle()
    val connectedDevice by viewModel.connectedDevice.collectAsStateWithLifecycle()
    val monitorBaud by viewModel.monitorBaudRate.collectAsStateWithLifecycle()
    val serialLogs by viewModel.serialLogs.collectAsStateWithLifecycle()
    val usbStatus by viewModel.usbStatusMessage.collectAsStateWithLifecycle()
    val isUsbExclusiveBusy by viewModel.usbManager.isExclusiveFlashActive.collectAsStateWithLifecycle()
    val flasherState by viewModel.flasherState.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()
    val openMonitorEvent by viewModel.openMonitorEvent.collectAsStateWithLifecycle()
    val detectedFlashMb by viewModel.lastDetectedFlashMb.collectAsStateWithLifecycle()
    val pendingPartitionResize by viewModel.pendingPartitionResize.collectAsStateWithLifecycle()
    val buildPanelState by viewModel.buildPanelState.collectAsStateWithLifecycle()
    val showBuildPanel by viewModel.showBuildPanel.collectAsStateWithLifecycle()
    val showServerAssistant by viewModel.showServerAssistant.collectAsStateWithLifecycle()
    val showFirstSteps by viewModel.showFirstSteps.collectAsStateWithLifecycle()
    val engineState by Engine.states.collectAsStateWithLifecycle()
    val uiScope = androidx.compose.runtime.rememberCoroutineScope()

    // Keep screen on while flashing or probing over USB
    val view = LocalView.current
    DisposableEffect(flasherState.isBusy) {
        val previous = view.keepScreenOn
        if (flasherState.isBusy) {
            view.keepScreenOn = true
        }
        onDispose {
            view.keepScreenOn = previous
        }
    }

    // Autosave dirty editor draft when app moves to background & resume build polling on foreground
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> viewModel.autosaveOnBackground()
                Lifecycle.Event.ON_RESUME -> viewModel.onAppForeground()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(snackbarMessage) {
        val msg = snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearMessage()
    }

    val navigateTo: (AppDestination) -> Unit = { dest ->
        if (currentRoute != dest.route) {
            navController.navigate(dest.route) {
                popUpTo(AppDestination.PROJECTS.route) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    LaunchedEffect(openMonitorEvent) {
        if (openMonitorEvent > 0L) {
            navigateTo(AppDestination.MONITOR)
            viewModel.consumeOpenMonitorEvent()
        }
    }

    UpdateNotice()

    val gitViewModel: GitViewModel = composeViewModel()
    var gitProject by remember { mutableStateOf<EspProjectEntity?>(null) }
    var showClone by remember { mutableStateOf(false) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp
        val shortWindow = isShortWindow()
        val keyboardOpen = isKeyboardTakingRoom()
        // With the keyboard open on a landscape phone only the code and its file row fit.
        val typingInLowWindow = keyboardOpen && LocalConfiguration.current.screenHeightDp < 600

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useRail && !keyboardOpen) {
                    Column {
                        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            // The system inset is already applied by Scaffold's content insets.
                            modifier = if (shortWindow) Modifier.height(56.dp) else Modifier
                        ) {
                            navItems.forEach { item ->
                                val selected = currentRoute == item.destination.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTo(item.destination) },
                                    modifier = Modifier.testTag("nav_${item.destination.route}"),
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                            contentDescription = stringResource(item.labelRes)
                                        )
                                    },
                                    label = if (shortWindow) null else {
                                        {
                                            Text(
                                                text = stringResource(item.labelRes),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.onSurface,
                                        selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                        indicatorColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        windowInsets = WindowInsets(0, 0, 0, 0),
                        modifier = Modifier.width(96.dp)
                    ) {
                        navItems.forEach { item ->
                            val selected = currentRoute == item.destination.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(item.destination) },
                                modifier = Modifier.testTag("rail_${item.destination.route}"),
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes)
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(item.labelRes),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onSurface,
                                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                    indicatorColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        }
                    }
                    VerticalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                }

                Column(modifier = Modifier.weight(1f)) {
                    if (!typingInLowWindow) {
                        ServerStatusBar(
                            serverStatus = buildPanelState.serverStatus,
                            runState = buildPanelState.runState,
                            awaitingBoardToFlash = buildPanelState.awaitingBoardToFlash,
                            onOpenAssistant = { viewModel.setShowServerAssistant(true) },
                            onOpenBuildPanel = { viewModel.setShowBuildPanel(true) }
                        )
                    }
                    NavHost(
                        navController = navController,
                        startDestination = AppDestination.PROJECTS.route,
                        modifier = Modifier.weight(1f)
                    ) {
                    composable(AppDestination.PROJECTS.route) {
                        ProjectsScreen(
                            projects = projects,
                            activeProjectId = activeProject?.id,
                            fileCounts = fileCounts,
                            usbDevices = usbDevices,
                            detectedFlashMb = detectedFlashMb,
                            supportedTargets = when (val s = buildPanelState.serverStatus) {
                                is ServerStatus.Connected -> s.targets
                                is ServerStatus.Building -> s.targets
                                else -> emptyList()
                            },
                            isBuildBusy = buildPanelState.runState.isActive,
                            onBuildRun = { mode -> viewModel.startBuild(context.contentResolver, mode) },
                            onSelectProject = { proj ->
                                viewModel.selectProject(proj)
                                navigateTo(AppDestination.EDITOR)
                            },
                            onCreateProject = { name, target, template, flashMb, ledGpio, ledType ->
                                viewModel.createProject(name, target, template, flashMb, ledGpio, ledType)
                                navigateTo(AppDestination.EDITOR)
                            },
                            onDeleteProject = viewModel::deleteProject,
                            onImportZip = { uri ->
                                viewModel.importProjectZip(context.contentResolver, uri)
                            },
                            onExportZip = { proj, uri ->
                                viewModel.exportProjectZip(context.contentResolver, proj, uri)
                            },
                            onOpenFlasher = { navigateTo(AppDestination.FLASHER) },
                            onCloneGit = {
                                gitViewModel.clearMessage()
                                showClone = true
                            },
                            onOpenGit = { proj ->
                                gitViewModel.open(proj) { viewModel.saveDirtyDraftNow() }
                                gitProject = proj
                            },
                            firstSteps = if (!showFirstSteps) null else FirstStepsState(
                                engineReady = buildPanelState.serverStatus is ServerStatus.Connected ||
                                    buildPanelState.serverStatus is ServerStatus.Building,
                                engineBusy = engineState == Engine.State.INSTALLING || engineState == Engine.State.STARTING,
                                hasProject = projects.isNotEmpty(),
                                boardConnected = usbDevices.isNotEmpty()
                            ),
                            onOpenEngine = { viewModel.setShowServerAssistant(true) },
                            onDismissFirstSteps = viewModel::finishFirstSteps
                        )
                    }

                    composable(AppDestination.EDITOR.route) {
                        EditorScreen(
                            activeProject = activeProject,
                            files = activeFiles,
                            editorState = editorState,
                            pendingPartitionResize = pendingPartitionResize,
                            isBuildBusy = buildPanelState.runState.isActive,
                            fileProblemLines = buildPanelState.fileProblemLinesFor(activeProject?.id),
                            onBuildRun = { mode -> viewModel.startBuild(context.contentResolver, mode) },
                            onOpenFile = viewModel::openFile,
                            onDraftChange = viewModel::updateDraft,
                            onInsertSnippet = viewModel::insertSnippet,
                            onUndo = viewModel::undo,
                            onRedo = viewModel::redo,
                            onTogglePreview = viewModel::togglePreviewMode,
                            onSaveFile = viewModel::saveActiveFile,
                            onAddFile = viewModel::addNewFile,
                            onDeleteFile = viewModel::deleteActiveFile,
                            onRenameFile = viewModel::renameActiveFile,
                            onCreateComponent = viewModel::createComponent,
                            onAddDependency = viewModel::addDependency,
                            onUpdateSdkConfig = viewModel::updateSdkConfigEntry,
                            onOpenMenuconfig = viewModel::openMenuconfig,
                            assist = viewModel.assist.state.collectAsStateWithLifecycle().value,
                            onAssist = viewModel::requestAssist,
                            onSavePartitions = viewModel::savePartitions,
                            onChangeFlashSize = viewModel::setProjectFlashSize,
                            onConfirmPartitionResize = viewModel::confirmPartitionResize,
                            onDismissPartitionResize = viewModel::dismissPartitionResize,
                            onOpenProjects = { navigateTo(AppDestination.PROJECTS) }
                        )
                    }

                    composable(AppDestination.MONITOR.route) {
                        MonitorScreen(
                            devices = usbDevices,
                            connectedDevice = connectedDevice,
                            baudRate = monitorBaud,
                            logs = serialLogs,
                            statusMessage = usbStatus,
                            isUsbExclusiveBusy = isUsbExclusiveBusy,
                            decodedBacktraces = buildPanelState.decodedBacktraces,
                            backtraceWarnings = buildPanelState.backtraceWarnings,
                            onOpenDecodedFrame = { frame ->
                                val f = frame.file ?: return@MonitorScreen
                                viewModel.openProjectFileLocation(
                                    relativePath = f,
                                    line = frame.line,
                                    targetProjectId = frame.projectId ?: buildPanelState.flashedProjectId
                                ) {
                                    navigateTo(AppDestination.EDITOR)
                                }
                            },
                            onRefreshUsb = viewModel.usbManager::refreshDevices,
                            onConnect = { dev, baud -> viewModel.usbManager.connect(dev, baud) },
                            onDisconnect = { viewModel.usbManager.disconnect() },
                            onChangeBaud = viewModel.usbManager::changeBaudRate,
                            onPulseReset = viewModel.usbManager::pulseReset,
                            onEnterBootloader = viewModel.usbManager::enterBootloader,
                            onSendCommand = viewModel.usbManager::send,
                            onClearLogs = viewModel.usbManager::clearLogs,
                            onExportLogs = { uri -> viewModel.exportLogs(context.contentResolver, uri) }
                        )
                    }

                    composable(AppDestination.FLASHER.route) {
                        FlasherScreen(
                            devices = usbDevices,
                            flasherState = flasherState,
                            onRefreshUsb = viewModel.usbManager::refreshDevices,
                            onProbeChip = viewModel::probeConnectedChip,
                            onFlash = { dev -> viewModel.flashFirmware(context.contentResolver, dev) },
                            onPickFile = { segId, uri, name ->
                                viewModel.pickSegmentFile(context.contentResolver, segId, uri, name)
                            },
                            onImportBuildFolder = { uri ->
                                viewModel.importBuildFolder(context.contentResolver, uri)
                            },
                            onClearImportedBuild = viewModel::clearImportedBuild,
                            onUpdateOffset = viewModel::updateSegmentOffset,
                            onClearFile = viewModel::clearSegmentFile,
                            onAddCustomSegment = viewModel::addCustomSegment,
                            onRemoveCustomSegment = viewModel::removeCustomSegment,
                            onUpdateOptions = viewModel.flasher::setFlashOptions,
                            onClearConsole = viewModel.flasher::clearConsole
                        )
                    }

                    composable(AppDestination.TOOLS.route) {
                        ToolsScreen(
                            activeProject = activeProject,
                            darkTheme = darkTheme,
                            onToggleTheme = viewModel::toggleTheme,
                            onCopied = viewModel::emitMessage
                        )
                    }
                }
                }
            }
        }
    }

    if (showBuildPanel) {
        BuildPanelSheet(
            state = buildPanelState,
            onSelectTab = viewModel.buildController::setActiveTab,
            onOpenProblem = { problem ->
                val f = problem.file ?: return@BuildPanelSheet
                viewModel.openProjectFileLocation(
                    relativePath = f,
                    line = problem.line,
                    column = problem.column,
                    targetProjectId = problem.projectId ?: buildPanelState.problemsProjectId
                ) {
                    navigateTo(AppDestination.EDITOR)
                }
            },
            onCancel = viewModel.buildController::cancelActiveFlow,
            onFlashNow = { viewModel.buildController.flashLastBuiltNow(context.contentResolver) },
            onCopiedLog = { viewModel.emitMessage(context.getString(R.string.msg_build_log_copied)) },
            onDismiss = { viewModel.setShowBuildPanel(false) }
        )
    }

    if (showServerAssistant && Engine.bundled(context)) {
        EngineSheet(onDismiss = { viewModel.setShowServerAssistant(false) })
    } else if (showServerAssistant) {
        ServerAssistantSheet(
            serverStatus = buildPanelState.serverStatus,
            idfMotorInstalled = buildPanelState.idfMotorInstalled,
            usbDevices = usbDevices,
            isPairing = buildPanelState.isPairing,
            pairingError = buildPanelState.pairingError,
            onPair = viewModel.buildController::pairWithCode,
            onRetryHealth = { uiScope.launch { viewModel.buildController.refreshHealth() } },
            onNotify = viewModel::emitMessage,
            onDismiss = { viewModel.setShowServerAssistant(false) }
        )
    }

    val menuState by viewModel.menuconfig.state.collectAsStateWithLifecycle()
    if (menuState.phase != MenuPhase.CLOSED) {
        MenuconfigDialog(
            state = menuState,
            onEnter = viewModel.menuconfig::enter,
            onUp = viewModel.menuconfig::up,
            onSet = viewModel.menuconfig::set,
            onSave = viewModel.menuconfig::save,
            onClose = viewModel.menuconfig::close
        )
    }

    if (gitProject != null || showClone) {
        val gitState by gitViewModel.state.collectAsStateWithLifecycle()
        gitProject?.let { project ->
            val flush: suspend () -> Unit = { viewModel.saveDirtyDraftNow() }
            GitDialog(
                projectName = project.name,
                state = gitState,
                onCommit = { message, name, email -> gitViewModel.commit(project.id, message, name, email, flush) },
                onPush = { url, token -> gitViewModel.push(project.id, url, token, flush) },
                onPull = { url, token -> gitViewModel.pull(project.id, url, token, flush) },
                onForgetToken = gitViewModel::forgetToken,
                onDismiss = { gitProject = null }
            )
        }
        if (showClone) {
            CloneDialog(
                state = gitState,
                onClone = { url, token ->
                    gitViewModel.clone(url, token) { id ->
                        viewModel.showProject(id)
                        showClone = false
                        navigateTo(AppDestination.EDITOR)
                    }
                },
                onDismiss = { showClone = false }
            )
        }
    }
}
