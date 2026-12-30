package space.suitlink.phone.bridge

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import space.suitlink.phone.MainActivity
import space.suitlink.phone.R
import space.suitlink.phone.data.PhoneConfigRepository
import space.suitlink.phone.data.SecureConnectionStore
import space.suitlink.protocol.BridgeStatus
import space.suitlink.protocol.ConnectionState
import space.suitlink.protocol.GameConnectionConfig
import space.suitlink.protocol.PlayerTelemetrySnapshot
import space.suitlink.protocol.SuitLinkConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Foreground service bridging Star Citizen 5.0 External gRPC -> Android Phone -> Wear OS Data Layer.
 */
class TelemetryBridgeService : LifecycleService() {

    private lateinit var telemetrySource: DirectScGrpcTelemetrySource
    private lateinit var wearBridge: WearBridgeClient
    private lateinit var connectionStore: SecureConnectionStore
    private lateinit var configRepo: PhoneConfigRepository

    private var bridgeJob: Job? = null
    private var shutdownJob: Job? = null
    private val serviceGeneration = AtomicLong(0L)
    private val cleanupDispatched = AtomicBoolean(false)
    private val shutdownScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var currentAccentArgb: Int = SuitLinkConfig().activeAccentArgb.toInt()

    @Volatile
    private var lastNotificationText: String = "Connecting to Star Citizen..."

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        telemetrySource = DirectScGrpcTelemetrySource(applicationContext)
        wearBridge = WearBridgeClient(applicationContext)
        connectionStore = SecureConnectionStore(applicationContext)
        configRepo = PhoneConfigRepository(applicationContext)
        ensureChannel()

        lifecycleScope.launch {
            configRepo.configFlow.collect { config ->
                val nextAccent = config.activeAccentArgb.toInt()
                val changed = currentAccentArgb != nextAccent
                currentAccentArgb = nextAccent
                if (changed && _isRunning.value) {
                    updateNotification(lastNotificationText)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_STOP) {
            stopBridge()
            return START_NOT_STICKY
        }

        shutdownJob?.cancel()
        shutdownJob = null
        cleanupDispatched.set(false)
        val gen = serviceGeneration.incrementAndGet()
        lastNotificationText = "Connecting to Star Citizen..."
        startForeground(NOTIFICATION_ID, buildNotification(lastNotificationText))
        startConnectionLoop(gen)
        return START_STICKY
    }

    private fun startConnectionLoop(gen: Long) {
        bridgeJob?.cancel()

        _isRunning.value = true
        bridgeJob = lifecycleScope.launch {
            val connection = connectionStore.connectionFlow.first()
            if (connection == null) {
                stopBridge()
                return@launch
            }
            if (serviceGeneration.get() != gen) return@launch

            val now = System.currentTimeMillis()
            val connectingSnap = PlayerTelemetrySnapshot(
                connectionState = ConnectionState.CONNECTING,
                updatedAtUnixMs = now,
                statusDetail = "Connecting to ${LanHostValidator.stripZoneId(connection.host)}:${connection.port}...",
            )
            val connectingNotificationText = statusSummary(ConnectionState.CONNECTING)
            var lastLoopNotificationText = connectingNotificationText
            lastNotificationText = connectingNotificationText
            var lastPushedStatus = BridgeStatus(
                bridgeRunning = true,
                pcConfigured = true,
                pcConnectionState = ConnectionState.CONNECTING,
                statusDetail = connectingSnap.statusDetail,
                updatedAtUnixMs = now,
            )
            _latestSnapshot.value = connectingSnap
            val initialConfig = configRepo.current()
            currentAccentArgb = initialConfig.activeAccentArgb.toInt()
            updateNotification(connectingNotificationText)

            wearBridge.setBridgeActiveCapability(true)
            wearBridge.pushBridgeStatus(lastPushedStatus)
            wearBridge.pushConfig(initialConfig)

            telemetrySource.start(this, connection)
            telemetrySource.snapshots.collect { snap ->
                if (serviceGeneration.get() != gen) return@collect
                _latestSnapshot.value = snap
                val nextNotificationText = statusSummary(snap.connectionState)
                if (nextNotificationText != lastLoopNotificationText) {
                    lastLoopNotificationText = nextNotificationText
                    lastNotificationText = nextNotificationText
                    updateNotification(nextNotificationText)
                }
                wearBridge.pushTelemetry(snap)
                val candidateStatus = BridgeStatus(
                    bridgeRunning = true,
                    pcConfigured = true,
                    pcConnectionState = snap.connectionState,
                    statusDetail = snap.statusDetail,
                    updatedAtUnixMs = System.currentTimeMillis(),
                )
                if (WearBridgeClient.shouldPushBridgeStatus(lastPushedStatus, candidateStatus)) {
                    lastPushedStatus = candidateStatus
                    wearBridge.pushBridgeStatus(candidateStatus)
                }
            }
        }
    }

    private suspend fun runProbeWithPausedBridge(config: GameConnectionConfig): ConnectionProbeResult {
        val pausedGen = serviceGeneration.incrementAndGet()
        val wasRunning = _isRunning.value
        if (wasRunning) {
            bridgeJob?.cancel()
            bridgeJob = null
            telemetrySource.stop()
        }
        return try {
            telemetrySource.testConnection(config)
        } finally {
            if (_isRunning.value && serviceGeneration.get() == pausedGen) {
                val resumeGen = serviceGeneration.incrementAndGet()
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    if (_isRunning.value && serviceGeneration.get() == resumeGen) {
                        startConnectionLoop(resumeGen)
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        if (activeInstance === this) {
            activeInstance = null
        }
        val gen = serviceGeneration.incrementAndGet()
        _isRunning.value = false
        bridgeJob?.cancel()
        bridgeJob = null
        telemetrySource.stop()

        if (cleanupDispatched.compareAndSet(false, true)) {
            val now = System.currentTimeMillis()
            val stoppedSnap = PlayerTelemetrySnapshot(
                connectionState = ConnectionState.DISCONNECTED,
                updatedAtUnixMs = now,
                statusDetail = "Bridge stopped",
            )
            _latestSnapshot.value = stoppedSnap
            val destroyScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            destroyScope.launch {
                try {
                    pushStoppedState(stoppedSnap, now, expectedGen = null)
                } finally {
                    destroyScope.cancel()
                }
            }
        }
        if (serviceGeneration.get() == gen) {
            shutdownScope.cancel()
        }
        super.onDestroy()
    }

    private fun stopBridge() {
        shutdownJob?.cancel()
        val stopGen = serviceGeneration.incrementAndGet()
        _isRunning.value = false
        bridgeJob?.cancel()
        bridgeJob = null
        telemetrySource.stop()

        val now = System.currentTimeMillis()
        val stoppedSnap = PlayerTelemetrySnapshot(
            connectionState = ConnectionState.DISCONNECTED,
            updatedAtUnixMs = now,
            statusDetail = "Bridge stopped",
        )
        _latestSnapshot.value = stoppedSnap

        if (!cleanupDispatched.compareAndSet(false, true)) {
            if (serviceGeneration.get() == stopGen) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            return
        }

        shutdownJob = shutdownScope.launch {
            if (serviceGeneration.get() != stopGen) return@launch
            pushStoppedState(stoppedSnap, now, expectedGen = stopGen)
            if (serviceGeneration.get() == stopGen) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private suspend fun pushStoppedState(
        stoppedSnap: PlayerTelemetrySnapshot,
        now: Long,
        expectedGen: Long?,
    ) {
        withContext(NonCancellable) {
            withTimeoutOrNull(SHUTDOWN_CLEANUP_TIMEOUT_MS) {
                if (expectedGen != null && serviceGeneration.get() != expectedGen) return@withTimeoutOrNull
                val hasConfig = runCatching { connectionStore.connectionFlow.first() != null }.getOrDefault(false)
                if (expectedGen != null && serviceGeneration.get() != expectedGen) return@withTimeoutOrNull
                wearBridge.setBridgeActiveCapability(false)
                if (expectedGen != null && serviceGeneration.get() != expectedGen) return@withTimeoutOrNull
                wearBridge.pushBridgeStatus(
                    BridgeStatus(
                        bridgeRunning = false,
                        pcConfigured = hasConfig,
                        pcConnectionState = ConnectionState.DISCONNECTED,
                        statusDetail = "Bridge stopped",
                        updatedAtUnixMs = now,
                    )
                )
                if (expectedGen != null && serviceGeneration.get() != expectedGen) return@withTimeoutOrNull
                wearBridge.pushTelemetry(stoppedSnap)
            }
        }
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
            .setSmallIcon(R.drawable.ic_notification_suitlink)
            .setColor(currentAccentArgb)
            .setContentTitle("SuitLink Telemetry Bridge")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    private fun updateNotification(text: String) {
        lastNotificationText = text
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(text))
    }

    companion object {
        private const val CHANNEL_ID = "suitlink_bridge_channel"
        private const val NOTIFICATION_ID = 4201
        private const val SHUTDOWN_CLEANUP_TIMEOUT_MS = 1_500L
        const val ACTION_START = "space.suitlink.phone.ACTION_START_BRIDGE"
        const val ACTION_RELOAD = "space.suitlink.phone.ACTION_RELOAD_BRIDGE"
        const val ACTION_STOP = "space.suitlink.phone.ACTION_STOP_BRIDGE"

        @Volatile
        private var activeInstance: TelemetryBridgeService? = null

        @Volatile
        private var standaloneProbeSource: DirectScGrpcTelemetrySource? = null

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

        fun reload(context: Context) {
            if (!isRunning.value) return
            val intent = Intent(context, TelemetryBridgeService::class.java).setAction(ACTION_RELOAD)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, TelemetryBridgeService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }

        suspend fun testConnection(context: Context, config: GameConnectionConfig): ConnectionProbeResult {
            val runningService = activeInstance
            if (runningService != null && isRunning.value) {
                return runningService.runProbeWithPausedBridge(config)
            }
            val probeSource = standaloneProbeSource ?: synchronized(this) {
                standaloneProbeSource ?: DirectScGrpcTelemetrySource(context.applicationContext).also {
                    standaloneProbeSource = it
                }
            }
            return probeSource.testConnection(config)
        }

        internal fun applyDebugMockState(running: Boolean, snapshot: PlayerTelemetrySnapshot) {
            _isRunning.value = running
            _latestSnapshot.value = snapshot
        }
    }
}
