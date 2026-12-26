package com.unofficial.mobiglas.phone.bridge

import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.unofficial.mobiglas.phone.data.PhoneConfigRepository
import com.unofficial.mobiglas.phone.data.SecureConnectionStore
import com.unofficial.mobiglas.protocol.BridgeStatus
import com.unofficial.mobiglas.protocol.ConnectionState
import com.unofficial.mobiglas.protocol.DataLayerPaths
import com.unofficial.mobiglas.protocol.MobiGlasConfig
import com.unofficial.mobiglas.protocol.PlayerTelemetrySnapshot
import com.unofficial.mobiglas.protocol.ProtocolJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Receives setting changes and bridge status pings from the Wear OS watch,
 * persists watch-originated config updates, reconciles Play Services bridge state,
 * and replies directly to watch ping requests.
 */
class PhoneConfigSyncListenerService : WearableListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var wearBridge: WearBridgeClient
    private lateinit var configRepo: PhoneConfigRepository
    private lateinit var connectionStore: SecureConnectionStore

    override fun onCreate() {
        super.onCreate()
        wearBridge = WearBridgeClient(applicationContext)
        configRepo = PhoneConfigRepository(applicationContext)
        connectionStore = SecureConnectionStore(applicationContext)

        scope.launch {
            withContext(NonCancellable) {
                reconcilePersistedState()
            }
        }
    }

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        for (event in dataEvents) {
            if (event.type != DataEvent.TYPE_CHANGED) continue
            if (event.dataItem.uri.path != DataLayerPaths.PATH_CONFIG_SYNC) continue
            val map = DataMapItem.fromDataItem(event.dataItem).dataMap
            val json = map.getString(DataLayerPaths.KEY_PAYLOAD_JSON) ?: continue
            val config = runCatching { ProtocolJson.decodeConfig(json.encodeToByteArray()) }.getOrNull()
                ?: continue
            scope.launch {
                withContext(NonCancellable) {
                    configRepo.saveIfNewer(config)
                }
            }
        }
    }

    override fun onMessageReceived(messageEvent: MessageEvent) {
        if (messageEvent.path != DataLayerPaths.PATH_BRIDGE_PING) {
            super.onMessageReceived(messageEvent)
            return
        }

        val sourceNodeId = messageEvent.sourceNodeId
        scope.launch {
            withContext(NonCancellable) {
                val bridgeRunning = TelemetryBridgeService.isRunning.value
                val hasConfig = runCatchingCancellable {
                    connectionStore.connectionFlow.first() != null
                }.getOrDefault(false)
                val config = runCatchingCancellable { configRepo.current() }.getOrDefault(MobiGlasConfig())
                val now = System.currentTimeMillis()

                val snapshot = if (bridgeRunning) {
                    TelemetryBridgeService.latestSnapshot.value
                } else {
                    PlayerTelemetrySnapshot(
                        connectionState = ConnectionState.DISCONNECTED,
                        updatedAtUnixMs = now,
                        statusDetail = "Bridge stopped",
                    )
                }
                val status = BridgeStatus(
                    bridgeRunning = bridgeRunning,
                    pcConfigured = hasConfig,
                    pcConnectionState = if (bridgeRunning) snapshot.connectionState else ConnectionState.DISCONNECTED,
                    statusDetail = if (bridgeRunning) snapshot.statusDetail else "Bridge stopped",
                    updatedAtUnixMs = now,
                )

                wearBridge.sendBridgePingReply(
                    nodeId = sourceNodeId,
                    status = status,
                    snapshot = snapshot,
                    config = config,
                )
                if (!bridgeRunning) {
                    wearBridge.reconcileBridgeState(
                        bridgeRunning = false,
                        pcConfigured = hasConfig,
                        latestSnapshot = snapshot,
                    )
                }
            }
        }
    }

    private suspend fun reconcilePersistedState() {
        val bridgeRunning = TelemetryBridgeService.isRunning.value
        val hasConfig = runCatchingCancellable {
            connectionStore.connectionFlow.first() != null
        }.getOrDefault(false)
        wearBridge.reconcileBridgeState(
            bridgeRunning = bridgeRunning,
            pcConfigured = hasConfig,
            latestSnapshot = TelemetryBridgeService.latestSnapshot.value,
        )
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private inline fun <T> runCatchingCancellable(block: () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
}
