package com.unofficial.mobiglas.phone.bridge

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.unofficial.mobiglas.protocol.ConnectionState
import com.unofficial.mobiglas.protocol.GameConnectionConfig
import com.unofficial.mobiglas.protocol.PlayerTelemetrySnapshot
import io.grpc.CallOptions
import io.grpc.ClientInterceptors
import io.grpc.ManagedChannel
import io.grpc.Metadata
import io.grpc.MethodDescriptor
import io.grpc.Status
import io.grpc.StatusRuntimeException
import io.grpc.okhttp.OkHttpChannelBuilder
import io.grpc.stub.ClientCalls
import io.grpc.stub.MetadataUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.ConnectException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.net.SocketFactory

/**
 * Clean pluggable telemetry source interface.
 * Default implementation streams directly from Star Citizen 5.0 LIVE's External gRPC service.
 */
interface TelemetrySource {
    val snapshots: StateFlow<PlayerTelemetrySnapshot>
    fun start(scope: CoroutineScope, config: GameConnectionConfig)
    fun stop()
}

/**
 * Result of a bounded on-demand connectivity & authentication probe against Star Citizen.
 * Diagnostic text is always redacted of passphrases, player names, UEC balances, and file paths.
 */
data class ConnectionProbeResult(
    val success: Boolean,
    val connectionState: ConnectionState,
    val detail: String,
    val latencyMs: Long? = null,
)

/**
 * Candidate network route capable of resolving hostnames and creating network-bound sockets.
 */
interface NetworkRoute {
    val label: String
    fun resolveAll(host: String): List<InetAddress>
    fun createSocket(): Socket
}

fun interface HostResolver {
    fun resolveCandidates(host: String): List<NetworkRoute>
}

fun interface GrpcChannelFactory {
    fun createChannel(
        safeAuthority: String,
        resolvedAddress: InetAddress,
        port: Int,
        socketFactory: SocketFactory,
    ): ManagedChannel
}

enum class NetworkTransportKind {
    LAN,
    VPN,
    CELLULAR,
    OTHER,
}

data class NetworkRouteDescriptor<T>(
    val route: T,
    val kind: NetworkTransportKind,
)

class SystemHostResolver : HostResolver {
    override fun resolveCandidates(host: String): List<NetworkRoute> = listOf(SystemDefaultRoute)

    object SystemDefaultRoute : NetworkRoute {
        override val label: String = "default"
        override fun resolveAll(host: String): List<InetAddress> =
            InetAddress.getAllByName(host).toList()

        override fun createSocket(): Socket = Socket()
    }
}

class AndroidHostResolver(context: Context) : HostResolver {
    private val connectivityManager: ConnectivityManager? =
        context.applicationContext.getSystemService(ConnectivityManager::class.java)

    override fun resolveCandidates(host: String): List<NetworkRoute> {
        val cm = connectivityManager ?: return listOf(SystemHostResolver.SystemDefaultRoute)
        val preference = LanHostValidator.networkPreferenceForHost(host)

        @Suppress("DEPRECATION")
        val allNetworks = runCatching { cm.allNetworks.toList() }.getOrDefault(emptyList())
        val descriptors: List<NetworkRouteDescriptor<NetworkRoute>> = allNetworks.mapNotNull { network ->
            val caps = cm.getNetworkCapabilities(network) ?: return@mapNotNull null
            val kind = classifyCapabilities(caps)
            NetworkRouteDescriptor<NetworkRoute>(
                route = AndroidNetworkRoute(network, kind.name.lowercase()),
                kind = kind,
            )
        }

        val activeKind = cm.activeNetwork
            ?.let { cm.getNetworkCapabilities(it) }
            ?.let(::classifyCapabilities)

        return orderCandidateRoutes<NetworkRoute>(
            preference = preference,
            networks = descriptors,
            defaultRoute = SystemHostResolver.SystemDefaultRoute,
            defaultKind = activeKind,
        )
    }

    private fun classifyCapabilities(caps: NetworkCapabilities): NetworkTransportKind {
        val isVpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        val isLan = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        val isCellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        return when {
            isVpn -> NetworkTransportKind.VPN
            isLan -> NetworkTransportKind.LAN
            isCellular -> NetworkTransportKind.CELLULAR
            else -> NetworkTransportKind.OTHER
        }
    }

    private class AndroidNetworkRoute(
        private val network: Network,
        override val label: String,
    ) : NetworkRoute {
        override fun resolveAll(host: String): List<InetAddress> =
            network.getAllByName(host).toList()

        override fun createSocket(): Socket =
            network.socketFactory.createSocket()
    }

    companion object {
        fun <T> orderCandidateRoutes(
            preference: LanHostValidator.HostNetworkPreference,
            networks: List<NetworkRouteDescriptor<T>>,
            defaultRoute: T,
            defaultKind: NetworkTransportKind?,
        ): List<T> {
            val lan = networks.filter { it.kind == NetworkTransportKind.LAN }.map { it.route }
            val vpn = networks.filter { it.kind == NetworkTransportKind.VPN }.map { it.route }
            val other = networks.filter { it.kind == NetworkTransportKind.OTHER }.map { it.route }
            val cellular = networks.filter { it.kind == NetworkTransportKind.CELLULAR }.map { it.route }

            val nonCellular = when (preference) {
                LanHostValidator.HostNetworkPreference.LAN_FIRST -> lan + vpn + other
                LanHostValidator.HostNetworkPreference.VPN_FIRST -> vpn + lan + other
                LanHostValidator.HostNetworkPreference.DEFAULT -> lan + vpn + other
            }

            val ordered = nonCellular.toMutableList()
            val hasNonCellular = nonCellular.isNotEmpty()
            val defaultIsCellularOnly = defaultKind == NetworkTransportKind.CELLULAR
            if (!hasNonCellular || !defaultIsCellularOnly) {
                ordered.add(defaultRoute)
            }
            if (!hasNonCellular) {
                for (cell in cellular) {
                    if (cell !in ordered) ordered.add(cell)
                }
            }
            return ordered.distinct()
        }
    }
}

class OkHttpGrpcChannelFactory : GrpcChannelFactory {
    override fun createChannel(
        safeAuthority: String,
        resolvedAddress: InetAddress,
        port: Int,
        socketFactory: SocketFactory,
    ): ManagedChannel {
        val dialHost = LanHostValidator.stripZoneId(resolvedAddress.hostAddress ?: safeAuthority)
        val builder = OkHttpChannelBuilder
            .forAddress(dialHost, port)
            .socketFactory(socketFactory)
            .usePlaintext()
            .keepAliveTime(30, TimeUnit.SECONDS)
            .keepAliveTimeout(10, TimeUnit.SECONDS)
            .keepAliveWithoutCalls(false)
            .maxInboundMessageSize(ScTelemetryProtoDecoder.MAX_FRAME_BYTES)

        if (safeAuthority != dialHost) {
            val authority = if (safeAuthority.contains(':')) {
                "[$safeAuthority]:$port"
            } else {
                "$safeAuthority:$port"
            }
            builder.overrideAuthority(authority)
        }
        return builder.build()
    }
}

internal class PreResolvedSocketFactory(
    private val resolvedAddress: InetAddress,
    private val targetPort: Int,
    private val connectTimeoutMs: Int,
    private val rawSocketCreator: () -> Socket,
) : SocketFactory() {

    override fun createSocket(): Socket = rawSocketCreator()

    override fun createSocket(host: String, port: Int): Socket =
        connectNewSocket(localAddress = null, localPort = 0)

    override fun createSocket(
        host: String,
        port: Int,
        localHost: InetAddress,
        localPort: Int,
    ): Socket = connectNewSocket(localAddress = localHost, localPort = localPort)

    override fun createSocket(host: InetAddress, port: Int): Socket =
        connectNewSocket(localAddress = null, localPort = 0)

    override fun createSocket(
        address: InetAddress,
        port: Int,
        localAddress: InetAddress,
        localPort: Int,
    ): Socket = connectNewSocket(localAddress = localAddress, localPort = localPort)

    private fun connectNewSocket(localAddress: InetAddress?, localPort: Int): Socket {
        val socket = rawSocketCreator()
        try {
            if (localAddress != null) {
                socket.bind(InetSocketAddress(localAddress, localPort))
            }
            socket.connect(InetSocketAddress(resolvedAddress, targetPort), connectTimeoutMs)
            return socket
        } catch (t: Throwable) {
            runCatching { socket.close() }
            throw t
        }
    }
}

/**
 * Connects directly to Star Citizen 5.0 LIVE (`grpc.client.server.external = 1`, port `2942`)
 * over plaintext HTTP/2 (`h2c`), gated by [LanHostValidator] to private LAN/VPN hosts only.
 */
class DirectScGrpcTelemetrySource(
    private val coalescer: PlayerSnapshotCoalescer = PlayerSnapshotCoalescer(),
    private val hostResolver: HostResolver = SystemHostResolver(),
    private val channelFactory: GrpcChannelFactory = OkHttpGrpcChannelFactory(),
    private val connectTimeoutMs: Int = DEFAULT_CONNECT_TIMEOUT_MS,
    private val probeCooldownMs: Long = DEFAULT_PROBE_COOLDOWN_MS,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val sleepMs: suspend (Long) -> Unit = { delay(it) },
) : TelemetrySource {

    constructor(
        context: Context,
        coalescer: PlayerSnapshotCoalescer = PlayerSnapshotCoalescer(),
    ) : this(
        coalescer = coalescer,
        hostResolver = AndroidHostResolver(context.applicationContext),
    )

    private val _snapshots = MutableStateFlow(
        PlayerTelemetrySnapshot(connectionState = ConnectionState.DISCONNECTED)
    )
    override val snapshots: StateFlow<PlayerTelemetrySnapshot> = _snapshots.asStateFlow()

    private var loopJob: Job? = null
    private var activeScope: CoroutineScope? = null
    private var activeConfig: GameConnectionConfig? = null
    private val activeChannel = AtomicReference<ManagedChannel?>(null)
    private val runGeneration = AtomicLong(0L)

    private val probeMutex = Mutex()
    private var lastProbeCompletedMs: Long = 0L

    @Volatile
    private var lastUnauthenticatedAtMs: Long = 0L

    override fun start(scope: CoroutineScope, config: GameConnectionConfig) {
        stopInternal(emitStoppedSnapshot = false)
        val validated = LanHostValidator.validateConfig(config).getOrElse { err ->
            _snapshots.value = coalescer.onOffline(
                ConnectionState.DISCONNECTED,
                redactDiagnostic(err.message ?: "Invalid connection settings", config.passphrase),
            )
            return
        }

        activeScope = scope
        activeConfig = validated
        val generation = runGeneration.incrementAndGet()

        val initialSafeHost = LanHostValidator.stripZoneId(validated.host)
        _snapshots.value = _snapshots.value.copy(
            connectionState = ConnectionState.CONNECTING,
            updatedAtUnixMs = nowMs(),
            statusDetail = "Connecting to $initialSafeHost:${validated.port}...",
        )

        val job = scope.launch(Dispatchers.IO) {
            val backoffScheduleMs = longArrayOf(2_000L, 5_000L, 15_000L, 60_000L)
            var attempt = 0

            while (isActive && runGeneration.get() == generation) {
                if (attempt > 0) {
                    val safeHost = LanHostValidator.stripZoneId(validated.host)
                    _snapshots.value = _snapshots.value.copy(
                        connectionState = ConnectionState.CONNECTING,
                        updatedAtUnixMs = nowMs(),
                        statusDetail = "Connecting to $safeHost:${validated.port}...",
                    )
                }

                val outcome = streamAcrossCandidates(validated, generation)
                if (outcome.stopRetrying || !isActive || runGeneration.get() != generation) {
                    break
                }

                if (outcome.receivedAnyFrame) {
                    attempt = 0
                }
                val scheduledWait = backoffScheduleMs[attempt.coerceAtMost(backoffScheduleMs.lastIndex)]
                attempt++
                sleepMs(maxOf(scheduledWait, outcome.minWaitMs))
            }
        }
        job.invokeOnCompletion {
            activeChannel.getAndSet(null)?.shutdownNow()
        }
        loopJob = job
    }

    override fun stop() {
        activeConfig = null
        activeScope = null
        stopInternal(emitStoppedSnapshot = true)
    }

    private fun stopInternal(emitStoppedSnapshot: Boolean) {
        runGeneration.incrementAndGet()
        loopJob?.cancel()
        loopJob = null
        activeChannel.getAndSet(null)?.shutdownNow()
        coalescer.reset()
        if (emitStoppedSnapshot) {
            _snapshots.value = PlayerTelemetrySnapshot(
                connectionState = ConnectionState.DISCONNECTED,
                updatedAtUnixMs = nowMs(),
                statusDetail = "Bridge stopped",
            )
        }
    }

    /**
     * Runs a bounded 5s `TelemetryStream` probe against [config], validating via [LanHostValidator],
     * serializing/cooling down probes to avoid triggering Star Citizen's 1s `RESOURCE_EXHAUSTED`
     * lockout, pausing any active stream on this instance during the probe, and redacting secrets/PII.
     */
    suspend fun testConnection(config: GameConnectionConfig): ConnectionProbeResult {
        val validated = LanHostValidator.validateConfig(config).getOrElse { err ->
            return ConnectionProbeResult(
                success = false,
                connectionState = ConnectionState.DISCONNECTED,
                detail = redactDiagnostic(err.message ?: "Invalid connection settings", config.passphrase),
            )
        }

        return probeMutex.withLock {
            val pausedScope = activeScope
            val pausedConfig = activeConfig
            val resumeTarget = if (loopJob?.isActive == true && pausedScope != null && pausedConfig != null) {
                pausedScope to pausedConfig
            } else {
                null
            }

            if (resumeTarget != null) {
                stopInternal(emitStoppedSnapshot = false)
            }

            val sinceUnauth = nowMs() - lastUnauthenticatedAtMs
            if (lastUnauthenticatedAtMs > 0L && sinceUnauth in 0 until AUTH_LOCKOUT_CLEAR_MS) {
                sleepMs(AUTH_LOCKOUT_CLEAR_MS - sinceUnauth)
            }

            try {
                val elapsedSinceLast = nowMs() - lastProbeCompletedMs
                if (lastProbeCompletedMs > 0L && elapsedSinceLast in 0 until probeCooldownMs) {
                    sleepMs(probeCooldownMs - elapsedSinceLast)
                }

                val routes = runCatching { hostResolver.resolveCandidates(validated.host) }
                    .getOrElse { listOf(SystemHostResolver.SystemDefaultRoute) }
                val overallBudgetMs = (routes.size.coerceIn(1, MAX_PROBE_ROUTES) * connectTimeoutMs.toLong()) +
                    PROBE_DEADLINE_SLACK_MS

                val startAt = nowMs()
                val result = withContext(Dispatchers.IO) {
                    withTimeoutOrNull(overallBudgetMs) {
                        probeAcrossCandidates(validated, routes, startAt)
                    }
                } ?: ConnectionProbeResult(
                    success = false,
                    connectionState = ConnectionState.DISCONNECTED,
                    detail = redactDiagnostic(
                        "Timed out reaching ${LanHostValidator.stripZoneId(validated.host)}:${validated.port} — check PC IP, Wi-Fi/VPN, and Windows Firewall",
                        validated.passphrase,
                    ),
                    latencyMs = nowMs() - startAt,
                )
                lastProbeCompletedMs = nowMs()
                result
            } finally {
                if (resumeTarget != null) {
                    start(resumeTarget.first, resumeTarget.second)
                }
            }
        }
    }

    private suspend fun streamAcrossCandidates(
        validated: GameConnectionConfig,
        generation: Long,
    ): AttemptOutcome {
        val safeAuthority = LanHostValidator.stripZoneId(validated.host)
        val routes = runCatching { hostResolver.resolveCandidates(validated.host) }
            .getOrElse { listOf(SystemHostResolver.SystemDefaultRoute) }

        var lastClassified: ClassifiedError? = null

        for (route in routes) {
            if (!currentCoroutineContext().isActive || runGeneration.get() != generation) {
                return AttemptOutcome(stopRetrying = true)
            }

            val orderedAddresses = resolveAndOrderAddresses(route, validated.host)
                .getOrElse { err ->
                    if (err is CancellationException) throw err
                    lastClassified = classifyError(err, safeAuthority, validated.port, validated.passphrase)
                    return@getOrElse emptyList()
                }
            if (orderedAddresses.isEmpty()) continue

            for (address in orderedAddresses) {
                if (!currentCoroutineContext().isActive || runGeneration.get() != generation) {
                    return AttemptOutcome(stopRetrying = true)
                }

                val socketFactory = PreResolvedSocketFactory(
                    resolvedAddress = address,
                    targetPort = validated.port,
                    connectTimeoutMs = connectTimeoutMs,
                    rawSocketCreator = {
                        if (address.isLoopbackAddress) Socket() else route.createSocket()
                    },
                )
                val channel = channelFactory.createChannel(
                    safeAuthority = safeAuthority,
                    resolvedAddress = address,
                    port = validated.port,
                    socketFactory = socketFactory,
                )
                activeChannel.set(channel)

                var receivedAnyFrame = false
                try {
                    val headers = Metadata().apply {
                        put(AUTH_HEADER_KEY, "Bearer ${validated.passphrase}")
                    }
                    val interceptedChannel = ClientInterceptors.intercept(
                        channel,
                        MetadataUtils.newAttachHeadersInterceptor(headers),
                    )
                    val stream = ClientCalls.blockingServerStreamingCall(
                        interceptedChannel,
                        TELEMETRY_STREAM_METHOD,
                        CallOptions.DEFAULT,
                        EMPTY_REQUEST,
                    )
                    while (currentCoroutineContext().isActive &&
                        runGeneration.get() == generation &&
                        stream.hasNext()
                    ) {
                        receivedAnyFrame = true
                        val frame = stream.next()
                        val emitted = coalescer.onFrame(frame)
                        if (emitted != null && runGeneration.get() == generation) {
                            _snapshots.value = emitted
                        }
                    }
                    // Stream ended cleanly
                    if (currentCoroutineContext().isActive && runGeneration.get() == generation) {
                        _snapshots.value = coalescer.onOffline(
                            ConnectionState.DISCONNECTED,
                            "Telemetry stream closed by Star Citizen",
                        )
                    }
                    return AttemptOutcome(receivedAnyFrame = receivedAnyFrame)
                } catch (e: StatusRuntimeException) {
                    if (!currentCoroutineContext().isActive || runGeneration.get() != generation) {
                        return AttemptOutcome(stopRetrying = true, receivedAnyFrame = receivedAnyFrame)
                    }
                    val classified = classifyError(e, safeAuthority, validated.port, validated.passphrase)
                    if (classified.connectionState == ConnectionState.UNAUTHENTICATED) {
                        lastUnauthenticatedAtMs = nowMs()
                    }
                    lastClassified = classified
                    if (receivedAnyFrame || classified.stopRetrying || !classified.isTransportFailure) {
                        _snapshots.value = coalescer.onOffline(classified.connectionState, classified.statusDetail)
                        return AttemptOutcome(
                            stopRetrying = classified.stopRetrying,
                            minWaitMs = classified.minWaitMs,
                            receivedAnyFrame = receivedAnyFrame,
                        )
                    }
                    // Transport failure before receiving any frame: try next address/route candidate
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    if (!currentCoroutineContext().isActive || runGeneration.get() != generation) {
                        return AttemptOutcome(stopRetrying = true, receivedAnyFrame = receivedAnyFrame)
                    }
                    val classified = classifyError(t, safeAuthority, validated.port, validated.passphrase)
                    lastClassified = classified
                    if (receivedAnyFrame || !classified.isTransportFailure) {
                        _snapshots.value = coalescer.onOffline(classified.connectionState, classified.statusDetail)
                        return AttemptOutcome(
                            stopRetrying = classified.stopRetrying,
                            minWaitMs = classified.minWaitMs,
                            receivedAnyFrame = receivedAnyFrame,
                        )
                    }
                } finally {
                    activeChannel.compareAndSet(channel, null)
                    channel.shutdownNow()
                    runCatching { channel.awaitTermination(250, TimeUnit.MILLISECONDS) }
                }
            }
        }

        val finalError = lastClassified ?: ClassifiedError(
            connectionState = ConnectionState.DISCONNECTED,
            statusDetail = "Could not resolve '$safeAuthority' — try your PC's LAN IPv4 address",
        )
        if (currentCoroutineContext().isActive && runGeneration.get() == generation) {
            _snapshots.value = coalescer.onOffline(finalError.connectionState, finalError.statusDetail)
        }
        return AttemptOutcome(
            stopRetrying = finalError.stopRetrying,
            minWaitMs = finalError.minWaitMs,
            receivedAnyFrame = false,
        )
    }

    private suspend fun probeAcrossCandidates(
        validated: GameConnectionConfig,
        routes: List<NetworkRoute>,
        startAtMs: Long,
    ): ConnectionProbeResult {
        val safeAuthority = LanHostValidator.stripZoneId(validated.host)

        var lastClassified: ClassifiedError? = null

        for (route in routes) {
            if (!currentCoroutineContext().isActive) break

            val orderedAddresses = resolveAndOrderAddresses(route, validated.host)
                .getOrElse { err ->
                    if (err is CancellationException) throw err
                    lastClassified = classifyError(err, safeAuthority, validated.port, validated.passphrase)
                    return@getOrElse emptyList()
                }
            if (orderedAddresses.isEmpty()) continue

            for (address in orderedAddresses) {
                if (!currentCoroutineContext().isActive) break
                val attemptTimeoutMs = connectTimeoutMs.coerceAtLeast(500)

                val socketFactory = PreResolvedSocketFactory(
                    resolvedAddress = address,
                    targetPort = validated.port,
                    connectTimeoutMs = attemptTimeoutMs,
                    rawSocketCreator = {
                        if (address.isLoopbackAddress) Socket() else route.createSocket()
                    },
                )
                val channel = channelFactory.createChannel(
                    safeAuthority = safeAuthority,
                    resolvedAddress = address,
                    port = validated.port,
                    socketFactory = socketFactory,
                )
                val cancelHook = currentCoroutineContext()[Job]?.invokeOnCompletion {
                    channel.shutdownNow()
                }
                try {
                    val headers = Metadata().apply {
                        put(AUTH_HEADER_KEY, "Bearer ${validated.passphrase}")
                    }
                    val interceptedChannel = ClientInterceptors.intercept(
                        channel,
                        MetadataUtils.newAttachHeadersInterceptor(headers),
                    )
                    val stream = ClientCalls.blockingServerStreamingCall(
                        interceptedChannel,
                        TELEMETRY_STREAM_METHOD,
                        CallOptions.DEFAULT.withDeadlineAfter(attemptTimeoutMs.toLong(), TimeUnit.MILLISECONDS),
                        EMPTY_REQUEST,
                    )
                    if (stream.hasNext()) {
                        val frame = stream.next()
                        val probeSnap = PlayerSnapshotCoalescer().onFrame(frame)
                        val state = probeSnap?.connectionState ?: ConnectionState.STANDBY_FRONT_END
                        val latency = (nowMs() - startAtMs).coerceAtLeast(0L)
                        val detail = when (state) {
                            ConnectionState.ACTIVE, ConnectionState.INCAPACITATED ->
                                "Connected to Star Citizen (${probeSnap?.formattedConnectionStatus() ?: "ACTIVE"}) in ${latency} ms"
                            ConnectionState.STANDBY_FRONT_END ->
                                "Connected — Star Citizen is in the main menu (${latency} ms)"
                            ConnectionState.STANDBY_LOADING ->
                                "Connected — Star Citizen is loading (${latency} ms)"
                            else -> "Connected to Star Citizen (${latency} ms)"
                        }
                        return ConnectionProbeResult(
                            success = true,
                            connectionState = state,
                            detail = redactDiagnostic(detail, validated.passphrase),
                            latencyMs = latency,
                        )
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: StatusRuntimeException) {
                    val classified = classifyError(e, safeAuthority, validated.port, validated.passphrase)
                    if (classified.connectionState == ConnectionState.UNAUTHENTICATED) {
                        lastUnauthenticatedAtMs = nowMs()
                    }
                    lastClassified = classified
                    if (!classified.isTransportFailure) {
                        return ConnectionProbeResult(
                            success = false,
                            connectionState = classified.connectionState,
                            detail = classified.statusDetail,
                            latencyMs = (nowMs() - startAtMs).coerceAtLeast(0L),
                        )
                    }
                } catch (t: Throwable) {
                    val classified = classifyError(t, safeAuthority, validated.port, validated.passphrase)
                    lastClassified = classified
                    if (!classified.isTransportFailure) {
                        return ConnectionProbeResult(
                            success = false,
                            connectionState = classified.connectionState,
                            detail = classified.statusDetail,
                            latencyMs = (nowMs() - startAtMs).coerceAtLeast(0L),
                        )
                    }
                } finally {
                    cancelHook?.dispose()
                    channel.shutdownNow()
                    runCatching { channel.awaitTermination(200, TimeUnit.MILLISECONDS) }
                }
            }
        }

        val finalError = lastClassified ?: ClassifiedError(
            connectionState = ConnectionState.DISCONNECTED,
            statusDetail = "Timed out reaching $safeAuthority:${validated.port} — check PC IP, Wi-Fi/VPN, and Windows Firewall",
        )
        return ConnectionProbeResult(
            success = false,
            connectionState = finalError.connectionState,
            detail = redactDiagnostic(finalError.statusDetail, validated.passphrase),
            latencyMs = (nowMs() - startAtMs).coerceAtLeast(0L),
        )
    }

    private data class AttemptOutcome(
        val stopRetrying: Boolean = false,
        val minWaitMs: Long = 0L,
        val receivedAnyFrame: Boolean = false,
    )

    internal data class ClassifiedError(
        val connectionState: ConnectionState,
        val statusDetail: String,
        val stopRetrying: Boolean = false,
        val minWaitMs: Long = 0L,
        val isTransportFailure: Boolean = false,
    )

    companion object {
        const val DEFAULT_CONNECT_TIMEOUT_MS = 5_000
        const val DEFAULT_PROBE_COOLDOWN_MS = 1_500L
        private const val AUTH_LOCKOUT_CLEAR_MS = 1_100L
        private const val PROBE_DEADLINE_SLACK_MS = 500L
        private const val MAX_PROBE_ROUTES = 4

        private val EMPTY_REQUEST = ByteArray(0)
        private val AUTH_HEADER_KEY: Metadata.Key<String> =
            Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER)

        private val EMPTY_MARSHALLER = object : MethodDescriptor.Marshaller<ByteArray> {
            override fun stream(value: ByteArray): InputStream = ByteArrayInputStream(value)
            override fun parse(stream: InputStream): ByteArray = stream.readBytes()
        }

        private val FRAME_MARSHALLER = object : MethodDescriptor.Marshaller<ScTelemetryProtoDecoder.ScTelemetryFrame> {
            override fun stream(value: ScTelemetryProtoDecoder.ScTelemetryFrame): InputStream =
                ByteArrayInputStream(EMPTY_REQUEST)

            override fun parse(stream: InputStream): ScTelemetryProtoDecoder.ScTelemetryFrame =
                ScTelemetryProtoDecoder.decode(stream.readBytes())
        }

        val TELEMETRY_STREAM_METHOD: MethodDescriptor<ByteArray, ScTelemetryProtoDecoder.ScTelemetryFrame> =
            MethodDescriptor.newBuilder<ByteArray, ScTelemetryProtoDecoder.ScTelemetryFrame>()
                .setType(MethodDescriptor.MethodType.SERVER_STREAMING)
                .setFullMethodName("sc.game.telemetry.v1.GameTelemetryService/TelemetryStream")
                .setRequestMarshaller(EMPTY_MARSHALLER)
                .setResponseMarshaller(FRAME_MARSHALLER)
                .build()

        internal fun resolveAndOrderAddresses(
            route: NetworkRoute,
            rawHost: String,
        ): Result<List<InetAddress>> = runCatching {
            val unbracketed = LanHostValidator.unbracketHost(rawHost)
            val baseHost = LanHostValidator.stripZoneId(rawHost)
            val zoneId = LanHostValidator.extractZoneId(rawHost)

            val resolved = try {
                route.resolveAll(unbracketed)
            } catch (e: UnknownHostException) {
                if (zoneId != null && baseHost != unbracketed) {
                    route.resolveAll(baseHost)
                } else {
                    throw e
                }
            }
            if (resolved.isEmpty()) {
                throw UnknownHostException(baseHost)
            }

            val scoped = if (zoneId != null) {
                resolved.map { applyZoneScope(it, zoneId) }
            } else {
                resolved
            }
            orderAddressesIpv4First(scoped)
        }

        internal fun orderAddressesIpv4First(addresses: List<InetAddress>): List<InetAddress> {
            val ipv4 = addresses.filterIsInstance<Inet4Address>()
            val ipv6 = addresses.filterIsInstance<Inet6Address>()
            val other = addresses.filter { it !is Inet4Address && it !is Inet6Address }
            return ipv4 + ipv6 + other
        }

        internal fun applyZoneScope(address: InetAddress, zoneId: String): InetAddress {
            if (address !is Inet6Address) return address
            if (address.scopeId != 0 || address.scopedInterface != null) return address

            val numericScope = zoneId.toIntOrNull()
            if (numericScope != null) {
                return runCatching {
                    Inet6Address.getByAddress(address.hostName, address.address, numericScope)
                }.getOrDefault(address)
            }

            val nif = runCatching { NetworkInterface.getByName(zoneId) }.getOrNull() ?: return address
            return runCatching { Inet6Address.getByAddress(address.hostName, address.address, nif) }
                .recoverCatching { Inet6Address.getByAddress(address.hostName, address.address, nif.index) }
                .getOrDefault(address)
        }

        internal fun classifyError(
            throwable: Throwable,
            safeHost: String,
            port: Int,
            passphrase: String,
        ): ClassifiedError {
            val raw = when (throwable) {
                is StatusRuntimeException -> classifyStatusException(throwable, safeHost, port, passphrase)
                else -> classifyNonGrpcThrowable(throwable, safeHost, port)
            }
            return raw.copy(statusDetail = redactDiagnostic(raw.statusDetail, passphrase))
        }

        private fun classifyStatusException(
            e: StatusRuntimeException,
            safeHost: String,
            port: Int,
            passphrase: String,
        ): ClassifiedError = when (e.status.code) {
            Status.Code.UNAUTHENTICATED -> ClassifiedError(
                connectionState = ConnectionState.UNAUTHENTICATED,
                statusDetail = "Auth failed: check Game Telemetry Passphrase",
                stopRetrying = true,
            )
            Status.Code.RESOURCE_EXHAUSTED -> ClassifiedError(
                connectionState = ConnectionState.DISCONNECTED,
                statusDetail = "Rate limited by game — cooling down",
                minWaitMs = 2_000L,
            )
            Status.Code.DEADLINE_EXCEEDED -> ClassifiedError(
                connectionState = ConnectionState.DISCONNECTED,
                statusDetail = "Timed out reaching $safeHost:$port — check PC IP, Wi-Fi/VPN, and Windows Firewall",
                isTransportFailure = true,
            )
            Status.Code.UNAVAILABLE -> {
                val unknownHost = findCause<UnknownHostException>(e)
                val timeout = findCause<SocketTimeoutException>(e)
                val connectEx = findCause<ConnectException>(e)
                val combinedMsg = listOfNotNull(
                    e.status.description,
                    e.cause?.message,
                    e.message,
                ).joinToString(" ")

                val desc = e.status.description.orEmpty()
                val mentionsPassphrase = desc.contains("passphrase", ignoreCase = true) ||
                    desc.contains("not configured", ignoreCase = true)

                when {
                    unknownHost != null -> ClassifiedError(
                        connectionState = ConnectionState.DISCONNECTED,
                        statusDetail = "Could not resolve '$safeHost' — try your PC's LAN IPv4 address",
                        isTransportFailure = true,
                    )
                    timeout != null || combinedMsg.contains("timed out", ignoreCase = true) ||
                        combinedMsg.contains("timeout", ignoreCase = true) -> ClassifiedError(
                        connectionState = ConnectionState.DISCONNECTED,
                        statusDetail = "Timed out reaching $safeHost:$port — check PC IP, Wi-Fi/VPN, and Windows Firewall",
                        isTransportFailure = true,
                    )
                    connectEx != null || combinedMsg.contains("refused", ignoreCase = true) -> ClassifiedError(
                        connectionState = ConnectionState.DISCONNECTED,
                        statusDetail = "Connection refused on port $port — enable Game Telemetry & External access in SC and allow TCP $port in Windows Firewall",
                        isTransportFailure = true,
                    )
                    passphrase.isBlank() || (e.status.cause == null && mentionsPassphrase) -> ClassifiedError(
                        connectionState = ConnectionState.DISCONNECTED,
                        statusDetail = "Waiting for Star Citizen telemetry passphrase",
                        isTransportFailure = false,
                    )
                    else -> ClassifiedError(
                        connectionState = ConnectionState.DISCONNECTED,
                        statusDetail = "Unable to reach $safeHost:$port — check PC IP, Wi-Fi/VPN, and Windows Firewall",
                        isTransportFailure = true,
                    )
                }
            }
            else -> ClassifiedError(
                connectionState = ConnectionState.DISCONNECTED,
                statusDetail = "Telemetry link interrupted (${e.status.code.name})",
            )
        }

        private fun classifyNonGrpcThrowable(
            t: Throwable,
            safeHost: String,
            port: Int,
        ): ClassifiedError {
            val unknownHost = findCause<UnknownHostException>(t)
            val timeout = findCause<SocketTimeoutException>(t)
            val connectEx = findCause<ConnectException>(t)
            val msg = t.message.orEmpty()

            return when {
                unknownHost != null -> ClassifiedError(
                    connectionState = ConnectionState.DISCONNECTED,
                    statusDetail = "Could not resolve '$safeHost' — try your PC's LAN IPv4 address",
                    isTransportFailure = true,
                )
                timeout != null || msg.contains("timed out", ignoreCase = true) -> ClassifiedError(
                    connectionState = ConnectionState.DISCONNECTED,
                    statusDetail = "Timed out reaching $safeHost:$port — check PC IP, Wi-Fi/VPN, and Windows Firewall",
                    isTransportFailure = true,
                )
                connectEx != null || msg.contains("refused", ignoreCase = true) -> ClassifiedError(
                    connectionState = ConnectionState.DISCONNECTED,
                    statusDetail = "Connection refused on port $port — enable Game Telemetry & External access in SC and allow TCP $port in Windows Firewall",
                    isTransportFailure = true,
                )
                else -> ClassifiedError(
                    connectionState = ConnectionState.DISCONNECTED,
                    statusDetail = "Connection failed — check Star Citizen telemetry settings and network",
                )
            }
        }

        internal fun redactDiagnostic(message: String, passphrase: String = ""): String {
            var sanitized = message
            if (passphrase.isNotEmpty()) {
                sanitized = sanitized.replace(passphrase, "[REDACTED]")
            }
            sanitized = sanitized.replace(Regex("Bearer\\s+\\S+", RegexOption.IGNORE_CASE), "Bearer [REDACTED]")
            sanitized = sanitized.replace(Regex("[A-Za-z]:\\\\[^\\s]+"), "[PATH]")
            sanitized = sanitized.replace(Regex("/(?:data|storage|sdcard|Users|home)/[^\\s]+"), "[PATH]")
            return sanitized
        }

        private inline fun <reified T : Throwable> findCause(root: Throwable?): T? {
            var current = root
            var depth = 0
            while (current != null && depth < 16) {
                if (current is T) return current
                current = current.cause
                depth++
            }
            return null
        }
    }
}
