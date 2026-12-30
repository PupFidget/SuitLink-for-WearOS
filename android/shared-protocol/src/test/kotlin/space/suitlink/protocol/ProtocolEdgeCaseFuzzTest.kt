package space.suitlink.protocol

import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolEdgeCaseFuzzTest {

    // --- Deserialization & forward compatibility ---

    @Test
    fun malformedTruncatedEmptyAndWhitespacePayloadsThrowSerializationException() {
        val sharedBadInputs = listOf(
            "",
            "   \n\t  ",
            "{",
            "}",
            "[]",
            "null",
            "\"hello\"",
            "{\"sequence\":",
        )

        for (raw in sharedBadInputs) {
            val bytes = raw.encodeToByteArray()
            assertThrows("Expected SerializationException for snapshot input: $raw", SerializationException::class.java) {
                ProtocolJson.decodeSnapshot(bytes)
            }
            assertThrows("Expected SerializationException for config input: $raw", SerializationException::class.java) {
                ProtocolJson.decodeConfig(bytes)
            }
            assertThrows("Expected SerializationException for bridge status input: $raw", SerializationException::class.java) {
                ProtocolJson.decodeBridgeStatus(bytes)
            }
        }

        val snapshotBadTypes = listOf(
            "{\"sequence\":\"not-a-number\"}",
            "{\"healthPct\":NaN}",
            "{\"healthPct\":Infinity}",
            "{\"connectionState\":123}",
            "{\"trackedContract\":\"oops\"}",
        )
        for (raw in snapshotBadTypes) {
            assertThrows("Expected SerializationException for snapshot input: $raw", SerializationException::class.java) {
                ProtocolJson.decodeSnapshot(raw.encodeToByteArray())
            }
        }

        val configBadTypes = listOf(
            "{\"updatedAtUnixMs\":\"not-a-number\"}",
            "{\"keepScreenOnWhilePlaying\":\"maybe\"}",
            "{\"visibleStats\":\"oops\"}",
            "{\"alertConfig\":{\"radiationWarnRate\":NaN}}",
        )
        for (raw in configBadTypes) {
            assertThrows("Expected SerializationException for config input: $raw", SerializationException::class.java) {
                ProtocolJson.decodeConfig(raw.encodeToByteArray())
            }
        }

        val bridgeBadTypes = listOf(
            "{\"bridgeRunning\":\"yes\"}",
            "{\"updatedAtUnixMs\":\"not-a-number\"}",
            "{\"pcConnectionState\":123}",
        )
        for (raw in bridgeBadTypes) {
            assertThrows("Expected SerializationException for bridge status input: $raw", SerializationException::class.java) {
                ProtocolJson.decodeBridgeStatus(raw.encodeToByteArray())
            }
        }
    }

    @Test
    fun deeplyNestedUnknownFieldsDoNotStackOverflow() {
        val depth = 150
        val nestedObj = "{".repeat(depth) + "\"leaf\":1" + "}".repeat(depth)
        val payload = """{"schemaVersion":1,"connectionState":"ACTIVE","futureExt":$nestedObj}"""
            .encodeToByteArray()

        val decoded = ProtocolJson.decodeSnapshot(payload)
        assertEquals(ConnectionState.ACTIVE, decoded.connectionState)
        assertEquals(1, decoded.schemaVersion)
    }

    @Test
    fun deeplyNestedTruncatedJsonThrowsSerializationExceptionWithoutStackOverflow() {
        val payload = "[".repeat(250).encodeToByteArray()
        assertThrows(SerializationException::class.java) {
            ProtocolJson.decodeSnapshot(payload)
        }
    }

    @Test
    fun unknownEnumStringsCoerceSafelyAcrossSnapshotConfigAndBridgeStatus() {
        val snapshotJson = """
            {
              "schemaVersion": 1,
              "sequence": 7,
              "connectionState": "FUTURE_WARP_STATE",
              "locomotion": "ZERO_G_MAG_BOOTS",
              "intoxicationLevel": "HYPER_STIMMED",
              "lifeEvent": "CLONE_SYNCED",
              "healthPct": 80.0
            }
        """.trimIndent().encodeToByteArray()

        val snap = ProtocolJson.decodeSnapshot(snapshotJson)
        assertEquals(ConnectionState.DISCONNECTED, snap.connectionState)
        assertEquals(LocomotionState.UNKNOWN, snap.locomotion)
        assertNull(snap.intoxicationLevel)
        assertEquals(LifeEventType.NONE, snap.lifeEvent)
        assertEquals(80.0f, snap.healthPct)

        val configJson = """
            {
              "themePreset": "NEBULA_ULTRA_FUTURE",
              "keepScreenOnWhilePlaying": true,
              "updatedAtUnixMs": 123456
            }
        """.trimIndent().encodeToByteArray()
        val cfg = ProtocolJson.decodeConfig(configJson)
        assertEquals(ThemePreset.CLASSIC_CYAN, cfg.themePreset)
        assertTrue(cfg.keepScreenOnWhilePlaying)
        assertEquals(123456L, cfg.updatedAtUnixMs)

        val bridgeJson = """
            {
              "bridgeRunning": true,
              "pcConfigured": true,
              "pcConnectionState": "FUTURE_HANDSHAKE"
            }
        """.trimIndent().encodeToByteArray()
        val bridge = ProtocolJson.decodeBridgeStatus(bridgeJson)
        assertTrue(bridge.bridgeRunning)
        assertEquals(ConnectionState.DISCONNECTED, bridge.pcConnectionState)
    }

    @Test
    fun extraUnknownFutureFieldsAndMissingOptionalFieldsDecodeCleanly() {
        val snapshotJson = """
            {
              "connectionState": "ACTIVE",
              "futureScalar": 42,
              "futureFlag": true,
              "futureArray": [1, "two", {"three": 3}],
              "futureNull": null
            }
        """.trimIndent().encodeToByteArray()

        val snap = ProtocolJson.decodeSnapshot(snapshotJson)
        assertEquals(ConnectionState.ACTIVE, snap.connectionState)
        assertEquals(1, snap.schemaVersion)
        assertEquals(0L, snap.sequence)
        assertNull(snap.healthPct)
        assertNull(snap.bloodOxygenPct)
        assertNull(snap.hungerPct)
        assertNull(snap.thirstPct)
        assertNull(snap.bodyTempC)
        assertNull(snap.heartRateBpm)
        assertNull(snap.gravityG)
        assertNull(snap.pressureHpa)
        assertNull(snap.intoxicationLevel)
        assertNull(snap.externalTempC)
        assertNull(snap.ambientRadiationRate)
        assertNull(snap.breathableAtmosphere)
        assertNull(snap.uecBalance)
        assertNull(snap.crimeStat)
        assertNull(snap.locationSystem)
        assertNull(snap.locationLocal)
        assertNull(snap.trackedContract)
        assertNull(snap.playerName)
        assertNull(snap.statusDetail)
    }

    @Test
    fun snapshotWireLimitEnforcedOnEncodeAndDecode() {
        val base = PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE, statusDetail = "")
        val baseBytes = ProtocolJson.encodeSnapshot(base).size
        val remaining = PlayerTelemetrySnapshot.MAX_WIRE_BYTES - baseBytes

        val atLimit = base.copy(statusDetail = "x".repeat(remaining))
        val encoded = ProtocolJson.encodeSnapshot(atLimit)
        assertEquals(PlayerTelemetrySnapshot.MAX_WIRE_BYTES, encoded.size)
        assertEquals(atLimit, ProtocolJson.decodeSnapshot(encoded))

        val overLimit = base.copy(statusDetail = "x".repeat(remaining + 1))
        assertThrows(IllegalArgumentException::class.java) {
            ProtocolJson.encodeSnapshot(overLimit)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ProtocolJson.decodeSnapshot(ByteArray(PlayerTelemetrySnapshot.MAX_WIRE_BYTES + 1) { ' '.code.toByte() })
        }
    }

    // --- Numeric boundaries & NaN/Infinity guards ---

    @Test
    fun formattedPercentClampsFiniteOutOfRangeValuesAndHandlesNull() {
        val active = PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE)
        assertEquals(PlayerTelemetrySnapshot.NO_DATA, active.formattedPercent(null))
        assertEquals("0%", active.formattedPercent(-50f))
        assertEquals("0%", active.formattedPercent(-0.1f))
        assertEquals("0%", active.formattedPercent(0f))
        assertEquals("100%", active.formattedPercent(100f))
        assertEquals("100%", active.formattedPercent(150.7f))
    }

    @Test
    fun formattedPercentRejectsNaNAndInfinityAsNoData() {
        val active = PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE)
        assertEquals(
            "NaN must render as NO_DATA, not 0%",
            PlayerTelemetrySnapshot.NO_DATA,
            active.formattedPercent(Float.NaN),
        )
        assertEquals(
            "Positive infinity must render as NO_DATA",
            PlayerTelemetrySnapshot.NO_DATA,
            active.formattedPercent(Float.POSITIVE_INFINITY),
        )
        assertEquals(
            "Negative infinity must render as NO_DATA",
            PlayerTelemetrySnapshot.NO_DATA,
            active.formattedPercent(Float.NEGATIVE_INFINITY),
        )
    }

    @Test
    fun hazardPredicatesHandleExtremesAndNaN() {
        assertTrue(PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE, healthPct = 25f).isCriticalHealth)
        assertTrue(PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE, healthPct = 0f).isCriticalHealth)
        assertTrue(PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE, healthPct = -5f).isCriticalHealth)
        assertFalse(PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE, healthPct = 25.1f).isCriticalHealth)
        assertFalse(PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE, healthPct = Float.NaN).isCriticalHealth)
        assertFalse(PlayerTelemetrySnapshot(connectionState = ConnectionState.STANDBY_FRONT_END, healthPct = 5f).isCriticalHealth)

        assertTrue(PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE, ambientRadiationRate = 0.7f).isHighRadiation)
        assertTrue(PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE, ambientRadiationRate = 100f).isHighRadiation)
        assertFalse(PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE, ambientRadiationRate = 0.69f).isHighRadiation)
        assertFalse(PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE, ambientRadiationRate = -1f).isHighRadiation)
        assertFalse(PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE, ambientRadiationRate = Float.NaN).isHighRadiation)
        assertFalse(PlayerTelemetrySnapshot(connectionState = ConnectionState.DISCONNECTED, ambientRadiationRate = 5f).isHighRadiation)

        assertTrue(PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE, breathableAtmosphere = false).isHazardAtmosphere)
        assertFalse(PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE, breathableAtmosphere = true).isHazardAtmosphere)
        assertFalse(PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE, breathableAtmosphere = null).isHazardAtmosphere)
        assertFalse(PlayerTelemetrySnapshot(connectionState = ConnectionState.STANDBY_LOADING, breathableAtmosphere = false).isHazardAtmosphere)
    }

    @Test
    fun formattedTempHandlesPhysicalRangeAndRejectsNaNOrInfinity() {
        val active = PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE)
        assertEquals("-273.1°C", active.formattedTemp(-273.15f))
        assertEquals("-140.0°C", active.formattedTemp(-140f))
        assertEquals("0.0°C", active.formattedTemp(0f))
        assertEquals("37.0°C", active.formattedTemp(37.0f))
        assertEquals("185.0°C", active.formattedTemp(185f))
        assertEquals("500.0°C", active.formattedTemp(500f))
        assertEquals(PlayerTelemetrySnapshot.NO_DATA, active.formattedTemp(null))

        assertEquals(
            "NaN temperature must render as NO_DATA",
            PlayerTelemetrySnapshot.NO_DATA,
            active.formattedTemp(Float.NaN),
        )
        assertEquals(
            "Infinite temperature must render as NO_DATA",
            PlayerTelemetrySnapshot.NO_DATA,
            active.formattedTemp(Float.POSITIVE_INFINITY),
        )
        assertEquals(
            "-Infinite temperature must render as NO_DATA",
            PlayerTelemetrySnapshot.NO_DATA,
            active.formattedTemp(Float.NEGATIVE_INFINITY),
        )
    }

    @Test
    fun formattedRadiationHandlesValidValuesAndRejectsNegativeOrNaN() {
        val active = PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE)
        assertEquals("0.00 R/s", active.copy(ambientRadiationRate = 0f).formattedRadiation())
        assertEquals("0.01 R/s", active.copy(ambientRadiationRate = 0.01f).formattedRadiation())
        assertEquals("0.99 R/s", active.copy(ambientRadiationRate = 0.99f).formattedRadiation())
        assertEquals("123.45 R/s", active.copy(ambientRadiationRate = 123.45f).formattedRadiation())
        assertEquals(PlayerTelemetrySnapshot.NO_DATA, active.copy(ambientRadiationRate = null).formattedRadiation())

        assertEquals(
            "Negative radiation must render as NO_DATA",
            PlayerTelemetrySnapshot.NO_DATA,
            active.copy(ambientRadiationRate = -0.5f).formattedRadiation(),
        )
        assertEquals(
            "NaN radiation must render as NO_DATA",
            PlayerTelemetrySnapshot.NO_DATA,
            active.copy(ambientRadiationRate = Float.NaN).formattedRadiation(),
        )
    }

    @Test
    fun formattedPressureHandlesVacuumStandardHighAndRejectsNegative() {
        val active = PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE)
        assertEquals("0 hPa", active.copy(pressureHpa = 0).formattedPressure())
        assertEquals("1013 hPa", active.copy(pressureHpa = 1013).formattedPressure())
        assertEquals("10000 hPa", active.copy(pressureHpa = 10000).formattedPressure())
        assertEquals(PlayerTelemetrySnapshot.NO_DATA, active.copy(pressureHpa = null).formattedPressure())

        assertEquals(
            "Negative pressure must render as NO_DATA",
            PlayerTelemetrySnapshot.NO_DATA,
            active.copy(pressureHpa = -10).formattedPressure(),
        )
    }

    @Test
    fun formattedGravityHandlesValidValuesAndRejectsNegativeOrNaN() {
        val active = PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE)
        assertEquals("0.00 G", active.copy(gravityG = 0.0f).formattedGravity())
        assertEquals("0.16 G", active.copy(gravityG = 0.16f).formattedGravity())
        assertEquals("1.00 G", active.copy(gravityG = 1.0f).formattedGravity())
        assertEquals("5.00 G", active.copy(gravityG = 5.0f).formattedGravity())
        assertEquals(PlayerTelemetrySnapshot.NO_DATA, active.copy(gravityG = null).formattedGravity())

        assertEquals(
            "Negative gravity must render as NO_DATA",
            PlayerTelemetrySnapshot.NO_DATA,
            active.copy(gravityG = -1.0f).formattedGravity(),
        )
        assertEquals(
            "NaN gravity must render as NO_DATA",
            PlayerTelemetrySnapshot.NO_DATA,
            active.copy(gravityG = Float.NaN).formattedGravity(),
        )
    }

    @Test
    fun formattedUecHandlesZeroNegativeSmallLargeAndMaxLong() {
        val active = PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE)
        assertEquals(PlayerTelemetrySnapshot.NO_DATA, active.copy(uecBalance = null).formattedUec())
        assertEquals(PlayerTelemetrySnapshot.NO_DATA, active.copy(uecBalance = 0L).formattedUec())
        assertEquals(PlayerTelemetrySnapshot.NO_DATA, active.copy(uecBalance = -100L).formattedUec())
        assertEquals(PlayerTelemetrySnapshot.NO_DATA, active.copy(uecBalance = Long.MIN_VALUE).formattedUec())
        assertEquals("999 aUEC", active.copy(uecBalance = 999L).formattedUec())
        assertEquals("1,000,000 aUEC", active.copy(uecBalance = 1_000_000L).formattedUec())
        assertEquals("9,223,372,036,854,775,807 aUEC", active.copy(uecBalance = Long.MAX_VALUE).formattedUec())
    }

    @Test
    fun formattedCrimeStatHandlesValidRangeOverflowAndRejectsNegative() {
        val active = PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE)
        assertEquals(PlayerTelemetrySnapshot.NO_DATA, active.copy(crimeStat = null).formattedCrimeStat())
        assertEquals("CLEAN", active.copy(crimeStat = 0).formattedCrimeStat())
        for (cs in 1..5) {
            assertEquals("CS $cs", active.copy(crimeStat = cs).formattedCrimeStat())
        }
        assertEquals("CS 6", active.copy(crimeStat = 6).formattedCrimeStat())
        assertEquals(
            "Negative crimeStat must not render as 'CS -1'",
            PlayerTelemetrySnapshot.NO_DATA,
            active.copy(crimeStat = -1).formattedCrimeStat(),
        )
    }

    // --- Formatting & string extremes ---

    @Test
    fun pilotHandleRoundTripsBlankWhitespaceUnicodeEmojiAndLongHandles() {
        val handles = listOf(
            null,
            "",
            "   \t  ",
            "Pilot_🚀_αβγ",
            "A".repeat(48),
        )
        for (handle in handles) {
            val snap = PlayerTelemetrySnapshot(
                connectionState = ConnectionState.ACTIVE,
                playerName = handle,
            )
            val decoded = ProtocolJson.decodeSnapshot(ProtocolJson.encodeSnapshot(snap))
            assertEquals(handle, decoded.playerName)
        }
    }

    @Test
    fun formattedLocationLineHandlesNullBlankSameNameAndLongStrings() {
        val active = PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE)
        assertEquals(PlayerTelemetrySnapshot.NO_DATA, active.formattedLocationLine())
        assertEquals(
            PlayerTelemetrySnapshot.NO_DATA,
            active.copy(locationSystem = "  ", locationLocal = "").formattedLocationLine(),
        )
        assertEquals(
            "Stanton",
            active.copy(locationSystem = "Stanton", locationLocal = "Stanton").formattedLocationLine(),
        )
        assertEquals(
            "Area18",
            active.copy(locationSystem = null, locationLocal = "Area18").formattedLocationLine(),
        )
        assertEquals(
            "Nyx",
            active.copy(locationSystem = "Nyx", locationLocal = null).formattedLocationLine(),
        )
        val longLocal = "Area18 — ArcCorp Central Business District — Tower B4"
        assertEquals(
            "Stanton • $longLocal",
            active.copy(locationSystem = "Stanton", locationLocal = longLocal).formattedLocationLine(),
        )
        assertEquals(
            PlayerTelemetrySnapshot.NO_DATA,
            PlayerTelemetrySnapshot(
                connectionState = ConnectionState.DISCONNECTED,
                locationSystem = "Stanton",
                locationLocal = "Area18",
            ).formattedLocationLine(),
        )
    }

    @Test
    fun trackedContractSnapshotRoundTripsBlankZeroOverflowAndNegativeCounts() {
        val contracts = listOf(
            null,
            TrackedContractSnapshot(title = "", objectiveText = "", objectivesCompleted = 0, objectivesTotal = 0),
            TrackedContractSnapshot(title = "   ", objectiveText = null, objectivesCompleted = 5, objectivesTotal = 2),
            TrackedContractSnapshot(title = "Negative", objectiveText = "Test", objectivesCompleted = -1, objectivesTotal = -3),
            TrackedContractSnapshot(
                title = "Long Contract ".repeat(6).trim(),
                giverName = "Guild — North",
                objectiveText = "Deliver to Baijini Point — Hangar 12",
                objectivesCompleted = Int.MAX_VALUE,
                objectivesTotal = Int.MAX_VALUE,
                endsAtUnixMs = Long.MAX_VALUE,
            ),
        )
        for (contract in contracts) {
            val snap = PlayerTelemetrySnapshot(
                connectionState = ConnectionState.ACTIVE,
                trackedContract = contract,
            )
            val decoded = ProtocolJson.decodeSnapshot(ProtocolJson.encodeSnapshot(snap))
            assertEquals(contract, decoded.trackedContract)
        }
    }

    @Test
    fun gameConnectionConfigToStringAlwaysRedactsPassphrase() {
        val secret = "SUPER-SECRET-GAME-PASS-42"
        val cfg = GameConnectionConfig(host = "192.168.1.50", port = 2942, passphrase = secret)
        val repr = cfg.toString()
        assertFalse(repr.contains(secret))
        assertTrue(repr.contains("[REDACTED]"))
        assertTrue(repr.contains("192.168.1.50"))
    }
}
