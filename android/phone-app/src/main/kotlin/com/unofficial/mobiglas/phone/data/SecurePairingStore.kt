package com.unofficial.mobiglas.phone.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.unofficial.mobiglas.protocol.PairingPayload
import com.unofficial.mobiglas.protocol.ProtocolJson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.pairingDataStore by preferencesDataStore(name = "mobiglas_secure_pairing")

/**
 * Encrypts the PC relay pairing token and pinned TLS SHA-256 fingerprint using Android Keystore
 * AES/GCM/NoPadding. Never stores the Star Citizen Game Telemetry Passphrase.
 */
class SecurePairingStore(private val context: Context) {

    private val encryptedKey = stringPreferencesKey("pairing_blob_v1")

    val pairingFlow: Flow<PairingPayload?> = context.pairingDataStore.data.map { prefs ->
        val encoded = prefs[encryptedKey] ?: return@map null
        runCatching { decrypt(encoded) }
            .mapCatching { ProtocolJson.codec.decodeFromString<PairingPayload>(it) }
            .getOrNull()
    }

    suspend fun savePairing(payload: PairingPayload) {
        val json = ProtocolJson.codec.encodeToString(payload)
        val encrypted = encrypt(json)
        context.pairingDataStore.edit { it[encryptedKey] = encrypted }
    }

    suspend fun clearPairing() {
        context.pairingDataStore.edit { it.remove(encryptedKey) }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.encodeToByteArray())
        val combined = ByteArray(1 + iv.size + ciphertext.size)
        combined[0] = iv.size.toByte()
        iv.copyInto(combined, destinationOffset = 1)
        ciphertext.copyInto(combined, destinationOffset = 1 + iv.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        val ivLength = combined[0].toInt() and 0xFF
        val iv = combined.copyOfRange(1, 1 + ivLength)
        val ciphertext = combined.copyOfRange(1 + ivLength, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(ciphertext).decodeToString()
    }

    private companion object {
        const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        const val KEY_ALIAS = "mobiglas_pairing_aes256_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
