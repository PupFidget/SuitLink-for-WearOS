package com.unofficial.mobiglas.phone

import com.unofficial.mobiglas.phone.bridge.PlayerSnapshotCoalescer
import com.unofficial.mobiglas.phone.bridge.ScTelemetryProtoDecoder.ScActorContract
import com.unofficial.mobiglas.phone.bridge.ScTelemetryProtoDecoder.ScActorEnvironment
import com.unofficial.mobiglas.phone.bridge.ScTelemetryProtoDecoder.ScActorFrame
import com.unofficial.mobiglas.phone.bridge.ScTelemetryProtoDecoder.ScActorState
import com.unofficial.mobiglas.phone.bridge.ScTelemetryProtoDecoder.ScActorVitals
import com.unofficial.mobiglas.phone.bridge.ScTelemetryProtoDecoder.ScContractDetails
import com.unofficial.mobiglas.phone.bridge.ScTelemetryProtoDecoder.ScFrameHeader
import com.unofficial.mobiglas.phone.bridge.ScTelemetryProtoDecoder.ScGameFrame
import com.unofficial.mobiglas.phone.bridge.ScTelemetryProtoDecoder.ScGauge
import com.unofficial.mobiglas.phone.bridge.ScTelemetryProtoDecoder.ScTelemetryFrame
import com.unofficial.mobiglas.protocol.ConnectionState
import com.unofficial.mobiglas.protocol.IntoxicationLevel
import com.unofficial.mobiglas.protocol.LifeEventType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerSnapshotCoalescerTest {

    @Test
    fun throttlesNormalUpdatesAndQuantizesValues() {
        var now = 1_000L
        val coalescer = PlayerSnapshotCoalescer(minIntervalMs = 500L, nowMs = { now })

        val first = coalescer.onFrame(baseFrame(seq = 1L, health = 97.4f, heartRate = 60.2f))
        assertNotNull(first)
        assertEquals(97f, first!!.healthPct)
        assertEquals(60, first.heartRateBpm)
        assertEquals(1013, first.pressureHpa)
        assertEquals(IntoxicationLevel.SOBER, first.intoxicationLevel)
        assertNull(first.uecBalance) // Zero-sentinel mapped to null

        // Within 500 ms window, non-critical change is suppressed
        now = 1_200L
        assertNull(coalescer.onFrame(baseFrame(seq = 2L, health = 96.1f, heartRate = 63f)))

        // After 500 ms window, change emits
        now = 1_550L
        val third = coalescer.onFrame(baseFrame(seq = 3L, health = 96.1f, heartRate = 63f))
        assertNotNull(third)
        assertEquals(96f, third!!.healthPct)
        assertEquals(63, third.heartRateBpm)
    }

    @Test
    fun emitsImmediatelyOnCriticalTransitions() {
        var now = 1_000L
        val coalescer = PlayerSnapshotCoalescer(minIntervalMs = 500L, nowMs = { now })

        assertNotNull(coalescer.onFrame(baseFrame(seq = 1L, health = 80f, breathable = true)))

        // 50 ms later: breathable atmosphere flip must emit immediately
        now = 1_050L
        val atmoFlip = coalescer.onFrame(baseFrame(seq = 2L, health = 80f, breathable = false))
        assertNotNull(atmoFlip)
        assertEquals(false, atmoFlip!!.breathableAtmosphere)

        // 50 ms later: ACTOR_DOWNED must emit immediately
        now = 1_100L
        val downed = coalescer.onFrame(baseFrame(seq = 3L, health = 80f, breathable = false, events = listOf(6)))
        assertNotNull(downed)
        assertEquals(ConnectionState.INCAPACITATED, downed!!.connectionState)
        assertEquals(LifeEventType.DOWNED, downed.lifeEvent)
    }

    @Test
    fun cachesAndClearsTrackedContractByRevision() {
        var now = 1_000L
        val coalescer = PlayerSnapshotCoalescer(minIntervalMs = 500L, nowMs = { now })

        val details = ScContractDetails(title = "Priority Cargo", objectiveText = "Deliver to Baijini Point")
        val withDetails = coalescer.onFrame(
            baseFrame(seq = 1L, contract = ScActorContract(revision = 5L, details = details))
        )
        assertEquals("Priority Cargo", withDetails?.trackedContract?.title)

        // Next frame keeps same revision with null details -> cache retained
        now = 2_000L
        val retained = coalescer.onFrame(
            baseFrame(seq = 2L, contract = ScActorContract(revision = 5L, details = null), health = 95f)
        )
        assertEquals("Priority Cargo", retained?.trackedContract?.title)

        // Frame without tracked_contract clears cache immediately
        now = 2_050L
        val cleared = coalescer.onFrame(baseFrame(seq = 3L, contract = null, health = 95f))
        assertNotNull(cleared)
        assertNull(cleared!!.trackedContract)
    }

    @Test
    fun offlineUnauthenticatedClearsState() {
        val coalescer = PlayerSnapshotCoalescer(nowMs = { 5_000L })
        val snap = coalescer.onOffline(ConnectionState.UNAUTHENTICATED)
        assertEquals(ConnectionState.UNAUTHENTICATED, snap.connectionState)
        assertNull(snap.healthPct)
        assertNull(snap.trackedContract)
    }

    private fun baseFrame(
        seq: Long,
        health: Float = 97f,
        heartRate: Float = 60f,
        breathable: Boolean = true,
        events: List<Int> = emptyList(),
        contract: ScActorContract? = null,
    ) = ScTelemetryFrame(
        header = ScFrameHeader(sequence = seq, gameTimeUnixMs = 1_766_200_000_000L),
        eventTypes = events,
        game = ScGameFrame(state = 3, menuOpen = false, gameMode = "SC_Default"),
        actor = ScActorFrame(
            vitals = ScActorVitals(
                health = ScGauge(current = health, max = 100f),
                oxygen = ScGauge(current = 1.0f, max = 1.0f),
                hunger = ScGauge(current = 88f, max = 100f),
                thirst = ScGauge(current = 50f, max = 100f),
                bodyTemperature = ScGauge(current = 36.6f, max = 40f),
                heartRate = heartRate,
                gravity = 1.0f,
                pressure = 1.0f,
                intoxicationLevel = 0,
            ),
            environment = ScActorEnvironment(
                externalTemperature = 20f,
                ambientRadiationRate = 0.0f,
                breathableAtmosphere = breathable,
            ),
            state = ScActorState(
                locomotion = 1,
                uecBalance = 0L, // zero-sentinel
                trackedContract = contract,
                crimeStat = 0L,
                playerName = "TestPilot",
            ),
        ),
    )
}
