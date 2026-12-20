package com.unofficial.mobiglas.wear.data

import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.unofficial.mobiglas.protocol.DataLayerPaths
import com.unofficial.mobiglas.protocol.ProtocolJson
import com.unofficial.mobiglas.wear.complications.ComplicationRefreshCoordinator
import com.unofficial.mobiglas.wear.widget.MobiGlasWearWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Sole telemetry ingestion entry point on the Wear OS watch.
 * Receives live 1-2 Hz messages and throttled background snapshots strictly from the
 * paired Android Phone Companion over Wear OS Data Layer API.
 */
class WearDataListenerService : WearableListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onMessageReceived(messageEvent: MessageEvent) {
        if (messageEvent.path != DataLayerPaths.PATH_TELEMETRY_LIVE) return
        val snapshot = runCatching { ProtocolJson.decodeSnapshot(messageEvent.data) }.getOrNull() ?: return

        scope.launch {
            WearTelemetryRepository.onLiveSnapshotReceived(applicationContext, snapshot, persistToDisk = false)
            val cfg = WearTelemetryRepository.readConfig(applicationContext)
            HazardHapticController.evaluate(applicationContext, snapshot, cfg.alertConfig)
            ComplicationRefreshCoordinator.maybeRequestRefresh(applicationContext, snapshot)
        }
    }

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        for (event in dataEvents) {
            if (event.type != DataEvent.TYPE_CHANGED) continue
            val path = event.dataItem.uri.path ?: continue
            val map = DataMapItem.fromDataItem(event.dataItem).dataMap
            val json = map.getString(DataLayerPaths.KEY_PAYLOAD_JSON) ?: continue

            when (path) {
                DataLayerPaths.PATH_TELEMETRY_SNAPSHOT -> {
                    val snapshot = runCatching { ProtocolJson.decodeSnapshot(json.encodeToByteArray()) }
                        .getOrNull() ?: continue
                    scope.launch {
                        WearTelemetryRepository.onLiveSnapshotReceived(applicationContext, snapshot, persistToDisk = true)
                        val cfg = WearTelemetryRepository.readConfig(applicationContext)
                        HazardHapticController.evaluate(applicationContext, snapshot, cfg.alertConfig)
                        ComplicationRefreshCoordinator.maybeRequestRefresh(applicationContext, snapshot)
                        runCatching { MobiGlasWearWidget().triggerUpdateAll(applicationContext) }
                    }
                }
                DataLayerPaths.PATH_CONFIG_SYNC -> {
                    val config = runCatching { ProtocolJson.decodeConfig(json.encodeToByteArray()) }
                        .getOrNull() ?: continue
                    scope.launch {
                        WearTelemetryRepository.saveIncomingConfigIfNewer(applicationContext, config)
                        runCatching { MobiGlasWearWidget().triggerUpdateAll(applicationContext) }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
