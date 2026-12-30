package space.suitlink.wear.data

import android.content.Context
import androidx.core.net.toUri
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.CapabilityInfo
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import space.suitlink.protocol.BridgeStatus
import space.suitlink.protocol.ConnectionState
import space.suitlink.protocol.DataLayerPaths
import space.suitlink.protocol.SuitLinkConfig
import space.suitlink.protocol.PlayerTelemetrySnapshot
import space.suitlink.protocol.ProtocolJson
import space.suitlink.wear.widget.WidgetRefreshCoordinator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

private val Context.wearDataStore by preferencesDataStore(
    name = "suitlink_wear_state",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

@Serializable
data class WatchBridgeState(
    val phoneReachable: Boolean = false,
    val bridgeRunning: Boolean = false,
    val pcConfigured: Boolean = false,
    val pcConnectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val statusDetail: String? = null,
    val updatedAtUnixMs: Long = 0L,
)

/**
 * Single source of truth on the watch for live player telemetry, bridge reachability, and user config.
 * Backed by an in-memory StateFlow for instant 1-2 Hz UI updates and DataStore for
 * fast non-blocking reads by Complication providers and Wear OS Widgets.
 */
object WearTelemetryRepository {

    private val snapshotKey = stringPreferencesKey("latest_snapshot_v1")
    private val lastPlayerNameKey = stringPreferencesKey("last_known_player_name_v1")
    private val configKey = stringPreferencesKey("wear_config_v1")
    private val bridgeStateKey = stringPreferencesKey("watch_bridge_state_v1")

    private val stateMutex = Mutex()

    @Volatile
    private var cachedLastPlayerName: String? = null

    @Volatile
    private var bridgeCapabilityPresent: Boolean = false

    @Volatile
    private var activeCapabilityPresent: Boolean = false

    @Volatile
    private var connectedNodesPresent: Boolean = false

    @Volatile
    private var lastCapabilityObservedAtWatchMs: Long = 0L

    @Volatile
    private var lastBridgeStatus: BridgeStatus? = null

    @Volatile
    private var lastBridgeStatusPhoneAtMs: Long = 0L

    @Volatile
    private var lastBridgeStatusReceivedAtWatchMs: Long = 0L

    @Volatile
    private var lastSnapshotPhoneAtMs: Long = 0L

    @Volatile
    private var lastStopBridgeStatusPhoneAtMs: Long = 0L

    @Volatile
    private var hasExplicitBridgeState: Boolean = false

    @Volatile
    private var eventSequence: Long = 0L

    @Volatile
    private var capabilityEventSeq: Long = 0L

    @Volatile
    private var bridgeStatusEventSeq: Long = 0L

    @Volatile
    private var debugOverrideActive: Boolean = false

    @Volatile
    private var cachedConfig: SuitLinkConfig? = null

    @Volatile
    private var lastPersistedBridgeState: WatchBridgeState? = null

    @Volatile
    private var lastReceivedSnapshotKey: Triple<Long, Long, ConnectionState>? = null

    @Volatile
    private var lastReceivedWasPersisted: Boolean = false

    @Volatile
    private var lastPublishedWatchFaceInstalled: Boolean? = null

    private val _liveSnapshot = MutableStateFlow(
        PlayerTelemetrySnapshot(connectionState = ConnectionState.DISCONNECTED),
    )
    val liveSnapshot: StateFlow<PlayerTelemetrySnapshot> = _liveSnapshot.asStateFlow()

    private val _bridgeState = MutableStateFlow(WatchBridgeState())
    val bridgeState: StateFlow<WatchBridgeState> = _bridgeState.asStateFlow()

    /**
     * Pure, deterministic bridge-state resolver.
     * - When `!phoneReachable`, always forces `bridgeRunning = false` and `DISCONNECTED`
     *   (ignoring stale `DataClient` items).
     * - When `phoneReachable`, `bridgeRunning` is `true` if `CAPABILITY_PHONE_BRIDGE_ACTIVE`
     *   has a reachable node OR an up-to-date `PATH_BRIDGE_STATUS` reports `bridgeRunning == true`.
     * - When `bridgeStatusReceivedAtWatchMs > 0L`, watch-clock observation timestamps are
     *   compared strictly against watch-clock `capabilityUpdatedAtMs` (eliminating phone-vs-watch
     *   wall-clock skew). When `bridgeStatusReceivedAtWatchMs == 0L`, falls back to
     *   `bridgeStatus.updatedAtUnixMs` for pure unit-test inputs.
     */
    fun resolveWatchBridgeState(
        phoneReachable: Boolean,
        activeCapabilityPresent: Boolean = false,
        bridgeStatus: BridgeStatus? = null,
        latestSnapshot: PlayerTelemetrySnapshot? = null,
        capabilityUpdatedAtMs: Long = 0L,
        statusFromLiveMessage: Boolean = false,
        bridgeStatusReceivedAtWatchMs: Long = 0L,
    ): WatchBridgeState {
        if (!phoneReachable) {
            return WatchBridgeState(
                phoneReachable = false,
                bridgeRunning = false,
                pcConfigured = bridgeStatus?.pcConfigured ?: false,
                pcConnectionState = ConnectionState.DISCONNECTED,
                statusDetail = null,
                updatedAtUnixMs = maxOf(
                    bridgeStatus?.updatedAtUnixMs ?: 0L,
                    capabilityUpdatedAtMs,
                ),
            )
        }

        val statusPhoneAt = bridgeStatus?.updatedAtUnixMs ?: 0L
        val hasWatchStatusTimestamp = bridgeStatusReceivedAtWatchMs > 0L
        val effectiveStatusWatchAt = if (hasWatchStatusTimestamp) bridgeStatusReceivedAtWatchMs else statusPhoneAt

        val bridgeRunning = when {
            activeCapabilityPresent -> {
                if (bridgeStatus != null && !bridgeStatus.bridgeRunning) {
                    val liveStopOverride = statusFromLiveMessage &&
                        (effectiveStatusWatchAt == 0L || effectiveStatusWatchAt >= capabilityUpdatedAtMs)
                    val newerStatusStop = effectiveStatusWatchAt > 0L &&
                        capabilityUpdatedAtMs > 0L &&
                        effectiveStatusWatchAt > capabilityUpdatedAtMs
                    !(liveStopOverride || newerStatusStop)
                } else {
                    true
                }
            }
            bridgeStatus != null && bridgeStatus.bridgeRunning -> {
                if (hasWatchStatusTimestamp) {
                    if (statusFromLiveMessage) {
                        bridgeStatusReceivedAtWatchMs >= capabilityUpdatedAtMs
                    } else {
                        statusPhoneAt > 0L && bridgeStatusReceivedAtWatchMs > capabilityUpdatedAtMs
                    }
                } else {
                    when {
                        statusFromLiveMessage -> !(capabilityUpdatedAtMs > statusPhoneAt && statusPhoneAt > 0L)
                        statusPhoneAt <= 0L -> false
                        capabilityUpdatedAtMs > statusPhoneAt -> false
                        else -> true
                    }
                }
            }
            else -> false
        }

        val snapPhoneAt = latestSnapshot?.updatedAtUnixMs ?: 0L
        val snapshotHasContent = latestSnapshot != null && (
            latestSnapshot.updatedAtUnixMs > 0L ||
                latestSnapshot.sequence > 0L ||
                latestSnapshot.connectionState != ConnectionState.DISCONNECTED
            )

        val pcConnectionState: ConnectionState
        val statusDetail: String?
        if (!bridgeRunning) {
            pcConnectionState = ConnectionState.DISCONNECTED
            statusDetail = null
        } else if (latestSnapshot != null && snapshotHasContent && (bridgeStatus == null || snapPhoneAt >= statusPhoneAt)) {
            pcConnectionState = latestSnapshot.connectionState
            statusDetail = when {
                latestSnapshot.isLiveInGame -> latestSnapshot.statusDetail
                !latestSnapshot.statusDetail.isNullOrBlank() -> latestSnapshot.statusDetail
                latestSnapshot.connectionState == ConnectionState.DISCONNECTED -> bridgeStatus?.statusDetail
                else -> null
            }
        } else {
            pcConnectionState = bridgeStatus?.pcConnectionState ?: ConnectionState.DISCONNECTED
            statusDetail = bridgeStatus?.statusDetail
        }

        return WatchBridgeState(
            phoneReachable = true,
            bridgeRunning = bridgeRunning,
            pcConfigured = bridgeStatus?.pcConfigured ?: false,
            pcConnectionState = pcConnectionState,
            statusDetail = statusDetail,
            updatedAtUnixMs = maxOf(statusPhoneAt, snapPhoneAt, capabilityUpdatedAtMs),
        )
    }

    fun configFlow(context: Context): Flow<SuitLinkConfig> =
        context.applicationContext.wearDataStore.data.map { prefs ->
            val raw = prefs[configKey] ?: return@map SuitLinkConfig()
            runCatching { ProtocolJson.decodeConfig(raw.encodeToByteArray()) }
                .getOrDefault(SuitLinkConfig())
        }.distinctUntilChanged().onEach { cfg ->
            cachedConfig = cfg
        }

    suspend fun readLatestSnapshot(context: Context): PlayerTelemetrySnapshot {
        val appCtx = context.applicationContext
        val current = _liveSnapshot.value
        val currentBridge = _bridgeState.value
        if (hasExplicitBridgeState) {
            if (!currentBridge.phoneReachable || !currentBridge.bridgeRunning) {
                if (!current.isLiveInGame && current.connectionState == ConnectionState.DISCONNECTED) {
                    return current
                }
                return PlayerTelemetrySnapshot(
                    connectionState = ConnectionState.DISCONNECTED,
                    playerName = current.playerName ?: readLastKnownPlayerName(appCtx),
                    updatedAtUnixMs = currentBridge.updatedAtUnixMs,
                )
            }
            if (current.sequence > 0L || current.updatedAtUnixMs > 0L) return current
        }
        if (current.sequence > 0L || current.updatedAtUnixMs > 0L) return current

        val prefs = appCtx.wearDataStore.data.first()
        val rawSnapshot = prefs[snapshotKey] ?: return current
        val decodedSnapshot = runCatching { ProtocolJson.decodeSnapshot(rawSnapshot.encodeToByteArray()) }
            .getOrDefault(current)

        val storedBridge = prefs[bridgeStateKey]?.let { rawBridge ->
            runCatching { ProtocolJson.codec.decodeFromString<WatchBridgeState>(rawBridge) }.getOrNull()
        }
        val preservedName = decodedSnapshot.playerName?.trim()?.takeIf { it.isNotEmpty() }
            ?: prefs[lastPlayerNameKey]?.trim()?.takeIf { it.isNotEmpty() }

        // Cold-start GMS reachability check (short timeout; unit tests without GMS fall back to storedBridge).
        val liveGmsState: Pair<Boolean, Boolean>? = withTimeoutOrNull(400L) {
            runCatchingCancellable {
                val nodes = Wearable.getNodeClient(appCtx).connectedNodes.await()
                val activeCap = Wearable.getCapabilityClient(appCtx)
                    .getCapability(DataLayerPaths.CAPABILITY_PHONE_BRIDGE_ACTIVE, CapabilityClient.FILTER_REACHABLE)
                    .await()
                    .nodes
                val bridgeCap = Wearable.getCapabilityClient(appCtx)
                    .getCapability(DataLayerPaths.CAPABILITY_PHONE_BRIDGE, CapabilityClient.FILTER_REACHABLE)
                    .await()
                    .nodes
                val reachable = nodes.isNotEmpty() || activeCap.isNotEmpty() || bridgeCap.isNotEmpty()
                val active = reachable && activeCap.isNotEmpty()
                reachable to active
            }.getOrNull()
        }

        val staleByLiveGms = liveGmsState != null && (
            !liveGmsState.first || (!liveGmsState.second && storedBridge?.bridgeRunning != true)
            )
        val staleByStoredBridge = storedBridge != null &&
            (!storedBridge.phoneReachable || !storedBridge.bridgeRunning) &&
            decodedSnapshot.connectionState != ConnectionState.DISCONNECTED

        if (staleByLiveGms || staleByStoredBridge) {
            return PlayerTelemetrySnapshot(
                connectionState = ConnectionState.DISCONNECTED,
                playerName = preservedName,
                updatedAtUnixMs = storedBridge?.updatedAtUnixMs ?: 0L,
            )
        }

        return decodedSnapshot
    }

    suspend fun readConfig(context: Context): SuitLinkConfig {
        cachedConfig?.let { return it }
        return configFlow(context).first().also { cachedConfig = it }
    }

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

    suspend fun refreshBridgeState(context: Context): WatchBridgeState {
        if (debugOverrideActive) {
            return _bridgeState.value
        }
        val appCtx = context.applicationContext
        val now = System.currentTimeMillis()
        syncWatchFaceInstalledCapability(appCtx)

        val connectedNodes = runCatchingCancellable {
            Wearable.getNodeClient(appCtx).connectedNodes.await()
        }.getOrDefault(emptyList())

        val activeCapNodes = runCatchingCancellable {
            Wearable.getCapabilityClient(appCtx)
                .getCapability(DataLayerPaths.CAPABILITY_PHONE_BRIDGE_ACTIVE, CapabilityClient.FILTER_REACHABLE)
                .await()
                .nodes
        }.getOrDefault(emptySet())

        val bridgeCapNodes = runCatchingCancellable {
            Wearable.getCapabilityClient(appCtx)
                .getCapability(DataLayerPaths.CAPABILITY_PHONE_BRIDGE, CapabilityClient.FILTER_REACHABLE)
                .await()
                .nodes
        }.getOrDefault(emptySet())

        val hasNodes = connectedNodes.isNotEmpty()
        val hasBridgeCap = bridgeCapNodes.isNotEmpty()
        val hasActiveCap = activeCapNodes.isNotEmpty()
        val phoneReachable = hasNodes || hasBridgeCap || hasActiveCap

        var dataBridgeStatus: BridgeStatus? = null
        var bestBridgeStatusTs = Long.MIN_VALUE
        var dataSnapshot: PlayerTelemetrySnapshot? = null
        var bestSnapshotTs = Long.MIN_VALUE
        var bestSnapshotSeq = Long.MIN_VALUE
        var dataConfig: SuitLinkConfig? = null
        var bestConfigTs = Long.MIN_VALUE

        runCatchingCancellable {
            Wearable.getDataClient(appCtx)
                .getDataItems("wear://*/suitlink/".toUri(), DataClient.FILTER_PREFIX)
                .await()
                .use { buffer ->
                    for (item in buffer) {
                        val path = item.uri.path ?: continue
                        val dataMap = DataMapItem.fromDataItem(item).dataMap
                        val json = dataMap.getString(DataLayerPaths.KEY_PAYLOAD_JSON) ?: continue
                        val itemUpdatedAt = dataMap.getLong(DataLayerPaths.KEY_UPDATED_AT, 0L)
                        when (path) {
                            DataLayerPaths.PATH_BRIDGE_STATUS -> {
                                val decoded = runCatching {
                                    ProtocolJson.decodeBridgeStatus(json.encodeToByteArray())
                                }.getOrNull() ?: continue
                                val ts = maxOf(itemUpdatedAt, decoded.updatedAtUnixMs)
                                if (dataBridgeStatus == null || ts >= bestBridgeStatusTs) {
                                    dataBridgeStatus = decoded
                                    bestBridgeStatusTs = ts
                                }
                            }
                            DataLayerPaths.PATH_TELEMETRY_SNAPSHOT -> {
                                val decoded = runCatching {
                                    ProtocolJson.decodeSnapshot(json.encodeToByteArray())
                                }.getOrNull() ?: continue
                                val ts = maxOf(itemUpdatedAt, decoded.updatedAtUnixMs)
                                if (dataSnapshot == null || ts > bestSnapshotTs ||
                                    (ts == bestSnapshotTs && decoded.sequence >= bestSnapshotSeq)
                                ) {
                                    dataSnapshot = decoded
                                    bestSnapshotTs = ts
                                    bestSnapshotSeq = decoded.sequence
                                }
                            }
                            DataLayerPaths.PATH_CONFIG_SYNC -> {
                                val decoded = runCatching {
                                    ProtocolJson.decodeConfig(json.encodeToByteArray())
                                }.getOrNull() ?: continue
                                val ts = maxOf(itemUpdatedAt, decoded.updatedAtUnixMs)
                                if (dataConfig == null || ts >= bestConfigTs) {
                                    dataConfig = decoded
                                    bestConfigTs = ts
                                }
                            }
                        }
                    }
                }
        }

        dataConfig?.let { saveIncomingConfigIfNewer(appCtx, it) }

        val resolved = stateMutex.withLock {
            val wasActive = activeCapabilityPresent
            if (!phoneReachable) {
                connectedNodesPresent = false
                bridgeCapabilityPresent = false
                activeCapabilityPresent = false
            } else {
                connectedNodesPresent = hasNodes
                bridgeCapabilityPresent = hasBridgeCap
                activeCapabilityPresent = hasActiveCap
            }

            if (activeCapabilityPresent || (wasActive && !activeCapabilityPresent)) {
                lastCapabilityObservedAtWatchMs = maxOf(lastCapabilityObservedAtWatchMs, now)
                capabilityEventSeq = ++eventSequence
            }

            val incomingStatus = dataBridgeStatus
            if (incomingStatus != null && shouldAcceptBridgeStatus(incomingStatus, fromLiveMessage = false)) {
                lastBridgeStatus = incomingStatus
                if (incomingStatus.updatedAtUnixMs > 0L) {
                    lastBridgeStatusPhoneAtMs = maxOf(lastBridgeStatusPhoneAtMs, incomingStatus.updatedAtUnixMs)
                }
            }

            val candidateSnapshot = dataSnapshot?.takeUnless { snap ->
                isOlderSnapshot(
                    incoming = snap,
                    current = _liveSnapshot.value,
                    stopPhoneAtMs = lastStopBridgeStatusPhoneAtMs,
                )
            }

            val resolvedState = resolveCurrentBridgeStateLocked(
                latestSnapshot = candidateSnapshot ?: _liveSnapshot.value,
                statusFromLiveMessage = false,
            )

            val stateChanged = !hasExplicitBridgeState || !bridgeStateSemanticallyEquals(_bridgeState.value, resolvedState)
            hasExplicitBridgeState = true
            if (stateChanged) {
                _bridgeState.value = resolvedState
            }

            if (!resolvedState.phoneReachable || !resolvedState.bridgeRunning) {
                forceDisconnectedLocked(appCtx, resolvedState, now)
            } else {
                if (stateChanged) {
                    persistBridgeStateIfChanged(appCtx, resolvedState)
                }
                if (candidateSnapshot != null) {
                    applySnapshotLocked(appCtx, candidateSnapshot, persistToDisk = true)
                }
            }

            resolvedState
        }

        if (phoneReachable) {
            val pingNodes = (bridgeCapNodes + activeCapNodes + connectedNodes).distinctBy { it.id }
            val messageClient = Wearable.getMessageClient(appCtx)
            for (node in pingNodes) {
                runCatchingCancellable {
                    messageClient.sendMessage(node.id, DataLayerPaths.PATH_BRIDGE_PING, ByteArray(0)).await()
                }
            }
        }

        return resolved
    }

    suspend fun onCapabilityChanged(context: Context, capabilityInfo: CapabilityInfo) {
        onCapabilityChanged(
            context = context,
            capabilityName = capabilityInfo.name,
            hasReachableNodes = capabilityInfo.nodes.isNotEmpty(),
        )
    }

    suspend fun onCapabilityChanged(
        context: Context,
        capabilityName: String,
        hasReachableNodes: Boolean,
        observedAtMs: Long = System.currentTimeMillis(),
    ) {
        val appCtx = context.applicationContext
        stateMutex.withLock {
            when (capabilityName) {
                DataLayerPaths.CAPABILITY_PHONE_BRIDGE_ACTIVE -> {
                    activeCapabilityPresent = hasReachableNodes
                    lastCapabilityObservedAtWatchMs = maxOf(lastCapabilityObservedAtWatchMs, observedAtMs)
                    capabilityEventSeq = ++eventSequence
                }
                DataLayerPaths.CAPABILITY_PHONE_BRIDGE -> {
                    bridgeCapabilityPresent = hasReachableNodes
                    if (!hasReachableNodes) {
                        connectedNodesPresent = false
                        lastCapabilityObservedAtWatchMs = maxOf(lastCapabilityObservedAtWatchMs, observedAtMs)
                        capabilityEventSeq = ++eventSequence
                    }
                }
                else -> return
            }

            val resolved = resolveCurrentBridgeStateLocked(
                latestSnapshot = _liveSnapshot.value,
                statusFromLiveMessage = false,
            )

            val stateChanged = !hasExplicitBridgeState || !bridgeStateSemanticallyEquals(_bridgeState.value, resolved)
            hasExplicitBridgeState = true
            if (stateChanged) {
                _bridgeState.value = resolved
            }

            if (!resolved.phoneReachable || !resolved.bridgeRunning) {
                forceDisconnectedLocked(appCtx, resolved, maxOf(observedAtMs, resolved.updatedAtUnixMs))
            } else if (stateChanged) {
                persistBridgeStateIfChanged(appCtx, resolved)
            }
        }
    }

    suspend fun onBridgeStatusReceived(
        context: Context,
        status: BridgeStatus,
        phoneReachable: Boolean = true,
        fromLiveMessage: Boolean = false,
        receivedAtWatchMs: Long = System.currentTimeMillis(),
    ) {
        val appCtx = context.applicationContext
        stateMutex.withLock {
            if (!phoneReachable) {
                connectedNodesPresent = false
                bridgeCapabilityPresent = false
                activeCapabilityPresent = false
            } else {
                if (!shouldAcceptBridgeStatus(status, fromLiveMessage)) {
                    return
                }
                connectedNodesPresent = true
                lastBridgeStatus = status
                if (status.updatedAtUnixMs > 0L) {
                    lastBridgeStatusPhoneAtMs = maxOf(lastBridgeStatusPhoneAtMs, status.updatedAtUnixMs)
                }
                if (fromLiveMessage) {
                    lastBridgeStatusReceivedAtWatchMs = maxOf(lastBridgeStatusReceivedAtWatchMs, receivedAtWatchMs)
                    bridgeStatusEventSeq = ++eventSequence
                }
                if (!status.bridgeRunning && status.updatedAtUnixMs > 0L) {
                    lastStopBridgeStatusPhoneAtMs = maxOf(lastStopBridgeStatusPhoneAtMs, status.updatedAtUnixMs)
                } else if (status.bridgeRunning && status.updatedAtUnixMs > lastStopBridgeStatusPhoneAtMs) {
                    lastStopBridgeStatusPhoneAtMs = 0L
                }
            }

            val resolved = resolveCurrentBridgeStateLocked(
                latestSnapshot = _liveSnapshot.value,
                statusFromLiveMessage = fromLiveMessage,
            )

            val stateChanged = !hasExplicitBridgeState || !bridgeStateSemanticallyEquals(_bridgeState.value, resolved)
            hasExplicitBridgeState = true
            if (stateChanged) {
                _bridgeState.value = resolved
            }

            if (!resolved.phoneReachable || !resolved.bridgeRunning) {
                forceDisconnectedLocked(appCtx, resolved, maxOf(receivedAtWatchMs, resolved.updatedAtUnixMs))
            } else if (stateChanged) {
                persistBridgeStateIfChanged(appCtx, resolved)
            }
        }
    }

    suspend fun onConnectedNodesChanged(
        context: Context,
        connectedNodeCount: Int,
        observedAtMs: Long = System.currentTimeMillis(),
    ) {
        val appCtx = context.applicationContext
        val phoneReachable = connectedNodeCount > 0
        stateMutex.withLock {
            if (!phoneReachable) {
                connectedNodesPresent = false
                bridgeCapabilityPresent = false
                activeCapabilityPresent = false
                lastCapabilityObservedAtWatchMs = maxOf(lastCapabilityObservedAtWatchMs, observedAtMs)
                capabilityEventSeq = ++eventSequence
            } else {
                connectedNodesPresent = true
            }
            val resolved = resolveCurrentBridgeStateLocked(
                latestSnapshot = _liveSnapshot.value,
                statusFromLiveMessage = false,
            )
            val stateChanged = !hasExplicitBridgeState || !bridgeStateSemanticallyEquals(_bridgeState.value, resolved)
            hasExplicitBridgeState = true
            if (stateChanged) {
                _bridgeState.value = resolved
            }

            if (!resolved.phoneReachable || !resolved.bridgeRunning) {
                forceDisconnectedLocked(appCtx, resolved, maxOf(observedAtMs, resolved.updatedAtUnixMs))
            } else if (stateChanged) {
                persistBridgeStateIfChanged(appCtx, resolved)
            }
        }
    }

    suspend fun onPeerDisconnected(
        context: Context,
        remainingConnectedNodeCount: Int? = null,
        observedAtMs: Long = System.currentTimeMillis(),
    ) {
        onConnectedNodesChanged(
            context = context,
            connectedNodeCount = remainingConnectedNodeCount ?: 0,
            observedAtMs = observedAtMs,
        )
    }

    suspend fun onLiveSnapshotReceived(
        context: Context,
        snapshot: PlayerTelemetrySnapshot,
        persistToDisk: Boolean,
    ) {
        val appCtx = context.applicationContext
        stateMutex.withLock {
            val currentBridge = _bridgeState.value
            val current = _liveSnapshot.value
            val incomingKey = Triple(snapshot.sequence, snapshot.updatedAtUnixMs, snapshot.connectionState)
            val isExactDuplicate = lastReceivedSnapshotKey == incomingKey &&
                (snapshot.sequence > 0L || snapshot.updatedAtUnixMs > 0L) &&
                (!persistToDisk || lastReceivedWasPersisted)
            if (isExactDuplicate) {
                return
            }
            if (isOlderSnapshot(snapshot, current, lastStopBridgeStatusPhoneAtMs)) {
                return
            }

            if (hasExplicitBridgeState && (!currentBridge.phoneReachable || !currentBridge.bridgeRunning)) {
                if (snapshot.isLiveInGame || (persistToDisk && snapshot.connectionState != ConnectionState.DISCONNECTED)) {
                    return
                }
                if (!currentBridge.phoneReachable) {
                    return
                }
            }

            applySnapshotLocked(appCtx, snapshot, persistToDisk)

            if (!persistToDisk) {
                connectedNodesPresent = true
            }

            // Never allow a DISCONNECTED or CONNECTING PC telemetry snapshot to flip bridgeRunning -> false.
            _bridgeState.update { cur ->
                val reachable = cur.phoneReachable || !persistToDisk
                val pcState = if (cur.bridgeRunning) snapshot.connectionState else ConnectionState.DISCONNECTED
                val detail = if (cur.bridgeRunning) {
                    when {
                        snapshot.isLiveInGame -> snapshot.statusDetail
                        !snapshot.statusDetail.isNullOrBlank() -> snapshot.statusDetail
                        snapshot.connectionState == ConnectionState.DISCONNECTED -> cur.statusDetail
                        else -> null
                    }
                } else {
                    null
                }
                val updatedTs = if (cur.bridgeRunning) {
                    maxOf(cur.updatedAtUnixMs, snapshot.updatedAtUnixMs)
                } else {
                    cur.updatedAtUnixMs
                }
                val next = cur.copy(
                    phoneReachable = reachable,
                    pcConnectionState = pcState,
                    statusDetail = detail,
                    updatedAtUnixMs = updatedTs,
                )
                if (bridgeStateSemanticallyEquals(cur, next)) return@update cur
                next
            }
        }
    }

    suspend fun saveIncomingConfigIfNewer(context: Context, incoming: SuitLinkConfig) {
        val appCtx = context.applicationContext
        val saved = stateMutex.withLock {
            val existing = readConfig(appCtx)
            if (incoming.updatedAtUnixMs > existing.updatedAtUnixMs && incoming != existing) {
                cachedConfig = incoming
                val json = ProtocolJson.encodeConfig(incoming).decodeToString()
                appCtx.wearDataStore.edit { it[configKey] = json }
                true
            } else {
                false
            }
        }
        if (saved) {
            runCatchingCancellable { WidgetRefreshCoordinator.refreshOnConfigChange(appCtx) }
        }
    }

    suspend fun updateConfigFromWatch(
        context: Context,
        transform: (SuitLinkConfig) -> SuitLinkConfig,
    ) {
        val appCtx = context.applicationContext
        val updated = transform(readConfig(appCtx)).copy(updatedAtUnixMs = System.currentTimeMillis())
        cachedConfig = updated
        val json = ProtocolJson.encodeConfig(updated).decodeToString()
        appCtx.wearDataStore.edit { it[configKey] = json }
        runCatchingCancellable { WidgetRefreshCoordinator.refreshOnConfigChange(appCtx) }

        // Push back to Android Phone Companion via Wear OS Data Layer API
        val req = PutDataMapRequest.create(DataLayerPaths.PATH_CONFIG_SYNC).apply {
            dataMap.putString(DataLayerPaths.KEY_PAYLOAD_JSON, json)
            dataMap.putLong(DataLayerPaths.KEY_UPDATED_AT, updated.updatedAtUnixMs)
        }.asPutDataRequest().setUrgent()

        runCatchingCancellable { Wearable.getDataClient(appCtx).putDataItem(req).await() }
    }

    internal fun isWatchFaceInstalled(context: Context): Boolean =
        runCatching {
            @Suppress("DEPRECATION")
            context.applicationContext.packageManager.getPackageInfo(DataLayerPaths.PACKAGE_WATCH_FACE, 0)
            true
        }.getOrDefault(false)

    suspend fun syncWatchFaceInstalledCapability(context: Context) {
        val appCtx = context.applicationContext
        val installed = isWatchFaceInstalled(appCtx)
        if (lastPublishedWatchFaceInstalled == installed) return
        val result = runCatchingCancellable {
            val client = Wearable.getCapabilityClient(appCtx)
            if (installed) {
                client.addLocalCapability(DataLayerPaths.CAPABILITY_WATCH_FACE_INSTALLED).await()
            } else {
                client.removeLocalCapability(DataLayerPaths.CAPABILITY_WATCH_FACE_INSTALLED).await()
            }
        }
        if (result.isSuccess) {
            lastPublishedWatchFaceInstalled = installed
        }
    }

    internal fun resetForTesting() {
        cachedLastPlayerName = null
        bridgeCapabilityPresent = false
        activeCapabilityPresent = false
        connectedNodesPresent = false
        lastCapabilityObservedAtWatchMs = 0L
        lastBridgeStatus = null
        lastBridgeStatusPhoneAtMs = 0L
        lastBridgeStatusReceivedAtWatchMs = 0L
        lastSnapshotPhoneAtMs = 0L
        lastStopBridgeStatusPhoneAtMs = 0L
        hasExplicitBridgeState = false
        eventSequence = 0L
        capabilityEventSeq = 0L
        bridgeStatusEventSeq = 0L
        cachedConfig = null
        lastPublishedWatchFaceInstalled = null
        lastPersistedBridgeState = null
        lastReceivedSnapshotKey = null
        lastReceivedWasPersisted = false
        _liveSnapshot.value = PlayerTelemetrySnapshot(connectionState = ConnectionState.DISCONNECTED)
        _bridgeState.value = WatchBridgeState()
    }

    private fun resolveCurrentBridgeStateLocked(
        latestSnapshot: PlayerTelemetrySnapshot?,
        statusFromLiveMessage: Boolean,
    ): WatchBridgeState {
        val phoneReachable = bridgeCapabilityPresent || activeCapabilityPresent || connectedNodesPresent
        val capWatchAt: Long
        val statusWatchAt: Long
        when {
            capabilityEventSeq > bridgeStatusEventSeq -> {
                statusWatchAt = maxOf(lastBridgeStatusReceivedAtWatchMs, if (lastBridgeStatus != null) 1L else 0L)
                capWatchAt = maxOf(lastCapabilityObservedAtWatchMs, statusWatchAt + 1L)
            }
            bridgeStatusEventSeq > capabilityEventSeq -> {
                capWatchAt = lastCapabilityObservedAtWatchMs
                statusWatchAt = maxOf(lastBridgeStatusReceivedAtWatchMs, capWatchAt + 1L)
            }
            else -> {
                capWatchAt = lastCapabilityObservedAtWatchMs
                statusWatchAt = lastBridgeStatusReceivedAtWatchMs
            }
        }
        return resolveWatchBridgeState(
            phoneReachable = phoneReachable,
            activeCapabilityPresent = activeCapabilityPresent,
            bridgeStatus = lastBridgeStatus,
            latestSnapshot = latestSnapshot,
            capabilityUpdatedAtMs = capWatchAt,
            statusFromLiveMessage = statusFromLiveMessage,
            bridgeStatusReceivedAtWatchMs = statusWatchAt,
        )
    }

    private fun shouldAcceptBridgeStatus(incoming: BridgeStatus, fromLiveMessage: Boolean): Boolean {
        if (lastBridgeStatusPhoneAtMs <= 0L) return true
        if (incoming.updatedAtUnixMs > 0L) {
            return incoming.updatedAtUnixMs >= lastBridgeStatusPhoneAtMs
        }
        return fromLiveMessage && !incoming.bridgeRunning
    }

    private fun isOlderSnapshot(
        incoming: PlayerTelemetrySnapshot,
        current: PlayerTelemetrySnapshot,
        stopPhoneAtMs: Long,
    ): Boolean {
        if (stopPhoneAtMs > 0L && incoming.updatedAtUnixMs in 1 until stopPhoneAtMs) {
            return true
        }
        return when {
            incoming.updatedAtUnixMs > 0L && current.updatedAtUnixMs > 0L -> {
                incoming.updatedAtUnixMs < current.updatedAtUnixMs ||
                    (incoming.updatedAtUnixMs == current.updatedAtUnixMs && incoming.sequence < current.sequence)
            }
            incoming.updatedAtUnixMs == 0L && current.updatedAtUnixMs > 0L -> {
                incoming.sequence <= current.sequence
            }
            incoming.updatedAtUnixMs == 0L && current.updatedAtUnixMs == 0L -> {
                current.sequence > 0L && incoming.sequence < current.sequence
            }
            else -> false
        }
    }

    private suspend fun applySnapshotLocked(
        appCtx: Context,
        snapshot: PlayerTelemetrySnapshot,
        persistToDisk: Boolean,
    ) {
        if (snapshot.updatedAtUnixMs > 0L) {
            lastSnapshotPhoneAtMs = maxOf(lastSnapshotPhoneAtMs, snapshot.updatedAtUnixMs)
        }
        val prevKey = lastReceivedSnapshotKey
        val newKey = Triple(snapshot.sequence, snapshot.updatedAtUnixMs, snapshot.connectionState)
        lastReceivedSnapshotKey = newKey
        if (persistToDisk) {
            lastReceivedWasPersisted = true
        } else if (newKey != prevKey) {
            lastReceivedWasPersisted = false
        }
        _liveSnapshot.value = snapshot
        val cleanedName = snapshot.playerName?.trim()?.takeIf { it.isNotEmpty() }
        val nameChanged = cleanedName != null && cleanedName != cachedLastPlayerName
        if (cleanedName != null) {
            cachedLastPlayerName = cleanedName
        }
        if (persistToDisk || nameChanged) {
            val json = if (persistToDisk) ProtocolJson.encodeSnapshot(snapshot).decodeToString() else null
            appCtx.wearDataStore.edit { prefs ->
                if (json != null) {
                    prefs[snapshotKey] = json
                }
                if (cleanedName != null) {
                    prefs[lastPlayerNameKey] = cleanedName
                }
            }
        }
    }

    private suspend fun forceDisconnectedLocked(
        appCtx: Context,
        bridgeState: WatchBridgeState,
        disconnectedAtMs: Long,
    ) {
        val currentName = _liveSnapshot.value.playerName?.trim()?.takeIf { it.isNotEmpty() }
        val preservedName = currentName ?: readLastKnownPlayerName(appCtx) ?: run {
            val raw = appCtx.wearDataStore.data.first()[snapshotKey]
            raw?.let {
                runCatching { ProtocolJson.decodeSnapshot(it.encodeToByteArray()) }.getOrNull()
                    ?.playerName?.trim()?.takeIf { name -> name.isNotEmpty() }
            }
        }
        if (preservedName != null) {
            cachedLastPlayerName = preservedName
        }
        // Keep _liveSnapshot.updatedAtUnixMs strictly in the phone clock domain so
        // watch-vs-phone wall-clock skew never rejects future snapshots after reconnect.
        val phoneTimestamp = maxOf(
            lastSnapshotPhoneAtMs,
            lastStopBridgeStatusPhoneAtMs,
        )
        val disconnectedSnapshot = PlayerTelemetrySnapshot(
            connectionState = ConnectionState.DISCONNECTED,
            playerName = preservedName,
            updatedAtUnixMs = phoneTimestamp,
        )
        _liveSnapshot.value = disconnectedSnapshot
        lastReceivedSnapshotKey = Triple(disconnectedSnapshot.sequence, disconnectedSnapshot.updatedAtUnixMs, disconnectedSnapshot.connectionState)
        lastReceivedWasPersisted = true
        lastPersistedBridgeState = bridgeState

        val snapJson = ProtocolJson.encodeSnapshot(disconnectedSnapshot).decodeToString()
        val bridgeJson = ProtocolJson.codec.encodeToString(bridgeState)
        appCtx.wearDataStore.edit { prefs ->
            prefs[snapshotKey] = snapJson
            prefs[bridgeStateKey] = bridgeJson
            if (preservedName != null) {
                prefs[lastPlayerNameKey] = preservedName
            }
        }
    }

    internal suspend fun applyDebugMockState(
        context: Context,
        snapshot: PlayerTelemetrySnapshot,
        bridgeState: WatchBridgeState,
    ) {
        val appCtx = context.applicationContext
        stateMutex.withLock {
            debugOverrideActive = true
            hasExplicitBridgeState = true
            _bridgeState.value = bridgeState
            persistBridgeState(appCtx, bridgeState)
            applySnapshotLocked(appCtx, snapshot, persistToDisk = true)
        }
    }

    internal suspend fun applyDebugMockConfig(
        context: Context,
        config: SuitLinkConfig,
    ) {
        val appCtx = context.applicationContext
        val normalized = config.copy(updatedAtUnixMs = maxOf(config.updatedAtUnixMs, System.currentTimeMillis()))
        stateMutex.withLock {
            debugOverrideActive = true
            cachedConfig = normalized
            val json = ProtocolJson.encodeConfig(normalized).decodeToString()
            appCtx.wearDataStore.edit { it[configKey] = json }
        }
        runCatchingCancellable { WidgetRefreshCoordinator.refreshOnConfigChange(appCtx) }
    }

    internal fun clearDebugMockState() {
        debugOverrideActive = false
    }

    private fun bridgeStateSemanticallyEquals(a: WatchBridgeState, b: WatchBridgeState): Boolean =
        a.phoneReachable == b.phoneReachable &&
            a.bridgeRunning == b.bridgeRunning &&
            a.pcConfigured == b.pcConfigured &&
            a.pcConnectionState == b.pcConnectionState &&
            a.statusDetail == b.statusDetail

    private suspend fun persistBridgeStateIfChanged(appCtx: Context, bridgeState: WatchBridgeState) {
        val prev = lastPersistedBridgeState
        if (prev != null && bridgeStateSemanticallyEquals(prev, bridgeState)) {
            return
        }
        persistBridgeState(appCtx, bridgeState)
    }

    private suspend fun persistBridgeState(appCtx: Context, bridgeState: WatchBridgeState) {
        lastPersistedBridgeState = bridgeState
        val bridgeJson = ProtocolJson.codec.encodeToString(bridgeState)
        appCtx.wearDataStore.edit { prefs ->
            prefs[bridgeStateKey] = bridgeJson
        }
    }

    private inline fun <T> runCatchingCancellable(block: () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
}
