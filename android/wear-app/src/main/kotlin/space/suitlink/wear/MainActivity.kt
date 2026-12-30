package space.suitlink.wear

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.lifecycleScope
import androidx.wear.compose.foundation.AmbientMode
import androidx.wear.compose.foundation.LocalAmbientModeManager
import androidx.wear.compose.foundation.rememberAmbientModeManager
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Wearable
import space.suitlink.protocol.DataLayerPaths
import space.suitlink.protocol.SuitLinkConfig
import space.suitlink.protocol.ProtocolJson
import space.suitlink.wear.data.WearTelemetryRepository
import space.suitlink.wear.ui.SuitLinkWatchRoot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var refreshJob: Job? = null
    private val palmExitDetector = PalmExitDetector()
    private val pageNavigationRequests = MutableStateFlow(0 to 0L)

    private val capabilityListener = CapabilityClient.OnCapabilityChangedListener { capabilityInfo ->
        val capName = capabilityInfo.name
        val hasNodes = capabilityInfo.nodes.isNotEmpty()
        lifecycleScope.launch(Dispatchers.IO) {
            WearTelemetryRepository.onCapabilityChanged(
                context = applicationContext,
                capabilityName = capName,
                hasReachableNodes = hasNodes,
            )
            if (capName == DataLayerPaths.CAPABILITY_PHONE_BRIDGE && hasNodes) {
                WearTelemetryRepository.refreshBridgeState(applicationContext)
            }
        }
    }

    private val dataListener = DataClient.OnDataChangedListener { dataEvents ->
        val changes = buildList {
            for (event in dataEvents) {
                if (event.type != DataEvent.TYPE_CHANGED) continue
                val path = event.dataItem.uri.path ?: continue
                val json = DataMapItem.fromDataItem(event.dataItem).dataMap
                    .getString(DataLayerPaths.KEY_PAYLOAD_JSON) ?: continue
                add(path to json)
            }
        }
        if (changes.isEmpty()) return@OnDataChangedListener
        lifecycleScope.launch(Dispatchers.IO) {
            for ((path, json) in changes) {
                when (path) {
                    DataLayerPaths.PATH_BRIDGE_STATUS -> {
                        val status = runCatching { ProtocolJson.decodeBridgeStatus(json.encodeToByteArray()) }
                            .getOrNull() ?: continue
                        WearTelemetryRepository.onBridgeStatusReceived(
                            context = applicationContext,
                            status = status,
                            phoneReachable = true,
                            fromLiveMessage = false,
                        )
                    }
                    DataLayerPaths.PATH_TELEMETRY_SNAPSHOT -> {
                        val snapshot = runCatching { ProtocolJson.decodeSnapshot(json.encodeToByteArray()) }
                            .getOrNull() ?: continue
                        WearTelemetryRepository.onLiveSnapshotReceived(
                            context = applicationContext,
                            snapshot = snapshot,
                            persistToDisk = true,
                        )
                    }
                    DataLayerPaths.PATH_CONFIG_SYNC -> {
                        val config = runCatching { ProtocolJson.decodeConfig(json.encodeToByteArray()) }
                            .getOrNull() ?: continue
                        WearTelemetryRepository.saveIncomingConfigIfNewer(applicationContext, config)
                    }
                }
            }
        }
    }

    private val messageListener = MessageClient.OnMessageReceivedListener { messageEvent ->
        val path = messageEvent.path
        val data = messageEvent.data
        lifecycleScope.launch(Dispatchers.IO) {
            when (path) {
                DataLayerPaths.PATH_TELEMETRY_LIVE,
                DataLayerPaths.PATH_TELEMETRY_SNAPSHOT -> {
                    val snapshot = runCatching { ProtocolJson.decodeSnapshot(data) }.getOrNull() ?: return@launch
                    WearTelemetryRepository.onLiveSnapshotReceived(
                        context = applicationContext,
                        snapshot = snapshot,
                        persistToDisk = (path == DataLayerPaths.PATH_TELEMETRY_SNAPSHOT),
                    )
                }
                DataLayerPaths.PATH_BRIDGE_STATUS -> {
                    val status = runCatching { ProtocolJson.decodeBridgeStatus(data) }.getOrNull() ?: return@launch
                    WearTelemetryRepository.onBridgeStatusReceived(
                        context = applicationContext,
                        status = status,
                        phoneReachable = true,
                        fromLiveMessage = true,
                    )
                }
                DataLayerPaths.PATH_CONFIG_SYNC -> {
                    val config = runCatching { ProtocolJson.decodeConfig(data) }.getOrNull() ?: return@launch
                    WearTelemetryRepository.saveIncomingConfigIfNewer(applicationContext, config)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)

        val initialPage = resolveTargetPage(intent)
        pageNavigationRequests.value = initialPage to 0L
        val initialIsLive = WearTelemetryRepository.liveSnapshot.value.isLiveInGame
        setContent {
            val scope = rememberCoroutineScope()
            val ambientManager = rememberAmbientModeManager()
            val configFlow = remember { WearTelemetryRepository.configFlow(applicationContext) }
            val isLiveFlow = remember {
                WearTelemetryRepository.liveSnapshot
                    .map { it.isLiveInGame }
                    .distinctUntilChanged()
            }
            val config by configFlow.collectAsState(initial = SuitLinkConfig())
            val isLiveInGame by isLiveFlow.collectAsState(initial = initialIsLive)
            val onUpdateConfig = remember<((SuitLinkConfig) -> SuitLinkConfig) -> Unit>(scope) {
                { transform ->
                    scope.launch(Dispatchers.IO) {
                        WearTelemetryRepository.updateConfigFromWatch(applicationContext, transform)
                    }
                }
            }

            LaunchedEffect(config.keepScreenOnWhilePlaying, isLiveInGame) {
                if (config.keepScreenOnWhilePlaying && isLiveInGame) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            LaunchedEffect(ambientManager.currentAmbientMode) {
                if (ambientManager.currentAmbientMode is AmbientMode.Ambient &&
                    palmExitDetector.shouldFinishOnAmbientEnter(SystemClock.elapsedRealtime()) &&
                    !isFinishing
                ) {
                    finish()
                }
            }

            CompositionLocalProvider(LocalAmbientModeManager provides ambientManager) {
                SuitLinkWatchRoot(
                    snapshotFlow = WearTelemetryRepository.liveSnapshot,
                    bridgeStateFlow = WearTelemetryRepository.bridgeState,
                    config = config,
                    onUpdateConfig = onUpdateConfig,
                    initialPage = initialPage,
                    pageNavigationRequests = pageNavigationRequests,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val targetPage = resolveTargetPage(intent)
        pageNavigationRequests.value = targetPage to SystemClock.elapsedRealtimeNanos()
    }

    override fun onStart() {
        super.onStart()
        runCatching {
            Wearable.getCapabilityClient(applicationContext).addListener(
                capabilityListener,
                Uri.parse("wear://*/suitlink_phone_bridge"),
                CapabilityClient.FILTER_PREFIX,
            )
        }
        runCatching {
            Wearable.getDataClient(applicationContext).addListener(
                dataListener,
                Uri.parse("wear://*/suitlink/"),
                DataClient.FILTER_PREFIX,
            )
        }
        runCatching {
            Wearable.getMessageClient(applicationContext).addListener(
                messageListener,
                Uri.parse("wear://*/suitlink/"),
                MessageClient.FILTER_PREFIX,
            )
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        palmExitDetector.onWindowTouchAction(ev.actionMasked, SystemClock.elapsedRealtime())
        return super.dispatchTouchEvent(ev)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (palmExitDetector.isSleepKey(keyCode) && !isFinishing) {
            finish()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onResume() {
        super.onResume()
        palmExitDetector.reset()
        refreshJob?.cancel()
        refreshJob = lifecycleScope.launch(Dispatchers.IO) {
            WearTelemetryRepository.refreshBridgeState(applicationContext)
        }
    }

    override fun onPause() {
        val isInteractive = (getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive ?: true
        if (palmExitDetector.shouldFinishOnPause(isInteractive, SystemClock.elapsedRealtime()) && !isFinishing) {
            finish()
        }
        super.onPause()
    }

    override fun onStop() {
        refreshJob?.cancel()
        refreshJob = null
        runCatching { Wearable.getCapabilityClient(applicationContext).removeListener(capabilityListener) }
        runCatching { Wearable.getDataClient(applicationContext).removeListener(dataListener) }
        runCatching { Wearable.getMessageClient(applicationContext).removeListener(messageListener) }
        super.onStop()
    }

    companion object {
        const val EXTRA_TARGET_PAGE = "space.suitlink.wear.EXTRA_TARGET_PAGE"
        const val PAGE_PHYSICAL = 0
        const val PAGE_ENVIRONMENT = 1
        const val PAGE_LOCATION = 2
        const val PAGE_SETTINGS = 3

        internal fun resolveTargetPage(intent: Intent?): Int =
            (intent?.getIntExtra(EXTRA_TARGET_PAGE, PAGE_PHYSICAL) ?: PAGE_PHYSICAL)
                .coerceIn(PAGE_PHYSICAL, PAGE_SETTINGS)
    }
}
