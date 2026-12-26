package com.unofficial.mobiglas.wear

import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.lifecycleScope
import androidx.wear.compose.foundation.LocalAmbientModeManager
import androidx.wear.compose.foundation.rememberAmbientModeManager
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Wearable
import com.unofficial.mobiglas.protocol.DataLayerPaths
import com.unofficial.mobiglas.protocol.MobiGlasConfig
import com.unofficial.mobiglas.protocol.ProtocolJson
import com.unofficial.mobiglas.wear.data.WearTelemetryRepository
import com.unofficial.mobiglas.wear.ui.MobiGlasWatchRoot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var refreshJob: Job? = null

    private val capabilityListener = CapabilityClient.OnCapabilityChangedListener { capabilityInfo ->
        val capName = capabilityInfo.name
        val hasNodes = capabilityInfo.nodes.isNotEmpty()
        lifecycleScope.launch(Dispatchers.IO) {
            WearTelemetryRepository.onCapabilityChanged(
                context = applicationContext,
                capabilityName = capName,
                hasReachableNodes = hasNodes,
            )
            if (capName == DataLayerPaths.CAPABILITY_PHONE_BRIDGE && hasNodes) {
                WearTelemetryRepository.refreshBridgeState(applicationContext)
            }
        }
    }

    private val dataListener = DataClient.OnDataChangedListener { dataEvents ->
        val changes = buildList {
            for (event in dataEvents) {
                if (event.type != DataEvent.TYPE_CHANGED) continue
                val path = event.dataItem.uri.path ?: continue
                val json = DataMapItem.fromDataItem(event.dataItem).dataMap
                    .getString(DataLayerPaths.KEY_PAYLOAD_JSON) ?: continue
                add(path to json)
            }
        }
        if (changes.isEmpty()) return@OnDataChangedListener
        lifecycleScope.launch(Dispatchers.IO) {
            for ((path, json) in changes) {
                when (path) {
                    DataLayerPaths.PATH_BRIDGE_STATUS -> {
                        val status = runCatching { ProtocolJson.decodeBridgeStatus(json.encodeToByteArray()) }
                            .getOrNull() ?: continue
                        WearTelemetryRepository.onBridgeStatusReceived(
                            context = applicationContext,
                            status = status,
                            phoneReachable = true,
                            fromLiveMessage = false,
                        )
                    }
                    DataLayerPaths.PATH_TELEMETRY_SNAPSHOT -> {
                        val snapshot = runCatching { ProtocolJson.decodeSnapshot(json.encodeToByteArray()) }
                            .getOrNull() ?: continue
                        WearTelemetryRepository.onLiveSnapshotReceived(
                            context = applicationContext,
                            snapshot = snapshot,
                            persistToDisk = true,
                        )
                    }
                    DataLayerPaths.PATH_CONFIG_SYNC -> {
                        val config = runCatching { ProtocolJson.decodeConfig(json.encodeToByteArray()) }
                            .getOrNull() ?: continue
                        WearTelemetryRepository.saveIncomingConfigIfNewer(applicationContext, config)
                    }
                }
            }
        }
    }

    private val messageListener = MessageClient.OnMessageReceivedListener { messageEvent ->
        val path = messageEvent.path
        val data = messageEvent.data
        lifecycleScope.launch(Dispatchers.IO) {
            when (path) {
                DataLayerPaths.PATH_TELEMETRY_LIVE,
                DataLayerPaths.PATH_TELEMETRY_SNAPSHOT -> {
                    val snapshot = runCatching { ProtocolJson.decodeSnapshot(data) }.getOrNull() ?: return@launch
                    WearTelemetryRepository.onLiveSnapshotReceived(
                        context = applicationContext,
                        snapshot = snapshot,
                        persistToDisk = (path == DataLayerPaths.PATH_TELEMETRY_SNAPSHOT),
                    )
                }
                DataLayerPaths.PATH_BRIDGE_STATUS -> {
                    val status = runCatching { ProtocolJson.decodeBridgeStatus(data) }.getOrNull() ?: return@launch
                    WearTelemetryRepository.onBridgeStatusReceived(
                        context = applicationContext,
                        status = status,
                        phoneReachable = true,
                        fromLiveMessage = true,
                    )
                }
                DataLayerPaths.PATH_CONFIG_SYNC -> {
                    val config = runCatching { ProtocolJson.decodeConfig(data) }.getOrNull() ?: return@launch
                    WearTelemetryRepository.saveIncomingConfigIfNewer(applicationContext, config)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val initialIsLive = WearTelemetryRepository.liveSnapshot.value.isLiveInGame
        setContent {
            val scope = rememberCoroutineScope()
            val ambientManager = rememberAmbientModeManager()
            val configFlow = remember { WearTelemetryRepository.configFlow(applicationContext) }
            val isLiveFlow = remember {
                WearTelemetryRepository.liveSnapshot
                    .map { it.isLiveInGame }
                    .distinctUntilChanged()
            }
            val config by configFlow.collectAsState(initial = MobiGlasConfig())
            val isLiveInGame by isLiveFlow.collectAsState(initial = initialIsLive)
            val onUpdateConfig = remember<((MobiGlasConfig) -> MobiGlasConfig) -> Unit>(scope) {
                { transform ->
                    scope.launch(Dispatchers.IO) {
                        WearTelemetryRepository.updateConfigFromWatch(applicationContext, transform)
                    }
                }
            }

            LaunchedEffect(config.keepScreenOnWhilePlaying, isLiveInGame) {
                if (config.keepScreenOnWhilePlaying && isLiveInGame) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            CompositionLocalProvider(LocalAmbientModeManager provides ambientManager) {
                MobiGlasWatchRoot(
                    snapshotFlow = WearTelemetryRepository.liveSnapshot,
                    bridgeStateFlow = WearTelemetryRepository.bridgeState,
                    config = config,
                    onUpdateConfig = onUpdateConfig,
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        runCatching {
            Wearable.getCapabilityClient(applicationContext).addListener(
                capabilityListener,
                Uri.parse("wear://*/mobiglas_phone_bridge"),
                CapabilityClient.FILTER_PREFIX,
            )
        }
        runCatching {
            Wearable.getDataClient(applicationContext).addListener(
                dataListener,
                Uri.parse("wear://*/mobiglas/"),
                DataClient.FILTER_PREFIX,
            )
        }
        runCatching {
            Wearable.getMessageClient(applicationContext).addListener(
                messageListener,
                Uri.parse("wear://*/mobiglas/"),
                MessageClient.FILTER_PREFIX,
            )
        }
    }

    override fun onResume() {
        super.onResume()
        refreshJob?.cancel()
        refreshJob = lifecycleScope.launch(Dispatchers.IO) {
            WearTelemetryRepository.refreshBridgeState(applicationContext)
        }
    }

    override fun onStop() {
        refreshJob?.cancel()
        refreshJob = null
        runCatching { Wearable.getCapabilityClient(applicationContext).removeListener(capabilityListener) }
        runCatching { Wearable.getDataClient(applicationContext).removeListener(dataListener) }
        runCatching { Wearable.getMessageClient(applicationContext).removeListener(messageListener) }
        super.onStop()
    }
}
