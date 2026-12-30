package space.suitlink.phone.bridge

import space.suitlink.protocol.GameConnectionConfig

/**
 * Validates Star Citizen 5.0 External gRPC connection parameters.
 *
 * Because CIG's built-in `GameTelemetryService` serves unencrypted HTTP/2 (`h2c`),
 * hosts are strictly limited to private LAN, loopback, link-local, or VPN addresses/names.
 */
object LanHostValidator {

    enum class HostNetworkPreference {
        LAN_FIRST,
        VPN_FIRST,
        DEFAULT,
    }

    private const val MAX_PASSPHRASE_LENGTH = 128
    private const val MIN_PORT = 1024
    private const val MAX_PORT = 65535

    private val ZONE_ID_PATTERN = Regex("^[A-Za-z0-9._-]+$")
    private val HEX_INTEGER_LITERAL = Regex("^0[xX][0-9A-Fa-f]+$")
    private val ALL_DIGITS = Regex("^[0-9]+$")
    private val INTERIOR_SPACES = Regex(" +")
    private val SINGLE_LABEL_HOSTNAME = Regex("^[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?$")
    private val DOMAIN_LABEL = Regex("^[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?$")
    private val PRIVATE_DOMAIN_SUFFIXES = listOf(".local", ".lan", ".home.arpa", ".ts.net")

    fun unbracketHost(rawHost: String): String {
        val trimmed = rawHost.trim()
        return if (trimmed.startsWith('[') && trimmed.endsWith(']') && trimmed.length >= 2) {
            trimmed.substring(1, trimmed.length - 1)
        } else {
            trimmed
        }
    }

    fun stripZoneId(rawHost: String): String =
        unbracketHost(rawHost).substringBefore('%')

    fun extractZoneId(rawHost: String): String? {
        val unbracketed = unbracketHost(rawHost)
        val idx = unbracketed.indexOf('%')
        if (idx < 0) return null
        return unbracketed.substring(idx + 1).takeIf { it.isNotEmpty() }
    }

    fun isLoopbackHost(rawHost: String): Boolean {
        val host = stripZoneId(rawHost)
        if (host.equals("localhost", ignoreCase = true)) return true
        val ipv4 = parseIpv4(host)
        if (ipv4 != null) return ipv4[0] == 127
        val ipv6 = parseIpv6(host)
        if (ipv6 != null) return (0..6).all { ipv6[it] == 0 } && ipv6[7] == 1
        return false
    }

    fun networkPreferenceForHost(rawHost: String): HostNetworkPreference {
        val unbracketed = unbracketHost(rawHost)
        val noZone = unbracketed.substringBefore('%')
        if (noZone.contains(':')) {
            val ipv6 = parseIpv6(unbracketed) ?: return HostNetworkPreference.DEFAULT
            return if (isAllowedIpv6(ipv6)) HostNetworkPreference.LAN_FIRST else HostNetworkPreference.DEFAULT
        }
        if (noZone.all { it in '0'..'9' || it == '.' }) {
            val ipv4 = parseIpv4(noZone) ?: return HostNetworkPreference.DEFAULT
            return when {
                ipv4[0] == 100 && ipv4[1] in 64..127 -> HostNetworkPreference.VPN_FIRST
                isAllowedIpv4(ipv4) -> HostNetworkPreference.LAN_FIRST
                else -> HostNetworkPreference.DEFAULT
            }
        }
        if (HEX_INTEGER_LITERAL.matches(noZone) || ALL_DIGITS.matches(noZone)) {
            return HostNetworkPreference.DEFAULT
        }
        val lower = noZone.lowercase()
        return when {
            lower.endsWith(".ts.net") -> HostNetworkPreference.VPN_FIRST
            lower == "localhost" || SINGLE_LABEL_HOSTNAME.matches(noZone) -> HostNetworkPreference.LAN_FIRST
            lower.endsWith(".local") || lower.endsWith(".lan") || lower.endsWith(".home.arpa") ->
                HostNetworkPreference.LAN_FIRST
            else -> HostNetworkPreference.DEFAULT
        }
    }

    fun validateHost(rawHost: String): Result<String> {
        val trimmed = rawHost.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Enter your gaming PC's LAN IP or hostname."))
        }
        if (trimmed.any { it.isWhitespace() } || trimmed.contains("://") || trimmed.contains('/')) {
            return Result.failure(
                IllegalArgumentException("Enter only a LAN IP or hostname (no http://, path, or spaces).")
            )
        }

        val unbracketed = if (trimmed.startsWith('[') && trimmed.endsWith(']')) {
            trimmed.substring(1, trimmed.length - 1)
        } else {
            trimmed
        }
        if (unbracketed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Enter a valid LAN IP or hostname."))
        }

        // If the string contains ':' it must be an IPv6 literal (not host:port).
        if (unbracketed.contains(':')) {
            val ipv6 = parseIpv6(unbracketed)
                ?: return Result.failure(
                    IllegalArgumentException("Enter a valid IPv6 address without a port (put the port in the Port field).")
                )
            return if (isAllowedIpv6(ipv6)) {
                Result.success(unbracketed)
            } else {
                Result.failure(privateNetworkError())
            }
        }

        // If it looks like a dotted-quad IPv4 literal (digits and dots only), validate strictly.
        if (unbracketed.all { it in '0'..'9' || it == '.' }) {
            val ipv4 = parseIpv4(unbracketed)
                ?: return Result.failure(IllegalArgumentException("Enter a valid IPv4 address (e.g. 192.168.1.50)."))
            return if (isAllowedIpv4(ipv4)) {
                Result.success(unbracketed)
            } else {
                Result.failure(privateNetworkError())
            }
        }

        // Reject non-canonical numeric/hex IPv4 integer literals (e.g. 0x08080808, 0x7f000001, 2130706433, 017700000001)
        // before SINGLE_LABEL_HOSTNAME matching.
        if (HEX_INTEGER_LITERAL.matches(unbracketed) || ALL_DIGITS.matches(unbracketed)) {
            return Result.failure(IllegalArgumentException("Enter a valid IPv4 address (e.g. 192.168.1.50)."))
        }

        val lower = unbracketed.lowercase()
        if (lower == "localhost" || SINGLE_LABEL_HOSTNAME.matches(unbracketed)) {
            return Result.success(unbracketed)
        }

        val matchingSuffix = PRIVATE_DOMAIN_SUFFIXES.firstOrNull { lower.endsWith(it) }
        if (matchingSuffix != null) {
            val prefix = lower.removeSuffix(matchingSuffix)
            val labels = prefix.split('.')
            if (prefix.isNotEmpty() && labels.all { DOMAIN_LABEL.matches(it) }) {
                return Result.success(unbracketed)
            }
        }

        return Result.failure(privateNetworkError())
    }

    fun validatePort(port: Int): Result<Int> =
        if (port in MIN_PORT..MAX_PORT) {
            Result.success(port)
        } else {
            Result.failure(
                IllegalArgumentException("Port must be between $MIN_PORT and $MAX_PORT (default ${GameConnectionConfig.DEFAULT_SC_GRPC_PORT}).")
            )
        }

    fun validatePassphrase(raw: String): Result<String> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Enter your Star Citizen Game Telemetry Passphrase."))
        }
        if (trimmed.length > MAX_PASSPHRASE_LENGTH) {
            return Result.failure(
                IllegalArgumentException("Passphrase must be $MAX_PASSPHRASE_LENGTH characters or fewer.")
            )
        }
        if (!trimmed.all { it.code in 0x20..0x7E }) {
            return Result.failure(
                IllegalArgumentException("Passphrase must contain only printable ASCII characters.")
            )
        }
        val normalized = trimmed.replace(INTERIOR_SPACES, "-")
        return Result.success(normalized)
    }

    fun validateConfig(config: GameConnectionConfig): Result<GameConnectionConfig> {
        val host = validateHost(config.host).getOrElse { return Result.failure(it) }
        val port = validatePort(config.port).getOrElse { return Result.failure(it) }
        val pass = validatePassphrase(config.passphrase).getOrElse { return Result.failure(it) }
        return Result.success(GameConnectionConfig(host = host, port = port, passphrase = pass))
    }

    private fun privateNetworkError() = IllegalArgumentException(
        "Star Citizen External telemetry is unencrypted and restricted to private LAN or VPN hosts (RFC1918, Tailscale 100.64.0.0/10, link-local, loopback, single-label, .local, .lan, .home.arpa, or .ts.net)."
    )

    private fun parseIpv4(input: String): IntArray? {
        val parts = input.split('.')
        if (parts.size != 4) return null
        val octets = IntArray(4)
        for (i in 0 until 4) {
            val part = parts[i]
            if (part.isEmpty() || part.length > 3) return null
            if (part.length > 1 && part.startsWith('0')) return null
            val v = part.toIntOrNull() ?: return null
            if (v !in 0..255) return null
            octets[i] = v
        }
        return octets
    }

    private fun isAllowedIpv4(o: IntArray): Boolean {
        val a = o[0]
        val b = o[1]
        val c = o[2]
        val d = o[3]
        return when {
            a == 169 && b == 254 && c == 169 && d == 254 -> false // Cloud metadata endpoint
            a == 127 -> true // Loopback 127.0.0.0/8
            a == 10 -> true // RFC1918 10.0.0.0/8
            a == 172 && b in 16..31 -> true // RFC1918 172.16.0.0/12
            a == 192 && b == 168 -> true // RFC1918 192.168.0.0/16
            a == 100 && b in 64..127 -> true // CGNAT / Tailscale 100.64.0.0/10
            a == 169 && b == 254 -> true // Link-local 169.254.0.0/16
            else -> false
        }
    }

    private fun parseIpv6(input: String): IntArray? {
        // Strip optional zone ID (e.g. fe80::1%wlan0), rejecting empty or invalid zone IDs
        if (input.contains('%')) {
            val zoneId = input.substringAfter('%')
            if (!ZONE_ID_PATTERN.matches(zoneId)) return null
        }
        val noZone = input.substringBefore('%')
        if (noZone.isEmpty() || noZone.contains(".")) return null
        val halves = noZone.split("::")
        if (halves.size > 2) return null

        val leftGroups = if (halves[0].isEmpty()) emptyList() else halves[0].split(':')
        val rightGroups = if (halves.size == 2 && halves[1].isNotEmpty()) halves[1].split(':') else emptyList()

        val groups = IntArray(8)
        if (halves.size == 1) {
            if (leftGroups.size != 8) return null
            for (i in 0 until 8) {
                groups[i] = parseHextet(leftGroups[i]) ?: return null
            }
        } else {
            val missing = 8 - (leftGroups.size + rightGroups.size)
            if (missing < 1) return null
            for (i in leftGroups.indices) {
                groups[i] = parseHextet(leftGroups[i]) ?: return null
            }
            for (i in rightGroups.indices) {
                groups[leftGroups.size + missing + i] = parseHextet(rightGroups[i]) ?: return null
            }
        }
        return groups
    }

    private fun parseHextet(s: String): Int? {
        if (s.isEmpty() || s.length > 4) return null
        return s.toIntOrNull(16)?.takeIf { it in 0..0xFFFF }
    }

    private fun isAllowedIpv6(g: IntArray): Boolean {
        val isLoopback = (0..6).all { g[it] == 0 } && g[7] == 1
        val isUla = (g[0] and 0xFE00) == 0xFC00 // fc00::/7
        val isLinkLocal = (g[0] and 0xFFC0) == 0xFE80 // fe80::/10
        return isLoopback || isUla || isLinkLocal
    }
}
