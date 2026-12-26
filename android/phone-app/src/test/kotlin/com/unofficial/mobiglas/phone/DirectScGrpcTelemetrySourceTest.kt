package com.unofficial.mobiglas.phone

import com.unofficial.mobiglas.phone.bridge.AndroidHostResolver
import com.unofficial.mobiglas.phone.bridge.DirectScGrpcTelemetrySource
import com.unofficial.mobiglas.phone.bridge.GrpcChannelFactory
import com.unofficial.mobiglas.phone.bridge.HostResolver
import com.unofficial.mobiglas.phone.bridge.LanHostValidator
import com.unofficial.mobiglas.phone.bridge.NetworkRoute
import com.unofficial.mobiglas.phone.bridge.NetworkRouteDescriptor
import com.unofficial.mobiglas.phone.bridge.NetworkTransportKind
import com.unofficial.mobiglas.phone.bridge.PlayerSnapshotCoalescer
import com.unofficial.mobiglas.protocol.ConnectionState
import com.unofficial.mobiglas.protocol.GameConnectionConfig
import io.grpc.InsecureServerCredentials
import io.grpc.Metadata
import io.grpc.MethodDescriptor
import io.grpc.Server
import io.grpc.ServerCall
import io.grpc.ServerCallHandler
import io.grpc.ServerInterceptor
import io.grpc.ServerInterceptors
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class DirectScGrpcTelemetrySourceTest {

    @Test
    fun streamsAndDecodesValidBearerFrameOverLoopbackGrpc() = runBlocking {
        val capturedAuth = CopyOnWriteArrayList<String?>()
        val server = startLoopbackTelemetryServer(capturedAuth) { _, observer ->
            observer.onNext(
                buildSampleTelemetryFrame(
                    sequence = 77L,
                    health = 92f,
                    uecBalance = 512_000L,
                    playerName = "CitizenZero",
                ),
            )
            // Keep stream open briefly so collector observes ACTIVE before clean close
            Thread.sleep(100)
            observer.onCompleted()
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val source = DirectScGrpcTelemetrySource(
            coalescer = PlayerSnapshotCoalescer(minIntervalMs = 0L),
            sleepMs = { delay(5_000L) },
        )
        try {
            source.start(
                scope,
                GameConnectionConfig(
                    host = "127.0.0.1",
                    port = server.port,
                    passphrase = "secret-pass-123",
                ),
            )

            val activeSnap = withTimeout(5_000L) {
                source.snapshots.first { it.connectionState == ConnectionState.ACTIVE }
            }
            assertEquals(77L, activeSnap.sequence)
            assertEquals(92f, activeSnap.healthPct)
            assertEquals(512_000L, activeSnap.uecBalance)
            assertEquals("CitizenZero", activeSnap.playerName)
            assertTrue(capturedAuth.contains("Bearer secret-pass-123"))
        } finally {
            source.stop()
            scope.cancel()
            server.shutdownNow()
            server.awaitTermination(2, TimeUnit.SECONDS)
        }
    }

    @Test
    fun unauthenticatedStopsRetryingImmediately() = runBlocking {
        val attempts = AtomicInteger(0)
        val sleepDurations = CopyOnWriteArrayList<Long>()
        val server = startLoopbackTelemetryServer(CopyOnWriteArrayList()) { _, observer ->
            attempts.incrementAndGet()
            observer.onError(
                Status.UNAUTHENTICATED
                    .withDescription("Invalid token secret-pass-123")
                    .asRuntimeException(),
            )
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val source = DirectScGrpcTelemetrySource(
            coalescer = PlayerSnapshotCoalescer(minIntervalMs = 0L),
            sleepMs = { ms -> sleepDurations.add(ms) },
        )
        try {
            source.start(
                scope,
                GameConnectionConfig(
                    host = "127.0.0.1",
                    port = server.port,
                    passphrase = "secret-pass-123",
                ),
            )

            val unauthSnap = withTimeout(5_000L) {
                source.snapshots.first { it.connectionState == ConnectionState.UNAUTHENTICATED }
            }
            delay(150L)

            assertEquals("Auth failed: check Game Telemetry Passphrase", unauthSnap.statusDetail)
            assertFalse(unauthSnap.statusDetail.orEmpty().contains("secret-pass-123"))
            assertEquals(1, attempts.get())
            assertTrue("UNAUTHENTICATED must not sleep/retry", sleepDurations.isEmpty())
        } finally {
            source.stop()
            scope.cancel()
            server.shutdownNow()
            server.awaitTermination(2, TimeUnit.SECONDS)
        }
    }

    @Test
    fun resourceExhaustedEnforcesAtLeastTwoSecondBackoffAndRedactsSecrets() = runBlocking {
        val sleepRecorded = CompletableDeferred<Long>()
        val server = startLoopbackTelemetryServer(CopyOnWriteArrayList()) { _, observer ->
            observer.onError(
                Status.RESOURCE_EXHAUSTED
                    .withDescription("Too fast Bearer super-secret-pw C:\\Users\\Pilot\\token.txt")
                    .asRuntimeException(),
            )
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val source = DirectScGrpcTelemetrySource(
            coalescer = PlayerSnapshotCoalescer(minIntervalMs = 0L),
            sleepMs = { ms ->
                sleepRecorded.complete(ms)
                delay(5_000L)
            },
        )
        try {
            source.start(
                scope,
                GameConnectionConfig(
                    host = "127.0.0.1",
                    port = server.port,
                    passphrase = "super-secret-pw",
                ),
            )

            val waitMs = withTimeout(5_000L) { sleepRecorded.await() }
            val snap = source.snapshots.value
            assertTrue("Expected >= 2000ms backoff on RESOURCE_EXHAUSTED, got $waitMs", waitMs >= 2_000L)
            assertEquals(ConnectionState.DISCONNECTED, snap.connectionState)
            assertEquals("Rate limited by game — cooling down", snap.statusDetail)
            assertFalse(snap.statusDetail.orEmpty().contains("super-secret-pw"))
        } finally {
            source.stop()
            scope.cancel()
            server.shutdownNow()
            server.awaitTermination(2, TimeUnit.SECONDS)
        }
    }

    @Test
    fun unreachablePortAndConnectTimeoutFailFastWithRedactedDetail() = runBlocking {
        val unusedPort = ServerSocket(0).use { it.localPort }
        val secretPass = "ProbeSecret_99"
        val source = DirectScGrpcTelemetrySource(connectTimeoutMs = 500, probeCooldownMs = 0L)

        val refusedResult = source.testConnection(
            GameConnectionConfig(host = "127.0.0.1", port = unusedPort, passphrase = secretPass),
        )
        assertFalse(refusedResult.success)
        assertEquals(ConnectionState.DISCONNECTED, refusedResult.connectionState)
        assertTrue(
            "Expected connection refused detail, got: ${refusedResult.detail}",
            refusedResult.detail.contains("Connection refused on port $unusedPort"),
        )
        assertFalse(refusedResult.detail.contains(secretPass))

        val timeoutRoute = object : NetworkRoute {
            override val label: String = "timeout-sim"
            override fun resolveAll(host: String): List<InetAddress> =
                listOf(InetAddress.getByAddress(host, byteArrayOf(192.toByte(), 168.toByte(), 1, 55)))

            override fun createSocket(): Socket = object : Socket() {
                override fun connect(endpoint: java.net.SocketAddress?, timeout: Int) {
                    throw SocketTimeoutException("connect timed out Bearer $secretPass C:\\Temp\\sc.log")
                }
            }
        }
        val timeoutSource = DirectScGrpcTelemetrySource(
            hostResolver = HostResolver { listOf(timeoutRoute) },
            connectTimeoutMs = 500,
            probeCooldownMs = 0L,
        )
        val timeoutResult = timeoutSource.testConnection(
            GameConnectionConfig(host = "192.168.1.55", port = 2942, passphrase = secretPass),
        )
        assertFalse(timeoutResult.success)
        assertEquals(ConnectionState.DISCONNECTED, timeoutResult.connectionState)
        assertTrue(timeoutResult.detail.contains("Timed out reaching 192.168.1.55:2942"))
        assertFalse(timeoutResult.detail.contains(secretPass))
        assertFalse(timeoutResult.detail.contains("C:\\Temp"))
    }

    @Test
    fun testConnectionHandlesValidFrameUnauthenticatedValidationRejectionAndRedaction() = runBlocking {
        val attempts = AtomicInteger(0)
        var mode = "OK"
        val server = startLoopbackTelemetryServer(CopyOnWriteArrayList()) { _, observer ->
            attempts.incrementAndGet()
            when (mode) {
                "OK" -> {
                    observer.onNext(buildSampleTelemetryFrame(sequence = 1L, health = 100f, uecBalance = 999_999L, playerName = "SecretPilot"))
                    observer.onCompleted()
                }
                "UNAUTH" -> {
                    observer.onError(Status.UNAUTHENTICATED.asRuntimeException())
                }
            }
        }

        val source = DirectScGrpcTelemetrySource(probeCooldownMs = 0L)
        try {
            val validProbe = source.testConnection(
                GameConnectionConfig(host = "127.0.0.1", port = server.port, passphrase = "MyProbePassword"),
            )
            assertTrue(validProbe.success)
            assertEquals(ConnectionState.ACTIVE, validProbe.connectionState)
            assertNotNull(validProbe.latencyMs)
            assertFalse(validProbe.detail.contains("MyProbePassword"))
            assertFalse(validProbe.detail.contains("SecretPilot"))
            assertFalse(validProbe.detail.contains("999999"))

            mode = "UNAUTH"
            val unauthProbe = source.testConnection(
                GameConnectionConfig(host = "127.0.0.1", port = server.port, passphrase = "MyProbePassword"),
            )
            assertFalse(unauthProbe.success)
            assertEquals(ConnectionState.UNAUTHENTICATED, unauthProbe.connectionState)
            assertEquals("Auth failed: check Game Telemetry Passphrase", unauthProbe.detail)

            val callsBeforeInvalid = attempts.get()
            val invalidProbe = source.testConnection(
                GameConnectionConfig(host = "8.8.8.8", port = server.port, passphrase = "MyProbePassword"),
            )
            assertFalse(invalidProbe.success)
            assertEquals(ConnectionState.DISCONNECTED, invalidProbe.connectionState)
            assertEquals("Invalid host must not dial", callsBeforeInvalid, attempts.get())
            assertFalse(invalidProbe.detail.contains("MyProbePassword"))

            val redacted = DirectScGrpcTelemetrySource.redactDiagnostic(
                "Error Bearer TopSecretPass C:\\Users\\Dev\\file.txt /data/user/0/secret",
                passphrase = "TopSecretPass",
            )
            assertFalse(redacted.contains("TopSecretPass"))
            assertFalse(redacted.contains("C:\\Users"))
            assertFalse(redacted.contains("/data/user"))
            assertTrue(redacted.contains("[REDACTED]"))
            assertTrue(redacted.contains("[PATH]"))
        } finally {
            server.shutdownNow()
            server.awaitTermination(2, TimeUnit.SECONDS)
        }
    }

    @Test
    fun ipv4FirstOrderingAndIpv6ZoneIdHandlingWorkAsSpecified() {
        val v6 = InetAddress.getByAddress("gaming-pc", ByteArray(16).apply { this[0] = 0xfe.toByte(); this[1] = 0x80.toByte(); this[15] = 1 })
        val v4 = InetAddress.getByAddress("gaming-pc", byteArrayOf(192.toByte(), 168.toByte(), 1, 50))

        val ordered = DirectScGrpcTelemetrySource.orderAddressesIpv4First(listOf(v6, v4))
        assertTrue(ordered[0] is Inet4Address)
        assertTrue(ordered[1] is Inet6Address)

        assertEquals("fe80::1", LanHostValidator.stripZoneId("[fe80::1%wlan0]"))
        assertEquals("wlan0", LanHostValidator.extractZoneId("[fe80::1%wlan0]"))
        assertTrue(LanHostValidator.validateHost("fe80::1%").isFailure)
        assertTrue(LanHostValidator.validateHost("fe80::1%wlan0").isSuccess)

        val nif = Collections.list(NetworkInterface.getNetworkInterfaces()).firstOrNull()
        val zoneToken = nif?.name ?: "3"
        val resolvedRoute = object : NetworkRoute {
            override val label: String = "v6-test"
            override fun resolveAll(host: String): List<InetAddress> {
                assertFalse("Expected unbracketed or stripped zone lookup", host.contains('['))
                return listOf(v6)
            }

            override fun createSocket(): Socket = Socket()
        }
        val scopedList = DirectScGrpcTelemetrySource.resolveAndOrderAddresses(
            resolvedRoute,
            "[fe80::1%$zoneToken]",
        ).getOrThrow()
        val scopedAddr = scopedList.single() as Inet6Address
        assertTrue(
            "Expected scopeId or scopedInterface to be populated for zone '$zoneToken'",
            scopedAddr.scopeId != 0 || scopedAddr.scopedInterface != null,
        )

        assertEquals(LanHostValidator.HostNetworkPreference.LAN_FIRST, LanHostValidator.networkPreferenceForHost("192.168.1.50"))
        assertEquals(LanHostValidator.HostNetworkPreference.LAN_FIRST, LanHostValidator.networkPreferenceForHost("GAMING-PC"))
        assertEquals(LanHostValidator.HostNetworkPreference.LAN_FIRST, LanHostValidator.networkPreferenceForHost("rig.local"))
        assertEquals(LanHostValidator.HostNetworkPreference.VPN_FIRST, LanHostValidator.networkPreferenceForHost("100.64.0.12"))
        assertEquals(LanHostValidator.HostNetworkPreference.VPN_FIRST, LanHostValidator.networkPreferenceForHost("rig.tailnet.ts.net"))
        assertEquals(LanHostValidator.HostNetworkPreference.DEFAULT, LanHostValidator.networkPreferenceForHost("8.8.8.8"))
    }

    @Test
    fun androidHostResolverOrdersRoutesAndSkipsCellularWhenOtherRoutesExist() {
        val lan = NetworkRouteDescriptor("lan", NetworkTransportKind.LAN)
        val vpn = NetworkRouteDescriptor("vpn", NetworkTransportKind.VPN)
        val other = NetworkRouteDescriptor("other", NetworkTransportKind.OTHER)
        val cell = NetworkRouteDescriptor("cell", NetworkTransportKind.CELLULAR)

        // LAN_FIRST: LAN -> VPN -> OTHER -> default; cellular skipped; default skipped when active is cellular
        assertEquals(
            listOf("lan", "vpn", "other", "default"),
            AndroidHostResolver.orderCandidateRoutes(
                preference = LanHostValidator.HostNetworkPreference.LAN_FIRST,
                networks = listOf(cell, vpn, lan, other),
                defaultRoute = "default",
                defaultKind = NetworkTransportKind.LAN,
            ),
        )
        assertEquals(
            listOf("lan", "vpn"),
            AndroidHostResolver.orderCandidateRoutes(
                preference = LanHostValidator.HostNetworkPreference.LAN_FIRST,
                networks = listOf(cell, vpn, lan),
                defaultRoute = "default",
                defaultKind = NetworkTransportKind.CELLULAR,
            ),
        )

        // VPN_FIRST: VPN -> LAN -> OTHER -> default; cellular skipped
        assertEquals(
            listOf("vpn", "lan", "other", "default"),
            AndroidHostResolver.orderCandidateRoutes(
                preference = LanHostValidator.HostNetworkPreference.VPN_FIRST,
                networks = listOf(lan, cell, vpn, other),
                defaultRoute = "default",
                defaultKind = NetworkTransportKind.VPN,
            ),
        )

        // Only cellular exists: fall back to default + cellular
        assertEquals(
            listOf("default", "cell"),
            AndroidHostResolver.orderCandidateRoutes(
                preference = LanHostValidator.HostNetworkPreference.LAN_FIRST,
                networks = listOf(cell),
                defaultRoute = "default",
                defaultKind = NetworkTransportKind.CELLULAR,
            ),
        )
    }

    @Test
    fun testConnectionFallsBackToSecondRouteAfterFirstRouteTimeoutOrUnavailable() = runBlocking {
        val healthyServer = startLoopbackTelemetryServer(CopyOnWriteArrayList()) { _, observer ->
            observer.onNext(buildSampleTelemetryFrame(sequence = 9L, health = 99f, uecBalance = 10_000L, playerName = "FallbackPilot"))
            observer.onCompleted()
        }
        val unavailableAttempts = AtomicInteger(0)
        val unavailableServer = startLoopbackTelemetryServer(CopyOnWriteArrayList()) { _, observer ->
            unavailableAttempts.incrementAndGet()
            observer.onError(
                Status.UNAVAILABLE
                    .withDescription("transient socket reset")
                    .asRuntimeException(),
            )
        }

        try {
            // 1. First route exhausts full connectTimeoutMs budget via SocketTimeoutException -> second route still succeeds
            var fakeNow = 10_000L
            val route1Attempted = AtomicInteger(0)
            val route2Attempted = AtomicInteger(0)
            val timeoutRoute = object : NetworkRoute {
                override val label: String = "lan-timeout"
                override fun resolveAll(host: String): List<InetAddress> =
                    listOf(InetAddress.getByAddress(host, byteArrayOf(192.toByte(), 168.toByte(), 1, 55)))

                override fun createSocket(): Socket = object : Socket() {
                    override fun connect(endpoint: java.net.SocketAddress?, timeout: Int) {
                        route1Attempted.incrementAndGet()
                        fakeNow += 5_000L
                        throw SocketTimeoutException("connect timed out")
                    }
                }
            }
            val loopbackRoute = object : NetworkRoute {
                override val label: String = "vpn-fallback"
                override fun resolveAll(host: String): List<InetAddress> {
                    route2Attempted.incrementAndGet()
                    return listOf(InetAddress.getByAddress(host, byteArrayOf(127, 0, 0, 1)))
                }

                override fun createSocket(): Socket = Socket()
            }

            val fallbackSource = DirectScGrpcTelemetrySource(
                hostResolver = HostResolver { listOf(timeoutRoute, loopbackRoute) },
                connectTimeoutMs = 5_000,
                probeCooldownMs = 0L,
                nowMs = { fakeNow },
            )
            val timeoutFallbackResult = fallbackSource.testConnection(
                GameConnectionConfig(host = "gaming-pc", port = healthyServer.port, passphrase = "MyProbePassword"),
            )
            assertTrue("Expected second route to succeed after first route timeout: ${timeoutFallbackResult.detail}", timeoutFallbackResult.success)
            assertEquals(ConnectionState.ACTIVE, timeoutFallbackResult.connectionState)
            assertEquals(1, route1Attempted.get())
            assertEquals(1, route2Attempted.get())

            // 2. UNAVAILABLE with non-blank passphrase & no "passphrase" mention triggers transport fallback
            val unavailClassified = DirectScGrpcTelemetrySource.classifyError(
                throwable = Status.UNAVAILABLE.withDescription("Network unreachable").asRuntimeException(),
                safeHost = "192.168.1.55",
                port = 2942,
                passphrase = "MyProbePassword",
            )
            assertTrue(unavailClassified.isTransportFailure)
            assertFalse(unavailClassified.statusDetail.contains("passphrase", ignoreCase = true))

            val passClassified = DirectScGrpcTelemetrySource.classifyError(
                throwable = Status.UNAVAILABLE.withDescription("Telemetry passphrase not configured").asRuntimeException(),
                safeHost = "192.168.1.55",
                port = 2942,
                passphrase = "MyProbePassword",
            )
            assertFalse(passClassified.isTransportFailure)
            assertEquals("Waiting for Star Citizen telemetry passphrase", passClassified.statusDetail)

            val ip1 = InetAddress.getByAddress("192.168.1.55", byteArrayOf(192.toByte(), 168.toByte(), 1, 55))
            val ip2 = InetAddress.getByAddress("192.168.1.56", byteArrayOf(192.toByte(), 168.toByte(), 1, 56))
            val unavailRoute1 = object : NetworkRoute {
                override val label: String = "route-1"
                override fun resolveAll(host: String): List<InetAddress> = listOf(ip1)
                override fun createSocket(): Socket = Socket()
            }
            val healthyRoute2 = object : NetworkRoute {
                override val label: String = "route-2"
                override fun resolveAll(host: String): List<InetAddress> = listOf(ip2)
                override fun createSocket(): Socket = Socket()
            }
            val multiServerSource = DirectScGrpcTelemetrySource(
                hostResolver = HostResolver { listOf(unavailRoute1, healthyRoute2) },
                channelFactory = GrpcChannelFactory { _, resolved, _, _ ->
                    val targetPort = if (resolved == ip1) unavailableServer.port else healthyServer.port
                    io.grpc.okhttp.OkHttpChannelBuilder.forAddress("127.0.0.1", targetPort)
                        .usePlaintext()
                        .build()
                },
                connectTimeoutMs = 1_500,
                probeCooldownMs = 0L,
            )
            val unavailFallbackResult = multiServerSource.testConnection(
                GameConnectionConfig(host = "gaming-pc", port = healthyServer.port, passphrase = "MyProbePassword"),
            )
            assertEquals(1, unavailableAttempts.get())
            assertTrue("Expected UNAVAILABLE without passphrase mention to fall back to route 2", unavailFallbackResult.success)
            assertEquals(ConnectionState.ACTIVE, unavailFallbackResult.connectionState)
        } finally {
            unavailableServer.shutdownNow()
            healthyServer.shutdownNow()
            unavailableServer.awaitTermination(2, TimeUnit.SECONDS)
            healthyServer.awaitTermination(2, TimeUnit.SECONDS)
        }
    }

    private fun startLoopbackTelemetryServer(
        capturedAuth: MutableList<String?>,
        handler: (ByteArray, StreamObserver<ByteArray>) -> Unit,
    ): Server {
        val authKey = Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER)
        val authInterceptor = object : ServerInterceptor {
            override fun <ReqT : Any?, RespT : Any?> interceptCall(
                call: ServerCall<ReqT, RespT>,
                headers: Metadata,
                next: ServerCallHandler<ReqT, RespT>,
            ): ServerCall.Listener<ReqT> {
                capturedAuth.add(headers.get(authKey))
                return next.startCall(call, headers)
            }
        }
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

        val serviceDef = ServerServiceDefinition.builder("sc.game.telemetry.v1.GameTelemetryService")
            .addMethod(
                method,
                ServerCalls.asyncServerStreamingCall { req, observer -> handler(req, observer) },
            )
            .build()

        return OkHttpServerBuilder
            .forPort(0, InsecureServerCredentials.create())
            .addService(ServerInterceptors.intercept(serviceDef, authInterceptor))
            .build()
            .start()
    }

    private fun buildSampleTelemetryFrame(
        sequence: Long,
        health: Float,
        uecBalance: Long,
        playerName: String,
    ): ByteArray {
        fun proto(block: ProtoWriter.() -> Unit): ByteArray = ProtoWriter().apply(block).toByteArray()
        fun gauge(current: Float, max: Float): ByteArray = proto {
            float(1, current)
            float(2, max)
        }
        val header = proto {
            varint(1, sequence)
            varint(2, 1_766_200_000_000L)
        }
        val vitals = proto {
            bytes(1, gauge(health, 100f))
            bytes(2, gauge(1.0f, 1.0f))
            bytes(3, gauge(85f, 100f))
            bytes(4, gauge(75f, 100f))
            bytes(5, gauge(36.8f, 40f))
            float(7, 68f)
        }
        val state = proto {
            varint(1, 1L)
            varint(4, uecBalance)
            string(9, playerName)
        }
        val actor = proto {
            bytes(1, vitals)
            bytes(2, state)
        }
        val game = proto {
            varint(1, 3L) // IN_GAME
            varint(2, 0L)
            string(3, "SC_Default")
        }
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
