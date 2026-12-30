package space.suitlink.phone.data

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import space.suitlink.protocol.SuitLinkConfig
import space.suitlink.protocol.ProtocolJson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.configDataStore by preferencesDataStore(
    name = "suitlink_phone_config",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

class PhoneConfigRepository(private val context: Context) {

    private val configJsonKey = stringPreferencesKey("config_json_v1")

    val configFlow: Flow<SuitLinkConfig> = context.configDataStore.data.map { prefs ->
        val raw = prefs[configJsonKey] ?: return@map SuitLinkConfig()
        runCatching { ProtocolJson.decodeConfig(raw.encodeToByteArray()) }
            .getOrDefault(SuitLinkConfig())
    }

    suspend fun current(): SuitLinkConfig = configFlow.first()

    suspend fun update(transform: (SuitLinkConfig) -> SuitLinkConfig): SuitLinkConfig {
        val next = transform(current()).copy(updatedAtUnixMs = System.currentTimeMillis())
        save(next)
        return next
    }

    suspend fun saveIfNewer(incoming: SuitLinkConfig) {
        val existing = current()
        if (incoming.updatedAtUnixMs > existing.updatedAtUnixMs) {
            save(incoming)
        }
    }

    private suspend fun save(config: SuitLinkConfig) {
        val encoded = ProtocolJson.encodeConfig(config).decodeToString()
        context.configDataStore.edit { it[configJsonKey] = encoded }
    }
}
