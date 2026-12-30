package space.suitlink.phone

import io.grpc.InsecureServerCredentials
import io.grpc.MethodDescriptor
import io.grpc.Server
import io.grpc.ServerServiceDefinition
import io.grpc.Status
import io.grpc.okhttp.OkHttpServerBuilder
import io.grpc.stub.ServerCalls
import io.grpc.stub.StreamObserver
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import space.suitlink.phone.bridge.DirectScGrpcTelemetrySource
import space.suitlink.phone.bridge.HostResolver
import space.suitlink.phone.bridge.NetworkRoute
import space.suitlink.phone.bridge.PlayerSnapshotCoalescer
import space.suitlink.phone.bridge.TelemetryBridgeService
import space.suitlink.phone.bridge.WearBridgeClient
import space.suitlink.phone.bridge.WearDataLayerTransport
import space.suitlink.protocol.BridgeStatus
import space.suitlink.protocol.ConnectionState
import space.suitlink.protocol.DataLayerPaths
import space.suitlink.protocol.GameConnectionConfig
import space.suitlink.protocol.PlayerTelemetrySnapshot
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class TelemetryBridgeStateMachineTest {

    @Test
    fun transitionsConnectingToActiveThenReconnectsAfterTransientDrop() = runBlocking {
        val attempts = AtomicInteger(0)
        val allowFirstDrop = CompletableDeferred<Unit>()
        val reconnected = CompletableDeferred<Unit>()
        val server = startLoopbackServer { _, observer ->
            val n = attempts.incrementAndGet()
            if (n == 1) {
                observer.onNext(buildFrame(seq = 1L, health = 95f))
                // Hold the first stream open until the collector observes seq=1 (avoids StateFlow conflation race)
                runBlocking { allowFirstDrop.await() }
                observer.onCompleted() // transient drop
            } else {
                observer.onNext(buildFrame(seq = 2L, health = 90f))
                reconnected.complete(Unit)
                Thread.sleep(200)
                observer.onCompleted()
            }
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val sleeps = CopyOnWriteArrayList<Long>()
        val source = DirectScGrpcTelemetrySource(
            coalescer = PlayerSnapshotCoalescer(minIntervalMs = 0L),
            sleepMs = { ms -> sleeps.add(ms) },
        )
        try {
            assertEquals(ConnectionState.DISCONNECTED, source.snapshots.value.connectionState)
            source.start(
                scope,
                GameConnectionConfig("127.0.0.1", server.port, "Passphrase-One"),
            )

            withTimeout(5_000L) {
                source.snapshots.first { it.connectionState == ConnectionState.ACTIVE && it.sequence == 1L }
            }
            allowFirstDrop.complete(Unit)
            withTimeout(5_000L) {
                reconnected.await()
            }
            val secondActive = withTimeout(5_000L) {
                source.snapshots.first { it.connectionState == ConnectionState.ACTIVE && it.sequence == 2L }
            }
            assertEquals(90f, secondActive.healthPct)
            assertTrue("Expected at least one reconnect backoff sleep", sleeps.isNotEmpty())
            assertEquals(2_000L, sleeps.first())
        } finally {
            allowFirstDrop.complete(Unit)
            source.stop()
            scope.cancel()
            server.shutdownNow()
            server.awaitTermination(2, TimeUnit.SECONDS)
        }
    }

    @Test
    fun exponentialBackoffFollows2s5s15s60sAndCapsAt60s() = runBlocking {
        val sleeps = CopyOnWriteArrayList<Long>()
        val done = CompletableDeferred<Unit>()
        val server = startLoopbackServer { _, observer ->
            observer.onError(Status.UNAVAILABLE.withDescription("reset").asRuntimeException())
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val source = DirectScGrpcTelemetrySource(
            coalescer = PlayerSnapshotCoalescer(minIntervalMs = 0L),
            sleepMs = { ms ->
                sleeps.add(ms)
                if (sleeps.size >= 5) {
                    done.complete(Unit)
                    delay(10_000L)
                }
            },
        )
        try {
            source.start(scope, GameConnectionConfig("127.0.0.1", server.port, "BackoffSecret"))
            withTimeout(8_000L) { done.await() }
            assertEquals(listOf(2_000L, 5_000L, 15_000L, 60_000L, 60_000L), sleeps.take(5))
        } finally {
            source.stop()
            scope.cancel()
            server.shutdownNow()
            server.awaitTermination(2, TimeUnit.SECONDS)
        }
    }

    @Test
    fun unauthenticatedEntersAuthRequiredWithoutRetryStorm() = runBlocking {
        val attempts = AtomicInteger(0)
        val sleeps = CopyOnWriteArrayList<Long>()
        val server = startLoopbackServer { _, observer ->
            attempts.incrementAndGet()
            observer.onError(
                Status.UNAUTHENTICATED
                    .withDescription("Bad Bearer MyUltraSecret")
                    .asRuntimeException(),
            )
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val source = DirectScGrpcTelemetrySource(
            coalescer = PlayerSnapshotCoalescer(minIntervalMs = 0L),
            sleepMs = { ms -> sleeps.add(ms) },
        )
        try {
            source.start(scope, GameConnectionConfig("127.0.0.1", server.port, "MyUltraSecret"))
            val snap = withTimeout(5_000L) {
                source.snapshots.first { it.connectionState == ConnectionState.UNAUTHENTICATED }
            }
            delay(200L)
            assertEquals(1, attempts.get())
            assertTrue("UNAUTHENTICATED must not trigger retry sleeps", sleeps.isEmpty())
            assertFalse(snap.statusDetail.orEmpty().contains("MyUltraSecret"))
            assertTrue(snap.statusDetail.orEmpty().contains("Auth failed"))
        } finally {
            source.stop()
            scope.cancel()
            server.shutdownNow()
            server.awaitTermination(2, TimeUnit.SECONDS)
        }
    }

    @Test
    fun timeoutAndRefusedDiagnosticsAreReadableAndRedactPassphrase() = runBlocking {
        val secret = "DoNotLeak-Passphrase-987"
        val unusedPort = ServerSocket(0).use { it.localPort }

        val refused = DirectScGrpcTelemetrySource(connectTimeoutMs = 500, probeCooldownMs = 0L)
            .testConnection(GameConnectionConfig("127.0.0.1", unusedPort, secret))
        assertFalse(refused.success)
        assertTrue(refused.detail.contains("Connection refused on port $unusedPort"))
        assertFalse(refused.detail.contains(secret))

        val timeoutRoute = object : NetworkRoute {
            override val label: String = "sim-timeout"
            override fun resolveAll(host: String): List<InetAddress> =
                listOf(InetAddress.getByAddress(host, byteArrayOf(192.toByte(), 168.toByte(), 1, 77)))

            override fun createSocket(): Socket = object : Socket() {
                override fun connect(endpoint: java.net.SocketAddress?, timeout: Int) {
                    throw SocketTimeoutException("timed out Bearer $secret /data/user/0/app/keys")
                }
            }
        }
        val timedOut = DirectScGrpcTelemetrySource(
            hostResolver = HostResolver { listOf(timeoutRoute) },
            connectTimeoutMs = 500,
            probeCooldownMs = 0L,
        ).testConnection(GameConnectionConfig("192.168.1.77", 2942, secret))

        assertFalse(timedOut.success)
        assertTrue(timedOut.detail.contains("Timed out reaching 192.168.1.77:2942"))
        assertFalse(timedOut.detail.contains(secret))
        assertFalse(timedOut.detail.contains("/data/user/0"))
    }

    @Test
    fun redactDiagnosticStripsPassphraseBearerTokensAndFilePaths() {
        val secret = "alpha-bravo-charlie"
        val raw = "Fail auth=$secret Bearer xyzToken123 C:\\Users\\Pilot\\cfg.ini /storage/emulated/0/x.log"
        val clean = DirectScGrpcTelemetrySource.redactDiagnostic(raw, secret)
        assertFalse(clean.contains(secret))
        assertFalse(clean.contains("xyzToken123"))
        assertFalse(clean.contains("C:\\Users"))
        assertFalse(clean.contains("/storage/emulated"))
        assertTrue(clean.contains("[REDACTED]"))
        assertTrue(clean.contains("[PATH]"))
    }

    @Test
    fun startStopIdempotencyPreventsStaleStateAndSupportsRepeatedStops() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val server = startLoopbackServer { _, observer ->
            observer.onNext(buildFrame(seq = 5L, health = 88f))
            Thread.sleep(500)
            observer.onCompleted()
        }
        val source = DirectScGrpcTelemetrySource(
            coalescer = PlayerSnapshotCoalescer(minIntervalMs = 0L),
            sleepMs = { delay(5_000L) },
        )
        try {
            // Stopping before starting is safe and idempotent
            source.stop()
            source.stop()
            assertEquals(ConnectionState.DISCONNECTED, source.snapshots.value.connectionState)

            // Repeated starts supersede previous run cleanly
            val cfg = GameConnectionConfig("127.0.0.1", server.port, "IdempSecret")
            source.start(scope, cfg)
            source.start(scope, cfg)
            withTimeout(5_000L) {
                source.snapshots.first { it.connectionState == ConnectionState.ACTIVE }
            }

            source.stop()
            source.stop()
            assertEquals(ConnectionState.DISCONNECTED, source.snapshots.value.connectionState)
            assertEquals("Bridge stopped", source.snapshots.value.statusDetail)
        } finally {
            scope.cancel()
            server.shutdownNow()
            server.awaitTermination(2, TimeUnit.SECONDS)
        }
    }

    @Test
    fun semanticBridgeStatusAndDataClientDeduplicationSuppressesUnchanged2HzSpam() = runBlocking {
        val base = BridgeStatus(
            bridgeRunning = true,
            pcConfigured = true,
            pcConnectionState = ConnectionState.ACTIVE,
            statusDetail = "Live",
            updatedAtUnixMs = 1_000L,
        )
        assertTrue(WearBridgeClient.shouldPushBridgeStatus(null, base))
        for (i in 1..20) {
            assertFalse(
                "2 Hz unchanged heartbeat #$i must not trigger urgent push",
                WearBridgeClient.shouldPushBridgeStatus(base, base.copy(updatedAtUnixMs = 1_000L + i * 500L)),
            )
        }
        assertTrue(WearBridgeClient.shouldPushBridgeStatus(base, base.copy(pcConnectionState = ConnectionState.STANDBY_LOADING)))
        assertTrue(WearBridgeClient.shouldPushBridgeStatus(base, base.copy(pcConfigured = false)))

        var now = 1_000L
        var putCount = 0
        var msgCount = 0
        val transport = object : WearDataLayerTransport {
            override suspend fun connectedNodeIds(): Set<String> = setOf("watch-1")
            override suspend fun reachableWatchNodeIds(): Set<String> = setOf("watch-1")
            override suspend fun sendMessage(nodeId: String, path: String, payload: ByteArray) { msgCount++ }
            override suspend fun putDataItem(path: String, payloadJson: String, updatedAtMs: Long, urgent: Boolean) { putCount++ }
            override suspend fun addLocalCapability(capability: String) = Unit
            override suspend fun removeLocalCapability(capability: String) = Unit
        }
        val client = WearBridgeClient(transport = transport, nowMs = { now })

        // Simulate 10 seconds at 2 Hz (20 frames) with routine vitals
        repeat(20) { i ->
            client.pushTelemetry(
                PlayerTelemetrySnapshot(
                    connectionState = ConnectionState.ACTIVE,
                    sequence = i.toLong(),
                    healthPct = 95f,
                    updatedAtUnixMs = now,
                ),
            )
            now += 500L
        }
        assertEquals(20, msgCount)
        assertEquals("Routine 2 Hz stream over 10s should write DataClient only once", 1, putCount)

        // Advance past 15s cooldown -> second write occurs
        now = 16_000L
        client.pushTelemetry(
            PlayerTelemetrySnapshot(
                connectionState = ConnectionState.ACTIVE,
                sequence = 21L,
                healthPct = 94f,
                updatedAtUnixMs = now,
            ),
        )
        assertEquals(2, putCount)
    }

    @Test
    fun nodeCacheInvalidatesOnSendFailure() = runBlocking {
        var now = 1_000L
        var lookupCount = 0
        var failNextSend = true
        val transport = object : WearDataLayerTransport {
            override suspend fun connectedNodeIds(): Set<String> = setOf("watch-1")
            override suspend fun reachableWatchNodeIds(): Set<String> {
                lookupCount++
                return setOf("watch-1")
            }
            override suspend fun sendMessage(nodeId: String, path: String, payload: ByteArray) {
                if (failNextSend) {
                    failNextSend = false
                    throw IllegalStateException("node disconnected")
                }
            }
            override suspend fun putDataItem(path: String, payloadJson: String, updatedAtMs: Long, urgent: Boolean) = Unit
            override suspend fun addLocalCapability(capability: String) = Unit
            override suspend fun removeLocalCapability(capability: String) = Unit
        }
        val client = WearBridgeClient(transport = transport, nowMs = { now })
        val snap = PlayerTelemetrySnapshot(connectionState = ConnectionState.ACTIVE)

        client.pushTelemetry(snap)
        assertEquals(1, lookupCount)

        // Failure invalidated cache, so next push within 5s must re-query reachable nodes
        now = 1_500L
        client.pushTelemetry(snap.copy(sequence = 2L))
        assertEquals(2, lookupCount)
    }

    @Test
    fun telemetryBridgeServiceExposesActionConstantsAndDedupContracts() {
        assertEquals("space.suitlink.phone.ACTION_START_BRIDGE", TelemetryBridgeService.ACTION_START)
        assertEquals("space.suitlink.phone.ACTION_RELOAD_BRIDGE", TelemetryBridgeService.ACTION_RELOAD)
        assertEquals("space.suitlink.phone.ACTION_STOP_BRIDGE", TelemetryBridgeService.ACTION_STOP)
        assertEquals("/suitlink/bridge/status", DataLayerPaths.PATH_BRIDGE_STATUS)

        val base = BridgeStatus(bridgeRunning = true, pcConfigured = true, pcConnectionState = ConnectionState.ACTIVE)
        assertFalse(WearBridgeClient.shouldPushBridgeStatus(base, base.copy(updatedAtUnixMs = 999_999L)))
    }

    private fun startLoopbackServer(
        handler: (ByteArray, StreamObserver<ByteArray>) -> Unit,
    ): Server {
        val marshaller = object : MethodDescriptor.Marshaller<ByteArray> {
            override fun stream(value: ByteArray): InputStream = ByteArrayInputStream(value)
            override fun parse(stream: InputStream): ByteArray = stream.readBytes()
        }
        val method = MethodDescriptor.newBuilder<ByteArray, ByteArray>()
            .setType(MethodDescriptor.MethodType.SERVER_STREAMING)
            .setFullMethodName("sc.game.telemetry.v1.GameTelemetryService/TelemetryStream")
            .setRequestMarshaller(marshaller)
            .setResponseMarshaller(marshaller)
            .build()
        val service = ServerServiceDefinition.builder("sc.game.telemetry.v1.GameTelemetryService")
            .addMethod(method, ServerCalls.asyncServerStreamingCall { req, obs -> handler(req, obs) })
            .build()
        return OkHttpServerBuilder
            .forPort(0, InsecureServerCredentials.create())
            .addService(service)
            .build()
            .start()
    }

    private fun buildFrame(seq: Long, health: Float): ByteArray {
        fun proto(block: ProtoWriter.() -> Unit): ByteArray = ProtoWriter().apply(block).toByteArray()
        val header = proto {
            varint(1, seq)
            varint(2, 1_766_200_000_000L)
        }
        val vitals = proto {
            bytes(1, proto { float(1, health); float(2, 100f) })
        }
        val actor = proto { bytes(1, vitals) }
        val game = proto { varint(1, 3L); string(3, "SC_Default") }
        return proto {
            bytes(1, header)
            bytes(6, actor)
            bytes(9, game)
        }
    }

    private class ProtoWriter {
        private val out = ByteArrayOutputStream()
        fun varint(field: Int, value: Long) {
            writeVarint((field.toLong() shl 3) or 0L)
            writeVarint(value)
        }
        fun float(field: Int, value: Float) {
            writeVarint((field.toLong() shl 3) or 5L)
            out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putFloat(value).array())
        }
        fun string(field: Int, value: String) = bytes(field, value.encodeToByteArray())
        fun bytes(field: Int, value: ByteArray) {
            writeVarint((field.toLong() shl 3) or 2L)
            writeVarint(value.size.toLong())
            out.write(value)
        }
        private fun writeVarint(raw: Long) {
            var v = raw
            while ((v and 0x7FL.inv()) != 0L) {
                out.write(((v and 0x7FL) or 0x80L).toInt())
                v = v ushr 7
            }
            out.write((v and 0x7FL).toInt())
        }
        fun toByteArray(): ByteArray = out.toByteArray()
    }
}
