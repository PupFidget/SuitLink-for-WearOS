package space.suitlink.wear.data

import android.content.Context
import android.os.VibrationEffect
import android.os.VibratorManager
import space.suitlink.protocol.AlertConfig
import space.suitlink.protocol.ConnectionState
import space.suitlink.protocol.LifeEventType
import space.suitlink.protocol.PlayerTelemetrySnapshot

/**
 * Cooldown-gated haptic alert controller.
 * Fires only on hazard state entry or discrete downed/dead events — never on every frame.
 */
object HazardHapticController {

    private var lastAlertMs: Long = 0L
    private var lastLifeSeq: Long = 0L
    private var wasCriticalHealth = false
    private var wasHazardAtmo = false
    private var wasHighRad = false
    private var wasLowOxygen = false

    fun evaluate(
        context: Context,
        snapshot: PlayerTelemetrySnapshot,
        config: AlertConfig,
    ) {
        if (!config.hapticsEnabled || !snapshot.isLiveInGame) {
            resetStates()
            return
        }

        val now = System.currentTimeMillis()
        val cooldownMs = config.alertCooldownSeconds.coerceAtLeast(5) * 1_000L

        // Reset life-event sequence tracker if a new session restarts from a lower sequence
        if (snapshot.lifeEventSequence < lastLifeSeq) {
            lastLifeSeq = 0L
        }

        // 1. Immediate distinct double-pulse on DOWNED / DEAD event
        val newLifeEvent = snapshot.lifeEventSequence > lastLifeSeq
        if (newLifeEvent && (snapshot.lifeEvent == LifeEventType.DOWNED || snapshot.lifeEvent == LifeEventType.DEAD)) {
            lastLifeSeq = snapshot.lifeEventSequence
            lastAlertMs = now
            vibrate(context, longArrayOf(0, 140, 90, 220))
            return
        }
        if (newLifeEvent) {
            lastLifeSeq = snapshot.lifeEventSequence
        }

        val healthPct = snapshot.healthPct
        val oxygenPct = snapshot.bloodOxygenPct
        val radRate = snapshot.ambientRadiationRate
        val criticalHealth = (healthPct != null && healthPct.isFinite() && healthPct <= config.healthDangerPct) ||
            snapshot.connectionState == ConnectionState.INCAPACITATED
        val lowOxygen = oxygenPct != null && oxygenPct.isFinite() && oxygenPct <= config.oxygenDangerPct
        val hazardAtmo = snapshot.breathableAtmosphere == false
        val highRad = radRate != null && radRate.isFinite() && radRate >= config.radiationWarnRate

        // Always clear flags on recovery so subsequent crossings re-arm, even during cooldown
        if (!criticalHealth) wasCriticalHealth = false
        if (!hazardAtmo) wasHazardAtmo = false
        if (!highRad) wasHighRad = false
        if (!lowOxygen) wasLowOxygen = false

        val enteredCritical = criticalHealth && !wasCriticalHealth
        val enteredHazard = (hazardAtmo && !wasHazardAtmo) ||
            (highRad && !wasHighRad) ||
            (lowOxygen && !wasLowOxygen)

        if (now - lastAlertMs < cooldownMs) return

        // Only latch active hazard flags when the alert actually fires so escalations during
        // cooldown are not permanently swallowed.
        when {
            enteredCritical -> {
                wasCriticalHealth = criticalHealth
                wasHazardAtmo = hazardAtmo
                wasHighRad = highRad
                wasLowOxygen = lowOxygen
                lastAlertMs = now
                vibrate(context, longArrayOf(0, 120, 80, 180))
            }
            enteredHazard -> {
                wasCriticalHealth = criticalHealth
                wasHazardAtmo = hazardAtmo
                wasHighRad = highRad
                wasLowOxygen = lowOxygen
                lastAlertMs = now
                vibrate(context, longArrayOf(0, 70, 60, 70, 60, 110))
            }
        }
    }

    private fun resetStates() {
        lastLifeSeq = 0L
        wasCriticalHealth = false
        wasHazardAtmo = false
        wasHighRad = false
        wasLowOxygen = false
    }

    private fun vibrate(context: Context, timings: LongArray) {
        val manager = context.getSystemService(VibratorManager::class.java) ?: return
        val vibrator = manager.defaultVibrator
        if (!vibrator.hasVibrator()) return
        vibrator.vibrate(VibrationEffect.createWaveform(timings, -1))
    }
}
