package space.suitlink.wear.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Base64
import space.suitlink.protocol.ProtocolJson
import space.suitlink.wear.complications.ComplicationRefreshCoordinator
import space.suitlink.wear.data.WatchBridgeState
import space.suitlink.wear.data.WearTelemetryRepository
import space.suitlink.wear.widget.WidgetRefreshCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Debug-build-only QA receiver for deterministic mock-data and system-state rendering
 * on standalone emulators. Never compiled into release builds.
 */
class DebugTelemetryReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_INJECT) return
        if (intent.getBooleanExtra(EXTRA_CLEAR_OVERRIDE, false)) {
            WearTelemetryRepository.clearDebugMockState()
            return
        }

        val snapshot = intent.getStringExtra(EXTRA_PAYLOAD_B64)?.let { b64 ->
            runCatching { Base64.decode(b64, Base64.DEFAULT) }
                .mapCatching { ProtocolJson.decodeSnapshot(it) }
                .getOrNull()
        }
        val config = intent.getStringExtra(EXTRA_CONFIG_B64)?.let { b64 ->
            runCatching { Base64.decode(b64, Base64.DEFAULT) }
                .mapCatching { ProtocolJson.decodeConfig(it) }
                .getOrNull()
        }
        if (snapshot == null && config == null) return

        val explicitBridge = if (snapshot != null) {
            intent.getStringExtra(EXTRA_BRIDGE_B64)?.let { bridgeB64 ->
                runCatching { Base64.decode(bridgeB64, Base64.DEFAULT) }
                    .mapCatching { ProtocolJson.codec.decodeFromString<WatchBridgeState>(it.decodeToString()) }
                    .getOrNull()
            } ?: WatchBridgeState(
                phoneReachable = true,
                bridgeRunning = true,
                pcConfigured = true,
                pcConnectionState = snapshot.connectionState,
                statusDetail = snapshot.statusDetail,
                updatedAtUnixMs = System.currentTimeMillis(),
            )
        } else {
            null
        }

        val pending = goAsync()
        val appCtx = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                if (snapshot != null && explicitBridge != null) {
                    WearTelemetryRepository.applyDebugMockState(appCtx, snapshot, explicitBridge)
                    ComplicationRefreshCoordinator.forceRefreshAll(appCtx)
                }
                if (config != null) {
                    WearTelemetryRepository.applyDebugMockConfig(appCtx, config)
                } else if (snapshot != null) {
                    WidgetRefreshCoordinator.refreshOnConfigChange(appCtx)
                }
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val ACTION_INJECT = "space.suitlink.wear.DEBUG_INJECT_SNAPSHOT"
        const val EXTRA_PAYLOAD_B64 = "payload_b64"
        const val EXTRA_BRIDGE_B64 = "bridge_b64"
        const val EXTRA_CONFIG_B64 = "config_b64"
        const val EXTRA_CLEAR_OVERRIDE = "clear_override"
    }
}
