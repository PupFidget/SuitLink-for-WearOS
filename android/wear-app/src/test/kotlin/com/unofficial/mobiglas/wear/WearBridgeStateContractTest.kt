package com.unofficial.mobiglas.wear

import android.content.Context
import android.content.ContextWrapper
import com.unofficial.mobiglas.protocol.BridgeStatus
import com.unofficial.mobiglas.protocol.ConnectionState
import com.unofficial.mobiglas.protocol.DataLayerPaths
import com.unofficial.mobiglas.protocol.PlayerTelemetrySnapshot
import com.unofficial.mobiglas.wear.data.WatchBridgeState
import com.unofficial.mobiglas.wear.data.WearTelemetryRepository
import com.unofficial.mobiglas.wear.ui.resolveOfflineStatusText
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class WearBridgeStateContractTest {

    private class FakeWearContext(private val rootDir: File) : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
        override fun getFilesDir(): File = rootDir
    }

    companion object {
        private val sharedTempDir: File = Files.createTempDirectory("wear-bridge-test").toFile().apply {
            deleteOnExit()
        }
        internal val fakeContext: Context = FakeWearContext(sharedTempDir)

        /**
         * Workaround for AndroidX DataStore 1.1.x `File.renameTo` failing on Windows JVM
         * whenever the target `.preferences_pb` file already exists.
         */
        internal fun clearWindowsDataStoreFile() {
            File(sharedTempDir, "datastore/mobiglas_wear_state.preferences_pb").delete()
        }
    }

    @Before
    fun setUp() {
        WearTelemetryRepository.resetForTesting()
        clearWindowsDataStoreFile()
    }

    @Test
    fun resolveWatchBridgeStateAndOfflineUiDoNotFlickerWhileBridgeRunning() {
        // Bridge active via capability + CONNECTING -> DISCONNECTED never drops bridgeRunning or flickers to "Start Bridge on phone"
        val connectingBridge = WearTelemetryRepository.resolveWatchBridgeState(
            phoneReachable = true,
            activeCapabilityPresent = true,
            bridgeStatus = BridgeStatus(
                bridgeRunning = true,
                pcConfigured = true,
                pcConnectionState = ConnectionState.CONNECTING,
                statusDetail = "Connecting to 192.168.1.50:2942...",
                updatedAtUnixMs = 1_000L,
            ),
            latestSnapshot = PlayerTelemetrySnapshot(
                connectionState = ConnectionState.CONNECTING,
                updatedAtUnixMs = 1_000L,
                statusDetail = "Connecting to 192.168.1.50:2942...",
            ),
            capabilityUpdatedAtMs = 1_000L,
        )
        assertTrue(connectingBridge.bridgeRunning)
        assertEquals("BRIDGE ACTIVE" to "Connecting to 192.168.1.50:2942...", resolveOfflineStatusText(connectingBridge, ConnectionState.CONNECTING))

        val afterGrpcRetryFail = WearTelemetryRepository.resolveWatchBridgeState(
            phoneReachable = true,
            activeCapabilityPresent = true,
            bridgeStatus = BridgeStatus(
                bridgeRunning = true,
                pcConfigured = true,
                pcConnectionState = ConnectionState.DISCONNECTED,
                statusDetail = "Connection refused on port 2942",
                updatedAtUnixMs = 1_200L,
            ),
            latestSnapshot = PlayerTelemetrySnapshot(
                connectionState = ConnectionState.DISCONNECTED,
                updatedAtUnixMs = 1_200L,
                statusDetail = "Connection refused on port 2942",
            ),
            capabilityUpdatedAtMs = 1_000L,
        )
        assertTrue("Active bridge must remain running when SC gRPC fails", afterGrpcRetryFail.bridgeRunning)
        assertEquals(
            "BRIDGE ACTIVE" to "Connection refused on port 2942",
            resolveOfflineStatusText(afterGrpcRetryFail, ConnectionState.DISCONNECTED),
        )
    }

    @Test
    fun resolveWatchBridgeStateIgnoresStaleDataWhenPhoneUnreachableAndMapsAllStates() {
        val unreachable = WearTelemetryRepository.resolveWatchBridgeState(
            phoneReachable = false,
            activeCapabilityPresent = true,
            bridgeStatus = BridgeStatus(
                bridgeRunning = true,
                pcConfigured = true,
                pcConnectionState = ConnectionState.ACTIVE,
                statusDetail = "Live",
                updatedAtUnixMs = 5_000L,
            ),
            capabilityUpdatedAtMs = 5_000L,
        )
        assertFalse(unreachable.phoneReachable)
        assertFalse(unreachable.bridgeRunning)
        assertEquals(ConnectionState.DISCONNECTED, unreachable.pcConnectionState)
        assertNull(unreachable.statusDetail)
        assertEquals("PHONE OFFLINE" to "Connect watch to phone", resolveOfflineStatusText(unreachable, ConnectionState.DISCONNECTED))

        // Stopped bridge when phone IS reachable
        val stopped = WearTelemetryRepository.resolveWatchBridgeState(
            phoneReachable = true,
            activeCapabilityPresent = false,
            bridgeStatus = BridgeStatus(bridgeRunning = false, updatedAtUnixMs = 6_000L),
        )
        assertTrue(stopped.phoneReachable)
        assertFalse(stopped.bridgeRunning)
        assertEquals("BRIDGE STOPPED" to "Start Bridge on phone", resolveOfflineStatusText(stopped, ConnectionState.DISCONNECTED))

        // Live stop message overrides stale activeCapabilityPresent
        val liveStopOverride = WearTelemetryRepository.resolveWatchBridgeState(
            phoneReachable = true,
            activeCapabilityPresent = true,
            bridgeStatus = BridgeStatus(bridgeRunning = false, updatedAtUnixMs = 6_000L),
            capabilityUpdatedAtMs = 5_000L,
            statusFromLiveMessage = true,
        )
        assertFalse(liveStopOverride.bridgeRunning)

        // Stale DataClient bridgeRunning=true with updatedAtUnixMs=0 and no active capability is ignored
        val staleZeroTimestamp = WearTelemetryRepository.resolveWatchBridgeState(
            phoneReachable = true,
            activeCapabilityPresent = false,
            bridgeStatus = BridgeStatus(bridgeRunning = true, updatedAtUnixMs = 0L),
        )
        assertFalse(staleZeroTimestamp.bridgeRunning)

        val running = WatchBridgeState(phoneReachable = true, bridgeRunning = true, pcConfigured = true)
        assertEquals("AUTH REQUIRED" to "Check passphrase on phone", resolveOfflineStatusText(running, ConnectionState.UNAUTHENTICATED))
        assertEquals("UPLINK STANDBY" to "Star Citizen in menu", resolveOfflineStatusText(running, ConnectionState.STANDBY_FRONT_END))
        assertEquals("LOADING UNIVERSE" to "Waiting for character...", resolveOfflineStatusText(running, ConnectionState.STANDBY_LOADING))
    }

    @Test
    fun repositoryPreservesBridgeRunningAcrossConnectingAndDisconnectedSnapshots() = runBlocking {
        clearWindowsDataStoreFile()
        WearTelemetryRepository.onCapabilityChanged(
            context = fakeContext,
            capabilityName = DataLayerPaths.CAPABILITY_PHONE_BRIDGE_ACTIVE,
            hasReachableNodes = true,
            observedAtMs = 10_000L,
        )
        assertTrue(WearTelemetryRepository.bridgeState.value.bridgeRunning)

        clearWindowsDataStoreFile()
        WearTelemetryRepository.onLiveSnapshotReceived(
            context = fakeContext,
            snapshot = PlayerTelemetrySnapshot(
                sequence = 1L,
                updatedAtUnixMs = 10_100L,
                connectionState = ConnectionState.CONNECTING,
                statusDetail = "Connecting to 192.168.1.50:2942...",
            ),
            persistToDisk = true,
        )
        assertTrue(WearTelemetryRepository.bridgeState.value.bridgeRunning)
        assertEquals(ConnectionState.CONNECTING, WearTelemetryRepository.bridgeState.value.pcConnectionState)

        clearWindowsDataStoreFile()
        WearTelemetryRepository.onLiveSnapshotReceived(
            context = fakeContext,
            snapshot = PlayerTelemetrySnapshot(
                sequence = 2L,
                updatedAtUnixMs = 10_200L,
                connectionState = ConnectionState.DISCONNECTED,
                statusDetail = "Timed out reaching 192.168.1.50:2942",
            ),
            persistToDisk = true,
        )
        val state = WearTelemetryRepository.bridgeState.value
        assertTrue("DISCONNECTED PC snapshot must not flip bridgeRunning to false", state.bridgeRunning)
        assertEquals(ConnectionState.DISCONNECTED, state.pcConnectionState)
        assertEquals(
            "BRIDGE ACTIVE" to "Timed out reaching 192.168.1.50:2942",
            resolveOfflineStatusText(state, WearTelemetryRepository.liveSnapshot.value.connectionState),
        )
    }

    @Test
    fun repositoryEnforcesOutOfOrderGuardsAndClearsStaleActiveOnStopOrDisconnect() = runBlocking {
        // Start active session
        clearWindowsDataStoreFile()
        WearTelemetryRepository.onCapabilityChanged(
            context = fakeContext,
            capabilityName = DataLayerPaths.CAPABILITY_PHONE_BRIDGE_ACTIVE,
            hasReachableNodes = true,
            observedAtMs = 20_000L,
        )
        clearWindowsDataStoreFile()
        WearTelemetryRepository.onBridgeStatusReceived(
            context = fakeContext,
            status = BridgeStatus(
                bridgeRunning = true,
                pcConfigured = true,
                pcConnectionState = ConnectionState.ACTIVE,
                updatedAtUnixMs = 20_050L,
            ),
            phoneReachable = true,
            fromLiveMessage = true,
        )
        clearWindowsDataStoreFile()
        WearTelemetryRepository.onLiveSnapshotReceived(
            context = fakeContext,
            snapshot = PlayerTelemetrySnapshot(
                sequence = 10L,
                updatedAtUnixMs = 20_100L,
                connectionState = ConnectionState.ACTIVE,
                healthPct = 95f,
                playerName = "PilotAlpha",
            ),
            persistToDisk = true,
        )
        assertEquals(ConnectionState.ACTIVE, WearTelemetryRepository.liveSnapshot.value.connectionState)

        // Out-of-order snapshot (older timestamp & same timestamp with lower sequence) must be ignored
        clearWindowsDataStoreFile()
        WearTelemetryRepository.onLiveSnapshotReceived(
            context = fakeContext,
            snapshot = PlayerTelemetrySnapshot(
                sequence = 99L,
                updatedAtUnixMs = 20_050L,
                connectionState = ConnectionState.DISCONNECTED,
            ),
            persistToDisk = false,
        )
        clearWindowsDataStoreFile()
        WearTelemetryRepository.onLiveSnapshotReceived(
            context = fakeContext,
            snapshot = PlayerTelemetrySnapshot(
                sequence = 9L,
                updatedAtUnixMs = 20_100L,
                connectionState = ConnectionState.DISCONNECTED,
            ),
            persistToDisk = false,
        )
        assertEquals(ConnectionState.ACTIVE, WearTelemetryRepository.liveSnapshot.value.connectionState)
        assertEquals(10L, WearTelemetryRepository.liveSnapshot.value.sequence)

        // Out-of-order BridgeStatus (older timestamp) must be ignored
        clearWindowsDataStoreFile()
        WearTelemetryRepository.onBridgeStatusReceived(
            context = fakeContext,
            status = BridgeStatus(
                bridgeRunning = false,
                updatedAtUnixMs = 20_010L,
            ),
            phoneReachable = true,
            fromLiveMessage = false,
        )
        assertTrue(WearTelemetryRepository.bridgeState.value.bridgeRunning)

        // Explicit live bridge stop overrides capability & clears stale ACTIVE snapshot while preserving playerName
        clearWindowsDataStoreFile()
        WearTelemetryRepository.onBridgeStatusReceived(
            context = fakeContext,
            status = BridgeStatus(
                bridgeRunning = false,
                pcConfigured = true,
                pcConnectionState = ConnectionState.DISCONNECTED,
                statusDetail = "Bridge stopped",
                updatedAtUnixMs = 20_200L,
            ),
            phoneReachable = true,
            fromLiveMessage = true,
        )
        assertFalse(WearTelemetryRepository.bridgeState.value.bridgeRunning)
        assertEquals(ConnectionState.DISCONNECTED, WearTelemetryRepository.liveSnapshot.value.connectionState)
        assertEquals("PilotAlpha", WearTelemetryRepository.liveSnapshot.value.playerName)
        assertEquals(ConnectionState.DISCONNECTED, WearTelemetryRepository.readLatestSnapshot(fakeContext).connectionState)

        // Older ACTIVE snapshot arriving after bridge stop (updatedAt < stopAt) must be rejected
        clearWindowsDataStoreFile()
        WearTelemetryRepository.onLiveSnapshotReceived(
            context = fakeContext,
            snapshot = PlayerTelemetrySnapshot(
                sequence = 50L,
                updatedAtUnixMs = 20_150L,
                connectionState = ConnectionState.ACTIVE,
            ),
            persistToDisk = true,
        )
        assertEquals(ConnectionState.DISCONNECTED, WearTelemetryRepository.liveSnapshot.value.connectionState)

        // Re-activate, then test onConnectedNodesChanged(0) and onPeerDisconnected(0)
        clearWindowsDataStoreFile()
        WearTelemetryRepository.onBridgeStatusReceived(
            context = fakeContext,
            status = BridgeStatus(
                bridgeRunning = true,
                pcConfigured = true,
                pcConnectionState = ConnectionState.ACTIVE,
                updatedAtUnixMs = 30_000L,
            ),
            phoneReachable = true,
            fromLiveMessage = true,
        )
        clearWindowsDataStoreFile()
        WearTelemetryRepository.onLiveSnapshotReceived(
            context = fakeContext,
            snapshot = PlayerTelemetrySnapshot(
                sequence = 1L,
                updatedAtUnixMs = 30_050L,
                connectionState = ConnectionState.ACTIVE,
                playerName = "PilotBeta",
            ),
            persistToDisk = true,
        )
        assertTrue(WearTelemetryRepository.bridgeState.value.bridgeRunning)

        clearWindowsDataStoreFile()
        WearTelemetryRepository.onConnectedNodesChanged(fakeContext, connectedNodeCount = 0, observedAtMs = 30_100L)
        assertFalse(WearTelemetryRepository.bridgeState.value.phoneReachable)
        assertFalse(WearTelemetryRepository.bridgeState.value.bridgeRunning)
        assertEquals(ConnectionState.DISCONNECTED, WearTelemetryRepository.liveSnapshot.value.connectionState)
        assertEquals(ConnectionState.DISCONNECTED, WearTelemetryRepository.readLatestSnapshot(fakeContext).connectionState)

        // Re-activate capability, then disconnect peer
        clearWindowsDataStoreFile()
        WearTelemetryRepository.onCapabilityChanged(
            context = fakeContext,
            capabilityName = DataLayerPaths.CAPABILITY_PHONE_BRIDGE_ACTIVE,
            hasReachableNodes = true,
            observedAtMs = 40_000L,
        )
        assertTrue(WearTelemetryRepository.bridgeState.value.bridgeRunning)
        clearWindowsDataStoreFile()
        WearTelemetryRepository.onPeerDisconnected(fakeContext, remainingConnectedNodeCount = 0, observedAtMs = 40_100L)
        assertFalse(WearTelemetryRepository.bridgeState.value.phoneReachable)
        assertFalse(WearTelemetryRepository.bridgeState.value.bridgeRunning)
        assertEquals(ConnectionState.DISCONNECTED, WearTelemetryRepository.liveSnapshot.value.connectionState)
    }

    @Test
    fun capabilityLossOrderClockSkewDefaultDisconnectAndColdStartReadWorkCleanly() = runBlocking {
        // 1. Capability loss ordering: CAPABILITY_PHONE_BRIDGE(false) then CAPABILITY_PHONE_BRIDGE_ACTIVE(false)
        clearWindowsDataStoreFile()
        WearTelemetryRepository.onCapabilityChanged(fakeContext, DataLayerPaths.CAPABILITY_PHONE_BRIDGE, true, observedAtMs = 1_000L)
        clearWindowsDataStoreFile()
        WearTelemetryRepository.onCapabilityChanged(fakeContext, DataLayerPaths.CAPABILITY_PHONE_BRIDGE_ACTIVE, true, observedAtMs = 1_050L)
        assertTrue(WearTelemetryRepository.bridgeState.value.phoneReachable)
        assertTrue(WearTelemetryRepository.bridgeState.value.bridgeRunning)

        clearWindowsDataStoreFile()
        WearTelemetryRepository.onCapabilityChanged(fakeContext, DataLayerPaths.CAPABILITY_PHONE_BRIDGE, false, observedAtMs = 1_100L)
        clearWindowsDataStoreFile()
        WearTelemetryRepository.onCapabilityChanged(fakeContext, DataLayerPaths.CAPABILITY_PHONE_BRIDGE_ACTIVE, false, observedAtMs = 1_200L)
        assertFalse(WearTelemetryRepository.bridgeState.value.phoneReachable)
        assertFalse(WearTelemetryRepository.bridgeState.value.bridgeRunning)

        // 2. Phone-vs-watch clock skew: watch clock behind phone clock (1_000_100 < 1_005_000)
        WearTelemetryRepository.resetForTesting()
        clearWindowsDataStoreFile()
        WearTelemetryRepository.onCapabilityChanged(fakeContext, DataLayerPaths.CAPABILITY_PHONE_BRIDGE_ACTIVE, true, observedAtMs = 1_000_000L)
        clearWindowsDataStoreFile()
        WearTelemetryRepository.onBridgeStatusReceived(
            context = fakeContext,
            status = BridgeStatus(
                bridgeRunning = true,
                pcConfigured = true,
                pcConnectionState = ConnectionState.ACTIVE,
                updatedAtUnixMs = 1_005_000L,
            ),
            phoneReachable = true,
            fromLiveMessage = true,
            receivedAtWatchMs = 1_000_000L,
        )
        clearWindowsDataStoreFile()
        WearTelemetryRepository.onLiveSnapshotReceived(
            context = fakeContext,
            snapshot = PlayerTelemetrySnapshot(
                sequence = 1L,
                updatedAtUnixMs = 1_005_000L,
                connectionState = ConnectionState.ACTIVE,
            ),
            persistToDisk = true,
        )
        assertEquals(ConnectionState.ACTIVE, WearTelemetryRepository.liveSnapshot.value.connectionState)

        clearWindowsDataStoreFile()
        WearTelemetryRepository.onCapabilityChanged(fakeContext, DataLayerPaths.CAPABILITY_PHONE_BRIDGE_ACTIVE, false, observedAtMs = 1_000_100L)
        assertFalse(WearTelemetryRepository.bridgeState.value.bridgeRunning)
        assertEquals(ConnectionState.DISCONNECTED, WearTelemetryRepository.liveSnapshot.value.connectionState)

        clearWindowsDataStoreFile()
        WearTelemetryRepository.onLiveSnapshotReceived(
            context = fakeContext,
            snapshot = PlayerTelemetrySnapshot(
                sequence = 2L,
                updatedAtUnixMs = 1_005_000L,
                connectionState = ConnectionState.ACTIVE,
            ),
            persistToDisk = true,
        )
        assertEquals(ConnectionState.DISCONNECTED, WearTelemetryRepository.liveSnapshot.value.connectionState)

        // 3. Default observedAtMs on onPeerDisconnected / onConnectedNodesChanged
        WearTelemetryRepository.resetForTesting()
        clearWindowsDataStoreFile()
        WearTelemetryRepository.onCapabilityChanged(fakeContext, DataLayerPaths.CAPABILITY_PHONE_BRIDGE_ACTIVE, true)
        clearWindowsDataStoreFile()
        WearTelemetryRepository.onLiveSnapshotReceived(
            context = fakeContext,
            snapshot = PlayerTelemetrySnapshot(sequence = 1L, connectionState = ConnectionState.ACTIVE),
            persistToDisk = true,
        )
        clearWindowsDataStoreFile()
        WearTelemetryRepository.onPeerDisconnected(fakeContext, remainingConnectedNodeCount = 0)
        assertFalse(WearTelemetryRepository.bridgeState.value.phoneReachable)
        assertFalse(WearTelemetryRepository.bridgeState.value.bridgeRunning)
        assertEquals(ConnectionState.DISCONNECTED, WearTelemetryRepository.liveSnapshot.value.connectionState)
        assertTrue(WearTelemetryRepository.bridgeState.value.updatedAtUnixMs > 0L)

        clearWindowsDataStoreFile()
        WearTelemetryRepository.onCapabilityChanged(fakeContext, DataLayerPaths.CAPABILITY_PHONE_BRIDGE_ACTIVE, true)
        clearWindowsDataStoreFile()
        WearTelemetryRepository.onLiveSnapshotReceived(
            context = fakeContext,
            snapshot = PlayerTelemetrySnapshot(sequence = 2L, connectionState = ConnectionState.ACTIVE),
            persistToDisk = true,
        )
        clearWindowsDataStoreFile()
        WearTelemetryRepository.onConnectedNodesChanged(fakeContext, connectedNodeCount = 0)
        assertFalse(WearTelemetryRepository.bridgeState.value.phoneReachable)
        assertFalse(WearTelemetryRepository.bridgeState.value.bridgeRunning)
        assertEquals(ConnectionState.DISCONNECTED, WearTelemetryRepository.liveSnapshot.value.connectionState)
        assertTrue(WearTelemetryRepository.bridgeState.value.updatedAtUnixMs > 0L)

        // 4. Cold-start readLatestSnapshot after resetForTesting() with !phoneReachable and with phoneReachable && !bridgeRunning
        WearTelemetryRepository.resetForTesting()
        clearWindowsDataStoreFile()
        WearTelemetryRepository.onCapabilityChanged(fakeContext, DataLayerPaths.CAPABILITY_PHONE_BRIDGE_ACTIVE, true, observedAtMs = 50_000L)
        clearWindowsDataStoreFile()
        WearTelemetryRepository.onLiveSnapshotReceived(
            context = fakeContext,
            snapshot = PlayerTelemetrySnapshot(
                sequence = 10L,
                updatedAtUnixMs = 50_050L,
                connectionState = ConnectionState.ACTIVE,
                playerName = "ColdPilot",
            ),
            persistToDisk = true,
        )
        clearWindowsDataStoreFile()
        WearTelemetryRepository.onConnectedNodesChanged(fakeContext, connectedNodeCount = 0, observedAtMs = 50_100L)
        WearTelemetryRepository.resetForTesting()
        val coldUnreachable = WearTelemetryRepository.readLatestSnapshot(fakeContext)
        assertEquals(ConnectionState.DISCONNECTED, coldUnreachable.connectionState)
        assertEquals("ColdPilot", coldUnreachable.playerName)

        clearWindowsDataStoreFile()
        WearTelemetryRepository.onCapabilityChanged(fakeContext, DataLayerPaths.CAPABILITY_PHONE_BRIDGE_ACTIVE, true, observedAtMs = 60_000L)
        clearWindowsDataStoreFile()
        WearTelemetryRepository.onLiveSnapshotReceived(
            context = fakeContext,
            snapshot = PlayerTelemetrySnapshot(
                sequence = 11L,
                updatedAtUnixMs = 60_050L,
                connectionState = ConnectionState.ACTIVE,
                playerName = "ColdPilot",
            ),
            persistToDisk = true,
        )
        clearWindowsDataStoreFile()
        WearTelemetryRepository.onBridgeStatusReceived(
            context = fakeContext,
            status = BridgeStatus(
                bridgeRunning = false,
                pcConfigured = true,
                pcConnectionState = ConnectionState.DISCONNECTED,
                updatedAtUnixMs = 60_100L,
            ),
            phoneReachable = true,
            fromLiveMessage = true,
            receivedAtWatchMs = 60_100L,
        )
        WearTelemetryRepository.resetForTesting()
        val coldStopped = WearTelemetryRepository.readLatestSnapshot(fakeContext)
        assertEquals(ConnectionState.DISCONNECTED, coldStopped.connectionState)
        assertEquals("ColdPilot", coldStopped.playerName)
    }
}
