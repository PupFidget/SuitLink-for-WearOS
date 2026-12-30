package space.suitlink.phone.bridge

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Zero-dependency Proto3 wire decoder targeting strictly player-relevant fields of
 * `sc.game.telemetry.v1.TelemetryStreamResponse` (`cig-oss/starcitizen-sdk` tag `sc-5.0.4`).
 *
 * Vehicle, weapon, turret, force-feedback, debug, and unknown fields are skipped cleanly.
 */
object ScTelemetryProtoDecoder {

    const val MAX_FRAME_BYTES = 262_144

    data class ScGauge(val current: Float = 0f, val max: Float = 0f)

    data class ScLocationName(val id: String = "", val displayName: String = "")

    data class ScActorLocation(
        val hierarchy: List<ScLocationName> = emptyList(),
        val jurisdiction: ScLocationName? = null,
        val armisticeZone: Boolean = false,
    )

    data class ScContractDetails(
        val contractId: String = "",
        val title: String = "",
        val giverName: String = "",
        val objectiveText: String? = null,
        val objectivesCompleted: Int = 0,
        val objectivesTotal: Int = 0,
        val endsAtUnixMs: Long? = null,
    )

    data class ScActorContract(
        val revision: Long = 0L,
        val details: ScContractDetails? = null,
    )

    data class ScActorVitals(
        val health: ScGauge? = null,
        val oxygen: ScGauge? = null,
        val hunger: ScGauge? = null,
        val thirst: ScGauge? = null,
        val bodyTemperature: ScGauge? = null,
        val heartRate: Float = 0f,
        val gravity: Float = 0f,
        val pressure: Float = 0f,
        val intoxicationLevel: Int = 0,
    )

    data class ScActorEnvironment(
        val externalTemperature: Float = 0f,
        val ambientRadiationRate: Float = 0f,
        val breathableAtmosphere: Boolean = false,
    )

    data class ScActorState(
        val locomotion: Int = 0,
        val crewRole: Int = 0,
        val seatName: String = "",
        val uecBalance: Long = 0L,
        val operatorMode: Int? = null,
        val location: ScActorLocation? = null,
        val trackedContract: ScActorContract? = null,
        val crimeStat: Long = 0L,
        val playerName: String = "",
    )

    data class ScActorFrame(
        val vitals: ScActorVitals? = null,
        val state: ScActorState? = null,
        val environment: ScActorEnvironment? = null,
    )

    data class ScGameFrame(
        val state: Int = 0,
        val menuOpen: Boolean = false,
        val gameMode: String = "",
    )

    data class ScFrameHeader(
        val sequence: Long = 0L,
        val gameTimeUnixMs: Long = 0L,
    )

    data class ScTelemetryFrame(
        val header: ScFrameHeader? = null,
        val eventTypes: List<Int> = emptyList(),
        val actor: ScActorFrame? = null,
        val game: ScGameFrame? = null,
    )

    fun decode(bytes: ByteArray): ScTelemetryFrame {
        require(bytes.size <= MAX_FRAME_BYTES) {
            "Telemetry frame exceeds $MAX_FRAME_BYTES bytes (${bytes.size})"
        }
        val r = WireReader(bytes, 0, bytes.size)
        var header: ScFrameHeader? = null
        val eventTypes = mutableListOf<Int>()
        var actor: ScActorFrame? = null
        var game: ScGameFrame? = null

        while (r.hasRemaining()) {
            val tag = r.readVarint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x7L).toInt()
            when (field) {
                1 -> if (wire == WIRE_BYTES) header = readHeader(r.readSubReader()) else r.skipField(wire)
                5 -> if (wire == WIRE_BYTES) readEventsFrame(r.readSubReader(), eventTypes) else r.skipField(wire)
                6 -> if (wire == WIRE_BYTES) actor = readActorFrame(r.readSubReader()) else r.skipField(wire)
                9 -> if (wire == WIRE_BYTES) game = readGameFrame(r.readSubReader()) else r.skipField(wire)
                else -> r.skipField(wire) // Skip vehicle(3), weapons(4), force_feedback(7), turret(8), unknown
            }
        }
        return ScTelemetryFrame(
            header = header,
            eventTypes = eventTypes,
            actor = actor,
            game = game,
        )
    }

    private fun readHeader(r: WireReader): ScFrameHeader {
        var sequence = 0L
        var gameTime = 0L
        while (r.hasRemaining()) {
            val tag = r.readVarint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x7L).toInt()
            when (field) {
                1 -> if (wire == WIRE_VARINT) sequence = r.readVarint() else r.skipField(wire)
                2 -> if (wire == WIRE_VARINT) gameTime = r.readVarint() else r.skipField(wire)
                else -> r.skipField(wire)
            }
        }
        return ScFrameHeader(sequence = sequence, gameTimeUnixMs = gameTime)
    }

    private fun readEventsFrame(r: WireReader, out: MutableList<Int>) {
        while (r.hasRemaining()) {
            val tag = r.readVarint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x7L).toInt()
            if (field == 1 && wire == WIRE_BYTES) {
                val ev = r.readSubReader()
                while (ev.hasRemaining()) {
                    val evTag = ev.readVarint()
                    val evField = (evTag ushr 3).toInt()
                    val evWire = (evTag and 0x7L).toInt()
                    if (evField == 1 && evWire == WIRE_VARINT) {
                        out.add(ev.readVarint().toInt())
                    } else {
                        ev.skipField(evWire)
                    }
                }
            } else {
                r.skipField(wire)
            }
        }
    }

    private fun readGameFrame(r: WireReader): ScGameFrame {
        var state = 0
        var menuOpen = false
        var gameMode = ""
        while (r.hasRemaining()) {
            val tag = r.readVarint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x7L).toInt()
            when (field) {
                1 -> if (wire == WIRE_VARINT) state = r.readVarint().toInt() else r.skipField(wire)
                2 -> if (wire == WIRE_VARINT) menuOpen = r.readVarint() != 0L else r.skipField(wire)
                3 -> if (wire == WIRE_BYTES) gameMode = r.readString() else r.skipField(wire)
                else -> r.skipField(wire) // Skip debug(5)
            }
        }
        return ScGameFrame(state = state, menuOpen = menuOpen, gameMode = gameMode)
    }

    private fun readActorFrame(r: WireReader): ScActorFrame {
        var vitals: ScActorVitals? = null
        var state: ScActorState? = null
        var env: ScActorEnvironment? = null
        while (r.hasRemaining()) {
            val tag = r.readVarint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x7L).toInt()
            when (field) {
                1 -> if (wire == WIRE_BYTES) vitals = readVitals(r.readSubReader()) else r.skipField(wire)
                2 -> if (wire == WIRE_BYTES) state = readActorState(r.readSubReader()) else r.skipField(wire)
                3 -> if (wire == WIRE_BYTES) env = readEnvironment(r.readSubReader()) else r.skipField(wire)
                else -> r.skipField(wire)
            }
        }
        return ScActorFrame(vitals = vitals, state = state, environment = env)
    }

    private fun readVitals(r: WireReader): ScActorVitals {
        var health: ScGauge? = null
        var oxygen: ScGauge? = null
        var hunger: ScGauge? = null
        var thirst: ScGauge? = null
        var bodyTemp: ScGauge? = null
        var heartRate = 0f
        var gravity = 0f
        var pressure = 0f
        var intox = 0
        while (r.hasRemaining()) {
            val tag = r.readVarint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x7L).toInt()
            when (field) {
                1 -> if (wire == WIRE_BYTES) health = readGauge(r.readSubReader()) else r.skipField(wire)
                2 -> if (wire == WIRE_BYTES) oxygen = readGauge(r.readSubReader()) else r.skipField(wire)
                3 -> if (wire == WIRE_BYTES) hunger = readGauge(r.readSubReader()) else r.skipField(wire)
                4 -> if (wire == WIRE_BYTES) thirst = readGauge(r.readSubReader()) else r.skipField(wire)
                5 -> if (wire == WIRE_BYTES) bodyTemp = readGauge(r.readSubReader()) else r.skipField(wire)
                7 -> if (wire == WIRE_FIXED32) heartRate = r.readFloat() else r.skipField(wire)
                8 -> if (wire == WIRE_FIXED32) gravity = r.readFloat() else r.skipField(wire)
                9 -> if (wire == WIRE_FIXED32) pressure = r.readFloat() else r.skipField(wire)
                10 -> if (wire == WIRE_VARINT) intox = r.readVarint().toInt() else r.skipField(wire)
                else -> r.skipField(wire)
            }
        }
        return ScActorVitals(
            health = health,
            oxygen = oxygen,
            hunger = hunger,
            thirst = thirst,
            bodyTemperature = bodyTemp,
            heartRate = heartRate,
            gravity = gravity,
            pressure = pressure,
            intoxicationLevel = intox,
        )
    }

    private fun readGauge(r: WireReader): ScGauge {
        var current = 0f
        var max = 0f
        while (r.hasRemaining()) {
            val tag = r.readVarint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x7L).toInt()
            when (field) {
                1 -> if (wire == WIRE_FIXED32) current = r.readFloat() else r.skipField(wire)
                2 -> if (wire == WIRE_FIXED32) max = r.readFloat() else r.skipField(wire)
                else -> r.skipField(wire)
            }
        }
        return ScGauge(current = current, max = max)
    }

    private fun readEnvironment(r: WireReader): ScActorEnvironment {
        var extTemp = 0f
        var rad = 0f
        var breathable = false
        while (r.hasRemaining()) {
            val tag = r.readVarint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x7L).toInt()
            when (field) {
                1 -> if (wire == WIRE_FIXED32) extTemp = r.readFloat() else r.skipField(wire)
                2 -> if (wire == WIRE_FIXED32) rad = r.readFloat() else r.skipField(wire)
                3 -> if (wire == WIRE_VARINT) breathable = r.readVarint() != 0L else r.skipField(wire)
                else -> r.skipField(wire)
            }
        }
        return ScActorEnvironment(
            externalTemperature = extTemp,
            ambientRadiationRate = rad,
            breathableAtmosphere = breathable,
        )
    }

    private fun readActorState(r: WireReader): ScActorState {
        var locomotion = 0
        var crewRole = 0
        var seatName = ""
        var uec = 0L
        var operatorMode: Int? = null
        var location: ScActorLocation? = null
        var trackedContract: ScActorContract? = null
        var crimeStat = 0L
        var playerName = ""
        while (r.hasRemaining()) {
            val tag = r.readVarint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x7L).toInt()
            when (field) {
                1 -> if (wire == WIRE_VARINT) locomotion = r.readVarint().toInt() else r.skipField(wire)
                2 -> if (wire == WIRE_VARINT) crewRole = r.readVarint().toInt() else r.skipField(wire)
                3 -> if (wire == WIRE_BYTES) seatName = r.readString() else r.skipField(wire)
                4 -> if (wire == WIRE_VARINT) uec = r.readVarint() else r.skipField(wire)
                5 -> if (wire == WIRE_VARINT) operatorMode = r.readVarint().toInt() else r.skipField(wire)
                6 -> if (wire == WIRE_BYTES) location = readLocation(r.readSubReader()) else r.skipField(wire)
                7 -> if (wire == WIRE_BYTES) trackedContract = readContract(r.readSubReader()) else r.skipField(wire)
                8 -> if (wire == WIRE_VARINT) crimeStat = r.readVarint() else r.skipField(wire)
                9 -> if (wire == WIRE_BYTES) playerName = r.readString() else r.skipField(wire)
                else -> r.skipField(wire)
            }
        }
        return ScActorState(
            locomotion = locomotion,
            crewRole = crewRole,
            seatName = seatName,
            uecBalance = uec,
            operatorMode = operatorMode,
            location = location,
            trackedContract = trackedContract,
            crimeStat = crimeStat,
            playerName = playerName,
        )
    }

    private fun readLocation(r: WireReader): ScActorLocation {
        val hierarchy = mutableListOf<ScLocationName>()
        var jurisdiction: ScLocationName? = null
        var armistice = false
        while (r.hasRemaining()) {
            val tag = r.readVarint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x7L).toInt()
            when (field) {
                1 -> if (wire == WIRE_BYTES) hierarchy.add(readLocationName(r.readSubReader())) else r.skipField(wire)
                2 -> if (wire == WIRE_BYTES) jurisdiction = readLocationName(r.readSubReader()) else r.skipField(wire)
                3 -> if (wire == WIRE_VARINT) armistice = r.readVarint() != 0L else r.skipField(wire)
                else -> r.skipField(wire)
            }
        }
        return ScActorLocation(hierarchy = hierarchy, jurisdiction = jurisdiction, armisticeZone = armistice)
    }

    private fun readLocationName(r: WireReader): ScLocationName {
        var id = ""
        var displayName = ""
        while (r.hasRemaining()) {
            val tag = r.readVarint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x7L).toInt()
            when (field) {
                1 -> if (wire == WIRE_BYTES) id = r.readString() else r.skipField(wire)
                2 -> if (wire == WIRE_BYTES) displayName = r.readString() else r.skipField(wire)
                else -> r.skipField(wire)
            }
        }
        return ScLocationName(id = id, displayName = displayName)
    }

    private fun readContract(r: WireReader): ScActorContract {
        var revision = 0L
        var details: ScContractDetails? = null
        while (r.hasRemaining()) {
            val tag = r.readVarint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x7L).toInt()
            when (field) {
                1 -> if (wire == WIRE_VARINT) revision = r.readVarint() else r.skipField(wire)
                2 -> if (wire == WIRE_BYTES) details = readContractDetails(r.readSubReader()) else r.skipField(wire)
                else -> r.skipField(wire)
            }
        }
        return ScActorContract(revision = revision, details = details)
    }

    private fun readContractDetails(r: WireReader): ScContractDetails {
        var contractId = ""
        var title = ""
        var giverName = ""
        var objectiveText: String? = null
        var completed = 0
        var total = 0
        var endsAt: Long? = null
        while (r.hasRemaining()) {
            val tag = r.readVarint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x7L).toInt()
            when (field) {
                1 -> if (wire == WIRE_BYTES) contractId = r.readString() else r.skipField(wire)
                2 -> if (wire == WIRE_BYTES) title = r.readString() else r.skipField(wire)
                3 -> if (wire == WIRE_BYTES) giverName = r.readString() else r.skipField(wire)
                4 -> if (wire == WIRE_BYTES) objectiveText = readObjectiveText(r.readSubReader()) else r.skipField(wire)
                5 -> if (wire == WIRE_VARINT) completed = r.readVarint().coerceIn(0L, Int.MAX_VALUE.toLong()).toInt() else r.skipField(wire)
                6 -> if (wire == WIRE_VARINT) total = r.readVarint().coerceIn(0L, Int.MAX_VALUE.toLong()).toInt() else r.skipField(wire)
                7 -> if (wire == WIRE_VARINT) endsAt = r.readVarint() else r.skipField(wire)
                else -> r.skipField(wire)
            }
        }
        return ScContractDetails(
            contractId = contractId,
            title = title,
            giverName = giverName,
            objectiveText = objectiveText,
            objectivesCompleted = completed,
            objectivesTotal = total,
            endsAtUnixMs = endsAt,
        )
    }

    private fun readObjectiveText(r: WireReader): String? {
        var text = ""
        while (r.hasRemaining()) {
            val tag = r.readVarint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x7L).toInt()
            if (field == 1 && wire == WIRE_BYTES) text = r.readString() else r.skipField(wire)
        }
        return text.ifEmpty { null }
    }

    private const val WIRE_VARINT = 0
    private const val WIRE_FIXED64 = 1
    private const val WIRE_BYTES = 2
    private const val WIRE_FIXED32 = 5

    private class WireReader(
        private val data: ByteArray,
        private var pos: Int,
        private val limit: Int,
    ) {
        fun hasRemaining(): Boolean = pos < limit

        fun readVarint(): Long {
            var shift = 0
            var result = 0L
            while (shift < 64) {
                if (pos >= limit) throw IllegalArgumentException("Truncated protobuf varint")
                val b = data[pos++].toInt() and 0xFF
                result = result or ((b and 0x7F).toLong() shl shift)
                if ((b and 0x80) == 0) return result
                shift += 7
            }
            throw IllegalArgumentException("Malformed protobuf varint (>10 bytes)")
        }

        fun readFloat(): Float {
            if (limit - pos < 4) throw IllegalArgumentException("Truncated protobuf fixed32")
            val v = ByteBuffer.wrap(data, pos, 4).order(ByteOrder.LITTLE_ENDIAN).float
            pos += 4
            return v
        }

        fun readSubReader(): WireReader {
            val len = readVarint()
            if (len < 0 || len > (limit - pos).toLong()) {
                throw IllegalArgumentException("Truncated protobuf length-delimited field")
            }
            val start = pos
            val end = start + len.toInt()
            pos = end
            return WireReader(data, start, end)
        }

        fun readString(): String {
            val len = readVarint()
            if (len < 0 || len > (limit - pos).toLong()) {
                throw IllegalArgumentException("Truncated protobuf string")
            }
            val str = data.decodeToString(pos, pos + len.toInt())
            pos += len.toInt()
            return str
        }

        fun skipField(wireType: Int) {
            when (wireType) {
                WIRE_VARINT -> readVarint()
                WIRE_FIXED64 -> {
                    if (limit - pos < 8) throw IllegalArgumentException("Truncated protobuf fixed64")
                    pos += 8
                }
                WIRE_BYTES -> {
                    val len = readVarint()
                    if (len < 0 || len > (limit - pos).toLong()) {
                        throw IllegalArgumentException("Truncated protobuf bytes")
                    }
                    pos += len.toInt()
                }
                WIRE_FIXED32 -> {
                    if (limit - pos < 4) throw IllegalArgumentException("Truncated protobuf fixed32")
                    pos += 4
                }
                else -> throw IllegalArgumentException("Unsupported protobuf wire type: $wireType")
            }
        }
    }
}
