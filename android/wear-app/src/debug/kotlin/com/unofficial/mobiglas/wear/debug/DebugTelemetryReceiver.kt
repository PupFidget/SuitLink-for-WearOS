package com.unofficial.mobiglas.wear.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Base64
import com.unofficial.mobiglas.protocol.ProtocolJson
import com.unofficial.mobiglas.wear.complications.ComplicationRefreshCoordinator
import com.unofficial.mobiglas.wear.data.WearTelemetryRepository
import com.unofficial.mobiglas.wear.widget.MobiGlasWearWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Debug-build-only QA receiver fed by `windows-relay/examples/cig_mock_harness.rs`
 * (powered by CIG's official `sc-telemetry-mock` crate). Never compiled into release builds.
 */
class DebugTelemetryReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_INJECT) return
        val b64 = intent.getStringExtra(EXTRA_PAYLOAD_B64) ?: return
        val bytes = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull() ?: return
        val snapshot = runCatching { ProtocolJson.decodeSnapshot(bytes) }.getOrNull() ?: return

        val pending = goAsync()
        val appCtx = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                WearTelemetryRepository.onLiveSnapshotReceived(appCtx, snapshot, persistToDisk = true)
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
    }
}
