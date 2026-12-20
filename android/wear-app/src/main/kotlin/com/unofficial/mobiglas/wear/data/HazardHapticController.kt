package com.unofficial.mobiglas.wear.data

import android.content.Context
import android.os.VibrationEffect
import android.os.VibratorManager
import com.unofficial.mobiglas.protocol.AlertConfig
import com.unofficial.mobiglas.protocol.ConnectionState
import com.unofficial.mobiglas.protocol.LifeEventType
import com.unofficial.mobiglas.protocol.PlayerTelemetrySnapshot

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
        val radRate = snapshot.ambientRadiationRate
        val criticalHealth = (healthPct != null && healthPct <= config.healthDangerPct) ||
            snapshot.connectionState == ConnectionState.INCAPACITATED
        val hazardAtmo = snapshot.breathableAtmosphere == false
        val highRad = radRate != null && radRate >= config.radiationWarnRate

        val enteredCritical = criticalHealth && !wasCriticalHealth
        val enteredHazard = (hazardAtmo && !wasHazardAtmo) || (highRad && !wasHighRad)

        wasCriticalHealth = criticalHealth
        wasHazardAtmo = hazardAtmo
        wasHighRad = highRad

        if (now - lastAlertMs < cooldownMs) return

        when {
            enteredCritical -> {
                lastAlertMs = now
                vibrate(context, longArrayOf(0, 120, 80, 180))
            }
            enteredHazard -> {
                lastAlertMs = now
                vibrate(context, longArrayOf(0, 70, 60, 70, 60, 110))
            }
        }
    }

    private fun resetStates() {
        wasCriticalHealth = false
        wasHazardAtmo = false
        wasHighRad = false
    }

    private fun vibrate(context: Context, timings: LongArray) {
        val manager = context.getSystemService(VibratorManager::class.java) ?: return
        val vibrator = manager.defaultVibrator
        if (!vibrator.hasVibrator()) return
        vibrator.vibrate(VibrationEffect.createWaveform(timings, -1))
    }
}
