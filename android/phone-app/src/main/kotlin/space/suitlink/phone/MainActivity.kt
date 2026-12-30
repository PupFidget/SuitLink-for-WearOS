package space.suitlink.phone

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import space.suitlink.phone.bridge.ConnectionProbeResult
import space.suitlink.phone.bridge.DiscoveryState
import space.suitlink.phone.bridge.LanServerScanner
import space.suitlink.phone.bridge.TelemetryBridgeService
import space.suitlink.phone.bridge.WatchInstallLaunchResult
import space.suitlink.phone.bridge.WatchInstallManager
import space.suitlink.phone.bridge.WatchInstallStatus
import space.suitlink.phone.bridge.WearBridgeClient
import space.suitlink.phone.data.PhoneConfigRepository
import space.suitlink.phone.data.SecureConnectionStore
import space.suitlink.phone.ui.PhoneCompanionApp
import space.suitlink.phone.ui.PhoneSuitLinkTheme
import space.suitlink.protocol.GameConnectionConfig
import space.suitlink.protocol.SuitLinkConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )

        val connectionStore = SecureConnectionStore(applicationContext)
        val configRepo = PhoneConfigRepository(applicationContext)
        val wearBridge = WearBridgeClient(applicationContext)
        val watchInstallManager = WatchInstallManager(applicationContext)
        val serverScanner = LanServerScanner(applicationContext)

        setContent {
            val scope = rememberCoroutineScope()
            val lifecycleOwner = LocalLifecycleOwner.current
            val connection by connectionStore.connectionFlow.collectAsState(initial = null)
            val config by configRepo.configFlow.collectAsState(initial = SuitLinkConfig())
            val bridgeRunning by TelemetryBridgeService.isRunning.collectAsState()
            var watchInstallStatus by remember { mutableStateOf(WatchInstallStatus()) }

            LaunchedEffect(Unit) {
                val hasConfig = withContext(Dispatchers.IO) {
                    runCatching { connectionStore.connectionFlow.first() != null }.getOrDefault(false)
                }
                withContext(Dispatchers.IO) {
                    wearBridge.reconcileBridgeState(
                        bridgeRunning = TelemetryBridgeService.isRunning.value,
                        pcConfigured = hasConfig,
                        latestSnapshot = TelemetryBridgeService.latestSnapshot.value,
                    )
                }
            }

            LaunchedEffect(lifecycleOwner) {
                lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    while (true) {
                        watchInstallStatus = withContext(Dispatchers.IO) { watchInstallManager.queryStatus() }
                        delay(5_000L)
                    }
                }
            }

            val onSaveConnection = remember<(GameConnectionConfig) -> Unit>(scope, connectionStore, wearBridge) {
                { cfg ->
                    scope.launch(Dispatchers.IO) {
                        connectionStore.saveConnection(cfg)
                        if (TelemetryBridgeService.isRunning.value) {
                            TelemetryBridgeService.reload(applicationContext)
                        } else {
                            wearBridge.reconcileBridgeState(
                                bridgeRunning = false,
                                pcConfigured = true,
                                latestSnapshot = TelemetryBridgeService.latestSnapshot.value,
                            )
                        }
                    }
                }
            }
            val onClearConnection = remember<() -> Unit>(scope, connectionStore, wearBridge) {
                {
                    scope.launch(Dispatchers.IO) {
                        TelemetryBridgeService.stop(applicationContext)
                        connectionStore.clearConnection()
                        wearBridge.reconcileBridgeState(
                            bridgeRunning = false,
                            pcConfigured = false,
                            latestSnapshot = TelemetryBridgeService.latestSnapshot.value,
                        )
                    }
                }
            }
            val onToggleBridge = remember<(Boolean) -> Unit> {
                { start ->
                    if (start) {
                        requestNotificationPermissionIfNeeded()
                        TelemetryBridgeService.start(applicationContext)
                    } else {
                        TelemetryBridgeService.stop(applicationContext)
                    }
                }
            }
            val onTestConnection = remember<suspend (GameConnectionConfig) -> ConnectionProbeResult> {
                { cfg -> TelemetryBridgeService.testConnection(applicationContext, cfg) }
            }
            val onDiscoverServers = remember<(Int) -> Flow<DiscoveryState>>(serverScanner) {
                { port -> serverScanner.discover(port) }
            }
            val onUpdateConfig = remember<((SuitLinkConfig) -> SuitLinkConfig) -> Unit>(scope, configRepo, wearBridge) {
                { transform ->
                    scope.launch(Dispatchers.IO) {
                        val next = configRepo.update(transform)
                        wearBridge.pushConfig(next)
                    }
                }
            }

            val onInstallWearApp = remember<suspend () -> WatchInstallLaunchResult>(watchInstallManager, watchInstallStatus) {
                { withContext(Dispatchers.IO) { watchInstallManager.promptInstallWearApp(watchInstallStatus) } }
            }
            val onInstallWatchFace = remember<suspend () -> WatchInstallLaunchResult>(watchInstallManager, watchInstallStatus) {
                { withContext(Dispatchers.IO) { watchInstallManager.promptInstallWatchFace(watchInstallStatus) } }
            }
            val onRefreshWatchStatus = remember<() -> Unit>(scope, watchInstallManager) {
                {
                    scope.launch {
                        watchInstallStatus = withContext(Dispatchers.IO) { watchInstallManager.queryStatus() }
                    }
                }
            }

            PhoneSuitLinkTheme(config = config) {
                PhoneCompanionApp(
                    connection = connection,
                    bridgeRunning = bridgeRunning,
                    connectedWatches = watchInstallStatus.connectedCount,
                    snapshotFlow = TelemetryBridgeService.latestSnapshot,
                    config = config,
                    onSaveConnection = onSaveConnection,
                    onClearConnection = onClearConnection,
                    onToggleBridge = onToggleBridge,
                    onUpdateConfig = onUpdateConfig,
                    onTestConnection = onTestConnection,
                    onDiscoverServers = onDiscoverServers,
                    watchInstallStatus = watchInstallStatus,
                    onInstallWearApp = onInstallWearApp,
                    onInstallWatchFace = onInstallWatchFace,
                    onRefreshWatchStatus = onRefreshWatchStatus,
                )
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                requestPermissions(
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    REQUEST_CODE_POST_NOTIFICATIONS,
                )
            }
        }
    }

    private companion object {
        const val REQUEST_CODE_POST_NOTIFICATIONS = 1001
    }
}
