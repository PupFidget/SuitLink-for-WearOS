package com.unofficial.mobiglas.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ProtocolContractTest {

    @Test
    fun dataLayerPathsPreserveExistingAndExposeBridgeConstants() {
        assertEquals("mobiglas_wear_hud", DataLayerPaths.CAPABILITY_WEAR_HUD)
        assertEquals("mobiglas_phone_bridge", DataLayerPaths.CAPABILITY_PHONE_BRIDGE)
        assertEquals("mobiglas_phone_bridge_active", DataLayerPaths.CAPABILITY_PHONE_BRIDGE_ACTIVE)
        assertEquals("/mobiglas/telemetry/live", DataLayerPaths.PATH_TELEMETRY_LIVE)
        assertEquals("/mobiglas/telemetry/snapshot", DataLayerPaths.PATH_TELEMETRY_SNAPSHOT)
        assertEquals("/mobiglas/bridge/status", DataLayerPaths.PATH_BRIDGE_STATUS)
        assertEquals("/mobiglas/bridge/ping", DataLayerPaths.PATH_BRIDGE_PING)
        assertEquals("/mobiglas/config/v1", DataLayerPaths.PATH_CONFIG_SYNC)
        assertEquals("payload_json", DataLayerPaths.KEY_PAYLOAD_JSON)
        assertEquals("updated_at_ms", DataLayerPaths.KEY_UPDATED_AT)
    }

    @Test
    fun bridgeStatusRoundTripsAcrossStates() {
        val cases = listOf(
            BridgeStatus(),
            BridgeStatus(
                schemaVersion = 1,
                bridgeRunning = true,
                pcConfigured = true,
                pcConnectionState = ConnectionState.CONNECTING,
                statusDetail = "Connecting to 192.168.1.50:2942",
                updatedAtUnixMs = 1_765_000_123_456L,
            ),
            BridgeStatus(
                schemaVersion = 1,
                bridgeRunning = true,
                pcConfigured = true,
                pcConnectionState = ConnectionState.UNAUTHENTICATED,
                statusDetail = "Auth failed: check Game Telemetry Passphrase",
                updatedAtUnixMs = 1_765_000_223_456L,
            ),
            BridgeStatus(
                schemaVersion = 1,
                bridgeRunning = false,
                pcConfigured = false,
                pcConnectionState = ConnectionState.DISCONNECTED,
                statusDetail = null,
                updatedAtUnixMs = 1_765_000_323_456L,
            ),
        )

        for (expected in cases) {
            val encoded = ProtocolJson.encodeBridgeStatus(expected)
            val decoded = ProtocolJson.decodeBridgeStatus(encoded)
            assertEquals(expected, decoded)
        }
    }

    @Test
    fun snapshotStatusDetailRoundTripsAndMaintainsBackwardsCompatibility() {
        val withDetail = PlayerTelemetrySnapshot(
            sequence = 19L,
            updatedAtUnixMs = 1_765_000_999_000L,
            connectionState = ConnectionState.DISCONNECTED,
            statusDetail = "Connection refused on port 2942",
        )
        assertEquals(withDetail, ProtocolJson.decodeSnapshot(ProtocolJson.encodeSnapshot(withDetail)))

        val legacyPayloadWithoutStatusDetail = """
            {
              "schemaVersion": 1,
              "sequence": 12,
              "updatedAtUnixMs": 1700000000000,
              "connectionState": "ACTIVE",
              "healthPct": 95.0,
              "uecBalance": 42000
            }
        """.trimIndent().encodeToByteArray()

        val decodedLegacy = ProtocolJson.decodeSnapshot(legacyPayloadWithoutStatusDetail)
        assertEquals(12L, decodedLegacy.sequence)
        assertEquals(ConnectionState.ACTIVE, decodedLegacy.connectionState)
        assertEquals(95.0f, decodedLegacy.healthPct)
        assertEquals(42_000L, decodedLegacy.uecBalance)
        assertNull(decodedLegacy.statusDetail)
    }

    @Test
    fun bridgeStatusEnforcesMaxWireBytesLimit() {
        val baseStatus = BridgeStatus(bridgeRunning = true, statusDetail = "")
        val emptyDetailBytes = ProtocolJson.encodeBridgeStatus(baseStatus).size
        val maxDetailLength = PlayerTelemetrySnapshot.MAX_WIRE_BYTES - emptyDetailBytes

        val atLimit = baseStatus.copy(statusDetail = "a".repeat(maxDetailLength))
        val encodedAtLimit = ProtocolJson.encodeBridgeStatus(atLimit)
        assertEquals(PlayerTelemetrySnapshot.MAX_WIRE_BYTES, encodedAtLimit.size)
        assertEquals(atLimit, ProtocolJson.decodeBridgeStatus(encodedAtLimit))

        val overLimit = atLimit.copy(statusDetail = "a".repeat(maxDetailLength + 1))
        assertThrows(IllegalArgumentException::class.java) {
            ProtocolJson.encodeBridgeStatus(overLimit)
        }

        val oversizedPayload = ByteArray(PlayerTelemetrySnapshot.MAX_WIRE_BYTES + 1) { ' '.code.toByte() }
        assertThrows(IllegalArgumentException::class.java) {
            ProtocolJson.decodeBridgeStatus(oversizedPayload)
        }
    }
}
