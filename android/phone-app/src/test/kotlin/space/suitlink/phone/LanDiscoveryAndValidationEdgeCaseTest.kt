package space.suitlink.phone

import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import space.suitlink.phone.bridge.DiscoveredServer
import space.suitlink.phone.bridge.DiscoveryState
import space.suitlink.phone.bridge.LanHostValidator
import space.suitlink.phone.bridge.LanServerDiscovery
import space.suitlink.phone.bridge.LanServerScanner
import space.suitlink.phone.bridge.LanSubnetTarget
import space.suitlink.protocol.GameConnectionConfig
import java.net.Inet4Address
import java.net.InetAddress
import java.net.ServerSocket

class LanDiscoveryAndValidationEdgeCaseTest {

    @Test
    fun allowsPrivateIpv4AndCgnatTailscaleAndRejectsAdjacentPublicIps() {
        val allowed = listOf(
            "10.0.0.0",
            "10.12.34.56",
            "172.16.0.1",
            "172.24.10.5",
            "172.31.255.255",
            "192.168.0.0",
            "192.168.1.130",
            "100.64.0.1",
            "100.100.100.100",
            "100.127.255.254",
            "169.254.1.1",
            "127.0.0.1",
            "127.255.255.254",
        )
        for (ip in allowed) {
            assertTrue("Expected $ip allowed", LanHostValidator.validateHost(ip).isSuccess)
        }

        val rejected = listOf(
            "0.0.0.0",
            "1.1.1.1",
            "8.8.8.8",
            "9.255.255.255",
            "11.0.0.0",
            "172.15.255.255",
            "172.32.0.0",
            "100.63.255.255",
            "100.128.0.0",
            "192.167.255.255",
            "192.169.0.0",
            "169.254.169.254",
            "224.0.0.1",
            "255.255.255.255",
        )
        for (ip in rejected) {
            assertTrue("Expected $ip rejected", LanHostValidator.validateHost(ip).isFailure)
        }
    }

    @Test
    fun rejectsSsrfLoopbackBypassAndInjectionPayloads() {
        val payloads = listOf(
            "http://192.168.1.50",
            "https://127.0.0.1",
            "192.168.1.50@8.8.8.8",
            "192.168.1.50/admin",
            "192.168.1.50?x=1",
            "192.168.1.50#frag",
            "192.168.1.50\n127.0.0.1",
            "192.168.1.50\r\nHost: evil",
            "0177.0.0.1", // octal loopback
            "2130706433", // decimal loopback
            "0x7f.0.0.1", // hex dotted loopback
            "[::ffff:127.0.0.1]", // IPv4-mapped IPv6
            "::ffff:0808:0808", // hex IPv4-mapped public IPv6
            "169.254.169.254.nip.io",
            "evil.com",
            "metadata.google.internal",
            "[]",
            "",
            "   ",
        )
        for (payload in payloads) {
            assertTrue(
                "Expected SSRF/malformed host '$payload' to be rejected",
                LanHostValidator.validateHost(payload).isFailure,
            )
        }
    }

    @Test
    fun rejectsHexIntegerIpv4AddressBypass() {
        // Real security defect: SINGLE_LABEL_HOSTNAME currently matches hex integer IP literals
        // like 0x08080808 (8.8.8.8) and 0x7f000001 (127.0.0.1) which some OS resolvers accept.
        assertTrue(
            "Hex integer public IPv4 '0x08080808' must be rejected",
            LanHostValidator.validateHost("0x08080808").isFailure,
        )
        assertTrue(
            "Hex integer loopback '0x7f000001' must be rejected",
            LanHostValidator.validateHost("0x7f000001").isFailure,
        )
    }

    @Test
    fun validatesPortBoundariesAndNonNumericParsing() {
        val rejectedPorts = listOf(Int.MIN_VALUE, -1, 0, 1, 80, 443, 1023, 65536, 70000, Int.MAX_VALUE)
        for (p in rejectedPorts) {
            assertTrue("Expected port $p rejected", LanHostValidator.validatePort(p).isFailure)
        }
        assertEquals(1024, LanHostValidator.validatePort(1024).getOrThrow())
        assertEquals(2942, LanHostValidator.validatePort(2942).getOrThrow())
        assertEquals(65535, LanHostValidator.validatePort(65535).getOrThrow())

        val nonNumeric = listOf("", "abc", "2942a", "2942.0", " 2942 ")
        for (raw in nonNumeric) {
            val parsed = raw.toIntOrNull()
            assertNull("Expected non-numeric port string '$raw' to fail toIntOrNull", parsed)
        }
    }

    @Test
    fun passphraseValidationTrimsAndNeverLeaksSecretInErrorsOrToString() {
        val secretWithDashes = "ABCD-EFGH-IJKL"
        val secretWithSpaces = "ABCD EFGH IJKL"

        assertEquals(secretWithDashes, LanHostValidator.validatePassphrase("  $secretWithDashes  ").getOrThrow())
        assertEquals(secretWithDashes, LanHostValidator.validatePassphrase("  $secretWithSpaces  ").getOrThrow())
        assertEquals("salvo-otter-scout", LanHostValidator.validatePassphrase("  salvo   otter  scout  ").getOrThrow())

        // Non-ASCII and control characters rejected without echoing passphrase content
        val nonAsciiSecret = "Pass-café-SECRET"
        val nonAsciiErr = LanHostValidator.validatePassphrase(nonAsciiSecret).exceptionOrNull()?.message.orEmpty()
        assertFalse(nonAsciiErr.contains(nonAsciiSecret))
        assertFalse(nonAsciiErr.contains("SECRET"))

        val overlongSecret = "S".repeat(129)
        val overlongErr = LanHostValidator.validatePassphrase(overlongSecret).exceptionOrNull()?.message.orEmpty()
        assertFalse(overlongErr.contains(overlongSecret))

        val cfg = GameConnectionConfig("192.168.1.50", 2942, secretWithDashes)
        assertFalse(cfg.toString().contains(secretWithDashes))
        assertTrue(cfg.toString().contains("[REDACTED]"))
    }

    @Test
    fun computeCandidateIpv4HostsHandlesBoundaryPrefixes() {
        assertEquals(listOf("192.168.1.9"), LanServerDiscovery.computeCandidateIpv4Hosts("192.168.1.10", 31))
        assertEquals(listOf("192.168.1.9"), LanServerDiscovery.computeCandidateIpv4Hosts("192.168.1.10", 32))
        assertEquals("192.168.1.8/30", LanServerDiscovery.formatSubnetLabel("192.168.1.10", 32))
        assertEquals(listOf("192.168.10.2"), LanServerDiscovery.computeCandidateIpv4Hosts("192.168.10.1", 30))
        assertEquals(253, LanServerDiscovery.computeCandidateIpv4Hosts("10.0.5.99", 22).size)
        assertEquals("10.0.5.0/24", LanServerDiscovery.formatSubnetLabel("10.0.5.99", 22))
        assertTrue(LanServerDiscovery.computeCandidateIpv4Hosts("not-an-ip", 24).isEmpty())
        assertTrue(LanServerDiscovery.computeCandidateIpv4Hosts("8.8.8.8", 24).isEmpty())
    }

    @Test
    fun sortDiscoveredServersOrdersHttp2ThenLatencyThenHost() {
        val sorted = LanServerDiscovery.sortDiscoveredServers(
            listOf(
                DiscoveredServer("192.168.1.20", 2942, latencyMs = 1L, verifiedHttp2 = false),
                DiscoveredServer("192.168.1.30", 2942, latencyMs = 10L, verifiedHttp2 = true),
                DiscoveredServer("192.168.1.10", 2942, latencyMs = 10L, verifiedHttp2 = true),
                DiscoveredServer("192.168.1.5", 2942, latencyMs = 2L, verifiedHttp2 = true),
                DiscoveredServer("192.168.1.15", 2942, latencyMs = 1L, verifiedHttp2 = false),
            ),
        )
        assertEquals(
            listOf("192.168.1.5", "192.168.1.10", "192.168.1.30", "192.168.1.15", "192.168.1.20"),
            sorted.map { it.host },
        )
    }

    @Test
    fun scannerSupportsCancellationAndToleratesProberExceptions() = runBlocking {
        val local = InetAddress.getByName("192.168.1.10") as Inet4Address
        val cancellableScanner = LanServerScanner(
            subnetProvider = { listOf(LanSubnetTarget(local, 24)) },
            hostProber = { _, _ ->
                delay(5_000L)
                null
            },
        )
        val job = async {
            cancellableScanner.discover(port = 2942, concurrency = 8).collect()
        }
        delay(100L)
        job.cancelAndJoin()
        assertTrue(job.isCancelled)

        val errorOnlyScanner = LanServerScanner(
            subnetProvider = { listOf(LanSubnetTarget(local, 29)) },
            hostProber = { host, port ->
                if (host == "192.168.1.11") throw IllegalStateException("boom")
                if (host == "192.168.1.13") DiscoveredServer(host, port, verifiedHttp2 = true, latencyMs = 4L) else null
            },
        )
        val states = errorOnlyScanner.discover(port = 2942, concurrency = 4).toList()
        val done = states.last() as DiscoveryState.Completed
        assertEquals(listOf("192.168.1.13"), done.servers.map { it.host })
    }

    @Test
    fun probeHostHandlesClosedPortPublicHostAndInvalidPort() {
        val unusedPort = ServerSocket(0).use { it.localPort }
        assertNull(
            LanServerDiscovery.probeHostTcpAndHttp2(
                host = "127.0.0.1",
                port = unusedPort,
                connectTimeoutMs = 300,
                readTimeoutMs = 300,
                resolveHostname = false,
            ),
        )
        assertNull(
            LanServerDiscovery.probeHostTcpAndHttp2(
                host = "8.8.8.8",
                port = 2942,
                connectTimeoutMs = 100,
                readTimeoutMs = 100,
                resolveHostname = false,
            ),
        )
        assertNull(
            LanServerDiscovery.probeHostTcpAndHttp2(
                host = "127.0.0.1",
                port = 80,
                connectTimeoutMs = 100,
                readTimeoutMs = 100,
                resolveHostname = false,
            ),
        )
    }

    @Test
    fun isHttp2SettingsFrameRejectsOversizedAndMalformedHeaders() {
        val oversized = byteArrayOf(0x00, 0x40, 0x02, 0x04, 0x00, 0x00, 0x00, 0x00, 0x00) // 16386 > 16384
        assertFalse(LanServerDiscovery.isHttp2SettingsFrame(oversized))

        val zeroBytes = ByteArray(0)
        assertFalse(LanServerDiscovery.isHttp2SettingsFrame(zeroBytes))

        val validButLengthParamShort = byteArrayOf(0x00, 0x00, 0x00, 0x04, 0x00, 0x00, 0x00, 0x00, 0x00)
        assertFalse(LanServerDiscovery.isHttp2SettingsFrame(validButLengthParamShort, length = 8))
    }
}
