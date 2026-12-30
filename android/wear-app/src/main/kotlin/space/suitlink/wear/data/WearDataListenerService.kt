package space.suitlink.wear.data

import com.google.android.gms.wearable.CapabilityInfo
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import space.suitlink.protocol.DataLayerPaths
import space.suitlink.protocol.ProtocolJson
import space.suitlink.wear.complications.ComplicationRefreshCoordinator
import space.suitlink.wear.widget.WidgetRefreshCoordinator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

private inline fun <T> runCatchingCancellable(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (ce: CancellationException) {
        throw ce
    } catch (t: Throwable) {
        Result.failure(t)
    }

/**
 * Sole telemetry and bridge-status ingestion entry point on the Wear OS watch.
 * Receives live 1-2 Hz messages, bridge status, capabilities, node disconnects, and
 * throttled background snapshots strictly from the paired Android Phone Companion
 * over the Wear OS Data Layer API.
 */
class WearDataListenerService : WearableListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onMessageReceived(messageEvent: MessageEvent) {
        val path = messageEvent.path
        val data = messageEvent.data

        when (path) {
            DataLayerPaths.PATH_TELEMETRY_LIVE,
            DataLayerPaths.PATH_TELEMETRY_SNAPSHOT -> {
                val snapshot = runCatching { ProtocolJson.decodeSnapshot(data) }.getOrNull() ?: return
                val persist = path == DataLayerPaths.PATH_TELEMETRY_SNAPSHOT
                scope.launch {
                    WearTelemetryRepository.onLiveSnapshotReceived(applicationContext, snapshot, persistToDisk = persist)
                    val latest = WearTelemetryRepository.liveSnapshot.value
                    val cfg = WearTelemetryRepository.readConfig(applicationContext)
                    HazardHapticController.evaluate(applicationContext, latest, cfg.alertConfig)
                    ComplicationRefreshCoordinator.maybeRequestRefresh(applicationContext, latest)
                    if (persist || !latest.isLiveInGame) {
                        WidgetRefreshCoordinator.maybeRequestRefresh(applicationContext, latest)
                    }
                }
            }
            DataLayerPaths.PATH_BRIDGE_STATUS -> {
                val status = runCatching { ProtocolJson.decodeBridgeStatus(data) }.getOrNull() ?: return
                scope.launch {
                    WearTelemetryRepository.onBridgeStatusReceived(
                        context = applicationContext,
                        status = status,
                        phoneReachable = true,
                        fromLiveMessage = true,
                    )
                    val latest = WearTelemetryRepository.liveSnapshot.value
                    ComplicationRefreshCoordinator.maybeRequestRefresh(applicationContext, latest)
                    WidgetRefreshCoordinator.maybeRequestRefresh(applicationContext, latest)
                }
            }
            DataLayerPaths.PATH_CONFIG_SYNC -> {
                val config = runCatching { ProtocolJson.decodeConfig(data) }.getOrNull() ?: return
                scope.launch {
                    WearTelemetryRepository.saveIncomingConfigIfNewer(applicationContext, config)
                    WidgetRefreshCoordinator.maybeRequestRefresh(
                        applicationContext,
                        WearTelemetryRepository.liveSnapshot.value,
                        force = true,
                    )
                }
            }
        }
    }

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        val changes = buildList {
            for (event in dataEvents) {
                if (event.type != DataEvent.TYPE_CHANGED) continue
                val path = event.dataItem.uri.path ?: continue
                val json = DataMapItem.fromDataItem(event.dataItem).dataMap
                    .getString(DataLayerPaths.KEY_PAYLOAD_JSON) ?: continue
                add(path to json)
            }
        }

        for ((path, json) in changes) {
            when (path) {
                DataLayerPaths.PATH_BRIDGE_STATUS -> {
                    val status = runCatching { ProtocolJson.decodeBridgeStatus(json.encodeToByteArray()) }
                        .getOrNull() ?: continue
                    scope.launch {
                        WearTelemetryRepository.onBridgeStatusReceived(
                            context = applicationContext,
                            status = status,
                            phoneReachable = true,
                            fromLiveMessage = false,
                        )
                        val latest = WearTelemetryRepository.liveSnapshot.value
                        ComplicationRefreshCoordinator.maybeRequestRefresh(applicationContext, latest)
                        WidgetRefreshCoordinator.maybeRequestRefresh(applicationContext, latest)
                    }
                }
                DataLayerPaths.PATH_TELEMETRY_SNAPSHOT -> {
                    val snapshot = runCatching { ProtocolJson.decodeSnapshot(json.encodeToByteArray()) }
                        .getOrNull() ?: continue
                    scope.launch {
                        WearTelemetryRepository.onLiveSnapshotReceived(applicationContext, snapshot, persistToDisk = true)
                        val latest = WearTelemetryRepository.liveSnapshot.value
                        val cfg = WearTelemetryRepository.readConfig(applicationContext)
                        HazardHapticController.evaluate(applicationContext, latest, cfg.alertConfig)
                        ComplicationRefreshCoordinator.maybeRequestRefresh(applicationContext, latest)
                        WidgetRefreshCoordinator.maybeRequestRefresh(applicationContext, latest)
                    }
                }
                DataLayerPaths.PATH_CONFIG_SYNC -> {
                    val config = runCatching { ProtocolJson.decodeConfig(json.encodeToByteArray()) }
                        .getOrNull() ?: continue
                    scope.launch {
                        WearTelemetryRepository.saveIncomingConfigIfNewer(applicationContext, config)
                        WidgetRefreshCoordinator.maybeRequestRefresh(
                            applicationContext,
                            WearTelemetryRepository.liveSnapshot.value,
                            force = true,
                        )
                    }
                }
            }
        }
    }

    override fun onCapabilityChanged(capabilityInfo: CapabilityInfo) {
        val capName = capabilityInfo.name
        val hasNodes = capabilityInfo.nodes.isNotEmpty()
        scope.launch {
            WearTelemetryRepository.onCapabilityChanged(
                context = applicationContext,
                capabilityName = capName,
                hasReachableNodes = hasNodes,
            )
            if (capName == DataLayerPaths.CAPABILITY_PHONE_BRIDGE && hasNodes) {
                WearTelemetryRepository.syncWatchFaceInstalledCapability(applicationContext)
                WearTelemetryRepository.refreshBridgeState(applicationContext)
            }
            val latest = WearTelemetryRepository.liveSnapshot.value
            ComplicationRefreshCoordinator.maybeRequestRefresh(applicationContext, latest)
            WidgetRefreshCoordinator.maybeRequestRefresh(applicationContext, latest)
        }
    }

    override fun onPeerConnected(peer: Node) {
        scope.launch {
            WearTelemetryRepository.syncWatchFaceInstalledCapability(applicationContext)
            WearTelemetryRepository.refreshBridgeState(applicationContext)
            val latest = WearTelemetryRepository.liveSnapshot.value
            ComplicationRefreshCoordinator.maybeRequestRefresh(applicationContext, latest)
            WidgetRefreshCoordinator.maybeRequestRefresh(applicationContext, latest)
        }
    }

    override fun onPeerDisconnected(peer: Node) {
        val peerId = peer.id
        scope.launch {
            val remaining = runCatchingCancellable {
                Wearable.getNodeClient(applicationContext).connectedNodes.await().count { it.id != peerId }
            }.getOrDefault(0)
            WearTelemetryRepository.onPeerDisconnected(
                context = applicationContext,
                remainingConnectedNodeCount = remaining,
            )
            val latest = WearTelemetryRepository.liveSnapshot.value
            ComplicationRefreshCoordinator.maybeRequestRefresh(applicationContext, latest)
            WidgetRefreshCoordinator.maybeRequestRefresh(applicationContext, latest)
        }
    }

    override fun onConnectedNodes(nodes: MutableList<Node>) {
        val count = nodes.size
        scope.launch {
            WearTelemetryRepository.onConnectedNodesChanged(
                context = applicationContext,
                connectedNodeCount = count,
            )
            val latest = WearTelemetryRepository.liveSnapshot.value
            ComplicationRefreshCoordinator.maybeRequestRefresh(applicationContext, latest)
            WidgetRefreshCoordinator.maybeRequestRefresh(applicationContext, latest)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
