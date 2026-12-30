package space.suitlink.wear

import android.content.Context
import android.content.ContextWrapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import space.suitlink.protocol.AlertConfig
import space.suitlink.protocol.ConnectionState
import space.suitlink.protocol.LifeEventType
import space.suitlink.protocol.PlayerTelemetrySnapshot
import space.suitlink.wear.data.HazardHapticController

/**
 * Unit tests for [HazardHapticController] covering threshold crossings, 2 Hz oscillating
 * jitter debounce/cooldown, recovery re-arming, multi-hazard priority, life events,
 * and complete silence when disabled or offline.
 *
 * Pure JVM note: `wear-app` has no Robolectric/Mockito, so when `HazardHapticController.vibrate()`
 * executes it hits the unmocked `android.content.Context.getSystemService` stub. [invokeEvaluate]
 * detects that exact call site as our vibration oracle while inspecting singleton fields via
 * reflection (non-vibrating paths never throw).
 */
class HazardHapticControllerTest {

    private class StubContext : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
    }

    private val context: Context = StubContext()

    private fun setControllerField(name: String, value: Any) {
        val field = HazardHapticController::class.java.getDeclaredField(name)
        field.isAccessible = true
        field.set(HazardHapticController, value)
    }

    private fun getControllerLong(name: String): Long {
        val field = HazardHapticController::class.java.getDeclaredField(name)
        field.isAccessible = true
        return field.getLong(HazardHapticController)
    }

    private fun getControllerBoolean(name: String): Boolean {
        val field = HazardHapticController::class.java.getDeclaredField(name)
        field.isAccessible = true
        return field.getBoolean(HazardHapticController)
    }

    private fun resetController() {
        setControllerField("lastAlertMs", 0L)
        setControllerField("lastLifeSeq", 0L)
        setControllerField("wasCriticalHealth", false)
        setControllerField("wasHazardAtmo", false)
        setControllerField("wasHighRad", false)
    }

    /**
     * Returns `true` if and only if `HazardHapticController.vibrate(...)` was reached.
     * Any other exception propagates normally.
     */
    private fun invokeEvaluate(
        snapshot: PlayerTelemetrySnapshot,
        config: AlertConfig = AlertConfig(hapticsEnabled = true, alertCooldownSeconds = 30),
    ): Boolean = try {
        HazardHapticController.evaluate(context, snapshot, config)
        false
    } catch (e: RuntimeException) {
        val fromVibrate = e.stackTrace.any {
            it.className == HazardHapticController::class.java.name && it.methodName == "vibrate"
        }
        val isStub = e.message?.contains("not mocked", ignoreCase = true) == true
        if (fromVibrate && isStub) {
            true
        } else {
            throw e
        }
    }

    private fun safeLiveSnapshot(): PlayerTelemetrySnapshot = PlayerTelemetrySnapshot(
        connectionState = ConnectionState.ACTIVE,
        healthPct = 95f,
        bloodOxygenPct = 100f,
        breathableAtmosphere = true,
        ambientRadiationRate = 0.02f,
    )

    @Before
    fun setUp() {
        resetController()
    }

    @Test
    fun silenceWhenHapticsDisabledOrNotLiveInGame() {
        val critical = safeLiveSnapshot().copy(
            healthPct = 5f,
            bloodOxygenPct = 10f,
            breathableAtmosphere = false,
            ambientRadiationRate = 2.0f,
            lifeEvent = LifeEventType.DEAD,
            lifeEventSequence = 1L,
        )

        // Disabled config must suppress ALL alerts and reset latched hazard flags
        assertFalse(invokeEvaluate(critical, AlertConfig(hapticsEnabled = false)))
        assertFalse(getControllerBoolean("wasCriticalHealth"))
        assertFalse(getControllerBoolean("wasHazardAtmo"))
        assertFalse(getControllerBoolean("wasHighRad"))
        assertEquals(0L, getControllerLong("lastAlertMs"))

        // Non-live states must suppress ALL alerts
        val nonLiveStates = listOf(
            ConnectionState.DISCONNECTED,
            ConnectionState.CONNECTING,
            ConnectionState.UNAUTHENTICATED,
            ConnectionState.STANDBY_FRONT_END,
            ConnectionState.STANDBY_LOADING,
        )
        nonLiveStates.forEach { state ->
            assertFalse("Must stay silent in $state", invokeEvaluate(critical.copy(connectionState = state)))
            assertEquals(0L, getControllerLong("lastAlertMs"))
        }
    }

    @Test
    fun thresholdCrossingsTriggerHapticsForHealthAtmoRadiationAndIncapacitated() {
        val cfg = AlertConfig(hapticsEnabled = true, healthDangerPct = 25, radiationWarnRate = 0.7f, alertCooldownSeconds = 30)

        // Baseline safe state stays quiet
        assertFalse(invokeEvaluate(safeLiveSnapshot(), cfg))

        // Critical health boundary (exactly <= 25%)
        assertTrue(invokeEvaluate(safeLiveSnapshot().copy(healthPct = 25f), cfg))
        assertTrue(getControllerBoolean("wasCriticalHealth"))
        assertTrue(getControllerLong("lastAlertMs") > 0L)

        // Unbreathable atmosphere crossing
        resetController()
        assertTrue(invokeEvaluate(safeLiveSnapshot().copy(breathableAtmosphere = false), cfg))
        assertTrue(getControllerBoolean("wasHazardAtmo"))

        // High radiation boundary (exactly >= 0.7f)
        resetController()
        assertFalse(invokeEvaluate(safeLiveSnapshot().copy(ambientRadiationRate = 0.69f), cfg))
        assertTrue(invokeEvaluate(safeLiveSnapshot().copy(ambientRadiationRate = 0.70f), cfg))
        assertTrue(getControllerBoolean("wasHighRad"))

        // INCAPACITATED state counts as critical health even with null healthPct
        resetController()
        assertTrue(
            invokeEvaluate(
                safeLiveSnapshot().copy(connectionState = ConnectionState.INCAPACITATED, healthPct = null),
                cfg,
            ),
        )
        assertTrue(getControllerBoolean("wasCriticalHealth"))
    }

    @Test
    fun rapidTwoHzOscillatingJitterAroundThresholdIsDebouncedByCooldown() {
        val cfg = AlertConfig(hapticsEnabled = true, healthDangerPct = 25, alertCooldownSeconds = 30)

        // First crossing fires immediately
        assertTrue(invokeEvaluate(safeLiveSnapshot().copy(healthPct = 24f), cfg))
        val firstAlertMs = getControllerLong("lastAlertMs")

        // Simulate 10 rapid 2 Hz jitter frames oscillating across 25% boundary inside cooldown
        for (i in 0 until 10) {
            val hp = if (i % 2 == 0) 26f else 24f
            assertFalse("Oscillating jitter frame $i (hp=$hp) must be suppressed", invokeEvaluate(safeLiveSnapshot().copy(healthPct = hp), cfg))
        }
        assertEquals("lastAlertMs must remain unchanged during cooldown suppression", firstAlertMs, getControllerLong("lastAlertMs"))
    }

    @Test
    fun recoveryRearmsTriggerAfterCooldownExpiresAndSteadyHazardDoesNotSpam() {
        val cfg = AlertConfig(hapticsEnabled = true, healthDangerPct = 25, alertCooldownSeconds = 5)

        // First entry fires
        assertTrue(invokeEvaluate(safeLiveSnapshot().copy(healthPct = 15f), cfg))

        // Steady hazard stays silent even after cooldown has elapsed
        setControllerField("lastAlertMs", System.currentTimeMillis() - 10_000L)
        assertFalse(invokeEvaluate(safeLiveSnapshot().copy(healthPct = 10f), cfg))

        // Recovery clears latched state without vibrating
        assertFalse(invokeEvaluate(safeLiveSnapshot().copy(healthPct = 80f), cfg))
        assertFalse(getControllerBoolean("wasCriticalHealth"))

        // Subsequent crossing re-arms and fires
        assertTrue(invokeEvaluate(safeLiveSnapshot().copy(healthPct = 20f), cfg))
    }

    @Test
    fun multiHazardPriorityFiresCriticalHealthBeforeAtmosphereAndRadiation() {
        val cfg = AlertConfig(hapticsEnabled = true, healthDangerPct = 25, radiationWarnRate = 0.7f, alertCooldownSeconds = 30)

        // Simultaneous critical health + unbreathable atmo + high rad fires once and latches all 3
        val multi = safeLiveSnapshot().copy(
            healthPct = 10f,
            breathableAtmosphere = false,
            ambientRadiationRate = 1.5f,
        )
        assertTrue(invokeEvaluate(multi, cfg))
        assertTrue(getControllerBoolean("wasCriticalHealth"))
        assertTrue(getControllerBoolean("wasHazardAtmo"))
        assertTrue(getControllerBoolean("wasHighRad"))

        // Follow-up frame stays quiet (all 3 already latched)
        assertFalse(invokeEvaluate(multi, cfg))

        // Discrete DOWNED/DEAD bypasses active cooldown once per lifeEventSequence
        val downed = multi.copy(lifeEvent = LifeEventType.DOWNED, lifeEventSequence = 1L)
        assertTrue(invokeEvaluate(downed, cfg))
        assertEquals(1L, getControllerLong("lastLifeSeq"))
        assertFalse("Duplicate DOWNED with same sequence must not re-fire", invokeEvaluate(downed, cfg))

        // Non-alerting life events (SPAWN / RESPAWN) advance sequence without vibrating
        val respawn = safeLiveSnapshot().copy(lifeEvent = LifeEventType.RESPAWN, lifeEventSequence = 2L)
        assertFalse(invokeEvaluate(respawn, cfg))
        assertEquals(2L, getControllerLong("lastLifeSeq"))

        val dead = safeLiveSnapshot().copy(lifeEvent = LifeEventType.DEAD, lifeEventSequence = 3L)
        assertTrue(invokeEvaluate(dead, cfg))
        assertEquals(3L, getControllerLong("lastLifeSeq"))
    }

    @Test
    fun cooldownFloorIsAtLeastFiveSecondsEvenIfConfigSetsZero() {
        val cfg = AlertConfig(hapticsEnabled = true, healthDangerPct = 25, alertCooldownSeconds = 0)
        assertTrue(invokeEvaluate(safeLiveSnapshot().copy(healthPct = 10f), cfg))

        // Recover and drop again only 1s later -> must still be suppressed by 5s floor
        setControllerField("lastAlertMs", System.currentTimeMillis() - 1_000L)
        assertFalse(invokeEvaluate(safeLiveSnapshot().copy(healthPct = 80f), cfg))
        assertFalse(invokeEvaluate(safeLiveSnapshot().copy(healthPct = 10f), cfg))

        // After 5.1s floor expires and state re-arms -> fires
        setControllerField("lastAlertMs", System.currentTimeMillis() - 5_100L)
        assertFalse(invokeEvaluate(safeLiveSnapshot().copy(healthPct = 80f), cfg))
        assertTrue(invokeEvaluate(safeLiveSnapshot().copy(healthPct = 10f), cfg))
    }

    @Test
    fun lowOxygenCrossingMustTriggerHazardHaptic() {
        // Real production defect check:
        // AlertConfig defines `oxygenDangerPct = 35`, but HazardHapticController.evaluate()
        // never reads `snapshot.bloodOxygenPct` or `config.oxygenDangerPct`.
        val cfg = AlertConfig(hapticsEnabled = true, oxygenDangerPct = 35, alertCooldownSeconds = 30)
        val lowO2 = safeLiveSnapshot().copy(bloodOxygenPct = 12f)
        val triggered = invokeEvaluate(lowO2, cfg)
        assertTrue(
            "PRODUCTION BUG: low O2 (12% <= oxygenDangerPct=35%) did not trigger HazardHapticController",
            triggered,
        )
    }

    @Test
    fun criticalHealthEnteredDuringHazardCooldownMustNotBeSwallowedAfterCooldown() {
        // Real production defect check:
        // HazardHapticController latches `wasCriticalHealth = true` BEFORE checking
        // `if (now - lastAlertMs < cooldownMs) return`, so a critical-health escalation during
        // an atmosphere-hazard cooldown is permanently swallowed until health recovers first.
        val cfg = AlertConfig(hapticsEnabled = true, healthDangerPct = 25, alertCooldownSeconds = 30)

        // Frame 1: enter hazard atmosphere (triggers haptic, starts 30s cooldown)
        assertTrue(invokeEvaluate(safeLiveSnapshot().copy(breathableAtmosphere = false), cfg))

        // Frame 2: drop to critical health while cooldown is active (suppressed now)
        assertFalse(
            invokeEvaluate(
                safeLiveSnapshot().copy(breathableAtmosphere = false, healthPct = 10f),
                cfg,
            ),
        )

        // Frame 3: cooldown expires while STILL in critical health -> alert should fire!
        setControllerField("lastAlertMs", System.currentTimeMillis() - 35_000L)
        val firedAfterCooldown = invokeEvaluate(
            safeLiveSnapshot().copy(breathableAtmosphere = false, healthPct = 10f),
            cfg,
        )
        assertTrue(
            "PRODUCTION BUG: critical health escalation entered during cooldown was swallowed permanently because wasCriticalHealth was latched before cooldown check",
            firedAfterCooldown,
        )
    }

    @Test
    fun lifeEventSequenceResetAfterNewSessionMustAllowDownedAlertAgain() {
        // Real production defect check:
        // `lastLifeSeq` never resets on haptics disable / disconnect / lower sequence after a new
        // phone bridge or game session, silently suppressing future DOWNED/DEAD alerts forever.
        val cfg = AlertConfig(hapticsEnabled = true, alertCooldownSeconds = 30)

        // Previous session reaches sequence 5
        assertTrue(invokeEvaluate(safeLiveSnapshot().copy(lifeEvent = LifeEventType.DEAD, lifeEventSequence = 5L), cfg))
        assertEquals(5L, getControllerLong("lastLifeSeq"))

        // Disconnect / new session starts fresh with sequence 1
        assertFalse(invokeEvaluate(safeLiveSnapshot().copy(connectionState = ConnectionState.DISCONNECTED), cfg))
        val triggeredNewSession = invokeEvaluate(
            safeLiveSnapshot().copy(lifeEvent = LifeEventType.DOWNED, lifeEventSequence = 1L),
            cfg,
        )
        assertTrue(
            "PRODUCTION BUG: DOWNED event with reset lifeEventSequence=1 after disconnect was suppressed because lastLifeSeq stayed at 5",
            triggeredNewSession,
        )
    }
}
