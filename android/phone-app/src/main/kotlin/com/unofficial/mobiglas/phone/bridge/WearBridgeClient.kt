package com.unofficial.mobiglas.phone.bridge

import android.content.Context
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.unofficial.mobiglas.protocol.BridgeStatus
import com.unofficial.mobiglas.protocol.ConnectionState
import com.unofficial.mobiglas.protocol.DataLayerPaths
import com.unofficial.mobiglas.protocol.MobiGlasConfig
import com.unofficial.mobiglas.protocol.PlayerTelemetrySnapshot
import com.unofficial.mobiglas.protocol.ProtocolJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await

interface WearDataLayerTransport {
    suspend fun connectedNodeIds(): Set<String>
    suspend fun reachableWatchNodeIds(): Set<String>
    suspend fun sendMessage(nodeId: String, path: String, payload: ByteArray)
    suspend fun putDataItem(path: String, payloadJson: String, updatedAtMs: Long, urgent: Boolean)
    suspend fun addLocalCapability(capability: String)
    suspend fun removeLocalCapability(capability: String)
}

class PlayServicesWearTransport(context: Context) : WearDataLayerTransport {
    private val appContext = context.applicationContext
    private val messageClient = Wearable.getMessageClient(appContext)
    private val dataClient = Wearable.getDataClient(appContext)
    private val capabilityClient = Wearable.getCapabilityClient(appContext)
    private val nodeClient = Wearable.getNodeClient(appContext)

    override suspend fun connectedNodeIds(): Set<String> =
        nodeClient.connectedNodes.await().map { it.id }.toSet()

    override suspend fun reachableWatchNodeIds(): Set<String> {
        val capable = capabilityClient
            .getCapability(DataLayerPaths.CAPABILITY_WEAR_HUD, CapabilityClient.FILTER_REACHABLE)
            .await()
            .nodes
            .map { it.id }
            .toSet()
        return capable.ifEmpty { connectedNodeIds() }
    }

    override suspend fun sendMessage(nodeId: String, path: String, payload: ByteArray) {
        messageClient.sendMessage(nodeId, path, payload).await()
    }

    override suspend fun putDataItem(
        path: String,
        payloadJson: String,
        updatedAtMs: Long,
        urgent: Boolean,
    ) {
        val builder = PutDataMapRequest.create(path).apply {
            dataMap.putString(DataLayerPaths.KEY_PAYLOAD_JSON, payloadJson)
            dataMap.putLong(DataLayerPaths.KEY_UPDATED_AT, updatedAtMs)
        }.asPutDataRequest()
        if (urgent) builder.setUrgent()
        dataClient.putDataItem(builder).await()
    }

    override suspend fun addLocalCapability(capability: String) {
        capabilityClient.addLocalCapability(capability).await()
    }

    override suspend fun removeLocalCapability(capability: String) {
        capabilityClient.removeLocalCapability(capability).await()
    }
}

/**
 * Sole transport path to the Wear OS watch (Wear OS Data Layer API over Bluetooth LE).
 * - Sends 1-2 Hz live snapshots via MessageClient to reachable watch HUD nodes.
 * - Persists background/complication snapshots via DataClient immediately on `connectionState`
 *   transitions, at most every 2 s on intra-state critical deltas, and every 15 s for routine vitals.
 * - Publishes live bridge capability (`CAPABILITY_PHONE_BRIDGE_ACTIVE`) and `BridgeStatus`.
 * - Syncs MobiGlasConfig bidirectionally via DataClient and replies directly to watch pings.
 */
class WearBridgeClient(
    private val transport: WearDataLayerTransport,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    constructor(context: Context) : this(
        transport = PlayServicesWearTransport(context),
    )

    private val writeMutex = Mutex()
    private val nodeCacheMutex = Mutex()
    private var cachedWatchNodes: Set<String> = emptySet()
    private var cachedWatchNodesAtMs: Long = 0L
    private var lastDataWriteMs: Long = 0L
    private var lastSnapshot: PlayerTelemetrySnapshot? = null

    suspend fun connectedWatchCount(): Int =
        runCatchingCancellable { transport.connectedNodeIds().size }.getOrDefault(0)

    private suspend fun getCachedReachableWatchNodes(): Set<String> {
        val now = nowMs()
        nodeCacheMutex.withLock {
            if (cachedWatchNodes.isNotEmpty() && (now - cachedWatchNodesAtMs) < NODE_CACHE_TTL_MS) {
                return cachedWatchNodes
            }
        }
        val fresh = runCatchingCancellable { transport.reachableWatchNodeIds() }.getOrDefault(emptySet())
        nodeCacheMutex.withLock {
            cachedWatchNodes = fresh
            cachedWatchNodesAtMs = nowMs()
        }
        return fresh
    }

    private suspend fun invalidateWatchNodeCache() {
        nodeCacheMutex.withLock {
            cachedWatchNodes = emptySet()
            cachedWatchNodesAtMs = 0L
        }
    }

    suspend fun pushTelemetry(snapshot: PlayerTelemetrySnapshot) {
        val payload = ProtocolJson.encodeSnapshot(snapshot)

        // 1. Live push to active watch nodes via MessageClient (cached node lookup avoids 2 Hz Binder IPCs)
        val nodes = getCachedReachableWatchNodes()
        var sendFailed = false
        for (nodeId in nodes) {
            val result = runCatchingCancellable {
                transport.sendMessage(nodeId, DataLayerPaths.PATH_TELEMETRY_LIVE, payload)
            }
            if (result.isFailure) sendFailed = true
        }
        if (sendFailed) {
            invalidateWatchNodeCache()
        }

        // 2. DataClient snapshot for complications & Wear OS widget
        writeMutex.withLock {
            val now = nowMs()
            if (shouldWriteSnapshotToDataClient(lastSnapshot, snapshot, lastDataWriteMs, now)) {
                runCatchingCancellable {
                    transport.putDataItem(
                        path = DataLayerPaths.PATH_TELEMETRY_SNAPSHOT,
                        payloadJson = payload.decodeToString(),
                        updatedAtMs = now,
                        urgent = true,
                    )
                }
                lastDataWriteMs = now
                lastSnapshot = snapshot
            }
        }
    }

    suspend fun pushBridgeStatus(status: BridgeStatus) {
        val payload = ProtocolJson.encodeBridgeStatus(status)
        val json = payload.decodeToString()
        runCatchingCancellable {
            transport.putDataItem(
                path = DataLayerPaths.PATH_BRIDGE_STATUS,
                payloadJson = json,
                updatedAtMs = status.updatedAtUnixMs,
                urgent = true,
            )
        }
        val nodes = runCatchingCancellable { transport.reachableWatchNodeIds() }.getOrDefault(emptySet())
        for (nodeId in nodes) {
            runCatchingCancellable {
                transport.sendMessage(nodeId, DataLayerPaths.PATH_BRIDGE_STATUS, payload)
            }
        }
    }

    suspend fun setBridgeActiveCapability(active: Boolean) {
        invalidateWatchNodeCache()
        runCatchingCancellable {
            if (active) {
                transport.addLocalCapability(DataLayerPaths.CAPABILITY_PHONE_BRIDGE_ACTIVE)
            } else {
                transport.removeLocalCapability(DataLayerPaths.CAPABILITY_PHONE_BRIDGE_ACTIVE)
            }
        }
    }

    suspend fun sendBridgePingReply(
        nodeId: String,
        status: BridgeStatus,
        snapshot: PlayerTelemetrySnapshot,
        config: MobiGlasConfig,
    ) {
        val statusBytes = ProtocolJson.encodeBridgeStatus(status)
        val snapshotBytes = ProtocolJson.encodeSnapshot(snapshot)
        val configBytes = ProtocolJson.encodeConfig(config)
        runCatchingCancellable {
            transport.sendMessage(nodeId, DataLayerPaths.PATH_BRIDGE_STATUS, statusBytes)
        }
        runCatchingCancellable {
            transport.sendMessage(nodeId, DataLayerPaths.PATH_TELEMETRY_LIVE, snapshotBytes)
        }
        runCatchingCancellable {
            transport.sendMessage(nodeId, DataLayerPaths.PATH_CONFIG_SYNC, configBytes)
        }
    }

    suspend fun reconcileBridgeState(
        bridgeRunning: Boolean,
        pcConfigured: Boolean,
        latestSnapshot: PlayerTelemetrySnapshot,
    ) {
        invalidateWatchNodeCache()
        setBridgeActiveCapability(bridgeRunning)
        val now = nowMs()
        if (!bridgeRunning) {
            val stoppedSnapshot = PlayerTelemetrySnapshot(
                connectionState = ConnectionState.DISCONNECTED,
                updatedAtUnixMs = now,
                statusDetail = "Bridge stopped",
            )
            val stoppedStatus = BridgeStatus(
                bridgeRunning = false,
                pcConfigured = pcConfigured,
                pcConnectionState = ConnectionState.DISCONNECTED,
                statusDetail = "Bridge stopped",
                updatedAtUnixMs = now,
            )
            writeMutex.withLock {
                runCatchingCancellable {
                    transport.putDataItem(
                        path = DataLayerPaths.PATH_TELEMETRY_SNAPSHOT,
                        payloadJson = ProtocolJson.encodeSnapshot(stoppedSnapshot).decodeToString(),
                        updatedAtMs = now,
                        urgent = true,
                    )
                }
                lastDataWriteMs = now
                lastSnapshot = stoppedSnapshot
            }
            pushBridgeStatus(stoppedStatus)
        } else {
            val runningStatus = BridgeStatus(
                bridgeRunning = true,
                pcConfigured = pcConfigured,
                pcConnectionState = latestSnapshot.connectionState,
                statusDetail = latestSnapshot.statusDetail,
                updatedAtUnixMs = now,
            )
            pushBridgeStatus(runningStatus)
        }
    }

    suspend fun pushConfig(config: MobiGlasConfig) {
        val json = ProtocolJson.encodeConfig(config).decodeToString()
        runCatchingCancellable {
            transport.putDataItem(
                path = DataLayerPaths.PATH_CONFIG_SYNC,
                payloadJson = json,
                updatedAtMs = config.updatedAtUnixMs,
                urgent = true,
            )
        }
    }

    companion object {
        const val CRITICAL_DATA_COOLDOWN_MS = 2_000L
        const val ROUTINE_DATA_COOLDOWN_MS = 15_000L
        const val NODE_CACHE_TTL_MS = 5_000L

        /**
         * Pure helper deciding whether [next] contains a semantic bridge status change
         * that warrants urgent DataClient/MessageClient broadcast.
         */
        fun shouldPushBridgeStatus(prev: BridgeStatus?, next: BridgeStatus): Boolean =
            prev == null ||
                prev.bridgeRunning != next.bridgeRunning ||
                prev.pcConfigured != next.pcConfigured ||
                prev.pcConnectionState != next.pcConnectionState ||
                prev.statusDetail != next.statusDetail

        /**
         * Pure decision helper determining whether [next] should be flushed to DataClient.
         * - Immediately flushes whenever `connectionState` changes (including initial snapshot).
         * - Applies a 2s cooldown for intra-state critical/hazard transitions.
         * - Applies a 15s cooldown for routine vitals updates.
         */
        fun shouldWriteSnapshotToDataClient(
            prev: PlayerTelemetrySnapshot?,
            next: PlayerTelemetrySnapshot,
            lastWriteMs: Long,
            nowMs: Long,
        ): Boolean {
            if (prev == null || prev.connectionState != next.connectionState) {
                return true
            }
            val minWaitMs = if (isIntraStateCriticalDelta(prev, next)) {
                CRITICAL_DATA_COOLDOWN_MS
            } else {
                ROUTINE_DATA_COOLDOWN_MS
            }
            return (nowMs - lastWriteMs) >= minWaitMs
        }

        fun isIntraStateCriticalDelta(
            prev: PlayerTelemetrySnapshot,
            next: PlayerTelemetrySnapshot,
        ): Boolean =
            prev.lifeEventSequence != next.lifeEventSequence ||
                prev.isCriticalHealth != next.isCriticalHealth ||
                prev.isHazardAtmosphere != next.isHazardAtmosphere ||
                prev.isHighRadiation != next.isHighRadiation ||
                prev.crimeStat != next.crimeStat ||
                prev.trackedContract != next.trackedContract

        private inline fun <T> runCatchingCancellable(block: () -> T): Result<T> =
            try {
                Result.success(block())
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Result.failure(t)
            }
    }
}
