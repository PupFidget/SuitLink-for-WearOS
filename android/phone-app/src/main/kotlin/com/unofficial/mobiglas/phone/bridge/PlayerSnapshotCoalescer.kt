package com.unofficial.mobiglas.phone.bridge

import com.unofficial.mobiglas.phone.bridge.ScTelemetryProtoDecoder.ScContractDetails
import com.unofficial.mobiglas.phone.bridge.ScTelemetryProtoDecoder.ScGauge
import com.unofficial.mobiglas.phone.bridge.ScTelemetryProtoDecoder.ScTelemetryFrame
import com.unofficial.mobiglas.protocol.ConnectionState
import com.unofficial.mobiglas.protocol.IntoxicationLevel
import com.unofficial.mobiglas.protocol.LifeEventType
import com.unofficial.mobiglas.protocol.LocomotionState
import com.unofficial.mobiglas.protocol.PlayerTelemetrySnapshot
import com.unofficial.mobiglas.protocol.TrackedContractSnapshot
import kotlin.math.roundToInt

/**
 * Coalesces incoming ~20 Hz Star Citizen gRPC frames down to <= 2 Hz (default 500 ms)
 * with quantized change detection, contract revision caching, and immediate critical edge flushes.
 */
class PlayerSnapshotCoalescer(
    private val minIntervalMs: Long = DEFAULT_MIN_INTERVAL_MS,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private var lastEmitMs: Long? = null
    private var lastSnapshot: PlayerTelemetrySnapshot? = null
    private var incapacitated: Boolean = false
    private var lastLifeEvent: LifeEventType = LifeEventType.NONE
    private var lifeEventSeq: Long = 0L

    private var cachedContractRevision: Long? = null
    private var cachedContractDetails: ScContractDetails? = null

    fun reset() {
        lastEmitMs = null
        lastSnapshot = null
        incapacitated = false
        cachedContractRevision = null
        cachedContractDetails = null
    }

    fun onOffline(state: ConnectionState, statusDetail: String? = null): PlayerTelemetrySnapshot {
        if (state == ConnectionState.DISCONNECTED || state == ConnectionState.UNAUTHENTICATED) {
            incapacitated = false
            cachedContractRevision = null
            cachedContractDetails = null
        }
        val snap = PlayerTelemetrySnapshot(
            connectionState = state,
            updatedAtUnixMs = nowMs(),
            lifeEvent = lastLifeEvent,
            lifeEventSequence = lifeEventSeq,
            statusDetail = statusDetail,
        )
        lastSnapshot = snap
        lastEmitMs = snap.updatedAtUnixMs
        return snap
    }

    fun onFrame(frame: ScTelemetryFrame): PlayerTelemetrySnapshot? {
        val now = nowMs()
        val next = mapFrame(frame, now)
        val critical = isCriticalTransition(next)
        val prevEmit = lastEmitMs
        val intervalElapsed = prevEmit == null || (now - prevEmit) >= minIntervalMs
        val prevSnap = lastSnapshot
        val changed = prevSnap == null || !materiallyEqual(prevSnap, next)

        return if (critical || (changed && intervalElapsed)) {
            lastEmitMs = now
            lastSnapshot = next
            next
        } else {
            null
        }
    }

    private fun mapFrame(frame: ScTelemetryFrame, now: Long): PlayerTelemetrySnapshot {
        // Discrete player lifecycle events
        for (evType in frame.eventTypes) {
            when (evType) {
                EVENT_ACTOR_DOWNED -> {
                    incapacitated = true
                    lastLifeEvent = LifeEventType.DOWNED
                    lifeEventSeq += 1L
                }
                EVENT_ACTOR_DEAD -> {
                    incapacitated = true
                    lastLifeEvent = LifeEventType.DEAD
                    lifeEventSeq += 1L
                }
                EVENT_ACTOR_RESPAWN -> {
                    incapacitated = false
                    lastLifeEvent = LifeEventType.RESPAWN
                    lifeEventSeq += 1L
                }
                EVENT_ACTOR_SPAWN -> {
                    incapacitated = false
                    lastLifeEvent = LifeEventType.SPAWN
                    lifeEventSeq += 1L
                }
            }
        }

        val game = frame.game
        val connectionState = when (game?.state) {
            GAME_STATE_FRONT_END -> {
                incapacitated = false
                ConnectionState.STANDBY_FRONT_END
            }
            GAME_STATE_LOADING -> ConnectionState.STANDBY_LOADING
            GAME_STATE_IN_GAME -> if (incapacitated) ConnectionState.INCAPACITATED else ConnectionState.ACTIVE
            else -> ConnectionState.STANDBY_FRONT_END
        }

        val actor = frame.actor
        val vitals = actor?.vitals
        val env = actor?.environment
        val state = actor?.state

        val locomotion = when (state?.locomotion) {
            LOCO_ON_FOOT -> LocomotionState.ON_FOOT
            LOCO_EVA -> LocomotionState.EVA
            LOCO_SEATED -> LocomotionState.SEATED
            else -> LocomotionState.UNKNOWN
        }

        var crewRole: String? = null
        var seatName: String? = null
        var operatorMode: String? = null
        if (locomotion == LocomotionState.SEATED && state != null) {
            crewRole = when (state.crewRole) {
                1 -> "PILOT"
                2 -> "GUNNER"
                3 -> "CREW"
                else -> null
            }
            seatName = state.seatName.ifEmpty { null }
            operatorMode = when (state.operatorMode) {
                1 -> "INACTIVE"
                2 -> "FLIGHT"
                3 -> "COMBAT"
                4 -> "TURRET"
                5 -> "MISSILE"
                6 -> "SCANNING"
                7 -> "MINING"
                8 -> "QUANTUM_NAVIGATION"
                9 -> "REFUEL"
                11 -> "SALVAGE"
                else -> null
            }
        }

        // Contract revision cache: keep last details when revision matches and details is omitted;
        // clear cache when tracked_contract is absent.
        val contract = state?.trackedContract
        val resolvedContract: TrackedContractSnapshot? = if (contract == null) {
            cachedContractRevision = null
            cachedContractDetails = null
            null
        } else {
            if (contract.details != null) {
                cachedContractRevision = contract.revision
                cachedContractDetails = contract.details
            } else if (cachedContractRevision != contract.revision) {
                cachedContractRevision = contract.revision
                cachedContractDetails = null
            }
            cachedContractDetails?.takeIf { it.title.isNotEmpty() }?.let { d ->
                TrackedContractSnapshot(
                    title = d.title,
                    giverName = d.giverName.ifEmpty { null },
                    objectiveText = d.objectiveText?.ifEmpty { null },
                    objectivesCompleted = d.objectivesCompleted,
                    objectivesTotal = d.objectivesTotal,
                    endsAtUnixMs = d.endsAtUnixMs,
                )
            }
        }

        val location = state?.location
        val uec = state?.uecBalance?.takeIf { it > 0L }

        return PlayerTelemetrySnapshot(
            schemaVersion = 1,
            sequence = frame.header?.sequence ?: 0L,
            updatedAtUnixMs = now,
            gameTimeUnixMs = frame.header?.gameTimeUnixMs,
            connectionState = connectionState,
            menuOpen = game?.menuOpen ?: false,
            gameMode = game?.gameMode?.ifEmpty { null },
            healthPct = vitals?.health?.let(::gaugePctQuantized),
            bloodOxygenPct = vitals?.oxygen?.let(::oxygenPctQuantized),
            hungerPct = vitals?.hunger?.let(::gaugePctQuantized),
            thirstPct = vitals?.thirst?.let(::gaugePctQuantized),
            bodyTempC = vitals?.bodyTemperature?.let { roundStep(it.current, 0.5f) },
            heartRateBpm = vitals?.heartRate?.takeIf { it.isFinite() }?.roundToInt(),
            gravityG = vitals?.gravity?.let { roundStep(it, 0.05f) },
            pressureHpa = vitals?.pressure?.takeIf { it.isFinite() }?.let { (it * ATM_TO_HPA).roundToInt() },
            intoxicationLevel = vitals?.let {
                when (it.intoxicationLevel) {
                    0 -> IntoxicationLevel.SOBER
                    1 -> IntoxicationLevel.MILD
                    2 -> IntoxicationLevel.INTOXICATED
                    else -> IntoxicationLevel.OVERDOSED
                }
            },
            externalTempC = env?.externalTemperature?.let { roundStep(it, 0.5f) },
            ambientRadiationRate = env?.ambientRadiationRate?.let { roundStep(it, 0.05f) },
            breathableAtmosphere = env?.breathableAtmosphere,
            locomotion = locomotion,
            crewRole = crewRole,
            seatName = seatName,
            operatorMode = operatorMode,
            uecBalance = uec,
            crimeStat = state?.crimeStat?.toInt(),
            locationSystem = location?.hierarchy?.firstOrNull()?.displayName?.ifEmpty { null },
            locationLocal = location?.hierarchy?.lastOrNull()?.displayName?.ifEmpty { null },
            jurisdiction = location?.jurisdiction?.displayName?.ifEmpty { null },
            armisticeZone = location?.armisticeZone,
            trackedContract = resolvedContract,
            playerName = state?.playerName?.trim()?.ifEmpty { null },
            lifeEvent = lastLifeEvent,
            lifeEventSequence = lifeEventSeq,
        )
    }

    private fun isCriticalTransition(next: PlayerTelemetrySnapshot): Boolean {
        val prev = lastSnapshot ?: return true
        if (prev.connectionState != next.connectionState ||
            prev.lifeEventSequence != next.lifeEventSequence ||
            prev.breathableAtmosphere != next.breathableAtmosphere ||
            prev.crimeStat != next.crimeStat ||
            prev.trackedContract != next.trackedContract ||
            prev.playerName != next.playerName
        ) {
            return true
        }
        return healthTier(prev.healthPct) != healthTier(next.healthPct) ||
            radiationTier(prev.ambientRadiationRate) != radiationTier(next.ambientRadiationRate)
    }

    private fun gaugePctQuantized(g: ScGauge): Float? {
        if (g.max <= 0f || !g.current.isFinite() || !g.max.isFinite()) return null
        return ((g.current / g.max) * 100f).coerceIn(0f, 100f).roundToInt().toFloat()
    }

    private fun oxygenPctQuantized(g: ScGauge): Float? {
        if (!g.current.isFinite()) return null
        val ratio = if (g.max > 0f && g.max.isFinite()) g.current / g.max else g.current
        return (ratio * 100f).coerceIn(0f, 100f).roundToInt().toFloat()
    }

    private fun roundStep(value: Float, step: Float): Float {
        if (!value.isFinite()) return 0f
        return (value / step).roundToInt() * step
    }

    private fun healthTier(pct: Float?): Int = when {
        pct == null -> 0
        pct <= 10f -> 3
        pct <= 25f -> 2
        pct <= 50f -> 1
        else -> 0
    }

    private fun radiationTier(rate: Float?): Int = when {
        rate == null -> 0
        rate >= 1.5f -> 3
        rate >= 0.7f -> 2
        rate >= 0.3f -> 1
        else -> 0
    }

    private fun materiallyEqual(a: PlayerTelemetrySnapshot, b: PlayerTelemetrySnapshot): Boolean =
        a.connectionState == b.connectionState &&
            a.menuOpen == b.menuOpen &&
            a.healthPct == b.healthPct &&
            a.bloodOxygenPct == b.bloodOxygenPct &&
            a.hungerPct == b.hungerPct &&
            a.thirstPct == b.thirstPct &&
            a.bodyTempC == b.bodyTempC &&
            a.heartRateBpm == b.heartRateBpm &&
            a.gravityG == b.gravityG &&
            a.pressureHpa == b.pressureHpa &&
            a.intoxicationLevel == b.intoxicationLevel &&
            a.externalTempC == b.externalTempC &&
            a.ambientRadiationRate == b.ambientRadiationRate &&
            a.breathableAtmosphere == b.breathableAtmosphere &&
            a.locomotion == b.locomotion &&
            a.uecBalance == b.uecBalance &&
            a.crimeStat == b.crimeStat &&
            a.locationSystem == b.locationSystem &&
            a.locationLocal == b.locationLocal &&
            a.jurisdiction == b.jurisdiction &&
            a.armisticeZone == b.armisticeZone &&
            a.trackedContract == b.trackedContract &&
            a.playerName == b.playerName &&
            a.lifeEventSequence == b.lifeEventSequence

    companion object {
        const val DEFAULT_MIN_INTERVAL_MS = 500L
        private const val ATM_TO_HPA = 1013.25f

        private const val GAME_STATE_FRONT_END = 1
        private const val GAME_STATE_LOADING = 2
        private const val GAME_STATE_IN_GAME = 3

        private const val EVENT_ACTOR_SPAWN = 1
        private const val EVENT_ACTOR_DEAD = 2
        private const val EVENT_ACTOR_RESPAWN = 5
        private const val EVENT_ACTOR_DOWNED = 6

        private const val LOCO_ON_FOOT = 1
        private const val LOCO_EVA = 2
        private const val LOCO_SEATED = 3
    }
}
