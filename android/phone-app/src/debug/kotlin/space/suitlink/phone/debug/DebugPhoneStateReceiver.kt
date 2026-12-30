package space.suitlink.phone.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import space.suitlink.phone.bridge.TelemetryBridgeService
import space.suitlink.phone.bridge.WatchInstallManager
import space.suitlink.phone.bridge.WatchInstallStatus
import space.suitlink.phone.bridge.WatchNodeInstallState
import space.suitlink.phone.data.PhoneConfigRepository
import space.suitlink.phone.data.SecureConnectionStore
import space.suitlink.protocol.ConnectionState
import space.suitlink.protocol.GameConnectionConfig
import space.suitlink.protocol.PlayerTelemetrySnapshot
import space.suitlink.protocol.ProtocolJson

/**
 * Debug-build-only receiver for injecting mock telemetry, connection config, theme config,
 * and paired watch state on emulators. Never compiled into release or sideload APKs.
 */
class DebugPhoneStateReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_INJECT) return

        val appCtx = context.applicationContext
        if (intent.getBooleanExtra(EXTRA_CLEAR_OVERRIDE, false)) {
            WatchInstallManager.debugOverrideStatus = null
            TelemetryBridgeService.applyDebugMockState(
                running = false,
                snapshot = PlayerTelemetrySnapshot(connectionState = ConnectionState.DISCONNECTED),
            )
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
        val hasBridgeExtra = intent.hasExtra(EXTRA_BRIDGE_RUNNING)
        val bridgeRunning = intent.getBooleanExtra(EXTRA_BRIDGE_RUNNING, true)

        val host = intent.getStringExtra(EXTRA_HOST)
        val port = intent.getIntExtra(EXTRA_PORT, GameConnectionConfig.DEFAULT_SC_GRPC_PORT)
        val passphrase = intent.getStringExtra(EXTRA_PASSPHRASE)

        val watchName = intent.getStringExtra(EXTRA_WATCH_NAME)
        val wearInstalled = intent.getBooleanExtra(EXTRA_WEAR_INSTALLED, true)
        val watchFaceInstalled = intent.getBooleanExtra(EXTRA_WATCH_FACE_INSTALLED, true)

        if (!watchName.isNullOrBlank()) {
            WatchInstallManager.debugOverrideStatus = WatchInstallStatus(
                nodes = listOf(
                    WatchNodeInstallState(
                        nodeId = "emu-watch-1",
                        displayName = watchName,
                        wearAppInstalled = wearInstalled,
                        watchFaceInstalled = watchFaceInstalled,
                    ),
                ),
            )
        }

        if (snapshot != null) {
            TelemetryBridgeService.applyDebugMockState(running = bridgeRunning, snapshot = snapshot)
        } else if (hasBridgeExtra) {
            TelemetryBridgeService.applyDebugMockState(
                running = bridgeRunning,
                snapshot = TelemetryBridgeService.latestSnapshot.value,
            )
        }

        val needIo = config != null || (!host.isNullOrBlank() && !passphrase.isNullOrBlank())
        if (!needIo) return

        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                if (config != null) {
                    PhoneConfigRepository(appCtx).update { config }
                }
                if (!host.isNullOrBlank() && !passphrase.isNullOrBlank()) {
                    SecureConnectionStore(appCtx).saveConnection(
                        GameConnectionConfig(
                            host = host,
                            port = port,
                            passphrase = passphrase,
                        ),
                    )
                }
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val ACTION_INJECT = "space.suitlink.phone.DEBUG_INJECT_STATE"
        const val EXTRA_PAYLOAD_B64 = "payload_b64"
        const val EXTRA_CONFIG_B64 = "config_b64"
        const val EXTRA_BRIDGE_RUNNING = "bridge_running"
        const val EXTRA_HOST = "host"
        const val EXTRA_PORT = "port"
        const val EXTRA_PASSPHRASE = "passphrase"
        const val EXTRA_WATCH_NAME = "watch_name"
        const val EXTRA_WEAR_INSTALLED = "wear_installed"
        const val EXTRA_WATCH_FACE_INSTALLED = "watch_face_installed"
        const val EXTRA_CLEAR_OVERRIDE = "clear_override"
    }
}
