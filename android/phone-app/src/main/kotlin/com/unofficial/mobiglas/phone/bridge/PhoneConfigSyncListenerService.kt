package com.unofficial.mobiglas.phone.bridge

import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.WearableListenerService
import com.unofficial.mobiglas.phone.data.PhoneConfigRepository
import com.unofficial.mobiglas.protocol.DataLayerPaths
import com.unofficial.mobiglas.protocol.ProtocolJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Receives setting changes made on the Wear OS watch and persists them on the phone.
 */
class PhoneConfigSyncListenerService : WearableListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        val repo = PhoneConfigRepository(applicationContext)
        for (event in dataEvents) {
            if (event.type != DataEvent.TYPE_CHANGED) continue
            if (event.dataItem.uri.path != DataLayerPaths.PATH_CONFIG_SYNC) continue
            val map = DataMapItem.fromDataItem(event.dataItem).dataMap
            val json = map.getString(DataLayerPaths.KEY_PAYLOAD_JSON) ?: continue
            val config = runCatching { ProtocolJson.decodeConfig(json.encodeToByteArray()) }.getOrNull()
                ?: continue
            scope.launch { repo.saveIfNewer(config) }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
