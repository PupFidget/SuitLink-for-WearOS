package space.suitlink.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolContractTest {

    @Test
    fun dataLayerPathsPreserveExistingAndExposeBridgeConstants() {
        assertEquals("suitlink_wear_hud", DataLayerPaths.CAPABILITY_WEAR_HUD)
        assertEquals("suitlink_watch_face_installed", DataLayerPaths.CAPABILITY_WATCH_FACE_INSTALLED)
        assertEquals("suitlink_phone_bridge", DataLayerPaths.CAPABILITY_PHONE_BRIDGE)
        assertEquals("suitlink_phone_bridge_active", DataLayerPaths.CAPABILITY_PHONE_BRIDGE_ACTIVE)
        assertEquals("space.suitlink.wear", DataLayerPaths.PACKAGE_WEAR_APP)
        assertEquals("space.suitlink.wear.watchface", DataLayerPaths.PACKAGE_WATCH_FACE)
        assertEquals("/suitlink/telemetry/live", DataLayerPaths.PATH_TELEMETRY_LIVE)
        assertEquals("/suitlink/telemetry/snapshot", DataLayerPaths.PATH_TELEMETRY_SNAPSHOT)
        assertEquals("/suitlink/bridge/status", DataLayerPaths.PATH_BRIDGE_STATUS)
        assertEquals("/suitlink/bridge/ping", DataLayerPaths.PATH_BRIDGE_PING)
        assertEquals("/suitlink/config/v1", DataLayerPaths.PATH_CONFIG_SYNC)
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

    @Test
    fun all21ThemePresetsRoundTripCleanlyThroughProtocolJson() {
        assertEquals(21, ThemePreset.entries.size)

        val expectedOrder = listOf(
            // Tier 0
            "CLASSIC_CYAN",
            "MEDIC_EMERALD",
            "GLACIER_FROST",
            // Tier 1
            "SALVAGE_AMBER",
            "TACTICAL_CRIMSON",
            "ARMORED_OLIVE",
            "FOUNDRY_ORANGE",
            "AERO_COBALT",
            "ORBITAL_INDIGO",
            "ATELIER_PLATINUM",
            "REDLINE_MAGENTA",
            "AMETHYST_LATTICE",
            "GILDED_CARAPACE",
            // Tier 2
            "CARBON_TEAL",
            "QUARRY_YELLOW",
            "COYOTE_SAND",
            "HAULAGE_ALLOY",
            "TOURING_COPPER",
            "KINETIC_JADE",
            "OBSIDIAN_BRONZE",
            "CRIMSON_ASH",
        )
        assertEquals(expectedOrder, ThemePreset.entries.map { it.name })

        for (preset in ThemePreset.entries) {
            val config = SuitLinkConfig(
                themePreset = preset,
                customAccentArgb = if (preset == ThemePreset.CLASSIC_CYAN) null else 0xFF112233L,
                visibleStats = setOf(PlayerStatId.HEALTH, PlayerStatId.BLOOD_OXYGEN, PlayerStatId.HEART_RATE),
                statOrder = listOf(PlayerStatId.HEART_RATE, PlayerStatId.HEALTH, PlayerStatId.BLOOD_OXYGEN),
                keepScreenOnWhilePlaying = preset.ordinal % 2 == 1,
                alertConfig = AlertConfig(
                    hapticsEnabled = preset.ordinal % 2 == 0,
                    healthWarnPct = 45,
                    healthDangerPct = 20,
                    oxygenDangerPct = 30,
                    radiationWarnRate = 0.85f,
                    coldTempWarnC = -15f,
                    heatTempWarnC = 45f,
                    alertCooldownSeconds = 20,
                ),
                updatedAtUnixMs = 1_765_000_000_000L + preset.ordinal,
            )

            val encoded = ProtocolJson.encodeConfig(config)
            val decoded = ProtocolJson.decodeConfig(encoded)
            assertEquals("Round-trip failed for ${preset.name}", config, decoded)
        }
    }

    @Test
    fun legacyThemeAliasesDeserializeAndReserializeToCopyrightSafeIds() {
        val aliasCases = listOf(
            "MICROTECH_FROST" to ThemePreset.GLACIER_FROST,
            "DRAKE_AMBER" to ThemePreset.SALVAGE_AMBER,
            "AEGIS_CRIMSON" to ThemePreset.TACTICAL_CRIMSON,
        )

        for ((legacyId, expectedPreset) in aliasCases) {
            val payload = """
                {
                  "themePreset": "$legacyId",
                  "visibleStats": ["HEALTH", "HYDRATION"],
                  "statOrder": ["HYDRATION", "HEALTH"],
                  "keepScreenOnWhilePlaying": true,
                  "alertConfig": {
                    "hapticsEnabled": false,
                    "healthWarnPct": 40
                  },
                  "updatedAtUnixMs": 1765000111222
                }
            """.trimIndent().encodeToByteArray()

            val decoded = ProtocolJson.decodeConfig(payload)
            assertEquals("Alias $legacyId should map to $expectedPreset", expectedPreset, decoded.themePreset)
            assertEquals(setOf(PlayerStatId.HEALTH, PlayerStatId.HYDRATION), decoded.visibleStats)
            assertEquals(listOf(PlayerStatId.HYDRATION, PlayerStatId.HEALTH), decoded.statOrder)
            assertTrue(decoded.keepScreenOnWhilePlaying)
            assertFalse(decoded.alertConfig.hapticsEnabled)
            assertEquals(40, decoded.alertConfig.healthWarnPct)

            val reserialized = ProtocolJson.encodeConfig(decoded).decodeToString()
            assertTrue(
                "Re-serialized config should contain ${expectedPreset.name}",
                reserialized.contains("\"themePreset\":\"${expectedPreset.name}\""),
            )
            assertFalse(
                "Re-serialized config must not emit legacy ID $legacyId",
                reserialized.contains(legacyId),
            )
        }
    }

    @Test
    fun unknownNullAndNonStringThemePresetsFallBackToClassicCyanAndPreserveOtherFields() {
        val rawThemeValues = listOf(
            "\"UNKNOWN_FUTURE_THEME\"",
            "\"\"",
            "null",
            "123",
            "true",
            "{\"id\":\"CLASSIC_CYAN\"}",
            "[\"CLASSIC_CYAN\"]",
        )

        val expectedVisibleStats = setOf(
            PlayerStatId.HEALTH,
            PlayerStatId.BLOOD_OXYGEN,
            PlayerStatId.RADIATION,
            PlayerStatId.CONTRACT,
        )
        val expectedStatOrder = listOf(
            PlayerStatId.CONTRACT,
            PlayerStatId.RADIATION,
            PlayerStatId.BLOOD_OXYGEN,
            PlayerStatId.HEALTH,
        )
        val expectedAlertConfig = AlertConfig(
            hapticsEnabled = false,
            healthWarnPct = 55,
            healthDangerPct = 30,
            oxygenDangerPct = 40,
            radiationWarnRate = 0.9f,
            coldTempWarnC = -25f,
            heatTempWarnC = 48f,
            alertCooldownSeconds = 45,
        )

        for (rawValue in rawThemeValues) {
            val payload = """
                {
                  "themePreset": $rawValue,
                  "customAccentArgb": 4284994792,
                  "visibleStats": ["HEALTH", "BLOOD_OXYGEN", "RADIATION", "CONTRACT"],
                  "statOrder": ["CONTRACT", "RADIATION", "BLOOD_OXYGEN", "HEALTH"],
                  "keepScreenOnWhilePlaying": true,
                  "alertConfig": {
                    "hapticsEnabled": false,
                    "healthWarnPct": 55,
                    "healthDangerPct": 30,
                    "oxygenDangerPct": 40,
                    "radiationWarnRate": 0.9,
                    "coldTempWarnC": -25.0,
                    "heatTempWarnC": 48.0,
                    "alertCooldownSeconds": 45
                  },
                  "updatedAtUnixMs": 1765000999888
                }
            """.trimIndent().encodeToByteArray()

            val decoded = ProtocolJson.decodeConfig(payload)
            assertEquals("Raw value $rawValue should fall back to CLASSIC_CYAN", ThemePreset.CLASSIC_CYAN, decoded.themePreset)
            assertEquals(4284994792L, decoded.customAccentArgb)
            assertEquals(expectedVisibleStats, decoded.visibleStats)
            assertEquals(expectedStatOrder, decoded.statOrder)
            assertTrue(decoded.keepScreenOnWhilePlaying)
            assertEquals(expectedAlertConfig, decoded.alertConfig)
            assertEquals(1_765_000_999_888L, decoded.updatedAtUnixMs)
        }
    }

    @Test
    fun themePresetsContainZeroForbiddenCigOrLoreSubstrings() {
        val forbiddenSubstrings = listOf(
            // CIG & game branding
            "star citizen", "starcitizen", "squadron 42", "sq42",
            "roberts space", "cloud imperium", "mobiglas",
            // Unambiguous manufacturers, aliens, planets, & ships
            "aegis", "anvil", "crusader", "consolidated outland", "esperia",
            "gatac", "mirai", "aopoa", "vanduul", "tevarin", "tumbril", "greycat", "kruger",
            "microtech", "hurston", "arccorp", "stanton", "lorville", "area18",
            "new babbage", "orison", "levski", "grimhex", "delamar", "daymar",
            "cutlass", "gladius", "sabre", "hornet", "carrack", "constellation",
            "caterpillar", "reclaimer", "prospector", "vanguard", "scorpius",
            "corsair", "polaris", "javelin", "syulen", "khartu", "glaive", "scythe",
        )
        val forbiddenTokens = listOf(
            "cig", "rsi", "drake", "origin", "misc", "argo", "banu", "xi'an", "xian",
            "pyro", "nyx", "yela", "cellin", "clio", "euterpe", "calliope",
            "avenger", "mole", "mercury", "hercules", "eclipse", "redeemer",
            "vulture", "cutter", "zeus", "idris", "kraken", "bengal", "prowler", "defender",
        ).map { token ->
            token to Regex("(?<![a-z0-9])${Regex.escape(token)}(?![a-z0-9])")
        }

        for (preset in ThemePreset.entries) {
            assertEquals(preset.name.lowercase(), preset.wffId)
            assertTrue(preset.displayName.isNotBlank())
            assertTrue(preset.tagline.isNotBlank())

            val fieldsToCheck = listOf(
                "name" to preset.name,
                "wffId" to preset.wffId,
                "displayName" to preset.displayName,
                "tagline" to preset.tagline,
            )
            for ((fieldName, value) in fieldsToCheck) {
                val lowered = value.lowercase()
                for (forbidden in forbiddenSubstrings) {
                    assertFalse(
                        "ThemePreset.${preset.name}.$fieldName ('$value') contains forbidden term '$forbidden'",
                        lowered.contains(forbidden),
                    )
                }
                for ((token, pattern) in forbiddenTokens) {
                    assertFalse(
                        "ThemePreset.${preset.name}.$fieldName ('$value') contains forbidden token '$token'",
                        pattern.containsMatchIn(lowered),
                    )
                }
            }
        }
    }
}
