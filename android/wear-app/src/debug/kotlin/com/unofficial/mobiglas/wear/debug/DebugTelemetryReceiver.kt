package com.unofficial.mobiglas.wear.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Base64
import com.unofficial.mobiglas.protocol.ProtocolJson
import com.unofficial.mobiglas.wear.complications.ComplicationRefreshCoordinator
import com.unofficial.mobiglas.wear.data.WatchBridgeState
import com.unofficial.mobiglas.wear.data.WearTelemetryRepository
import com.unofficial.mobiglas.wear.widget.MobiGlasWearWidget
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

        val b64 = intent.getStringExtra(EXTRA_PAYLOAD_B64) ?: return
        val bytes = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull() ?: return
        val snapshot = runCatching { ProtocolJson.decodeSnapshot(bytes) }.getOrNull() ?: return

        val explicitBridge = intent.getStringExtra(EXTRA_BRIDGE_B64)?.let { bridgeB64 ->
            runCatching { Base64.decode(bridgeB64, Base64.DEFAULT) }
                .mapCatching { ProtocolJson.codec.decodeFromString<WatchBridgeState>(it.decodeToString()) }
                .getOrNull()
        }
        val bridgeState = explicitBridge ?: WatchBridgeState(
            phoneReachable = true,
            bridgeRunning = true,
            pcConfigured = true,
            pcConnectionState = snapshot.connectionState,
            statusDetail = snapshot.statusDetail,
            updatedAtUnixMs = System.currentTimeMillis(),
        )

        val pending = goAsync()
        val appCtx = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                WearTelemetryRepository.applyDebugMockState(appCtx, snapshot, bridgeState)
                ComplicationRefreshCoordinator.maybeRequestRefresh(appCtx, snapshot)
                runCatching { MobiGlasWearWidget().triggerUpdateAll(appCtx) }
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val ACTION_INJECT = "com.unofficial.mobiglas.DEBUG_INJECT_SNAPSHOT"
        const val EXTRA_PAYLOAD_B64 = "payload_b64"
        const val EXTRA_BRIDGE_B64 = "bridge_b64"
        const val EXTRA_CLEAR_OVERRIDE = "clear_override"
    }
}
