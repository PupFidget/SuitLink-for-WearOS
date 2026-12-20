package com.unofficial.mobiglas.phone.bridge

import com.unofficial.mobiglas.protocol.ConnectionState
import com.unofficial.mobiglas.protocol.GameConnectionConfig
import com.unofficial.mobiglas.protocol.PlayerTelemetrySnapshot
import io.grpc.CallOptions
import io.grpc.ManagedChannel
import io.grpc.Metadata
import io.grpc.MethodDescriptor
import io.grpc.Status
import io.grpc.StatusRuntimeException
import io.grpc.okhttp.OkHttpChannelBuilder
import io.grpc.stub.ClientCalls
import io.grpc.stub.MetadataUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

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
 * Connects directly to Star Citizen 5.0 LIVE (`grpc.client.server.external = 1`, port `2942`)
 * over plaintext HTTP/2 (`h2c`), gated by [LanHostValidator] to private LAN/VPN hosts only.
 */
class DirectScGrpcTelemetrySource(
    private val coalescer: PlayerSnapshotCoalescer = PlayerSnapshotCoalescer(),
) : TelemetrySource {

    private val _snapshots = MutableStateFlow(
        PlayerTelemetrySnapshot(connectionState = ConnectionState.DISCONNECTED)
    )
    override val snapshots: StateFlow<PlayerTelemetrySnapshot> = _snapshots.asStateFlow()

    private var loopJob: Job? = null
    private val activeChannel = AtomicReference<ManagedChannel?>(null)

    override fun start(scope: CoroutineScope, config: GameConnectionConfig) {
        stop()
        val validated = LanHostValidator.validateConfig(config).getOrElse {
            _snapshots.value = coalescer.onOffline(ConnectionState.DISCONNECTED)
            return
        }

        loopJob = scope.launch(Dispatchers.IO) {
            val backoffScheduleMs = longArrayOf(2_000L, 5_000L, 15_000L, 60_000L)
            var attempt = 0

            while (isActive) {
                _snapshots.value = _snapshots.value.copy(
                    connectionState = ConnectionState.CONNECTING,
                    updatedAtUnixMs = System.currentTimeMillis(),
                )

                val channel = OkHttpChannelBuilder
                    .forAddress(validated.host, validated.port)
                    .usePlaintext()
                    .keepAliveTime(20, TimeUnit.SECONDS)
                    .keepAliveTimeout(10, TimeUnit.SECONDS)
                    .maxInboundMessageSize(ScTelemetryProtoDecoder.MAX_FRAME_BYTES)
                    .build()
                activeChannel.set(channel)

                var stopRetrying = false
                var minWaitMs = 0L

                try {
                    val headers = Metadata().apply {
                        put(AUTH_HEADER_KEY, "Bearer ${validated.passphrase}")
                    }
                    val interceptedChannel = io.grpc.ClientInterceptors.intercept(
                        channel,
                        MetadataUtils.newAttachHeadersInterceptor(headers),
                    )
                    val stream = ClientCalls.blockingServerStreamingCall(
                        interceptedChannel,
                        TELEMETRY_STREAM_METHOD,
                        CallOptions.DEFAULT,
                        EMPTY_REQUEST,
                    )
                    while (isActive && stream.hasNext()) {
                        attempt = 0
                        val frame = stream.next()
                        val emitted = coalescer.onFrame(frame)
                        if (emitted != null) {
                            _snapshots.value = emitted
                        }
                    }
                } catch (e: StatusRuntimeException) {
                    when (e.status.code) {
                        Status.Code.UNAUTHENTICATED -> {
                            // Stop blind retries immediately per CIG spec; user must update passphrase.
                            _snapshots.value = coalescer.onOffline(ConnectionState.UNAUTHENTICATED)
                            stopRetrying = true
                        }
                        Status.Code.RESOURCE_EXHAUSTED -> {
                            minWaitMs = 2_000L
                            _snapshots.value = coalescer.onOffline(ConnectionState.DISCONNECTED)
                        }
                        else -> {
                            _snapshots.value = coalescer.onOffline(ConnectionState.DISCONNECTED)
                        }
                    }
                } catch (_: Throwable) {
                    if (isActive) {
                        _snapshots.value = coalescer.onOffline(ConnectionState.DISCONNECTED)
                    }
                } finally {
                    activeChannel.compareAndSet(channel, null)
                    channel.shutdownNow()
                    runCatching { channel.awaitTermination(1, TimeUnit.SECONDS) }
                }

                if (stopRetrying || !isActive) {
                    break
                }

                val scheduledWait = backoffScheduleMs[attempt.coerceAtMost(backoffScheduleMs.lastIndex)]
                attempt++
                delay(maxOf(scheduledWait, minWaitMs))
            }
        }
    }

    override fun stop() {
        loopJob?.cancel()
        loopJob = null
        activeChannel.getAndSet(null)?.shutdownNow()
        coalescer.reset()
        _snapshots.value = PlayerTelemetrySnapshot(
            connectionState = ConnectionState.DISCONNECTED,
            updatedAtUnixMs = System.currentTimeMillis(),
        )
    }

    private companion object {
        val EMPTY_REQUEST = ByteArray(0)
        val AUTH_HEADER_KEY: Metadata.Key<String> =
            Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER)

        val EMPTY_MARSHALLER = object : MethodDescriptor.Marshaller<ByteArray> {
            override fun stream(value: ByteArray): InputStream = ByteArrayInputStream(value)
            override fun parse(stream: InputStream): ByteArray = stream.readBytes()
        }

        val FRAME_MARSHALLER = object : MethodDescriptor.Marshaller<ScTelemetryProtoDecoder.ScTelemetryFrame> {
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
                .setSafe(true)
                .build()
    }
}
