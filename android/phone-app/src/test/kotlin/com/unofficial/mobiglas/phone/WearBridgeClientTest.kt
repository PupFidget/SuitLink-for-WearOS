package com.unofficial.mobiglas.phone

import com.unofficial.mobiglas.phone.bridge.WearBridgeClient
import com.unofficial.mobiglas.phone.bridge.WearDataLayerTransport
import com.unofficial.mobiglas.protocol.BridgeStatus
import com.unofficial.mobiglas.protocol.ConnectionState
import com.unofficial.mobiglas.protocol.DataLayerPaths
import com.unofficial.mobiglas.protocol.MobiGlasConfig
import com.unofficial.mobiglas.protocol.PlayerTelemetrySnapshot
import com.unofficial.mobiglas.protocol.ProtocolJson
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WearBridgeClientTest {

    private data class SentMessage(val nodeId: String, val path: String, val payload: ByteArray)
    private data class PutItem(val path: String, val payloadJson: String, val updatedAtMs: Long, val urgent: Boolean)

    private class FakeTransport(
        var watchNodes: Set<String> = setOf("watch-1"),
    ) : WearDataLayerTransport {
        val sentMessages = mutableListOf<SentMessage>()
        val putItems = mutableListOf<PutItem>()
        val addedCapabilities = mutableListOf<String>()
        val removedCapabilities = mutableListOf<String>()

        override suspend fun connectedNodeIds(): Set<String> = watchNodes
        override suspend fun reachableWatchNodeIds(): Set<String> = watchNodes

        override suspend fun sendMessage(nodeId: String, path: String, payload: ByteArray) {
            sentMessages.add(SentMessage(nodeId, path, payload))
        }

        override suspend fun putDataItem(path: String, payloadJson: String, updatedAtMs: Long, urgent: Boolean) {
            putItems.add(PutItem(path, payloadJson, updatedAtMs, urgent))
        }

        override suspend fun addLocalCapability(capability: String) {
            addedCapabilities.add(capability)
        }

        override suspend fun removeLocalCapability(capability: String) {
            removedCapabilities.add(capability)
        }
    }

    @Test
    fun shouldWriteSnapshotToDataClientFlushesImmediatelyOnStateTransitionAndThrottlesIntraState() {
        val connecting = PlayerTelemetrySnapshot(connectionState = ConnectionState.CONNECTING)
        val disconnected = PlayerTelemetrySnapshot(connectionState = ConnectionState.DISCONNECTED)
        val activeNormal = PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE, healthPct = 95f, breathableAtmosphere = true)
        val activeNormalDelta = activeNormal.copy(healthPct = 90f)
        val activeCriticalDelta = activeNormal.copy(breathableAtmosphere = false)

        assertTrue(WearBridgeClient.shouldWriteSnapshotToDataClient(null, connecting, 0L, 1_000L))
        assertTrue(
            "connectionState transition must bypass 2s cooldown",
            WearBridgeClient.shouldWriteSnapshotToDataClient(connecting, disconnected, 1_000L, 1_050L),
        )
        assertFalse(
            "Intra-state critical delta must wait >= 2000ms",
            WearBridgeClient.shouldWriteSnapshotToDataClient(activeNormal, activeCriticalDelta, 1_000L, 2_999L),
        )
        assertTrue(
            WearBridgeClient.shouldWriteSnapshotToDataClient(activeNormal, activeCriticalDelta, 1_000L, 3_000L),
        )
        assertFalse(
            "Intra-state routine vitals must wait >= 15000ms",
            WearBridgeClient.shouldWriteSnapshotToDataClient(activeNormal, activeNormalDelta, 1_000L, 15_999L),
        )
        assertTrue(
            WearBridgeClient.shouldWriteSnapshotToDataClient(activeNormal, activeNormalDelta, 1_000L, 16_000L),
        )
    }

    @Test
    fun pushTelemetryFlushesDataClientImmediatelyOnConnectingToDisconnectedTransition() = runBlocking {
        var now = 10_000L
        val transport = FakeTransport()
        val client = WearBridgeClient(transport = transport, nowMs = { now })

        val connecting = PlayerTelemetrySnapshot(connectionState = ConnectionState.CONNECTING, updatedAtUnixMs = now)
        client.pushTelemetry(connecting)
        assertEquals(1, transport.putItems.size)
        assertEquals(DataLayerPaths.PATH_TELEMETRY_SNAPSHOT, transport.putItems[0].path)

        // 150ms later, gRPC fails and transitions CONNECTING -> DISCONNECTED
        now = 10_150L
        val disconnected = PlayerTelemetrySnapshot(
            connectionState = ConnectionState.DISCONNECTED,
            updatedAtUnixMs = now,
            statusDetail = "Connection refused on port 2942",
        )
        client.pushTelemetry(disconnected)
        assertEquals(2, transport.putItems.size)
        val decodedStored = ProtocolJson.decodeSnapshot(transport.putItems[1].payloadJson.encodeToByteArray())
        assertEquals(ConnectionState.DISCONNECTED, decodedStored.connectionState)
        assertEquals("Connection refused on port 2942", decodedStored.statusDetail)

        // 100ms later, routine intra-state ACTIVE vitals do NOT write DataClient until 15s
        now = 10_250L
        client.pushTelemetry(PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE, healthPct = 95f))
        assertEquals(3, transport.putItems.size)
        now = 12_000L
        client.pushTelemetry(PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE, healthPct = 94f))
        assertEquals(3, transport.putItems.size)
        assertEquals(4, transport.sentMessages.count { it.path == DataLayerPaths.PATH_TELEMETRY_LIVE })
    }

    @Test
    fun bridgeStatusCapabilitiesPingReplyAndReconcileInvokeExpectedTransportCalls() = runBlocking {
        var now = 50_000L
        val transport = FakeTransport(watchNodes = setOf("watch-a", "watch-b"))
        val client = WearBridgeClient(transport = transport, nowMs = { now })

        client.setBridgeActiveCapability(true)
        assertEquals(listOf(DataLayerPaths.CAPABILITY_PHONE_BRIDGE_ACTIVE), transport.addedCapabilities)

        val status = BridgeStatus(
            bridgeRunning = true,
            pcConfigured = true,
            pcConnectionState = ConnectionState.CONNECTING,
            statusDetail = "Connecting to 192.168.1.50:2942...",
            updatedAtUnixMs = now,
        )
        client.pushBridgeStatus(status)
        assertEquals(1, transport.putItems.size)
        assertEquals(DataLayerPaths.PATH_BRIDGE_STATUS, transport.putItems[0].path)
        assertTrue(transport.putItems[0].urgent)
        assertEquals(2, transport.sentMessages.count { it.path == DataLayerPaths.PATH_BRIDGE_STATUS })

        val snap = PlayerTelemetrySnapshot(connectionState = ConnectionState.CONNECTING, updatedAtUnixMs = now)
        val cfg = MobiGlasConfig(updatedAtUnixMs = now)
        client.sendBridgePingReply("watch-a", status, snap, cfg)
        val replyPaths = transport.sentMessages.filter { it.nodeId == "watch-a" }.takeLast(3).map { it.path }
        assertEquals(
            listOf(
                DataLayerPaths.PATH_BRIDGE_STATUS,
                DataLayerPaths.PATH_TELEMETRY_LIVE,
                DataLayerPaths.PATH_CONFIG_SYNC,
            ),
            replyPaths,
        )

        now = 51_000L
        client.reconcileBridgeState(
            bridgeRunning = false,
            pcConfigured = true,
            latestSnapshot = PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE),
        )
        assertEquals(listOf(DataLayerPaths.CAPABILITY_PHONE_BRIDGE_ACTIVE), transport.removedCapabilities)
        val lastSnapshotItem = transport.putItems.last { it.path == DataLayerPaths.PATH_TELEMETRY_SNAPSHOT }
        assertEquals(
            ConnectionState.DISCONNECTED,
            ProtocolJson.decodeSnapshot(lastSnapshotItem.payloadJson.encodeToByteArray()).connectionState,
        )
        val lastStatusItem = transport.putItems.last { it.path == DataLayerPaths.PATH_BRIDGE_STATUS }
        assertFalse(ProtocolJson.decodeBridgeStatus(lastStatusItem.payloadJson.encodeToByteArray()).bridgeRunning)
    }

    @Test
    fun shouldPushBridgeStatusSkipsUnchangedHeartbeatsAndFlushesSemanticChanges() {
        val base = BridgeStatus(
            bridgeRunning = true,
            pcConfigured = true,
            pcConnectionState = ConnectionState.ACTIVE,
            statusDetail = null,
            updatedAtUnixMs = 1_000L,
        )
        assertTrue(WearBridgeClient.shouldPushBridgeStatus(null, base))
        assertFalse(
            "Timestamp-only heartbeat must not trigger urgent bridge status push",
            WearBridgeClient.shouldPushBridgeStatus(base, base.copy(updatedAtUnixMs = 1_500L)),
        )
        assertTrue(
            WearBridgeClient.shouldPushBridgeStatus(base, base.copy(pcConnectionState = ConnectionState.INCAPACITATED)),
        )
        assertTrue(
            WearBridgeClient.shouldPushBridgeStatus(base, base.copy(statusDetail = "Timed out")),
        )
        assertTrue(
            WearBridgeClient.shouldPushBridgeStatus(base, base.copy(bridgeRunning = false)),
        )
    }

    @Test
    fun pushTelemetryCachesReachableWatchNodeLookupsWithinFiveSeconds() = runBlocking {
        var now = 1_000L
        var lookupCount = 0
        val countingTransport = object : WearDataLayerTransport {
            override suspend fun connectedNodeIds(): Set<String> = setOf("watch-1")
            override suspend fun reachableWatchNodeIds(): Set<String> {
                lookupCount++
                return setOf("watch-1")
            }
            override suspend fun sendMessage(nodeId: String, path: String, payload: ByteArray) = Unit
            override suspend fun putDataItem(path: String, payloadJson: String, updatedAtMs: Long, urgent: Boolean) = Unit
            override suspend fun addLocalCapability(capability: String) = Unit
            override suspend fun removeLocalCapability(capability: String) = Unit
        }
        val client = WearBridgeClient(transport = countingTransport, nowMs = { now })

        repeat(4) { i ->
            client.pushTelemetry(PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE, sequence = i.toLong()))
            now += 500L
        }
        assertEquals("Four 500ms pushes within 5s should perform only 1 node lookup", 1, lookupCount)

        now += 5_000L
        client.pushTelemetry(PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE, sequence = 5L))
        assertEquals("Lookup should refresh after 5s TTL expires", 2, lookupCount)
    }
}
