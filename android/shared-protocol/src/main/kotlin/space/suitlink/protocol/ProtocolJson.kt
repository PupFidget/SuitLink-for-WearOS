package space.suitlink.protocol

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object ProtocolJson {
    val codec: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
        coerceInputValues = true
    }

    fun encodeSnapshot(snapshot: PlayerTelemetrySnapshot): ByteArray {
        val bytes = codec.encodeToString(snapshot).encodeToByteArray()
        require(bytes.size <= PlayerTelemetrySnapshot.MAX_WIRE_BYTES) {
            "Telemetry snapshot exceeds 64 KB limit (${bytes.size} bytes)"
        }
        return bytes
    }

    fun decodeSnapshot(bytes: ByteArray): PlayerTelemetrySnapshot {
        require(bytes.size <= PlayerTelemetrySnapshot.MAX_WIRE_BYTES) {
            "Incoming telemetry payload exceeds 64 KB limit (${bytes.size} bytes)"
        }
        return codec.decodeFromString(bytes.decodeToString())
    }

    fun encodeBridgeStatus(status: BridgeStatus): ByteArray {
        val bytes = codec.encodeToString(status).encodeToByteArray()
        require(bytes.size <= PlayerTelemetrySnapshot.MAX_WIRE_BYTES) {
            "Bridge status exceeds 64 KB limit (${bytes.size} bytes)"
        }
        return bytes
    }

    fun decodeBridgeStatus(bytes: ByteArray): BridgeStatus {
        require(bytes.size <= PlayerTelemetrySnapshot.MAX_WIRE_BYTES) {
            "Incoming bridge status payload exceeds 64 KB limit (${bytes.size} bytes)"
        }
        return codec.decodeFromString(bytes.decodeToString())
    }

    fun encodeConfig(config: SuitLinkConfig): ByteArray {
        val bytes = codec.encodeToString(config).encodeToByteArray()
        require(bytes.size <= PlayerTelemetrySnapshot.MAX_WIRE_BYTES) {
            "Config exceeds 64 KB limit (${bytes.size} bytes)"
        }
        return bytes
    }

    fun decodeConfig(bytes: ByteArray): SuitLinkConfig {
        require(bytes.size <= PlayerTelemetrySnapshot.MAX_WIRE_BYTES) {
            "Incoming config payload exceeds 64 KB limit (${bytes.size} bytes)"
        }
        return codec.decodeFromString(bytes.decodeToString())
    }
}
