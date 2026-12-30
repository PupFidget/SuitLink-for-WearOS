package space.suitlink.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TelemetryFormattingTest {

    @Test
    fun zeroSentinelUecNeverRendersZero() {
        val snapshot = PlayerTelemetrySnapshot(
            connectionState = ConnectionState.ACTIVE,
            uecBalance = 0L,
            crimeStat = 0,
        )
        assertEquals(PlayerTelemetrySnapshot.NO_DATA, snapshot.formattedUec())
        assertEquals("CLEAN", snapshot.formattedCrimeStat())
    }

    @Test
    fun standbyMasksVitalsWithNoData() {
        val snapshot = PlayerTelemetrySnapshot(
            connectionState = ConnectionState.STANDBY_FRONT_END,
            healthPct = 100f,
            uecBalance = 820_817L,
        )
        assertEquals(PlayerTelemetrySnapshot.NO_DATA, snapshot.formattedPercent(snapshot.healthPct))
        assertEquals(PlayerTelemetrySnapshot.NO_DATA, snapshot.formattedUec())
    }

    @Test
    fun snapshotRoundTripStaysCompact() {
        val snapshot = PlayerTelemetrySnapshot(
            sequence = 42L,
            connectionState = ConnectionState.ACTIVE,
            healthPct = 97f,
            bloodOxygenPct = 100f,
            hungerPct = 88f,
            thirstPct = 50f,
            bodyTempC = 36.4f,
            heartRateBpm = 60,
            gravityG = 1.0f,
            pressureHpa = 1013,
            intoxicationLevel = IntoxicationLevel.SOBER,
            externalTempC = 20.0f,
            ambientRadiationRate = 0.0f,
            breathableAtmosphere = true,
            locomotion = LocomotionState.ON_FOOT,
            uecBalance = 820_817L,
            crimeStat = 0,
            locationSystem = "Stanton",
            locationLocal = "Area18",
            jurisdiction = "ArcCorp",
            armisticeZone = true,
            playerName = "TestPilot",
            trackedContract = TrackedContractSnapshot(
                title = "Priority Cargo",
                objectiveText = "Deliver to Baijini Point",
                objectivesCompleted = 1,
                objectivesTotal = 2,
            ),
        )
        val encoded = ProtocolJson.encodeSnapshot(snapshot)
        assertTrue(encoded.size < 2048)
        assertEquals(snapshot, ProtocolJson.decodeSnapshot(encoded))
        assertEquals("820,817 aUEC", snapshot.formattedUec())
        assertEquals("36.4°C", snapshot.formattedTemp(snapshot.bodyTempC))
        assertEquals(PlayerTelemetrySnapshot.NO_DATA, snapshot.formattedTemp(null))
        assertEquals("Stanton • Area18", snapshot.formattedLocationLine())
        assertEquals("ACTIVE", snapshot.formattedConnectionStatus())

        val legacyConfig = ProtocolJson.decodeConfig("""{"useFahrenheit":true}""".encodeToByteArray())
        assertEquals(ThemePreset.CLASSIC_CYAN, legacyConfig.themePreset)
    }

    @Test
    fun formattedConnectionStatusMapsAllStates() {
        assertEquals("ACTIVE", PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE).formattedConnectionStatus())
        assertEquals("ACTIVE", PlayerTelemetrySnapshot(connectionState = ConnectionState.INCAPACITATED).formattedConnectionStatus())
        assertEquals("STANDBY", PlayerTelemetrySnapshot(connectionState = ConnectionState.STANDBY_FRONT_END).formattedConnectionStatus())
        assertEquals("STANDBY", PlayerTelemetrySnapshot(connectionState = ConnectionState.STANDBY_LOADING).formattedConnectionStatus())
        assertEquals("DISCONNECTED", PlayerTelemetrySnapshot(connectionState = ConnectionState.DISCONNECTED).formattedConnectionStatus())
        assertEquals("DISCONNECTED", PlayerTelemetrySnapshot(connectionState = ConnectionState.CONNECTING).formattedConnectionStatus())
        assertEquals("DISCONNECTED", PlayerTelemetrySnapshot(connectionState = ConnectionState.UNAUTHENTICATED).formattedConnectionStatus())
    }
}
