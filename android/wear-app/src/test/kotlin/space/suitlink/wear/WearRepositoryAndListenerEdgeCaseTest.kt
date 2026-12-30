package space.suitlink.wear

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import space.suitlink.protocol.BridgeStatus
import space.suitlink.protocol.ConnectionState
import space.suitlink.protocol.DataLayerPaths
import space.suitlink.protocol.PlayerStatId
import space.suitlink.protocol.PlayerTelemetrySnapshot
import space.suitlink.protocol.ProtocolJson
import space.suitlink.protocol.SuitLinkConfig
import space.suitlink.protocol.ThemePreset
import space.suitlink.wear.data.WearTelemetryRepository
import java.io.File

/**
 * Edge-case tests for [WearTelemetryRepository] and the ingestion contract of
 * `WearDataListenerService`: malformed/truncated/oversized payloads, corrupted DataStore
 * recovery, out-of-order sequences & timestamps, capability transitions, clock skew,
 * and bidirectional config timestamp conflict resolution.
 */
class WearRepositoryAndListenerEdgeCaseTest {

    private val fakeContext = WearBridgeStateContractTest.fakeContext

    private fun clearFile() {
        WearBridgeStateContractTest.clearWindowsDataStoreFile()
    }

    @Before
    fun setUp() {
        WearTelemetryRepository.resetForTesting()
        clearFile()
    }

    @Test
    fun malformedTruncatedAndOversizedTelemetryAndBridgePayloadsFailSafely() {
        val malformedInputs = listOf(
            ByteArray(0),
            "   ".encodeToByteArray(),
            "{".encodeToByteArray(),
            """{"connectionState":"ACTIVE","healthPct":8""".encodeToByteArray(),
            byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x00, 0x01),
            ("{\"a\":".repeat(250)).encodeToByteArray(),
            "\"just a string\"".encodeToByteArray(),
            "[1,2,3]".encodeToByteArray(),
        )

        malformedInputs.forEachIndexed { idx, bytes ->
            assertNull(
                "Malformed snapshot #$idx must fail decodeSnapshot cleanly inside runCatching",
                runCatching { ProtocolJson.decodeSnapshot(bytes) }.getOrNull(),
            )
            assertNull(
                "Malformed bridge status #$idx must fail decodeBridgeStatus cleanly inside runCatching",
                runCatching { ProtocolJson.decodeBridgeStatus(bytes) }.getOrNull(),
            )
        }

        // Valid deeply-nested JSON with unknown keys decodes safely to defaults (ignoreUnknownKeys = true)
        val deepValid = ("{\"a\":".repeat(250) + "1" + "}".repeat(250)).encodeToByteArray()
        assertEquals(
            ConnectionState.DISCONNECTED,
            ProtocolJson.decodeSnapshot(deepValid).connectionState,
        )
        assertFalse(ProtocolJson.decodeBridgeStatus(deepValid).bridgeRunning)

        val oversized = ("{\"statusDetail\":\"" + "X".repeat(PlayerTelemetrySnapshot.MAX_WIRE_BYTES + 100) + "\"}")
            .encodeToByteArray()
        assertTrue(oversized.size > PlayerTelemetrySnapshot.MAX_WIRE_BYTES)
        try {
            ProtocolJson.decodeSnapshot(oversized)
            fail("decodeSnapshot must reject payloads exceeding MAX_WIRE_BYTES")
        } catch (_: IllegalArgumentException) {
            // Expected
        }
        try {
            ProtocolJson.decodeBridgeStatus(oversized)
            fail("decodeBridgeStatus must reject payloads exceeding MAX_WIRE_BYTES")
        } catch (_: IllegalArgumentException) {
            // Expected
        }

        // Verify WearDataListenerService wraps every decode in runCatching(...).getOrNull() ?: return/continue
        val listenerSource = wearMainFile("kotlin/space/suitlink/wear/data/WearDataListenerService.kt").readText()
        assertFalse(
            "WearDataListenerService must not call decodeSnapshot without runCatching",
            Regex("""(?<!runCatching \{ )ProtocolJson\.decodeSnapshot\(""").containsMatchIn(listenerSource),
        )
        assertFalse(
            "WearDataListenerService must not call decodeBridgeStatus without runCatching",
            Regex("""(?<!runCatching \{ )ProtocolJson\.decodeBridgeStatus\(""").containsMatchIn(listenerSource),
        )
        assertFalse(
            "WearDataListenerService must not call decodeConfig without runCatching",
            Regex("""(?<!runCatching \{ )ProtocolJson\.decodeConfig\(""").containsMatchIn(listenerSource),
        )
    }

    @Test
    fun decodeConfigMustEnforceMaxWireBytesLimit() {
        // Real production defect check:
        // ProtocolJson.decodeSnapshot and decodeBridgeStatus enforce MAX_WIRE_BYTES (65_536),
        // but decodeConfig accepts arbitrarily large payloads with no size check.
        val oversizedConfig = ("{\"themePreset\":\"CLASSIC_CYAN\",\"pad\":\"" +
            "A".repeat(PlayerTelemetrySnapshot.MAX_WIRE_BYTES + 1_024) + "\"}").encodeToByteArray()
        assertTrue(oversizedConfig.size > PlayerTelemetrySnapshot.MAX_WIRE_BYTES)

        val rejected = runCatching { ProtocolJson.decodeConfig(oversizedConfig) }.exceptionOrNull() is IllegalArgumentException
        assertTrue(
            "PRODUCTION BUG: ProtocolJson.decodeConfig accepted a ${oversizedConfig.size}-byte payload without enforcing MAX_WIRE_BYTES (${PlayerTelemetrySnapshot.MAX_WIRE_BYTES})",
            rejected,
        )
    }

    @Test
    fun outOfOrderSequencesAndZeroTimestampFallbackAreHandledDeterministically() = runBlocking {
        clearFile()
        WearTelemetryRepository.onCapabilityChanged(fakeContext, DataLayerPaths.CAPABILITY_PHONE_BRIDGE_ACTIVE, true, observedAtMs = 1_000L)

        // Baseline: ts=1000, seq=10
        clearFile()
        WearTelemetryRepository.onLiveSnapshotReceived(
            fakeContext,
            PlayerTelemetrySnapshot(sequence = 10L, updatedAtUnixMs = 1_000L, connectionState = ConnectionState.ACTIVE, healthPct = 90f),
            persistToDisk = false,
        )
        assertEquals(90f, WearTelemetryRepository.liveSnapshot.value.healthPct)

        // Duplicate live message with persistToDisk=false is ignored
        clearFile()
        WearTelemetryRepository.onLiveSnapshotReceived(
            fakeContext,
            PlayerTelemetrySnapshot(sequence = 10L, updatedAtUnixMs = 1_000L, connectionState = ConnectionState.ACTIVE, healthPct = 55f),
            persistToDisk = false,
        )
        assertEquals(90f, WearTelemetryRepository.liveSnapshot.value.healthPct)

        // Same key with persistToDisk=true upgrades persistence (accepted once)
        clearFile()
        WearTelemetryRepository.onLiveSnapshotReceived(
            fakeContext,
            PlayerTelemetrySnapshot(sequence = 10L, updatedAtUnixMs = 1_000L, connectionState = ConnectionState.ACTIVE, healthPct = 88f),
            persistToDisk = true,
        )
        assertEquals(88f, WearTelemetryRepository.liveSnapshot.value.healthPct)

        // Repeat persistToDisk=true with exact same key is ignored
        clearFile()
        WearTelemetryRepository.onLiveSnapshotReceived(
            fakeContext,
            PlayerTelemetrySnapshot(sequence = 10L, updatedAtUnixMs = 1_000L, connectionState = ConnectionState.ACTIVE, healthPct = 44f),
            persistToDisk = true,
        )
        assertEquals(88f, WearTelemetryRepository.liveSnapshot.value.healthPct)

        // Same timestamp, lower sequence -> rejected
        clearFile()
        WearTelemetryRepository.onLiveSnapshotReceived(
            fakeContext,
            PlayerTelemetrySnapshot(sequence = 9L, updatedAtUnixMs = 1_000L, connectionState = ConnectionState.ACTIVE, healthPct = 70f),
            persistToDisk = true,
        )
        assertEquals(88f, WearTelemetryRepository.liveSnapshot.value.healthPct)

        // Same timestamp, higher sequence -> accepted
        clearFile()
        WearTelemetryRepository.onLiveSnapshotReceived(
            fakeContext,
            PlayerTelemetrySnapshot(sequence = 11L, updatedAtUnixMs = 1_000L, connectionState = ConnectionState.ACTIVE, healthPct = 85f),
            persistToDisk = true,
        )
        assertEquals(85f, WearTelemetryRepository.liveSnapshot.value.healthPct)

        // Zero timestamp with seq <= current -> rejected
        clearFile()
        WearTelemetryRepository.onLiveSnapshotReceived(
            fakeContext,
            PlayerTelemetrySnapshot(sequence = 11L, updatedAtUnixMs = 0L, connectionState = ConnectionState.ACTIVE, healthPct = 30f),
            persistToDisk = true,
        )
        assertEquals(85f, WearTelemetryRepository.liveSnapshot.value.healthPct)

        // Newer timestamp with reset sequence (e.g. phone restart) -> accepted
        clearFile()
        WearTelemetryRepository.onLiveSnapshotReceived(
            fakeContext,
            PlayerTelemetrySnapshot(sequence = 1L, updatedAtUnixMs = 2_000L, connectionState = ConnectionState.ACTIVE, healthPct = 99f),
            persistToDisk = true,
        )
        assertEquals(1L, WearTelemetryRepository.liveSnapshot.value.sequence)
        assertEquals(99f, WearTelemetryRepository.liveSnapshot.value.healthPct)
    }

    @Test
    fun capabilityAddRemoveUnknownAndWatchClockSkewBehaveCleanly() = runBlocking {
        // Unknown capability name must be completely ignored
        clearFile()
        WearTelemetryRepository.onCapabilityChanged(fakeContext, "unrelated_capability", true, observedAtMs = 5_000L)
        assertFalse(WearTelemetryRepository.bridgeState.value.phoneReachable)
        assertFalse(WearTelemetryRepository.bridgeState.value.bridgeRunning)

        // Add PHONE_BRIDGE (phone reachable, bridge stopped)
        clearFile()
        WearTelemetryRepository.onCapabilityChanged(fakeContext, DataLayerPaths.CAPABILITY_PHONE_BRIDGE, true, observedAtMs = 5_100L)
        assertTrue(WearTelemetryRepository.bridgeState.value.phoneReachable)
        assertFalse(WearTelemetryRepository.bridgeState.value.bridgeRunning)

        // Add PHONE_BRIDGE_ACTIVE (bridge running)
        clearFile()
        WearTelemetryRepository.onCapabilityChanged(fakeContext, DataLayerPaths.CAPABILITY_PHONE_BRIDGE_ACTIVE, true, observedAtMs = 5_200L)
        assertTrue(WearTelemetryRepository.bridgeState.value.phoneReachable)
        assertTrue(WearTelemetryRepository.bridgeState.value.bridgeRunning)

        // Remove ACTIVE only -> phone stays reachable, bridge stops
        clearFile()
        WearTelemetryRepository.onCapabilityChanged(fakeContext, DataLayerPaths.CAPABILITY_PHONE_BRIDGE_ACTIVE, false, observedAtMs = 5_300L)
        assertTrue(WearTelemetryRepository.bridgeState.value.phoneReachable)
        assertFalse(WearTelemetryRepository.bridgeState.value.bridgeRunning)

        // Remove PHONE_BRIDGE -> phone offline
        clearFile()
        WearTelemetryRepository.onCapabilityChanged(fakeContext, DataLayerPaths.CAPABILITY_PHONE_BRIDGE, false, observedAtMs = 5_400L)
        assertFalse(WearTelemetryRepository.bridgeState.value.phoneReachable)
        assertFalse(WearTelemetryRepository.bridgeState.value.bridgeRunning)

        // Watch-clock observation beats skewed phone wall-clock (bridgeStatusReceivedAtWatchMs > 0)
        val skewedStop = WearTelemetryRepository.resolveWatchBridgeState(
            phoneReachable = true,
            activeCapabilityPresent = true,
            bridgeStatus = BridgeStatus(bridgeRunning = false, updatedAtUnixMs = 999_999L),
            capabilityUpdatedAtMs = 2_000L,
            statusFromLiveMessage = true,
            bridgeStatusReceivedAtWatchMs = 1_500L, // older on watch clock despite huge phone ts
        )
        assertTrue("Older watch-clock status must not override newer active capability", skewedStop.bridgeRunning)

        val newerWatchStart = WearTelemetryRepository.resolveWatchBridgeState(
            phoneReachable = true,
            activeCapabilityPresent = false,
            bridgeStatus = BridgeStatus(bridgeRunning = true, updatedAtUnixMs = 500L),
            capabilityUpdatedAtMs = 1_000L,
            statusFromLiveMessage = true,
            bridgeStatusReceivedAtWatchMs = 1_000L, // equal watch clock live message wins
        )
        assertTrue(newerWatchStart.bridgeRunning)

        // Non-live DataClient bridgeRunning=true with updatedAtUnixMs=0 is rejected when capability absent
        val staleDataItem = WearTelemetryRepository.resolveWatchBridgeState(
            phoneReachable = true,
            activeCapabilityPresent = false,
            bridgeStatus = BridgeStatus(bridgeRunning = true, updatedAtUnixMs = 0L),
            capabilityUpdatedAtMs = 0L,
            statusFromLiveMessage = false,
            bridgeStatusReceivedAtWatchMs = 2_000L,
        )
        assertFalse(staleDataItem.bridgeRunning)
    }

    @Test
    fun bridgeStatusZeroTimestampStopOnlyAcceptedFromLiveMessage() = runBlocking {
        clearFile()
        WearTelemetryRepository.onCapabilityChanged(fakeContext, DataLayerPaths.CAPABILITY_PHONE_BRIDGE_ACTIVE, true, observedAtMs = 1_000L)
        clearFile()
        WearTelemetryRepository.onBridgeStatusReceived(
            fakeContext,
            BridgeStatus(bridgeRunning = true, updatedAtUnixMs = 10_000L, pcConnectionState = ConnectionState.ACTIVE),
            phoneReachable = true,
            fromLiveMessage = true,
            receivedAtWatchMs = 1_100L,
        )
        assertTrue(WearTelemetryRepository.bridgeState.value.bridgeRunning)

        // Non-live zero-timestamp stop is ignored once a timestamped status exists
        clearFile()
        WearTelemetryRepository.onBridgeStatusReceived(
            fakeContext,
            BridgeStatus(bridgeRunning = false, updatedAtUnixMs = 0L),
            phoneReachable = true,
            fromLiveMessage = false,
            receivedAtWatchMs = 1_200L,
        )
        assertTrue(WearTelemetryRepository.bridgeState.value.bridgeRunning)

        // Live zero-timestamp stop IS accepted
        clearFile()
        WearTelemetryRepository.onBridgeStatusReceived(
            fakeContext,
            BridgeStatus(bridgeRunning = false, updatedAtUnixMs = 0L),
            phoneReachable = true,
            fromLiveMessage = true,
            receivedAtWatchMs = 1_300L,
        )
        assertFalse(WearTelemetryRepository.bridgeState.value.bridgeRunning)
    }

    @Test
    fun bidirectionalConfigConflictResolutionPrefersNewerTimestampAndRejectsOlder() = runBlocking {
        val base = SuitLinkConfig(
            themePreset = ThemePreset.SALVAGE_AMBER,
            visibleStats = setOf(PlayerStatId.HEALTH, PlayerStatId.BLOOD_OXYGEN),
            keepScreenOnWhilePlaying = true,
            updatedAtUnixMs = 10_000L,
        )
        clearFile()
        WearTelemetryRepository.saveIncomingConfigIfNewer(fakeContext, base)
        assertEquals(ThemePreset.SALVAGE_AMBER, WearTelemetryRepository.readConfig(fakeContext).themePreset)
        assertEquals(10_000L, WearTelemetryRepository.readConfig(fakeContext).updatedAtUnixMs)

        // Older incoming config must be ignored
        val older = base.copy(themePreset = ThemePreset.TACTICAL_CRIMSON, updatedAtUnixMs = 9_999L)
        clearFile()
        WearTelemetryRepository.saveIncomingConfigIfNewer(fakeContext, older)
        assertEquals(ThemePreset.SALVAGE_AMBER, WearTelemetryRepository.readConfig(fakeContext).themePreset)

        // Newer incoming config overwrites cleanly
        val newer = base.copy(themePreset = ThemePreset.AERO_COBALT, keepScreenOnWhilePlaying = false, updatedAtUnixMs = 10_001L)
        clearFile()
        WearTelemetryRepository.saveIncomingConfigIfNewer(fakeContext, newer)
        assertEquals(ThemePreset.AERO_COBALT, WearTelemetryRepository.readConfig(fakeContext).themePreset)
        assertFalse(WearTelemetryRepository.readConfig(fakeContext).keepScreenOnWhilePlaying)

        // Corrupted JSON config decodes safely in repository fallback contract
        assertNull(runCatching { ProtocolJson.decodeConfig("{not-json".encodeToByteArray()) }.getOrNull())
    }

    @Test
    fun repositoryDataStoreDeclaresCorruptionHandlerForCorruptedPreferencesPb() {
        // Real production defect check:
        // `by preferencesDataStore(name = "suitlink_wear_state")` omits `corruptionHandler`,
        // so a corrupted `.preferences_pb` file throws CorruptionException on every read across
        // MainActivity, complications, widget, and legacy tile.
        val repoSource = wearMainFile("kotlin/space/suitlink/wear/data/WearTelemetryRepository.kt").readText()
        assertTrue(
            "PRODUCTION BUG: preferencesDataStore('suitlink_wear_state') lacks ReplaceFileCorruptionHandler for corrupted binary DataStore recovery",
            repoSource.contains("ReplaceFileCorruptionHandler") || repoSource.contains("corruptionHandler"),
        )
    }

    // ==================== Helpers ====================

    private fun wearMainFile(relativePath: String): File {
        var dir: File? = File(".").canonicalFile
        while (dir != null) {
            val candidate = File(dir, "android/wear-app/src/main/$relativePath")
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        error("Could not locate android/wear-app/src/main/$relativePath from ${File(".").canonicalPath}")
    }
}
