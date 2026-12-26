package com.unofficial.mobiglas.wear

import com.unofficial.mobiglas.protocol.BridgeStatus
import com.unofficial.mobiglas.protocol.ConnectionState
import com.unofficial.mobiglas.protocol.DataLayerPaths
import com.unofficial.mobiglas.protocol.PlayerTelemetrySnapshot
import com.unofficial.mobiglas.wear.complications.BloodOxygenComplicationService
import com.unofficial.mobiglas.wear.complications.ComplicationRefreshCoordinator
import com.unofficial.mobiglas.wear.complications.EnvironmentComplicationService
import com.unofficial.mobiglas.wear.complications.HealthComplicationService
import com.unofficial.mobiglas.wear.complications.HeartRateComplicationService
import com.unofficial.mobiglas.wear.complications.HydrationComplicationService
import com.unofficial.mobiglas.wear.complications.LocationContractComplicationService
import com.unofficial.mobiglas.wear.complications.NutritionComplicationService
import com.unofficial.mobiglas.wear.complications.PlayerStatusComplicationService
import com.unofficial.mobiglas.wear.data.WearTelemetryRepository
import com.unofficial.mobiglas.wear.widget.WidgetRefreshCoordinator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for watch-side throttling so 2 Hz telemetry never wakes
 * unrelated complication providers or Glance widget rebuilds.
 */
class WearPerformanceContractTest {

    private fun baselineLive(): PlayerTelemetrySnapshot = PlayerTelemetrySnapshot(
        connectionState = ConnectionState.ACTIVE,
        healthPct = 95f,
        bloodOxygenPct = 100f,
        thirstPct = 70f,
        hungerPct = 80f,
        heartRateBpm = 68,
        externalTempC = 20f,
        breathableAtmosphere = true,
        locationSystem = "Stanton",
        locationLocal = "Area18",
        playerName = "TestPilot",
    )

    @Test
    fun complicationDirtySetOnlyWakesChangedProvidersAndRespectsCooldowns() {
        val base = baselineLive()

        // First frame marks all 8 providers dirty
        val initial = ComplicationRefreshCoordinator.dirtyProvidersFor(null, base, nowMs = 1_000L, lastPushMs = 0L)
        assertEquals(8, initial.size)

        // Changing thirstPct by 5% after routine cooldown wakes ONLY HydrationComplicationService
        val thirstDrop = base.copy(thirstPct = 65f)
        assertTrue(
            ComplicationRefreshCoordinator.dirtyProvidersFor(base, thirstDrop, nowMs = 20_999L, lastPushMs = 1_000L).isEmpty(),
        )
        assertEquals(
            setOf(HydrationComplicationService::class.java),
            ComplicationRefreshCoordinator.dirtyProvidersFor(base, thirstDrop, nowMs = 21_000L, lastPushMs = 1_000L),
        )

        // Changing HR by 1 BPM stays quiet; changing HR by 4 BPM wakes ONLY HeartRateComplicationService
        assertTrue(
            ComplicationRefreshCoordinator.dirtyProvidersFor(base, base.copy(heartRateBpm = 69), nowMs = 30_000L, lastPushMs = 1_000L).isEmpty(),
        )
        assertEquals(
            setOf(HeartRateComplicationService::class.java),
            ComplicationRefreshCoordinator.dirtyProvidersFor(base, base.copy(heartRateBpm = 72), nowMs = 30_000L, lastPushMs = 1_000L),
        )

        // Small <2% health jitter stays quiet; critical atmosphere hazard wakes Environment at 2s cooldown
        assertTrue(
            ComplicationRefreshCoordinator.dirtyProvidersFor(base, base.copy(healthPct = 94f), nowMs = 30_000L, lastPushMs = 1_000L).isEmpty(),
        )
        val hazard = base.copy(breathableAtmosphere = false)
        assertTrue(
            ComplicationRefreshCoordinator.dirtyProvidersFor(base, hazard, nowMs = 2_999L, lastPushMs = 1_000L).isEmpty(),
        )
        assertEquals(
            setOf(EnvironmentComplicationService::class.java),
            ComplicationRefreshCoordinator.dirtyProvidersFor(base, hazard, nowMs = 3_000L, lastPushMs = 1_000L),
        )

        // Connection state transition wakes all 8 providers after 2s critical cooldown
        val disconnected = base.copy(connectionState = ConnectionState.DISCONNECTED)
        assertEquals(
            setOf(
                HealthComplicationService::class.java,
                BloodOxygenComplicationService::class.java,
                HeartRateComplicationService::class.java,
                HydrationComplicationService::class.java,
                NutritionComplicationService::class.java,
                EnvironmentComplicationService::class.java,
                LocationContractComplicationService::class.java,
                PlayerStatusComplicationService::class.java,
            ),
            ComplicationRefreshCoordinator.dirtyProvidersFor(base, disconnected, nowMs = 3_000L, lastPushMs = 1_000L),
        )
    }

    @Test
    fun widgetRefreshCoordinatorThrottlesRoutineUpdatesAndIgnoresHiddenFields() {
        val base = baselineLive()
        assertTrue(WidgetRefreshCoordinator.shouldRefreshWidget(null, base, lastPushMs = 0L, nowMs = 1_000L))

        // Hidden fields (heart rate, hunger) must never trigger a widget rebuild even after 60s
        val hiddenDelta = base.copy(heartRateBpm = 120, hungerPct = 20f)
        assertFalse(WidgetRefreshCoordinator.shouldRefreshWidget(base, hiddenDelta, lastPushMs = 1_000L, nowMs = 61_000L))

        // Visible field waits 15s for routine refresh
        val healthDelta = base.copy(healthPct = 90f)
        assertFalse(WidgetRefreshCoordinator.shouldRefreshWidget(base, healthDelta, lastPushMs = 1_000L, nowMs = 15_999L))
        assertTrue(WidgetRefreshCoordinator.shouldRefreshWidget(base, healthDelta, lastPushMs = 1_000L, nowMs = 16_000L))

        // Critical transition obeys 2s cooldown
        val criticalHazard = base.copy(breathableAtmosphere = false)
        assertFalse(WidgetRefreshCoordinator.shouldRefreshWidget(base, criticalHazard, lastPushMs = 1_000L, nowMs = 2_999L))
        assertTrue(WidgetRefreshCoordinator.shouldRefreshWidget(base, criticalHazard, lastPushMs = 1_000L, nowMs = 3_000L))
    }

    @Test
    fun liveSnapshotTicksDoNotBumpBridgeStateWhenSemanticallyUnchanged() = runBlocking {
        val fakeContext = WearBridgeStateContractTest.fakeContext
        fun clearDataStoreFile() {
            WearBridgeStateContractTest.clearWindowsDataStoreFile()
        }

        WearTelemetryRepository.resetForTesting()
        clearDataStoreFile()
        WearTelemetryRepository.onCapabilityChanged(
            context = fakeContext,
            capabilityName = DataLayerPaths.CAPABILITY_PHONE_BRIDGE_ACTIVE,
            hasReachableNodes = true,
            observedAtMs = 1_000L,
        )
        clearDataStoreFile()
        WearTelemetryRepository.onBridgeStatusReceived(
            context = fakeContext,
            status = BridgeStatus(
                bridgeRunning = true,
                pcConfigured = true,
                pcConnectionState = ConnectionState.ACTIVE,
                updatedAtUnixMs = 1_050L,
            ),
            phoneReachable = true,
            fromLiveMessage = true,
            receivedAtWatchMs = 1_050L,
        )

        val base = baselineLive().copy(sequence = 1L, updatedAtUnixMs = 1_100L)
        clearDataStoreFile()
        WearTelemetryRepository.onLiveSnapshotReceived(fakeContext, base, persistToDisk = false)
        val settled = WearTelemetryRepository.bridgeState.value
        assertEquals(ConnectionState.ACTIVE, settled.pcConnectionState)
        assertEquals(1_050L, settled.updatedAtUnixMs)

        // Consecutive live ticks differing only in sequence, timestamp, and heart rate must not emit new WatchBridgeState
        clearDataStoreFile()
        WearTelemetryRepository.onLiveSnapshotReceived(
            fakeContext,
            base.copy(sequence = 2L, updatedAtUnixMs = 1_600L, heartRateBpm = 74),
            persistToDisk = false,
        )
        val afterTick = WearTelemetryRepository.bridgeState.value
        assertSame("Semantically unchanged bridgeState must keep exact same instance", settled, afterTick)
        assertEquals(1_050L, afterTick.updatedAtUnixMs)

        // Real connection-state transition must still update bridgeState
        clearDataStoreFile()
        WearTelemetryRepository.onLiveSnapshotReceived(
            fakeContext,
            base.copy(sequence = 3L, updatedAtUnixMs = 2_100L, connectionState = ConnectionState.INCAPACITATED),
            persistToDisk = false,
        )
        val afterTransition = WearTelemetryRepository.bridgeState.value
        assertEquals(ConnectionState.INCAPACITATED, afterTransition.pcConnectionState)
        assertEquals(2_100L, afterTransition.updatedAtUnixMs)
        WearTelemetryRepository.resetForTesting()
    }
}
