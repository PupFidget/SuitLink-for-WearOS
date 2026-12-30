package space.suitlink.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import space.suitlink.protocol.GameConnectionConfig
import space.suitlink.protocol.PlayerStatId
import space.suitlink.protocol.ProtocolJson
import space.suitlink.protocol.SuitLinkConfig
import space.suitlink.protocol.ThemePreset
import java.io.File
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

/**
 * JVM tests for persistence serialization, encrypted blob framing recovery,
 * config fallback/empty-stats handling, and sync timestamp conflict resolution.
 *
 * Note: Android Keystore, DataStore, and WearableListenerService runtime classes
 * require Robolectric or an Android device (not in phone-app unit test dependencies).
 */
class PhonePersistenceAndSyncEdgeCaseTest {

    // Mirrors SecureConnectionStore's AES/GCM/NoPadding wire framing: [ivLen][iv][ciphertext]
    private fun encryptBlob(plaintext: String, key: javax.crypto.SecretKey): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ct = cipher.doFinal(plaintext.encodeToByteArray())
        val combined = ByteArray(1 + iv.size + ct.size)
        combined[0] = iv.size.toByte()
        iv.copyInto(combined, destinationOffset = 1)
        ct.copyInto(combined, destinationOffset = 1 + iv.size)
        return Base64.getEncoder().withoutPadding().encodeToString(combined)
    }

    private fun decryptBlobSafely(encoded: String, key: javax.crypto.SecretKey): GameConnectionConfig? =
        runCatching {
            val combined = Base64.getDecoder().decode(encoded)
            val ivLen = combined[0].toInt() and 0xFF
            val iv = combined.copyOfRange(1, 1 + ivLen)
            val ct = combined.copyOfRange(1 + ivLen, combined.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            val json = cipher.doFinal(ct).decodeToString()
            ProtocolJson.codec.decodeFromString<GameConnectionConfig>(json)
        }.getOrNull()

    @Test
    fun secureConnectionBlobLifecycleAndCorruptionRecovery() {
        val key = KeyGenerator.getInstance("AES").apply { init(256, SecureRandom()) }.generateKey()
        val original = GameConnectionConfig(
            host = "192.168.1.50",
            port = 2942,
            passphrase = "Test-Passphrase-2026",
        )

        val encoded = encryptBlob(ProtocolJson.codec.encodeToString(original), key)
        assertFalse("Ciphertext must not contain plaintext passphrase", encoded.contains(original.passphrase))
        assertEquals(original, decryptBlobSafely(encoded, key))

        // Corrupted / truncated / wrong-key blobs must recover safely to null without throwing
        val wrongKey = KeyGenerator.getInstance("AES").apply { init(256, SecureRandom()) }.generateKey()
        assertNull(decryptBlobSafely(encoded, wrongKey))
        assertNull(decryptBlobSafely("", key))
        assertNull(decryptBlobSafely("!!!not-base64!!!", key))
        assertNull(decryptBlobSafely(Base64.getEncoder().encodeToString(byteArrayOf(0x0C, 0x01, 0x02)), key))
        assertNull(decryptBlobSafely(Base64.getEncoder().encodeToString(byteArrayOf(0xFF.toByte(), 0x01)), key))

        // Valid AES-GCM blob containing malformed JSON inside ciphertext must return null
        val corruptedJsonBlob = encryptBlob("{not-valid-json", key)
        assertNull(decryptBlobSafely(corruptedJsonBlob, key))
    }

    @Test
    fun phoneConfigUnknownThemeFallsBackAndEmptyVisibleStatsStayEmpty() {
        val unknownThemePayload = """
            {
              "themePreset": "DELETED_OLD_THEME",
              "visibleStats": [],
              "statOrder": ["HEALTH", "BLOOD_OXYGEN"],
              "updatedAtUnixMs": 5000
            }
        """.trimIndent().encodeToByteArray()

        val decoded = ProtocolJson.decodeConfig(unknownThemePayload)
        assertEquals(ThemePreset.CLASSIC_CYAN, decoded.themePreset)
        assertTrue(decoded.visibleStats.isEmpty())
        assertTrue(decoded.orderedVisibleStats().isEmpty())
        assertEquals(5000L, decoded.updatedAtUnixMs)

        // Legacy theme names migrate cleanly
        val legacy = ProtocolJson.decodeConfig("""{"themePreset":"MICROTECH_FROST"}""".encodeToByteArray())
        assertEquals(ThemePreset.GLACIER_FROST, legacy.themePreset)

        // Corrupted stored config JSON falls back safely to default SuitLinkConfig
        val fallback = runCatching { ProtocolJson.decodeConfig("{corrupt".encodeToByteArray()) }
            .getOrDefault(SuitLinkConfig())
        assertEquals(SuitLinkConfig(), fallback)
    }

    @Test
    fun configSyncTimestampConflictResolutionMatchesLastWriteWins() {
        // Mirrors PhoneConfigRepository.saveIfNewer strictly-greater timestamp rule
        fun resolveSaveIfNewer(existing: SuitLinkConfig, incoming: SuitLinkConfig): SuitLinkConfig =
            if (incoming.updatedAtUnixMs > existing.updatedAtUnixMs) incoming else existing

        val existing = SuitLinkConfig(themePreset = ThemePreset.SALVAGE_AMBER, updatedAtUnixMs = 1_000L)
        val older = SuitLinkConfig(themePreset = ThemePreset.TACTICAL_CRIMSON, updatedAtUnixMs = 999L)
        val equal = SuitLinkConfig(themePreset = ThemePreset.MEDIC_EMERALD, updatedAtUnixMs = 1_000L)
        val newer = SuitLinkConfig(
            themePreset = ThemePreset.GLACIER_FROST,
            visibleStats = setOf(PlayerStatId.HEALTH),
            updatedAtUnixMs = 1_001L,
        )

        assertEquals(existing, resolveSaveIfNewer(existing, older))
        assertEquals(existing, resolveSaveIfNewer(existing, equal))
        assertEquals(newer, resolveSaveIfNewer(existing, newer))
    }

    @Test
    fun syncListenerMalformedPayloadsFailClosedWithoutCrashing() {
        val malformed = listOf("", "   ", "{bad", "[]", "null", "{\"themePreset\":12345}")
        for (raw in malformed) {
            val parsed = runCatching { ProtocolJson.decodeConfig(raw.encodeToByteArray()) }.getOrNull()
            if (raw.contains("themePreset")) {
                // Unknown/non-string themePreset coerces safely to CLASSIC_CYAN
                assertNotNull(parsed)
                assertEquals(ThemePreset.CLASSIC_CYAN, parsed!!.themePreset)
            } else {
                assertNull("Expected null for malformed config payload: $raw", parsed)
            }
        }
    }

    @Test
    fun phonePersistenceSourcesUseKeystoreAndHaveDataStoreCorruptionHandlers() {
        val root = findPhoneMainRoot()
        val storeSrc = File(root, "data/SecureConnectionStore.kt").readText()
        val repoSrc = File(root, "data/PhoneConfigRepository.kt").readText()
        val listenerSrc = File(root, "bridge/PhoneConfigSyncListenerService.kt").readText()

        assertTrue(storeSrc.contains("AndroidKeyStore"))
        assertTrue(storeSrc.contains("AES/GCM/NoPadding"))
        assertTrue(storeSrc.contains("runCatching { decrypt(encoded) }"))
        assertTrue(repoSrc.contains("if (incoming.updatedAtUnixMs > existing.updatedAtUnixMs)"))
        assertTrue(listenerSrc.contains("configRepo.saveIfNewer(config)"))

        // Real reliability gap: if the underlying .preferences_pb file itself is corrupted,
        // preferencesDataStore without corruptionHandler throws CorruptionException.
        assertTrue(
            "PhoneConfigRepository preferencesDataStore should configure ReplaceFileCorruptionHandler",
            repoSrc.contains("corruptionHandler"),
        )
        assertTrue(
            "SecureConnectionStore preferencesDataStore should configure ReplaceFileCorruptionHandler",
            storeSrc.contains("corruptionHandler"),
        )
    }

    private fun findPhoneMainRoot(): File {
        val candidates = listOf(
            File("src/main/kotlin/space/suitlink/phone"),
            File("android/phone-app/src/main/kotlin/space/suitlink/phone"),
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate phone-app src/main/kotlin/space/suitlink/phone from ${File(".").absolutePath}")
    }
}
