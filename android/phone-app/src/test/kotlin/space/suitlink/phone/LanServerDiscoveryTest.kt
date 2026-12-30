package space.suitlink.phone

import space.suitlink.phone.bridge.DiscoveredServer
import space.suitlink.phone.bridge.DiscoveryState
import space.suitlink.phone.bridge.LanServerDiscovery
import space.suitlink.phone.bridge.LanServerScanner
import space.suitlink.phone.bridge.LanSubnetTarget
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class LanServerDiscoveryTest {

    @Test
    fun computeCandidateIpv4Hosts_slash24_excludesNetworkBroadcastAndSelf() {
        val hosts = LanServerDiscovery.computeCandidateIpv4Hosts("192.168.1.42", 24)
        assertEquals(253, hosts.size)
        assertFalse(hosts.contains("192.168.1.0"))
        assertFalse(hosts.contains("192.168.1.255"))
        assertFalse(hosts.contains("192.168.1.42"))
        assertTrue(hosts.contains("192.168.1.1"))
        assertTrue(hosts.contains("192.168.1.254"))
    }

    @Test
    fun computeCandidateIpv4Hosts_slash16_clampsToSlash24() {
        val hosts = LanServerDiscovery.computeCandidateIpv4Hosts("10.20.30.40", 16)
        assertEquals(253, hosts.size)
        assertEquals("10.20.30.0/24", LanServerDiscovery.formatSubnetLabel("10.20.30.40", 16))
        assertTrue(hosts.contains("10.20.30.1"))
        assertTrue(hosts.contains("10.20.30.254"))
        assertFalse(hosts.contains("10.20.30.40"))
        assertFalse(hosts.contains("10.20.31.1"))
    }

    @Test
    fun computeCandidateIpv4Hosts_slash30_returnsSinglePeerHost() {
        val hosts = LanServerDiscovery.computeCandidateIpv4Hosts("192.168.10.1", 30)
        assertEquals(listOf("192.168.10.2"), hosts)
    }

    @Test
    fun computeCandidateIpv4Hosts_rejectsPublicIpv4() {
        val hosts = LanServerDiscovery.computeCandidateIpv4Hosts("8.8.8.8", 24)
        assertTrue(hosts.isEmpty())
    }

    @Test
    fun isHttp2SettingsFrame_acceptsValidSettingsFramesOnStreamZero() {
        val emptySettings = byteArrayOf(0x00, 0x00, 0x00, 0x04, 0x00, 0x00, 0x00, 0x00, 0x00)
        val oneSetting = byteArrayOf(0x00, 0x00, 0x06, 0x04, 0x00, 0x00, 0x00, 0x00, 0x00)
        val twoSettings = byteArrayOf(0x00, 0x00, 0x0C, 0x04, 0x01, 0x00, 0x00, 0x00, 0x00)

        assertTrue(LanServerDiscovery.isHttp2SettingsFrame(emptySettings))
        assertTrue(LanServerDiscovery.isHttp2SettingsFrame(oneSetting))
        assertTrue(LanServerDiscovery.isHttp2SettingsFrame(twoSettings))
    }

    @Test
    fun isHttp2SettingsFrame_rejectsInvalidFrames() {
        val http1Response = "HTTP/1.1 200 OK".toByteArray(Charsets.US_ASCII)
        val nonZeroStreamId = byteArrayOf(0x00, 0x00, 0x00, 0x04, 0x00, 0x00, 0x00, 0x00, 0x01)
        val badLengthNotMultipleOf6 = byteArrayOf(0x00, 0x00, 0x05, 0x04, 0x00, 0x00, 0x00, 0x00, 0x00)
        val wrongFrameType = byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00)
        val tooShort = byteArrayOf(0x00, 0x00, 0x00, 0x04)

        assertFalse(LanServerDiscovery.isHttp2SettingsFrame(http1Response))
        assertFalse(LanServerDiscovery.isHttp2SettingsFrame(nonZeroStreamId))
        assertFalse(LanServerDiscovery.isHttp2SettingsFrame(badLengthNotMultipleOf6))
        assertFalse(LanServerDiscovery.isHttp2SettingsFrame(wrongFrameType))
        assertFalse(LanServerDiscovery.isHttp2SettingsFrame(tooShort))
    }

    @Test
    fun scannerDiscover_emitsProgressAndSortedServers() = runBlocking {
        val localAddr = InetAddress.getByName("192.168.1.10") as Inet4Address
        val scanner = LanServerScanner(
            subnetProvider = { listOf(LanSubnetTarget(localAddr, 29)) },
            hostProber = { host, port ->
                when (host) {
                    "192.168.1.11" -> DiscoveredServer(host, port, "plain-host", latencyMs = 5L, verifiedHttp2 = false)
                    "192.168.1.13" -> DiscoveredServer(host, port, "sc-pc-slow", latencyMs = 20L, verifiedHttp2 = true)
                    "192.168.1.12" -> DiscoveredServer(host, port, "sc-pc-fast", latencyMs = 3L, verifiedHttp2 = true)
                    else -> null
                }
            },
        )

        val states = scanner.discover(port = 2942, concurrency = 4).toList()
        assertTrue(states.first() is DiscoveryState.Scanning)
        val completed = states.last() as DiscoveryState.Completed
        assertEquals("192.168.1.8/29", completed.subnetLabel)
        assertEquals(5, completed.totalCount)
        assertEquals(5, completed.scannedCount)
        assertEquals(
            listOf("192.168.1.12", "192.168.1.13", "192.168.1.11"),
            completed.servers.map { it.host },
        )
    }

    @Test
    fun scannerDiscover_reportsErrorWhenNoSubnetAvailable() = runBlocking {
        val scanner = LanServerScanner(
            subnetProvider = { emptyList() },
            hostProber = { _, _ -> null },
        )

        val states = scanner.discover(port = 2942).toList()
        assertEquals(1, states.size)
        assertTrue(states.first() is DiscoveryState.Error)
    }

    @Test
    fun scannerDiscover_reportsErrorOnInvalidPort() = runBlocking {
        val localAddr = InetAddress.getByName("192.168.1.10") as Inet4Address
        val scanner = LanServerScanner(
            subnetProvider = { listOf(LanSubnetTarget(localAddr, 24)) },
            hostProber = { _, _ -> null },
        )

        val states = scanner.discover(port = 80).toList()
        assertEquals(1, states.size)
        assertTrue(states.first() is DiscoveryState.Error)
    }

    @Test
    fun probeHostTcpAndHttp2_distinguishesHttp2SettingsFromHttp1() {
        val settingsBytes = byteArrayOf(
            0x00, 0x00, 0x06, // length = 6
            0x04,             // type = SETTINGS
            0x00,             // flags = 0
            0x00, 0x00, 0x00, 0x00, // stream id = 0
            0x00, 0x03, 0x00, 0x00, 0x00, 0x64, // MAX_CONCURRENT_STREAMS = 100
        )

        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { h2Server ->
            val h2Thread = thread(start = true, isDaemon = true) {
                h2Server.accept().use { client ->
                    DataInputStream(client.getInputStream()).readFully(ByteArray(33))
                    client.getOutputStream().write(settingsBytes)
                    client.getOutputStream().flush()
                }
            }

            val hit = LanServerDiscovery.probeHostTcpAndHttp2(
                host = "127.0.0.1",
                port = h2Server.localPort,
                connectTimeoutMs = 1_000,
                readTimeoutMs = 1_000,
                resolveHostname = false,
            )
            h2Thread.join(2_000)

            assertNotNull(hit)
            assertTrue(hit!!.verifiedHttp2)
        }

        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { http1Server ->
            val http1Thread = thread(start = true, isDaemon = true) {
                http1Server.accept().use { client ->
                    DataInputStream(client.getInputStream()).readFully(ByteArray(33))
                    client.getOutputStream().write("HTTP/1.1 200 OK\r\n\r\n".toByteArray(Charsets.US_ASCII))
                    client.getOutputStream().flush()
                }
            }

            val hit = LanServerDiscovery.probeHostTcpAndHttp2(
                host = "127.0.0.1",
                port = http1Server.localPort,
                connectTimeoutMs = 1_000,
                readTimeoutMs = 1_000,
                resolveHostname = false,
            )
            http1Thread.join(2_000)

            assertNotNull(hit)
            assertFalse(hit!!.verifiedHttp2)
        }
    }
}
