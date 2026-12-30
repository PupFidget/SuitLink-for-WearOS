package space.suitlink.phone.bridge

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

data class DiscoveredServer(
    val host: String,
    val port: Int,
    val hostname: String? = null,
    val latencyMs: Long = 0L,
    val verifiedHttp2: Boolean = false,
)

data class LanSubnetTarget(
    val localAddress: Inet4Address,
    val prefixLength: Int,
)

sealed interface DiscoveryState {
    data object Idle : DiscoveryState

    data class Scanning(
        val subnetLabel: String,
        val scannedCount: Int,
        val totalCount: Int,
        val servers: List<DiscoveredServer>,
    ) : DiscoveryState

    data class Completed(
        val subnetLabel: String,
        val scannedCount: Int,
        val totalCount: Int,
        val servers: List<DiscoveredServer>,
    ) : DiscoveryState

    data class Error(val message: String) : DiscoveryState
}

/**
 * Discovers Star Citizen 5.0 External gRPC endpoints on the phone's active private IPv4 subnet.
 *
 * Security notes:
 * - Only private LAN/VPN IPv4 ranges allowed by [LanHostValidator] are scanned.
 * - Sends only the unauthenticated HTTP/2 client connection preface and an empty SETTINGS frame.
 * - Never sends credentials or RPC calls, so Star Citizen's 1 s UNAUTHENTICATED lockout is never triggered.
 */
class LanServerScanner(
    private val subnetProvider: () -> List<LanSubnetTarget>,
    private val hostProber: suspend (host: String, port: Int) -> DiscoveredServer? = { host, port ->
        LanServerDiscovery.probeHostTcpAndHttp2(host, port)
    },
) {
    constructor(context: Context) : this(
        subnetProvider = { LanServerDiscovery.findActivePrivateSubnets(context.applicationContext) },
    )

    fun discover(port: Int, concurrency: Int = DEFAULT_CONCURRENCY): Flow<DiscoveryState> = flow {
        val validPort = LanHostValidator.validatePort(port).getOrElse { err ->
            emit(DiscoveryState.Error(err.message ?: "Enter a valid port number (1024–65535)."))
            return@flow
        }

        val targets = subnetProvider()
        if (targets.isEmpty()) {
            emit(
                DiscoveryState.Error(
                    "Connect your phone to a private Wi-Fi or Ethernet network before scanning.",
                ),
            )
            return@flow
        }

        val orderedHosts = linkedSetOf<String>()
        val labels = mutableListOf<String>()
        for (target in targets) {
            val localIp = target.localAddress.hostAddress ?: continue
            val hosts = LanServerDiscovery.computeCandidateIpv4Hosts(localIp, target.prefixLength)
            if (hosts.isNotEmpty()) {
                orderedHosts.addAll(hosts)
                labels.add(LanServerDiscovery.formatSubnetLabel(localIp, target.prefixLength))
            }
        }

        if (orderedHosts.isEmpty()) {
            emit(
                DiscoveryState.Error(
                    "No scannable private IPv4 subnet was found on this device.",
                ),
            )
            return@flow
        }

        val subnetLabel = labels.distinct().joinToString(", ")
        val candidates = orderedHosts.toList()
        val total = candidates.size
        val discovered = mutableListOf<DiscoveredServer>()
        val lock = Any()
        val completed = AtomicInteger(0)

        emit(DiscoveryState.Scanning(subnetLabel, 0, total, emptyList()))

        val permits = Semaphore(concurrency.coerceIn(1, MAX_CONCURRENCY))
        var lastEmittedCount = 0

        coroutineScope {
            val jobs = candidates.map { host ->
                async {
                    permits.withPermit {
                        val hit = try {
                            hostProber(host, validPort)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            null
                        }
                        val done = completed.incrementAndGet()
                        val snapshot = synchronized(lock) {
                            if (hit != null) {
                                discovered.add(hit)
                            }
                            if (hit != null || done - lastEmittedCount >= PROGRESS_EMIT_INTERVAL || done == total) {
                                lastEmittedCount = done
                                LanServerDiscovery.sortDiscoveredServers(discovered)
                            } else {
                                null
                            }
                        }
                        done to snapshot
                    }
                }
            }

            // Emit incremental updates as batches complete without holding sockets open.
            for (batch in jobs.chunked(BATCH_AWAIT_SIZE)) {
                val results = batch.awaitAll()
                val latestSnapshot = results.lastOrNull { it.second != null }?.second
                if (latestSnapshot != null) {
                    val done = completed.get()
                    if (done < total) {
                        emit(DiscoveryState.Scanning(subnetLabel, done, total, latestSnapshot))
                    }
                }
            }
        }

        val finalList = synchronized(lock) {
            LanServerDiscovery.sortDiscoveredServers(discovered)
        }
        emit(DiscoveryState.Completed(subnetLabel, total, total, finalList))
    }.flowOn(Dispatchers.IO)

    companion object {
        const val DEFAULT_CONCURRENCY = 48
        private const val MAX_CONCURRENCY = 64
        private const val PROGRESS_EMIT_INTERVAL = 12
        private const val BATCH_AWAIT_SIZE = 16
    }
}

object LanServerDiscovery {
    private const val MIN_SCAN_PREFIX = 24
    private const val MAX_SCAN_PREFIX = 30
    private const val DEFAULT_CONNECT_TIMEOUT_MS = 250
    private const val DEFAULT_READ_TIMEOUT_MS = 350
    private const val REVERSE_DNS_TIMEOUT_MS = 150L
    private const val HTTP2_FRAME_HEADER_SIZE = 9
    private const val HTTP2_FRAME_TYPE_SETTINGS = 0x04
    private const val MAX_SETTINGS_FRAME_PAYLOAD = 16_384

    // RFC 9113 client connection preface (24 bytes) followed by an empty SETTINGS frame (9 bytes).
    private val HTTP2_CLIENT_PREFACE = "PRI * HTTP/2.0\r\n\r\nSM\r\n\r\n".toByteArray(Charsets.US_ASCII)
    private val HTTP2_EMPTY_SETTINGS_FRAME = byteArrayOf(
        0x00, 0x00, 0x00, // length = 0
        0x04,             // type = SETTINGS
        0x00,             // flags = none
        0x00, 0x00, 0x00, 0x00, // stream id = 0
    )

    private val HTTP2_CLIENT_PREFACE_AND_SETTINGS = HTTP2_CLIENT_PREFACE + HTTP2_EMPTY_SETTINGS_FRAME

    private val reverseDnsExecutor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "suitlink-rdns").apply { isDaemon = true }
    }

    /**
     * Computes scannable private IPv4 host addresses for the device's subnet.
     *
     * Large prefixes (for example /16 or /22) are clamped to /24 (at most 253 hosts) so scanning stays
     * fast and bounded to the device's immediate local segment. Network, broadcast, and self IPs are excluded.
     */
    fun computeCandidateIpv4Hosts(localIp: String, prefixLength: Int): List<String> {
        if (LanHostValidator.validateHost(localIp).isFailure) return emptyList()
        val selfInt = parseIpv4ToInt(localIp) ?: return emptyList()
        val clampedPrefix = prefixLength.coerceIn(MIN_SCAN_PREFIX, MAX_SCAN_PREFIX)
        val mask = (-1L shl (32 - clampedPrefix)) and 0xFFFF_FFFFL
        val selfUnsigned = selfInt.toLong() and 0xFFFF_FFFFL
        val network = selfUnsigned and mask
        val broadcast = network or (mask.inv() and 0xFFFF_FFFFL)

        val result = ArrayList<String>((broadcast - network).toInt().coerceAtLeast(0))
        var addr = network + 1L
        while (addr < broadcast) {
            if (addr != selfUnsigned) {
                val candidate = intToIpv4(addr)
                if (LanHostValidator.validateHost(candidate).isSuccess) {
                    result.add(candidate)
                }
            }
            addr++
        }
        return result
    }

    fun formatSubnetLabel(localIp: String, prefixLength: Int): String {
        val selfInt = parseIpv4ToInt(localIp) ?: return "$localIp/$prefixLength"
        val clampedPrefix = prefixLength.coerceIn(MIN_SCAN_PREFIX, MAX_SCAN_PREFIX)
        val mask = (-1L shl (32 - clampedPrefix)) and 0xFFFF_FFFFL
        val network = (selfInt.toLong() and 0xFFFF_FFFFL) and mask
        return "${intToIpv4(network)}/$clampedPrefix"
    }

    /**
     * Checks whether the initial bytes from the server start with a valid HTTP/2 SETTINGS frame on stream 0.
     */
    fun isHttp2SettingsFrame(bytes: ByteArray, length: Int = bytes.size): Boolean {
        if (length < HTTP2_FRAME_HEADER_SIZE || bytes.size < HTTP2_FRAME_HEADER_SIZE) return false
        val frameLength = ((bytes[0].toInt() and 0xFF) shl 16) or
            ((bytes[1].toInt() and 0xFF) shl 8) or
            (bytes[2].toInt() and 0xFF)
        if (frameLength % 6 != 0 || frameLength > MAX_SETTINGS_FRAME_PAYLOAD) return false
        val frameType = bytes[3].toInt() and 0xFF
        if (frameType != HTTP2_FRAME_TYPE_SETTINGS) return false
        val streamId = ((bytes[5].toInt() and 0x7F) shl 24) or
            ((bytes[6].toInt() and 0xFF) shl 16) or
            ((bytes[7].toInt() and 0xFF) shl 8) or
            (bytes[8].toInt() and 0xFF)
        return streamId == 0
    }

    fun sortDiscoveredServers(servers: List<DiscoveredServer>): List<DiscoveredServer> =
        servers.sortedWith(
            compareByDescending<DiscoveredServer> { it.verifiedHttp2 }
                .thenBy { it.latencyMs }
                .thenBy { it.host },
        )

    fun probeHostTcpAndHttp2(
        host: String,
        port: Int,
        connectTimeoutMs: Int = DEFAULT_CONNECT_TIMEOUT_MS,
        readTimeoutMs: Int = DEFAULT_READ_TIMEOUT_MS,
        resolveHostname: Boolean = true,
    ): DiscoveredServer? {
        if (LanHostValidator.validateHost(host).isFailure) return null
        if (LanHostValidator.validatePort(port).isFailure) return null

        val startNanos = System.nanoTime()
        return try {
            Socket().use { socket ->
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(host, port), connectTimeoutMs)
                val latencyMs = ((System.nanoTime() - startNanos) / 1_000_000L).coerceAtLeast(0L)
                socket.soTimeout = readTimeoutMs

                val verifiedHttp2 = try {
                    val out = socket.getOutputStream()
                    out.write(HTTP2_CLIENT_PREFACE_AND_SETTINGS)
                    out.flush()

                    val header = ByteArray(HTTP2_FRAME_HEADER_SIZE)
                    val read = readFully(socket.getInputStream(), header)
                    read == HTTP2_FRAME_HEADER_SIZE && isHttp2SettingsFrame(header, read)
                } catch (_: Throwable) {
                    false
                }

                val hostname = if (resolveHostname) resolveHostnameBounded(host) else null
                DiscoveredServer(
                    host = host,
                    port = port,
                    hostname = hostname,
                    latencyMs = latencyMs,
                    verifiedHttp2 = verifiedHttp2,
                )
            }
        } catch (_: Throwable) {
            null
        }
    }

    @Suppress("DEPRECATION")
    fun findActivePrivateSubnets(context: Context): List<LanSubnetTarget> {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return emptyList()
        val results = mutableListOf<LanSubnetTarget>()
        val seen = mutableSetOf<String>()

        for (network in cm.allNetworks) {
            val caps = cm.getNetworkCapabilities(network) ?: continue
            val isLocalLan = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            if (!isLocalLan) continue

            val linkProps = cm.getLinkProperties(network) ?: continue
            for (linkAddr in linkProps.linkAddresses) {
                val addr = linkAddr.address as? Inet4Address ?: continue
                if (addr.isLoopbackAddress) continue
                val ip = addr.hostAddress ?: continue
                if (LanHostValidator.validateHost(ip).isFailure) continue
                val key = "$ip/${linkAddr.prefixLength}"
                if (seen.add(key)) {
                    results.add(LanSubnetTarget(localAddress = addr, prefixLength = linkAddr.prefixLength))
                }
            }
        }
        return results
    }

    private fun readFully(input: InputStream, buffer: ByteArray): Int {
        var offset = 0
        while (offset < buffer.size) {
            val count = input.read(buffer, offset, buffer.size - offset)
            if (count <= 0) break
            offset += count
        }
        return offset
    }

    private fun resolveHostnameBounded(host: String): String? {
        val future = reverseDnsExecutor.submit(
            Callable<String?> {
                val resolved = InetAddress.getByName(host).canonicalHostName
                resolved?.takeIf { it.isNotBlank() && !it.equals(host, ignoreCase = true) }
            },
        )
        return try {
            future.get(REVERSE_DNS_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (_: Throwable) {
            future.cancel(true)
            null
        }
    }

    private fun parseIpv4ToInt(ip: String): Int? {
        val parts = ip.split('.')
        if (parts.size != 4) return null
        var acc = 0
        for (part in parts) {
            val octet = part.toIntOrNull() ?: return null
            if (octet !in 0..255) return null
            acc = (acc shl 8) or octet
        }
        return acc
    }

    private fun intToIpv4(value: Long): String {
        val a = (value shr 24) and 0xFF
        val b = (value shr 16) and 0xFF
        val c = (value shr 8) and 0xFF
        val d = value and 0xFF
        return "$a.$b.$c.$d"
    }
}
