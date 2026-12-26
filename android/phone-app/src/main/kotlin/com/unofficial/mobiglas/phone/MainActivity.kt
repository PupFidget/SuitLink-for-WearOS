package com.unofficial.mobiglas.phone

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.unofficial.mobiglas.phone.bridge.TelemetryBridgeService
import com.unofficial.mobiglas.phone.bridge.WearBridgeClient
import com.unofficial.mobiglas.phone.data.PhoneConfigRepository
import com.unofficial.mobiglas.phone.data.SecureConnectionStore
import com.unofficial.mobiglas.phone.ui.PhoneCompanionApp
import com.unofficial.mobiglas.phone.ui.PhoneMobiGlasTheme
import com.unofficial.mobiglas.protocol.MobiGlasConfig
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val connectionStore = SecureConnectionStore(applicationContext)
        val configRepo = PhoneConfigRepository(applicationContext)
        val wearBridge = WearBridgeClient(applicationContext)

        setContent {
            val scope = rememberCoroutineScope()
            val connection by connectionStore.connectionFlow.collectAsState(initial = null)
            val config by configRepo.configFlow.collectAsState(initial = MobiGlasConfig())
            val bridgeRunning by TelemetryBridgeService.isRunning.collectAsState()
            val snapshot by TelemetryBridgeService.latestSnapshot.collectAsState()
            var watchCount by remember { mutableIntStateOf(0) }

            LaunchedEffect(Unit) {
                val hasConfig = runCatching { connectionStore.connectionFlow.first() != null }
                    .getOrDefault(false)
                wearBridge.reconcileBridgeState(
                    bridgeRunning = TelemetryBridgeService.isRunning.value,
                    pcConfigured = hasConfig,
                    latestSnapshot = TelemetryBridgeService.latestSnapshot.value,
                )
                while (true) {
                    watchCount = wearBridge.connectedWatchCount()
                    delay(5_000L)
                }
            }

            PhoneMobiGlasTheme(config = config) {
                PhoneCompanionApp(
                    connection = connection,
                    bridgeRunning = bridgeRunning,
                    connectedWatches = watchCount,
                    snapshot = snapshot,
                    config = config,
                    onSaveConnection = { cfg ->
                        scope.launch {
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
                    },
                    onClearConnection = {
                        scope.launch {
                            TelemetryBridgeService.stop(applicationContext)
                            connectionStore.clearConnection()
                            wearBridge.reconcileBridgeState(
                                bridgeRunning = false,
                                pcConfigured = false,
                                latestSnapshot = TelemetryBridgeService.latestSnapshot.value,
                            )
                        }
                    },
                    onToggleBridge = { start ->
                        if (start) {
                            requestNotificationPermissionIfNeeded()
                            TelemetryBridgeService.start(applicationContext)
                        } else {
                            TelemetryBridgeService.stop(applicationContext)
                        }
                    },
                    onTestConnection = { cfg ->
                        TelemetryBridgeService.testConnection(applicationContext, cfg)
                    },
                    onUpdateConfig = { transform ->
                        scope.launch {
                            val next = configRepo.update(transform)
                            wearBridge.pushConfig(next)
                        }
                    },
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
