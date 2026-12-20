package com.unofficial.mobiglas.phone.bridge

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.unofficial.mobiglas.phone.MainActivity
import com.unofficial.mobiglas.phone.data.PhoneConfigRepository
import com.unofficial.mobiglas.phone.data.SecureConnectionStore
import com.unofficial.mobiglas.protocol.ConnectionState
import com.unofficial.mobiglas.protocol.PlayerTelemetrySnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Foreground service bridging Star Citizen 5.0 External gRPC -> Android Phone -> Wear OS Data Layer.
 */
class TelemetryBridgeService : LifecycleService() {

    private val telemetrySource: TelemetrySource = DirectScGrpcTelemetrySource()
    private lateinit var wearBridge: WearBridgeClient
    private lateinit var connectionStore: SecureConnectionStore
    private lateinit var configRepo: PhoneConfigRepository

    override fun onCreate() {
        super.onCreate()
        wearBridge = WearBridgeClient(this)
        connectionStore = SecureConnectionStore(this)
        configRepo = PhoneConfigRepository(this)
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_STOP) {
            stopBridge()
            return START_NOT_STICKY
        }

        startForeground(NOTIFICATION_ID, buildNotification("Connecting to Star Citizen..."))
        _isRunning.value = true

        lifecycleScope.launch {
            val connection = connectionStore.connectionFlow.first()
            if (connection == null) {
                stopBridge()
                return@launch
            }
            wearBridge.pushConfig(configRepo.current())
            telemetrySource.start(lifecycleScope, connection)
            telemetrySource.snapshots.collectLatest { snap ->
                _latestSnapshot.value = snap
                updateNotification(statusSummary(snap.connectionState))
                wearBridge.pushTelemetry(snap)
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        telemetrySource.stop()
        _isRunning.value = false
        super.onDestroy()
    }

    private fun stopBridge() {
        telemetrySource.stop()
        _isRunning.value = false
        _latestSnapshot.value = PlayerTelemetrySnapshot(connectionState = ConnectionState.DISCONNECTED)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun statusSummary(state: ConnectionState): String = when (state) {
        ConnectionState.ACTIVE -> "Live Star Citizen telemetry active"
        ConnectionState.INCAPACITATED -> "Alert: Character incapacitated"
        ConnectionState.STANDBY_FRONT_END -> "Standby — Star Citizen in menu"
        ConnectionState.STANDBY_LOADING -> "Standby — Loading"
        ConnectionState.CONNECTING -> "Connecting to Star Citizen..."
        ConnectionState.UNAUTHENTICATED -> "Passphrase rejected — update in SuitLink"
        ConnectionState.DISCONNECTED -> "Disconnected from Star Citizen"
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Telemetry Bridge",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Relays live Star Citizen player telemetry to your Wear OS watch"
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, TelemetryBridgeService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("SuitLink Telemetry Bridge")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(text))
    }

    companion object {
        private const val CHANNEL_ID = "mobiglas_bridge_channel"
        private const val NOTIFICATION_ID = 4201
        const val ACTION_START = "com.unofficial.mobiglas.phone.ACTION_START_BRIDGE"
        const val ACTION_STOP = "com.unofficial.mobiglas.phone.ACTION_STOP_BRIDGE"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _latestSnapshot = MutableStateFlow(
            PlayerTelemetrySnapshot(connectionState = ConnectionState.DISCONNECTED)
        )
        val latestSnapshot: StateFlow<PlayerTelemetrySnapshot> = _latestSnapshot.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, TelemetryBridgeService::class.java).setAction(ACTION_START)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, TelemetryBridgeService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }
    }
}
