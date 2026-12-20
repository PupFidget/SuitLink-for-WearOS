package com.unofficial.mobiglas.phone.bridge

import android.content.Context
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.unofficial.mobiglas.protocol.DataLayerPaths
import com.unofficial.mobiglas.protocol.MobiGlasConfig
import com.unofficial.mobiglas.protocol.PlayerTelemetrySnapshot
import com.unofficial.mobiglas.protocol.ProtocolJson
import kotlinx.coroutines.tasks.await

/**
 * Sole transport path to the Wear OS watch (Wear OS Data Layer API over Bluetooth LE).
 * - Sends 1-2 Hz live snapshots via MessageClient to reachable watch HUD nodes.
 * - Persists background/complication snapshots via DataClient at most every 15 s (or 2 s on critical transitions).
 * - Syncs MobiGlasConfig bidirectionally via DataClient.
 */
class WearBridgeClient(context: Context) {

    private val messageClient = Wearable.getMessageClient(context)
    private val dataClient = Wearable.getDataClient(context)
    private val capabilityClient = Wearable.getCapabilityClient(context)
    private val nodeClient = Wearable.getNodeClient(context)

    private var lastDataWriteMs: Long = 0L
    private var lastSnapshot: PlayerTelemetrySnapshot? = null

    suspend fun connectedWatchCount(): Int = runCatching {
        nodeClient.connectedNodes.await().size
    }.getOrDefault(0)

    suspend fun pushTelemetry(snapshot: PlayerTelemetrySnapshot) {
        val payload = ProtocolJson.encodeSnapshot(snapshot)

        // 1. Live push to active watch nodes via MessageClient (low overhead, no persistent write)
        val nodes = runCatching {
            val capable = capabilityClient
                .getCapability(DataLayerPaths.CAPABILITY_WEAR_HUD, CapabilityClient.FILTER_REACHABLE)
                .await()
                .nodes
            if (capable.isNotEmpty()) capable else nodeClient.connectedNodes.await().toSet()
        }.getOrDefault(emptySet())

        for (node in nodes) {
            runCatching {
                messageClient.sendMessage(node.id, DataLayerPaths.PATH_TELEMETRY_LIVE, payload).await()
            }
        }

        // 2. Throttled DataClient snapshot for complications & Wear OS widget
        val now = System.currentTimeMillis()
        val critical = isCriticalDelta(lastSnapshot, snapshot)
        val minWaitMs = if (critical) 2_000L else 15_000L
        if (now - lastDataWriteMs >= minWaitMs) {
            val req = PutDataMapRequest.create(DataLayerPaths.PATH_TELEMETRY_SNAPSHOT).apply {
                dataMap.putString(DataLayerPaths.KEY_PAYLOAD_JSON, payload.decodeToString())
                dataMap.putLong(DataLayerPaths.KEY_UPDATED_AT, now)
            }.asPutDataRequest().setUrgent()

            runCatching { dataClient.putDataItem(req).await() }
            lastDataWriteMs = now
            lastSnapshot = snapshot
        }
    }

    suspend fun pushConfig(config: MobiGlasConfig) {
        val json = ProtocolJson.encodeConfig(config).decodeToString()
        val req = PutDataMapRequest.create(DataLayerPaths.PATH_CONFIG_SYNC).apply {
            dataMap.putString(DataLayerPaths.KEY_PAYLOAD_JSON, json)
            dataMap.putLong(DataLayerPaths.KEY_UPDATED_AT, config.updatedAtUnixMs)
        }.asPutDataRequest().setUrgent()
        runCatching { dataClient.putDataItem(req).await() }
    }

    private fun isCriticalDelta(
        prev: PlayerTelemetrySnapshot?,
        next: PlayerTelemetrySnapshot,
    ): Boolean {
        if (prev == null) return true
        return prev.connectionState != next.connectionState ||
            prev.lifeEventSequence != next.lifeEventSequence ||
            prev.isCriticalHealth != next.isCriticalHealth ||
            prev.isHazardAtmosphere != next.isHazardAtmosphere ||
            prev.isHighRadiation != next.isHighRadiation ||
            prev.crimeStat != next.crimeStat ||
            prev.trackedContract != next.trackedContract
    }
}
