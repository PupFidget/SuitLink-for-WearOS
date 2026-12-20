package com.unofficial.mobiglas.phone.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.unofficial.mobiglas.protocol.MobiGlasConfig
import com.unofficial.mobiglas.protocol.ProtocolJson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.configDataStore by preferencesDataStore(name = "mobiglas_phone_config")

class PhoneConfigRepository(private val context: Context) {

    private val configJsonKey = stringPreferencesKey("config_json_v1")

    val configFlow: Flow<MobiGlasConfig> = context.configDataStore.data.map { prefs ->
        val raw = prefs[configJsonKey] ?: return@map MobiGlasConfig()
        runCatching { ProtocolJson.decodeConfig(raw.encodeToByteArray()) }
            .getOrDefault(MobiGlasConfig())
    }

    suspend fun current(): MobiGlasConfig = configFlow.first()

    suspend fun update(transform: (MobiGlasConfig) -> MobiGlasConfig): MobiGlasConfig {
        val next = transform(current()).copy(updatedAtUnixMs = System.currentTimeMillis())
        save(next)
        return next
    }

    suspend fun saveIfNewer(incoming: MobiGlasConfig) {
        val existing = current()
        if (incoming.updatedAtUnixMs > existing.updatedAtUnixMs) {
            save(incoming)
        }
    }

    private suspend fun save(config: MobiGlasConfig) {
        val encoded = ProtocolJson.encodeConfig(config).decodeToString()
        context.configDataStore.edit { it[configJsonKey] = encoded }
    }
}
