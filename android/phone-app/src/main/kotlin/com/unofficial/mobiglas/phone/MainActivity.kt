package com.unofficial.mobiglas.phone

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
import com.unofficial.mobiglas.phone.bridge.TelemetryBridgeService
import com.unofficial.mobiglas.phone.bridge.WearBridgeClient
import com.unofficial.mobiglas.phone.data.PhoneConfigRepository
import com.unofficial.mobiglas.phone.data.SecureConnectionStore
import com.unofficial.mobiglas.phone.ui.PhoneCompanionApp
import com.unofficial.mobiglas.phone.ui.PhoneMobiGlasTheme
import com.unofficial.mobiglas.protocol.MobiGlasConfig
import kotlinx.coroutines.delay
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
                        scope.launch { connectionStore.saveConnection(cfg) }
                    },
                    onClearConnection = {
                        scope.launch {
                            TelemetryBridgeService.stop(applicationContext)
                            connectionStore.clearConnection()
                        }
                    },
                    onToggleBridge = { start ->
                        if (start) TelemetryBridgeService.start(applicationContext)
                        else TelemetryBridgeService.stop(applicationContext)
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
}
