package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WifiTethering
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.model.DownloadStatus
import com.example.data.model.FormatUtils
import com.example.ui.ProbeUiState
import com.example.ui.VenushanViewModel
import com.example.ui.components.FloatingProgressOverlay
import com.example.ui.components.VenushanOpeningSplash
import com.example.ui.screens.BrowserScreen
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.VaultFilesScreen
import com.example.ui.screens.WifiShareScreen
import com.example.ui.theme.VenushanTheme

object VenushanRoutes {
    const val ROUTE_DOWNLOADS = "downloads"
    const val ROUTE_BROWSER = "browser"
    const val ROUTE_VAULT = "vault"
    const val ROUTE_SHARE = "share"
    const val ROUTE_SETTINGS = "settings"
}

private data class NavDestinationItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

class MainActivity : ComponentActivity() {
    private val viewModel: VenushanViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            VenushanTheme(darkTheme = settings.darkMode) {
                VenushanRootApp(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            viewModel.refreshNetworkInfo()
            val cm = getSystemService(CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            val clipText = cm?.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()
            viewModel.onClipboardTextChecked(clipText)
        }
    }

    override fun onDestroy() {
        if (isFinishing) {
            viewModel.clearBrowserSessionAndCacheOnClose()
        }
        super.onDestroy()
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val extracted = when (intent.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        } ?: return

        val urlMatch = Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE)
            .find(extracted)?.value ?: return
        viewModel.inspectUrlForPrompt(urlMatch)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VenushanRootApp(viewModel: VenushanViewModel) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val transferLogs by viewModel.transferLogs.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val totalSpeed by viewModel.totalActiveSpeed.collectAsStateWithLifecycle()
    val speedTestState by viewModel.speedTestState.collectAsStateWithLifecycle()
    val probeState by viewModel.probeState.collectAsStateWithLifecycle()
    val clipboardUrl by viewModel.clipboardDetectedUrl.collectAsStateWithLifecycle()
    val browserMedia by viewModel.browserDetectedMedia.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val conversionBusy by viewModel.conversionBusy.collectAsStateWithLifecycle()
    val wifiState by viewModel.wifiServerState.collectAsStateWithLifecycle()
    val lanDevices by viewModel.discoveredDevices.collectAsStateWithLifecycle()
    val isScanningLan by viewModel.isScanningLan.collectAsStateWithLifecycle()
    val smbProbe by viewModel.smbProbeResult.collectAsStateWithLifecycle()
    val peerSession by viewModel.peerSession.collectAsStateWithLifecycle()
    val peerTelemetry by viewModel.peerTelemetry.collectAsStateWithLifecycle()

    var showSplash by rememberSaveable { mutableStateOf(true) }

    // Request POST_NOTIFICATIONS runtime permission on Android 13+ for lock screen & bar progress
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(statusBanner) {
        val msg = statusBanner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusBanner()
        }
    }

    val navItems = remember {
        listOf(
            NavDestinationItem(VenushanRoutes.ROUTE_DOWNLOADS, "Downloads", Icons.Rounded.Download, Icons.Outlined.Download),
            NavDestinationItem(VenushanRoutes.ROUTE_BROWSER, "Browser", Icons.Rounded.Language, Icons.Outlined.Language),
            NavDestinationItem(VenushanRoutes.ROUTE_VAULT, "Vault", Icons.Rounded.Folder, Icons.Outlined.Folder),
            NavDestinationItem(VenushanRoutes.ROUTE_SHARE, "Wi-Fi Share", Icons.Rounded.WifiTethering, Icons.Outlined.WifiTethering),
            NavDestinationItem(VenushanRoutes.ROUTE_SETTINGS, "Settings", Icons.Rounded.Settings, Icons.Outlined.Settings)
        )
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: VenushanRoutes.ROUTE_DOWNLOADS

    val activeDownloads = remember(downloads) {
        downloads.filter {
            it.status == DownloadStatus.DOWNLOADING ||
                it.status == DownloadStatus.PROBING ||
                it.status == DownloadStatus.MERGING
        }
    }

    val completedDownloads = remember(downloads) {
        downloads.filter { it.status == DownloadStatus.COMPLETED }
    }

    fun navigateSingleTop(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 720.dp

            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    if (currentRoute != VenushanRoutes.ROUTE_BROWSER) {
                        CenterAlignedTopAppBar(
                            title = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.Bolt,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "VENUSHAN DOWNLOADER",
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            },
                            colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                                containerColor = MaterialTheme.colorScheme.background
                            )
                        )
                    }
                },
                bottomBar = {
                    if (!useRail) {
                        NavigationBar {
                            navItems.forEach { item ->
                                val selected = currentRoute == item.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateSingleTop(item.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                            contentDescription = item.label
                                        )
                                    },
                                    label = { Text(item.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    modifier = Modifier.testTag("nav_${item.route}")
                                )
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
                        NavigationRail {
                            Spacer(modifier = Modifier.height(8.dp))
                            navItems.forEach { item ->
                                val selected = currentRoute == item.route
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateSingleTop(item.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                            contentDescription = item.label
                                        )
                                    },
                                    label = { Text(item.label) }
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                        NavHost(
                            navController = navController,
                            startDestination = VenushanRoutes.ROUTE_DOWNLOADS,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            composable(VenushanRoutes.ROUTE_DOWNLOADS) {
                                DownloadsScreen(
                                    downloads = downloads,
                                    totalSpeed = totalSpeed,
                                    speedTestState = speedTestState,
                                    turboEnabled = settings.turboMode,
                                    maxSegments = settings.maxSegments,
                                    probeState = probeState,
                                    onToggleSpeedTest = viewModel::toggleSpeedTest,
                                    onInspectUrl = viewModel::inspectUrlForPrompt,
                                    onPause = viewModel::pauseDownload,
                                    onResume = viewModel::resumeDownload,
                                    onDelete = viewModel::deleteDownload,
                                    onOpenFile = { entity ->
                                        val openIntent = viewModel.openFileWithSystemApp(entity)
                                        if (openIntent != null) {
                                            runCatching { context.startActivity(openIntent) }
                                        }
                                    },
                                    onClearCompleted = viewModel::clearCompletedDownloads
                                )
                            }

                            composable(VenushanRoutes.ROUTE_BROWSER) {
                                BrowserScreen(
                                    viewModel = viewModel,
                                    detectedMedia = browserMedia,
                                    onMediaDetected = viewModel::reportBrowserDetectedMedia,
                                    onClearDetectedMedia = viewModel::clearBrowserDetectedMedia,
                                    onInspectCurrentPage = viewModel::inspectUrlForPrompt,
                                    onDownloadCandidate = { url, name ->
                                        viewModel.confirmAndStartDownload(url, name)
                                        navigateSingleTop(VenushanRoutes.ROUTE_DOWNLOADS)
                                    }
                                )
                            }

                            composable(VenushanRoutes.ROUTE_VAULT) {
                                VaultFilesScreen(
                                    downloads = downloads,
                                    conversionBusy = conversionBusy,
                                    onOpenFile = { entity ->
                                        val openIntent = viewModel.openFileWithSystemApp(entity)
                                        if (openIntent != null) {
                                            runCatching { context.startActivity(openIntent) }
                                        }
                                    },
                                    onConvertFile = viewModel::convertFile,
                                    onDeleteFile = viewModel::deleteDownload,
                                    onImportUri = viewModel::addPickedUriToShareAndVault
                                )
                            }

                            composable(VenushanRoutes.ROUTE_SHARE) {
                                WifiShareScreen(
                                    serverState = wifiState,
                                    discoveredDevices = lanDevices,
                                    isScanning = isScanningLan,
                                    smbProbeResult = smbProbe,
                                    peerSession = peerSession,
                                    peerTelemetry = peerTelemetry,
                                    completedDownloads = completedDownloads,
                                    transferLogs = transferLogs,
                                    onToggleServer = viewModel::toggleWifiShareServer,
                                    onRegeneratePin = viewModel::regenerateSharePin,
                                    onPickFileToShare = viewModel::addPickedUriToShareAndVault,
                                    onScanNetwork = viewModel::scanLanDevices,
                                    onProbeSmbHost = viewModel::probeSmbHost,
                                    onConnectPeer = viewModel::connectToVenushanPeer,
                                    onDownloadPeerFile = viewModel::downloadFromConnectedPeer,
                                    onSendToPeer = viewModel::sendLocalFileToPeer
                                )
                            }

                            composable(VenushanRoutes.ROUTE_SETTINGS) {
                                SettingsScreen(
                                    settings = settings,
                                    onToggleDarkMode = viewModel::setDarkMode,
                                    onSetMaxSegments = viewModel::setMaxSegments,
                                    onSetMaxConcurrent = viewModel::setMaxConcurrent,
                                    onToggleTurboMode = viewModel::setTurboMode,
                                    onSetSpeedLimit = viewModel::setSpeedLimitKbps,
                                    onToggleOvenBell = viewModel::setOvenBellEnabled,
                                    onTestOvenBell = viewModel::testOvenBellSound,
                                    onToggleClipboardDetect = viewModel::setClipboardAutoDetect,
                                    onToggleWifiOnly = viewModel::setWifiOnly,
                                    onToggleSha256 = viewModel::setAutoSha256,
                                    onToggleExportPublic = viewModel::setExportPublic
                                )
                            }
                        }

                        // Persistent Floating Progress Bar Overlay across screens
                        FloatingProgressOverlay(
                            activeDownloads = activeDownloads,
                            totalSpeed = totalSpeed,
                            onPauseAll = viewModel::pauseAllDownloads,
                            onTapOpenDownloads = { navigateSingleTop(VenushanRoutes.ROUTE_DOWNLOADS) },
                            modifier = Modifier.align(Alignment.BottomCenter)
                        )
                    }
                }
            }
        }

        // Clipboard Media Link Auto-Detect Prompt
        clipboardUrl?.let { clipUrl ->
            AlertDialog(
                onDismissRequest = viewModel::dismissClipboardPrompt,
                title = { Text("Media Link Detected") },
                text = {
                    Column {
                        Text("Copied URL found in clipboard. Want to inspect & download with Venushan Turbo Engine?")
                        Spacer(modifier = Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = clipUrl,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            viewModel.dismissClipboardPrompt()
                            viewModel.inspectUrlForPrompt(clipUrl)
                        }
                    ) {
                        Text("Download")
                    }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::dismissClipboardPrompt) {
                        Text("Ignore")
                    }
                }
            )
        }

        // Probed Media Confirmation Dialog (URL / Social / Browser Intent)
        when (val st = probeState) {
            is ProbeUiState.Ready -> {
                var selectedIdx by remember(st.info) { mutableIntStateOf(0) }
                val activeCandidate = st.info.extractedAlternatives.getOrNull(selectedIdx)
                var editedName by remember(st.info, selectedIdx) {
                    mutableStateOf(activeCandidate?.title?.ifBlank { null } ?: st.info.fileName)
                }
                val resolvedTargetUrl = activeCandidate?.url ?: st.info.resolvedUrl
                val resolvedUa = activeCandidate?.customUserAgent?.ifBlank { null } ?: st.info.customUserAgent
                val resolvedRef = activeCandidate?.customReferer?.ifBlank { null } ?: st.info.customReferer
                val selectedStreams by remember(settings.maxSegments, st.info) {
                    mutableIntStateOf(if (st.info.supportsRanges) settings.maxSegments else 1)
                }

                AlertDialog(
                    onDismissRequest = viewModel::dismissProbePrompt,
                    title = { Text("Ready to Download") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Source: ${st.info.sourcePlatform} • ${FormatUtils.formatBytes(activeCandidate?.estimatedBytes?.takeIf { it > 0L } ?: st.info.contentLength)}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = if (st.info.supportsRanges) "Multi-Segment Turbo Supported"
                                else "Single-Stream High-Speed Transfer",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            OutlinedTextField(
                                value = editedName,
                                onValueChange = { editedName = it },
                                label = { Text("File Name") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (st.info.extractedAlternatives.isNotEmpty()) {
                                Text(
                                    text = "Select Quality / Format (${st.info.extractedAlternatives.size}):",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                st.info.extractedAlternatives.take(5).forEachIndexed { idx, alt ->
                                    val chosen = idx == selectedIdx
                                    Surface(
                                        onClick = { selectedIdx = idx },
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (chosen) MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "${if (chosen) "✓ " else ""}${alt.qualityLabel}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (chosen) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                        )
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                viewModel.confirmAndStartDownload(
                                    url = resolvedTargetUrl,
                                    customFileName = editedName,
                                    segments = selectedStreams,
                                    customUserAgent = resolvedUa,
                                    customReferer = resolvedRef
                                )
                                navigateSingleTop(VenushanRoutes.ROUTE_DOWNLOADS)
                            },
                            modifier = Modifier.testTag("confirm_probe_download")
                        ) {
                            Text("Start Turbo")
                        }
                    },
                    dismissButton = {
                        OutlinedButton(onClick = viewModel::dismissProbePrompt) {
                            Text("Cancel")
                        }
                    }
                )
            }

            is ProbeUiState.Error -> {
                AlertDialog(
                    onDismissRequest = viewModel::dismissProbePrompt,
                    title = { Text("Probe Failed") },
                    text = { Text(st.message) },
                    confirmButton = {
                        Button(onClick = viewModel::dismissProbePrompt) { Text("OK") }
                    }
                )
            }

            else -> Unit
        }

        // Kinetic App-Opening "VENUSHAN" Splash Animation
        AnimatedVisibility(
            visible = showSplash,
            exit = fadeOut()
        ) {
            VenushanOpeningSplash(onSplashFinished = { showSplash = false })
        }
    }
}
