package com.unofficial.mobiglas.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.text.NumberFormat
import java.util.Locale

@Serializable
enum class ConnectionState {
    @SerialName("DISCONNECTED") DISCONNECTED,
    @SerialName("CONNECTING") CONNECTING,
    @SerialName("UNAUTHENTICATED") UNAUTHENTICATED,
    @SerialName("STANDBY_FRONT_END") STANDBY_FRONT_END,
    @SerialName("STANDBY_LOADING") STANDBY_LOADING,
    @SerialName("ACTIVE") ACTIVE,
    @SerialName("INCAPACITATED") INCAPACITATED,
}

@Serializable
enum class LocomotionState {
    @SerialName("UNKNOWN") UNKNOWN,
    @SerialName("ON_FOOT") ON_FOOT,
    @SerialName("EVA") EVA,
    @SerialName("SEATED") SEATED,
}

@Serializable
enum class IntoxicationLevel(val code: Int, val label: String) {
    @SerialName("SOBER") SOBER(0, "SOBER"),
    @SerialName("MILD") MILD(1, "MILD"),
    @SerialName("INTOXICATED") INTOXICATED(2, "INTOX"),
    @SerialName("OVERDOSED") OVERDOSED(3, "OVERDOSE");

    companion object {
        fun fromCode(code: Int?): IntoxicationLevel? = entries.firstOrNull { it.code == code }
    }
}

@Serializable
enum class LifeEventType {
    @SerialName("NONE") NONE,
    @SerialName("SPAWN") SPAWN,
    @SerialName("DOWNED") DOWNED,
    @SerialName("DEAD") DEAD,
    @SerialName("RESPAWN") RESPAWN,
}

@Serializable
data class TrackedContractSnapshot(
    val title: String,
    val giverName: String? = null,
    val objectiveText: String? = null,
    val objectivesCompleted: Int = 0,
    val objectivesTotal: Int = 0,
    val endsAtUnixMs: Long? = null,
)

/**
 * Player-only Star Citizen 5.0 LIVE telemetry snapshot (`sc.game.telemetry.v1`).
 * Excludes flight/vehicle/weapon/turret telemetry and contains no Demo Mode fields.
 */
@Serializable
data class PlayerTelemetrySnapshot(
    val schemaVersion: Int = 1,
    val sequence: Long = 0L,
    val updatedAtUnixMs: Long = 0L,
    val gameTimeUnixMs: Long? = null,
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val menuOpen: Boolean = false,
    val gameMode: String? = null,

    // ActorVitals
    val healthPct: Float? = null,
    val bloodOxygenPct: Float? = null,
    val hungerPct: Float? = null,
    val thirstPct: Float? = null,
    val bodyTempC: Float? = null,
    val heartRateBpm: Int? = null,
    val gravityG: Float? = null,
    val pressureHpa: Int? = null,
    val intoxicationLevel: IntoxicationLevel? = null,

    // ActorEnvironment
    val externalTempC: Float? = null,
    val ambientRadiationRate: Float? = null,
    val breathableAtmosphere: Boolean? = null,

    // ActorState
    val locomotion: LocomotionState = LocomotionState.UNKNOWN,
    val crewRole: String? = null,
    val seatName: String? = null,
    val operatorMode: String? = null,
    val uecBalance: Long? = null,
    val crimeStat: Int? = null,
    val locationSystem: String? = null,
    val locationLocal: String? = null,
    val jurisdiction: String? = null,
    val armisticeZone: Boolean? = null,
    val trackedContract: TrackedContractSnapshot? = null,
    val playerName: String? = null,

    // Discrete player lifecycle event
    val lifeEvent: LifeEventType = LifeEventType.NONE,
    val lifeEventSequence: Long = 0L,

    // Redacted connection/bridge diagnostic detail (never contains secrets, player names, UEC, or file paths)
    val statusDetail: String? = null,
) {
    val isLiveInGame: Boolean
        get() = connectionState == ConnectionState.ACTIVE || connectionState == ConnectionState.INCAPACITATED

    val isCriticalHealth: Boolean
        get() = isLiveInGame && (healthPct != null && healthPct <= 25f)

    val isHazardAtmosphere: Boolean
        get() = isLiveInGame && breathableAtmosphere == false

    val isHighRadiation: Boolean
        get() = isLiveInGame && (ambientRadiationRate != null && ambientRadiationRate >= 0.7f)

    fun formattedConnectionStatus(): String = when (connectionState) {
        ConnectionState.ACTIVE, ConnectionState.INCAPACITATED -> "ACTIVE"
        ConnectionState.STANDBY_FRONT_END, ConnectionState.STANDBY_LOADING -> "STANDBY"
        ConnectionState.DISCONNECTED, ConnectionState.CONNECTING, ConnectionState.UNAUTHENTICATED -> "DISCONNECTED"
    }

    fun formattedUec(): String {
        // Proto3 zero-sentinel: 0 or null means absent/unknown, never render "0 aUEC".
        val value = uecBalance ?: return NO_DATA
        if (value <= 0L || !isLiveInGame) return NO_DATA
        return "${NumberFormat.getIntegerInstance(Locale.US).format(value)} aUEC"
    }

    fun formattedCrimeStat(): String {
        val cs = crimeStat ?: return NO_DATA
        if (!isLiveInGame) return NO_DATA
        return if (cs == 0) "CLEAN" else "CS $cs"
    }

    fun formattedPercent(value: Float?): String {
        if (!isLiveInGame || value == null) return NO_DATA
        return "${value.toInt().coerceIn(0, 100)}%"
    }

    fun formattedTemp(tempC: Float?, useFahrenheit: Boolean): String {
        if (!isLiveInGame || tempC == null) return NO_DATA
        return if (useFahrenheit) {
            val tempF = (tempC * 9f / 5f) + 32f
            String.format(Locale.US, "%.0f°F", tempF)
        } else {
            String.format(Locale.US, "%.1f°C", tempC)
        }
    }

    fun formattedHeartRate(): String {
        if (!isLiveInGame || heartRateBpm == null) return NO_DATA
        return "$heartRateBpm bpm"
    }

    fun formattedRadiation(): String {
        if (!isLiveInGame || ambientRadiationRate == null) return NO_DATA
        return String.format(Locale.US, "%.2f R/s", ambientRadiationRate)
    }

    fun formattedPressure(): String {
        if (!isLiveInGame || pressureHpa == null) return NO_DATA
        return "$pressureHpa hPa"
    }

    fun formattedGravity(): String {
        if (!isLiveInGame || gravityG == null) return NO_DATA
        return String.format(Locale.US, "%.2f G", gravityG)
    }

    fun formattedAtmosphere(): String {
        if (!isLiveInGame || breathableAtmosphere == null) return NO_DATA
        return if (breathableAtmosphere) "SAFE" else "HAZARD"
    }

    fun formattedLocationLine(): String {
        if (!isLiveInGame) return NO_DATA
        return when {
            !locationSystem.isNullOrBlank() && !locationLocal.isNullOrBlank() && locationSystem != locationLocal ->
                "$locationSystem • $locationLocal"
            !locationLocal.isNullOrBlank() -> locationLocal
            !locationSystem.isNullOrBlank() -> locationSystem
            else -> NO_DATA
        }
    }

    companion object {
        const val NO_DATA = "---"
        const val MAX_WIRE_BYTES = 65_536
    }
}

@Serializable
data class GameConnectionConfig(
    val host: String,
    val port: Int = DEFAULT_SC_GRPC_PORT,
    val passphrase: String,
) {
    override fun toString(): String = "GameConnectionConfig(host=$host, port=$port, passphrase=[REDACTED])"

    companion object {
        const val DEFAULT_SC_GRPC_PORT = 2942
    }
}

@Serializable
data class BridgeStatus(
    val schemaVersion: Int = 1,
    val bridgeRunning: Boolean = false,
    val pcConfigured: Boolean = false,
    val pcConnectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val statusDetail: String? = null,
    val updatedAtUnixMs: Long = 0L,
)

object DataLayerPaths {
    const val CAPABILITY_WEAR_HUD = "mobiglas_wear_hud"
    const val CAPABILITY_PHONE_BRIDGE = "mobiglas_phone_bridge"
    const val CAPABILITY_PHONE_BRIDGE_ACTIVE = "mobiglas_phone_bridge_active"
    const val PATH_TELEMETRY_LIVE = "/mobiglas/telemetry/live"
    const val PATH_TELEMETRY_SNAPSHOT = "/mobiglas/telemetry/snapshot"
    const val PATH_BRIDGE_STATUS = "/mobiglas/bridge/status"
    const val PATH_BRIDGE_PING = "/mobiglas/bridge/ping"
    const val PATH_CONFIG_SYNC = "/mobiglas/config/v1"
    const val KEY_PAYLOAD_JSON = "payload_json"
    const val KEY_UPDATED_AT = "updated_at_ms"
}
