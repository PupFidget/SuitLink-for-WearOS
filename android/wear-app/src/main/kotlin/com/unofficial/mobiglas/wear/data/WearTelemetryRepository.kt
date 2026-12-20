package com.unofficial.mobiglas.wear.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.unofficial.mobiglas.protocol.ConnectionState
import com.unofficial.mobiglas.protocol.DataLayerPaths
import com.unofficial.mobiglas.protocol.MobiGlasConfig
import com.unofficial.mobiglas.protocol.PlayerTelemetrySnapshot
import com.unofficial.mobiglas.protocol.ProtocolJson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

private val Context.wearDataStore by preferencesDataStore(name = "mobiglas_wear_state")

/**
 * Single source of truth on the watch for live player telemetry and user config.
 * Backed by an in-memory StateFlow for instant 1-2 Hz UI updates and DataStore for
 * fast non-blocking reads by Complication providers and Wear OS Widgets.
 */
object WearTelemetryRepository {

    private val snapshotKey = stringPreferencesKey("latest_snapshot_v1")
    private val lastPlayerNameKey = stringPreferencesKey("last_known_player_name_v1")
    private val configKey = stringPreferencesKey("wear_config_v1")

    @Volatile
    private var cachedLastPlayerName: String? = null

    private val _liveSnapshot = MutableStateFlow(
        PlayerTelemetrySnapshot(connectionState = ConnectionState.DISCONNECTED)
    )
    val liveSnapshot: StateFlow<PlayerTelemetrySnapshot> = _liveSnapshot.asStateFlow()

    fun configFlow(context: Context): Flow<MobiGlasConfig> =
        context.applicationContext.wearDataStore.data.map { prefs ->
            val raw = prefs[configKey] ?: return@map MobiGlasConfig()
            runCatching { ProtocolJson.decodeConfig(raw.encodeToByteArray()) }
                .getOrDefault(MobiGlasConfig())
        }

    suspend fun readLatestSnapshot(context: Context): PlayerTelemetrySnapshot {
        val current = _liveSnapshot.value
        if (current.sequence > 0L || current.updatedAtUnixMs > 0L) return current
        val raw = context.applicationContext.wearDataStore.data.first()[snapshotKey]
            ?: return current
        return runCatching { ProtocolJson.decodeSnapshot(raw.encodeToByteArray()) }
            .getOrDefault(current)
    }

    suspend fun readConfig(context: Context): MobiGlasConfig =
        configFlow(context).first()

    suspend fun readLastKnownPlayerName(context: Context): String? {
        cachedLastPlayerName?.let { return it }
        val stored = context.applicationContext.wearDataStore.data.first()[lastPlayerNameKey]
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        if (stored != null) {
            cachedLastPlayerName = stored
        }
        return stored
    }

    suspend fun onLiveSnapshotReceived(
        context: Context,
        snapshot: PlayerTelemetrySnapshot,
        persistToDisk: Boolean,
    ) {
        _liveSnapshot.value = snapshot
        val cleanedName = snapshot.playerName?.trim()?.takeIf { it.isNotEmpty() }
        val nameChanged = cleanedName != null && cleanedName != cachedLastPlayerName
        if (cleanedName != null) {
            cachedLastPlayerName = cleanedName
        }
        if (persistToDisk || nameChanged) {
            val json = if (persistToDisk) ProtocolJson.encodeSnapshot(snapshot).decodeToString() else null
            context.applicationContext.wearDataStore.edit { prefs ->
                if (json != null) {
                    prefs[snapshotKey] = json
                }
                if (cleanedName != null) {
                    prefs[lastPlayerNameKey] = cleanedName
                }
            }
        }
    }

    suspend fun saveIncomingConfigIfNewer(context: Context, incoming: MobiGlasConfig) {
        val existing = readConfig(context)
        if (incoming.updatedAtUnixMs >= existing.updatedAtUnixMs) {
            val json = ProtocolJson.encodeConfig(incoming).decodeToString()
            context.applicationContext.wearDataStore.edit { it[configKey] = json }
        }
    }

    suspend fun updateConfigFromWatch(
        context: Context,
        transform: (MobiGlasConfig) -> MobiGlasConfig,
    ) {
        val updated = transform(readConfig(context)).copy(updatedAtUnixMs = System.currentTimeMillis())
        val json = ProtocolJson.encodeConfig(updated).decodeToString()
        context.applicationContext.wearDataStore.edit { it[configKey] = json }

        // Push back to Android Phone Companion via Wear OS Data Layer API
        val req = PutDataMapRequest.create(DataLayerPaths.PATH_CONFIG_SYNC).apply {
            dataMap.putString(DataLayerPaths.KEY_PAYLOAD_JSON, json)
            dataMap.putLong(DataLayerPaths.KEY_UPDATED_AT, updated.updatedAtUnixMs)
        }.asPutDataRequest().setUrgent()

        runCatching { Wearable.getDataClient(context.applicationContext).putDataItem(req).await() }
    }
}
