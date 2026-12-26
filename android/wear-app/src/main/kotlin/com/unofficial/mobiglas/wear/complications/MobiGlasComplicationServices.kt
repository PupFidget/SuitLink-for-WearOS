package com.unofficial.mobiglas.wear.complications

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.GoalProgressComplicationData
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import com.unofficial.mobiglas.protocol.LocomotionState
import com.unofficial.mobiglas.protocol.PlayerTelemetrySnapshot
import com.unofficial.mobiglas.wear.MainActivity
import com.unofficial.mobiglas.wear.R
import com.unofficial.mobiglas.wear.data.WearTelemetryRepository
import java.util.Locale
import kotlin.math.abs

/**
 * Thread-safe, per-provider dirty-checked complication refresh coordinator:
 * - Normal updates capped at once every 20 seconds per provider (only when that provider's displayed value changes)
 * - Critical hazard / connection transitions debounced to 2 seconds
 * - Reuses cached ComplicationDataSourceUpdateRequester instances
 */
object ComplicationRefreshCoordinator {

    const val CRITICAL_COOLDOWN_MS = 2_000L
    const val ROUTINE_COOLDOWN_MS = 20_000L

    private val lastPushMsByProvider = mutableMapOf<Class<*>, Long>()
    private val lastSnapshotByProvider = mutableMapOf<Class<*>, PlayerTelemetrySnapshot>()
    private val requesterCache = mutableMapOf<Class<*>, ComplicationDataSourceUpdateRequester>()

    private val providerClasses: List<Class<*>> = listOf(
        HealthComplicationService::class.java,
        BloodOxygenComplicationService::class.java,
        HeartRateComplicationService::class.java,
        HydrationComplicationService::class.java,
        NutritionComplicationService::class.java,
        EnvironmentComplicationService::class.java,
        LocationContractComplicationService::class.java,
        PlayerStatusComplicationService::class.java,
        BodyTempComplicationService::class.java,
        ExternalTempComplicationService::class.java,
        RadiationComplicationService::class.java,
        PressureComplicationService::class.java,
        GravityComplicationService::class.java,
        IntoxicationComplicationService::class.java,
        CrimeStatComplicationService::class.java,
        JurisdictionComplicationService::class.java,
        UecBalanceComplicationService::class.java,
        LocomotionComplicationService::class.java,
        TrackedContractComplicationService::class.java,
    )

    @Synchronized
    fun maybeRequestRefresh(context: Context, snapshot: PlayerTelemetrySnapshot, nowMs: Long = System.currentTimeMillis()) {
        val appCtx = context.applicationContext
        for (clazz in providerClasses) {
            val prev = lastSnapshotByProvider[clazz]
            val lastPush = lastPushMsByProvider[clazz] ?: 0L
            val dirty = dirtyProvidersFor(prev, snapshot, nowMs, lastPush)
            if (clazz in dirty) {
                lastPushMsByProvider[clazz] = nowMs
                lastSnapshotByProvider[clazz] = snapshot
                val requester = requesterCache.getOrPut(clazz) {
                    ComplicationDataSourceUpdateRequester.create(appCtx, ComponentName(appCtx, clazz))
                }
                requester.requestUpdateAll()
            }
        }
    }

    /**
     * Pure testable helper returning the subset of complication provider classes that
     * should refresh for [next] given [prev], [nowMs], and [lastPushMs].
     */
    fun dirtyProvidersFor(
        prev: PlayerTelemetrySnapshot?,
        next: PlayerTelemetrySnapshot,
        nowMs: Long,
        lastPushMs: Long,
    ): Set<Class<*>> {
        if (prev == null) return providerClasses.toSet()

        val connChanged = prev.connectionState != next.connectionState
        val critical = connChanged ||
            prev.isCriticalHealth != next.isCriticalHealth ||
            prev.isHazardAtmosphere != next.isHazardAtmosphere ||
            prev.isHighRadiation != next.isHighRadiation
        val minInterval = if (critical) CRITICAL_COOLDOWN_MS else ROUTINE_COOLDOWN_MS
        if (nowMs - lastPushMs < minInterval) return emptySet()

        if (connChanged) return providerClasses.toSet()

        return buildSet {
            if (prev.isCriticalHealth != next.isCriticalHealth || pctDelta(prev.healthPct, next.healthPct) >= 2f) {
                add(HealthComplicationService::class.java)
            }
            if (pctDelta(prev.bloodOxygenPct, next.bloodOxygenPct) >= 2f) {
                add(BloodOxygenComplicationService::class.java)
            }
            if (intDelta(prev.heartRateBpm, next.heartRateBpm) >= 3) {
                add(HeartRateComplicationService::class.java)
            }
            if (pctDelta(prev.thirstPct, next.thirstPct) >= 2f) {
                add(HydrationComplicationService::class.java)
            }
            if (pctDelta(prev.hungerPct, next.hungerPct) >= 2f) {
                add(NutritionComplicationService::class.java)
            }
            if (prev.breathableAtmosphere != next.breathableAtmosphere ||
                prev.isHazardAtmosphere != next.isHazardAtmosphere ||
                prev.isHighRadiation != next.isHighRadiation ||
                floatDelta(prev.externalTempC, next.externalTempC) >= 0.5f
            ) {
                add(EnvironmentComplicationService::class.java)
            }
            if (prev.locationLocal != next.locationLocal ||
                prev.locationSystem != next.locationSystem ||
                prev.trackedContract?.title != next.trackedContract?.title ||
                prev.trackedContract?.objectiveText != next.trackedContract?.objectiveText
            ) {
                add(LocationContractComplicationService::class.java)
            }
            if (prev.playerName != next.playerName || prev.connectionState != next.connectionState) {
                add(PlayerStatusComplicationService::class.java)
            }
            if (floatDelta(prev.bodyTempC, next.bodyTempC) >= 0.3f) {
                add(BodyTempComplicationService::class.java)
            }
            if (floatDelta(prev.externalTempC, next.externalTempC) >= 0.5f) {
                add(ExternalTempComplicationService::class.java)
            }
            if (prev.isHighRadiation != next.isHighRadiation ||
                floatDelta(prev.ambientRadiationRate, next.ambientRadiationRate) >= 0.05f
            ) {
                add(RadiationComplicationService::class.java)
            }
            if (intDelta(prev.pressureHpa, next.pressureHpa) >= 10) {
                add(PressureComplicationService::class.java)
            }
            if (floatDelta(prev.gravityG, next.gravityG) >= 0.05f) {
                add(GravityComplicationService::class.java)
            }
            if (prev.intoxicationLevel != next.intoxicationLevel) {
                add(IntoxicationComplicationService::class.java)
            }
            if (prev.crimeStat != next.crimeStat) {
                add(CrimeStatComplicationService::class.java)
            }
            if (prev.jurisdiction != next.jurisdiction || prev.armisticeZone != next.armisticeZone) {
                add(JurisdictionComplicationService::class.java)
            }
            if (prev.uecBalance != next.uecBalance) {
                add(UecBalanceComplicationService::class.java)
            }
            if (prev.locomotion != next.locomotion) {
                add(LocomotionComplicationService::class.java)
            }
            if (prev.trackedContract != next.trackedContract) {
                add(TrackedContractComplicationService::class.java)
            }
        }
    }

    @Synchronized
    internal fun resetForTesting() {
        lastPushMsByProvider.clear()
        lastSnapshotByProvider.clear()
        requesterCache.clear()
    }

    private fun pctDelta(a: Float?, b: Float?): Float {
        if (a == null && b == null) return 0f
        if (a == null || b == null) return 100f
        return abs(a - b)
    }

    private fun floatDelta(a: Float?, b: Float?): Float {
        if (a == null && b == null) return 0f
        if (a == null || b == null) return Float.MAX_VALUE
        return abs(a - b)
    }

    private fun intDelta(a: Int?, b: Int?): Int {
        if (a == null && b == null) return 0
        if (a == null || b == null) return Int.MAX_VALUE
        return abs(a - b)
    }
}

private fun launchHudPendingIntent(context: Context, requestCode: Int): PendingIntent =
    PendingIntent.getActivity(
        context,
        requestCode,
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        },
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

private fun monoIcon(context: Context, drawableRes: Int): MonochromaticImage =
    MonochromaticImage.Builder(Icon.createWithResource(context, drawableRes)).build()

private fun plain(text: String) = PlainComplicationText.Builder(text).build()

private fun buildPercentComplication(
    context: Context,
    requestCode: Int,
    type: ComplicationType,
    shortTitle: String,
    longDesc: String,
    drawableRes: Int,
    pct: Float,
    label: String,
    live: Boolean,
): ComplicationData? {
    val tap = launchHudPendingIntent(context, requestCode)
    val icon = monoIcon(context, drawableRes)
    val safeValue = if (live) pct.coerceIn(0f, 100f) else 0f
    return when (type) {
        ComplicationType.RANGED_VALUE -> RangedValueComplicationData.Builder(
            value = safeValue,
            min = 0f,
            max = 100f,
            contentDescription = plain("$longDesc $label"),
        ).setText(plain(label))
            .setTitle(plain(shortTitle))
            .setMonochromaticImage(icon)
            .setTapAction(tap)
            .build()
        ComplicationType.GOAL_PROGRESS -> GoalProgressComplicationData.Builder(
            value = safeValue,
            targetValue = 100f,
            contentDescription = plain("$longDesc $label"),
        ).setText(plain(label))
            .setTitle(plain(shortTitle))
            .setMonochromaticImage(icon)
            .setTapAction(tap)
            .build()
        ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(
            text = plain(label),
            contentDescription = plain("$longDesc $label"),
        ).setTitle(plain(shortTitle))
            .setMonochromaticImage(icon)
            .setTapAction(tap)
            .build()
        else -> null
    }
}

class HealthComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        buildPercentComplication(this, 101, type, "HP", "SuitLink Health", R.drawable.ic_complication_health, 97f, "97%", true)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val snap = WearTelemetryRepository.readLatestSnapshot(applicationContext)
        return buildPercentComplication(
            this, 101, request.complicationType, "HP", "SuitLink Health",
            R.drawable.ic_complication_health,
            if (snap.isLiveInGame) snap.healthPct ?: 0f else 0f,
            snap.formattedPercent(snap.healthPct),
            snap.isLiveInGame,
        )
    }
}

class BloodOxygenComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        buildPercentComplication(this, 102, type, "O₂", "SuitLink Blood Oxygen", R.drawable.ic_complication_oxygen, 100f, "100%", true)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val snap = WearTelemetryRepository.readLatestSnapshot(applicationContext)
        return buildPercentComplication(
            this, 102, request.complicationType, "O₂", "SuitLink Blood Oxygen",
            R.drawable.ic_complication_oxygen,
            if (snap.isLiveInGame) snap.bloodOxygenPct ?: 0f else 0f,
            snap.formattedPercent(snap.bloodOxygenPct),
            snap.isLiveInGame,
        )
    }
}

class HeartRateComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? = buildData(type, "60 BPM")

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val snap = WearTelemetryRepository.readLatestSnapshot(applicationContext)
        val text = if (snap.isLiveInGame && snap.heartRateBpm != null) "${snap.heartRateBpm} BPM" else PlayerTelemetrySnapshot.NO_DATA
        return buildData(request.complicationType, text)
    }

    private fun buildData(type: ComplicationType, text: String): ComplicationData? {
        if (type != ComplicationType.SHORT_TEXT) return null
        return ShortTextComplicationData.Builder(
            text = plain(text),
            contentDescription = plain("SuitLink Heart Rate $text"),
        ).setTitle(plain("HR"))
            .setMonochromaticImage(monoIcon(this, R.drawable.ic_complication_heart))
            .setTapAction(launchHudPendingIntent(this, 103))
            .build()
    }
}

class HydrationComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        buildPercentComplication(this, 104, type, "HYD", "SuitLink Hydration", R.drawable.ic_complication_hydration, 50f, "50%", true)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val snap = WearTelemetryRepository.readLatestSnapshot(applicationContext)
        return buildPercentComplication(
            this, 104, request.complicationType, "HYD", "SuitLink Hydration",
            R.drawable.ic_complication_hydration,
            if (snap.isLiveInGame) snap.thirstPct ?: 0f else 0f,
            snap.formattedPercent(snap.thirstPct),
            snap.isLiveInGame,
        )
    }
}

class NutritionComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        buildPercentComplication(this, 107, type, "NTR", "SuitLink Nutrition", R.drawable.ic_complication_nutrition, 88f, "88%", true)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val snap = WearTelemetryRepository.readLatestSnapshot(applicationContext)
        return buildPercentComplication(
            this, 107, request.complicationType, "NTR", "SuitLink Nutrition",
            R.drawable.ic_complication_nutrition,
            if (snap.isLiveInGame) snap.hungerPct ?: 0f else 0f,
            snap.formattedPercent(snap.hungerPct),
            snap.isLiveInGame,
        )
    }
}

class EnvironmentComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        buildData(type, "SAFE", "SAFE • 20.0°C")

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val snap = WearTelemetryRepository.readLatestSnapshot(applicationContext)
        val cfg = WearTelemetryRepository.readConfig(applicationContext)
        val atmo = snap.formattedAtmosphere()
        val temp = snap.formattedTemp(snap.externalTempC, cfg.useFahrenheit)
        val longText = if (snap.isLiveInGame) "$atmo • $temp" else PlayerTelemetrySnapshot.NO_DATA
        return buildData(request.complicationType, atmo, longText)
    }

    private fun buildData(type: ComplicationType, shortText: String, longText: String): ComplicationData? {
        val tap = launchHudPendingIntent(this, 105)
        val icon = monoIcon(this, R.drawable.ic_complication_env)
        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(
                text = plain(shortText),
                contentDescription = plain("SuitLink Atmosphere $shortText"),
            ).setTitle(plain("ATMO"))
                .setMonochromaticImage(icon)
                .setTapAction(tap)
                .build()
            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(
                text = plain(longText),
                contentDescription = plain("SuitLink Environment $longText"),
            ).setMonochromaticImage(icon)
                .setTapAction(tap)
                .build()
            else -> null
        }
    }
}

class LocationContractComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        buildData(type, "Area18", "Stanton • Area18")

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val snap = WearTelemetryRepository.readLatestSnapshot(applicationContext)
        val longLine = snap.trackedContract?.objectiveText?.takeIf { snap.isLiveInGame }
            ?: snap.formattedLocationLine()
        val shortLine = (snap.locationLocal ?: snap.locationSystem)
            ?.takeIf { snap.isLiveInGame }
            ?: PlayerTelemetrySnapshot.NO_DATA
        return buildData(request.complicationType, shortLine, longLine)
    }

    private fun buildData(type: ComplicationType, shortText: String, longText: String): ComplicationData? {
        val tap = launchHudPendingIntent(this, 106)
        val icon = monoIcon(this, R.drawable.ic_complication_location)
        return when (type) {
            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(
                text = plain(longText),
                contentDescription = plain("SuitLink Location $longText"),
            ).setMonochromaticImage(icon)
                .setTapAction(tap)
                .build()
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(
                text = plain(shortText),
                contentDescription = plain("SuitLink Location $shortText"),
            ).setMonochromaticImage(icon)
                .setTapAction(tap)
                .build()
            else -> null
        }
    }
}

internal fun formatCompactUec(uecBalance: Long?, isLiveInGame: Boolean): String {
    if (!isLiveInGame || uecBalance == null || uecBalance <= 0L) return PlayerTelemetrySnapshot.NO_DATA
    return when {
        uecBalance < 1_000L -> "$uecBalance"
        uecBalance < 1_000_000L -> String.format(Locale.US, "%.1fK", uecBalance / 1_000.0).replace(".0K", "K")
        uecBalance < 1_000_000_000L -> String.format(Locale.US, "%.1fM", uecBalance / 1_000_000.0).replace(".0M", "M")
        else -> String.format(Locale.US, "%.2fB", uecBalance / 1_000_000_000.0).replace(".00B", "B")
    }
}

private fun buildRangedOrShortComplication(
    context: Context,
    requestCode: Int,
    type: ComplicationType,
    shortTitle: String,
    longDesc: String,
    drawableRes: Int,
    value: Float?,
    min: Float,
    max: Float,
    label: String,
    live: Boolean,
    supportGoalProgress: Boolean = false,
): ComplicationData? {
    val tap = launchHudPendingIntent(context, requestCode)
    val icon = monoIcon(context, drawableRes)
    val safeValue = if (live && value != null) value.coerceIn(min, max) else min
    return when (type) {
        ComplicationType.RANGED_VALUE -> RangedValueComplicationData.Builder(
            value = safeValue,
            min = min,
            max = max,
            contentDescription = plain("$longDesc $label"),
        ).setText(plain(label))
            .setTitle(plain(shortTitle))
            .setMonochromaticImage(icon)
            .setTapAction(tap)
            .build()
        ComplicationType.GOAL_PROGRESS -> if (supportGoalProgress) {
            GoalProgressComplicationData.Builder(
                value = safeValue.coerceAtLeast(0f),
                targetValue = max.coerceAtLeast(1f),
                contentDescription = plain("$longDesc $label"),
            ).setText(plain(label))
                .setTitle(plain(shortTitle))
                .setMonochromaticImage(icon)
                .setTapAction(tap)
                .build()
        } else {
            null
        }
        ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(
            text = plain(label),
            contentDescription = plain("$longDesc $label"),
        ).setTitle(plain(shortTitle))
            .setMonochromaticImage(icon)
            .setTapAction(tap)
            .build()
        else -> null
    }
}

class PlayerStatusComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        buildData(type, "SUITLINK // ACTIVE")

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val snap = WearTelemetryRepository.readLatestSnapshot(applicationContext)
        val lastKnown = WearTelemetryRepository.readLastKnownPlayerName(applicationContext)
        val rawName = snap.playerName?.trim()?.takeIf { it.isNotEmpty() }
            ?: lastKnown?.trim()?.takeIf { it.isNotEmpty() }
            ?: "SUITLINK"
        val handle = rawName.uppercase(Locale.US).take(12)
        val status = snap.formattedConnectionStatus()
        return buildData(request.complicationType, "$handle // $status")
    }

    private fun buildData(type: ComplicationType, text: String): ComplicationData? {
        val tap = launchHudPendingIntent(this, 108)
        val icon = monoIcon(this, R.drawable.ic_complication_player)
        return when (type) {
            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(
                text = plain(text),
                contentDescription = plain("SuitLink Pilot Status $text"),
            ).setMonochromaticImage(icon)
                .setTapAction(tap)
                .build()
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(
                text = plain(text),
                contentDescription = plain("SuitLink Pilot Status $text"),
            ).setMonochromaticImage(icon)
                .setTapAction(tap)
                .build()
            else -> null
        }
    }
}

class BodyTempComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        buildRangedOrShortComplication(
            this, 109, type, "BODY", "SuitLink Body Temp",
            R.drawable.ic_complication_body_temp, 37f, 30f, 45f, "37.0°C", true,
        )

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val snap = WearTelemetryRepository.readLatestSnapshot(applicationContext)
        val cfg = WearTelemetryRepository.readConfig(applicationContext)
        return buildRangedOrShortComplication(
            this, 109, request.complicationType, "BODY", "SuitLink Body Temp",
            R.drawable.ic_complication_body_temp,
            snap.bodyTempC, 30f, 45f,
            snap.formattedTemp(snap.bodyTempC, cfg.useFahrenheit),
            snap.isLiveInGame,
        )
    }
}

class ExternalTempComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        buildRangedOrShortComplication(
            this, 110, type, "EXT", "SuitLink External Temp",
            R.drawable.ic_complication_ext_temp, 20f, -100f, 150f, "20.0°C", true,
        )

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val snap = WearTelemetryRepository.readLatestSnapshot(applicationContext)
        val cfg = WearTelemetryRepository.readConfig(applicationContext)
        return buildRangedOrShortComplication(
            this, 110, request.complicationType, "EXT", "SuitLink External Temp",
            R.drawable.ic_complication_ext_temp,
            snap.externalTempC, -100f, 150f,
            snap.formattedTemp(snap.externalTempC, cfg.useFahrenheit),
            snap.isLiveInGame,
        )
    }
}

class RadiationComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        buildRangedOrShortComplication(
            this, 111, type, "RAD", "SuitLink Radiation",
            R.drawable.ic_complication_radiation, 0.02f, 0f, 2f, "0.02 R/s", true,
        )

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val snap = WearTelemetryRepository.readLatestSnapshot(applicationContext)
        return buildRangedOrShortComplication(
            this, 111, request.complicationType, "RAD", "SuitLink Radiation",
            R.drawable.ic_complication_radiation,
            snap.ambientRadiationRate, 0f, 2f,
            snap.formattedRadiation(),
            snap.isLiveInGame,
        )
    }
}

class PressureComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        buildRangedOrShortComplication(
            this, 112, type, "PRES", "SuitLink Pressure",
            R.drawable.ic_complication_pressure, 1013f, 0f, 2000f, "1013 hPa", true,
        )

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val snap = WearTelemetryRepository.readLatestSnapshot(applicationContext)
        return buildRangedOrShortComplication(
            this, 112, request.complicationType, "PRES", "SuitLink Pressure",
            R.drawable.ic_complication_pressure,
            snap.pressureHpa?.toFloat(), 0f, 2000f,
            snap.formattedPressure(),
            snap.isLiveInGame,
        )
    }
}

class GravityComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        buildRangedOrShortComplication(
            this, 113, type, "GRAV", "SuitLink Gravity",
            R.drawable.ic_complication_gravity, 1.0f, 0f, 3f, "1.00 G", true,
        )

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val snap = WearTelemetryRepository.readLatestSnapshot(applicationContext)
        return buildRangedOrShortComplication(
            this, 113, request.complicationType, "GRAV", "SuitLink Gravity",
            R.drawable.ic_complication_gravity,
            snap.gravityG, 0f, 3f,
            snap.formattedGravity(),
            snap.isLiveInGame,
        )
    }
}

class IntoxicationComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        buildRangedOrShortComplication(
            this, 114, type, "TOX", "SuitLink Intoxication",
            R.drawable.ic_complication_intoxication, 0f, 0f, 3f, "SOBER", true,
        )

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val snap = WearTelemetryRepository.readLatestSnapshot(applicationContext)
        val label = if (snap.isLiveInGame) snap.intoxicationLevel?.label ?: PlayerTelemetrySnapshot.NO_DATA else PlayerTelemetrySnapshot.NO_DATA
        return buildRangedOrShortComplication(
            this, 114, request.complicationType, "TOX", "SuitLink Intoxication",
            R.drawable.ic_complication_intoxication,
            snap.intoxicationLevel?.code?.toFloat(), 0f, 3f,
            label,
            snap.isLiveInGame,
        )
    }
}

class CrimeStatComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        buildRangedOrShortComplication(
            this, 115, type, "CS", "SuitLink CrimeStat",
            R.drawable.ic_complication_crimestat, 0f, 0f, 5f, "CLEAN", true,
            supportGoalProgress = true,
        )

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val snap = WearTelemetryRepository.readLatestSnapshot(applicationContext)
        return buildRangedOrShortComplication(
            this, 115, request.complicationType, "CS", "SuitLink CrimeStat",
            R.drawable.ic_complication_crimestat,
            snap.crimeStat?.toFloat(), 0f, 5f,
            snap.formattedCrimeStat(),
            snap.isLiveInGame,
            supportGoalProgress = true,
        )
    }
}

class JurisdictionComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        buildData(type, "ARMISTICE", "ArcCorp • ARMISTICE")

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val snap = WearTelemetryRepository.readLatestSnapshot(applicationContext)
        if (!snap.isLiveInGame) return buildData(request.complicationType, PlayerTelemetrySnapshot.NO_DATA, PlayerTelemetrySnapshot.NO_DATA)
        val zone = when (snap.armisticeZone) {
            true -> "ARMISTICE"
            false -> "OPEN"
            null -> null
        }
        val jurisdiction = snap.jurisdiction?.trim()?.takeIf { it.isNotEmpty() }
        val shortText = zone ?: jurisdiction ?: PlayerTelemetrySnapshot.NO_DATA
        val longText = listOfNotNull(jurisdiction, zone).joinToString(" • ").ifEmpty { PlayerTelemetrySnapshot.NO_DATA }
        return buildData(request.complicationType, shortText, longText)
    }

    private fun buildData(type: ComplicationType, shortText: String, longText: String): ComplicationData? {
        val tap = launchHudPendingIntent(this, 116)
        val icon = monoIcon(this, R.drawable.ic_complication_jurisdiction)
        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(
                text = plain(shortText),
                contentDescription = plain("SuitLink Jurisdiction $shortText"),
            ).setTitle(plain("LAW"))
                .setMonochromaticImage(icon)
                .setTapAction(tap)
                .build()
            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(
                text = plain(longText),
                contentDescription = plain("SuitLink Jurisdiction $longText"),
            ).setMonochromaticImage(icon)
                .setTapAction(tap)
                .build()
            else -> null
        }
    }
}

class UecBalanceComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        buildData(type, "820.8K", "820,817 aUEC")

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val snap = WearTelemetryRepository.readLatestSnapshot(applicationContext)
        return buildData(
            request.complicationType,
            formatCompactUec(snap.uecBalance, snap.isLiveInGame),
            snap.formattedUec(),
        )
    }

    private fun buildData(type: ComplicationType, shortText: String, longText: String): ComplicationData? {
        val tap = launchHudPendingIntent(this, 117)
        val icon = monoIcon(this, R.drawable.ic_complication_uec)
        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(
                text = plain(shortText),
                contentDescription = plain("SuitLink aUEC Balance $longText"),
            ).setTitle(plain("aUEC"))
                .setMonochromaticImage(icon)
                .setTapAction(tap)
                .build()
            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(
                text = plain(longText),
                contentDescription = plain("SuitLink aUEC Balance $longText"),
            ).setMonochromaticImage(icon)
                .setTapAction(tap)
                .build()
            else -> null
        }
    }
}

class LocomotionComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? = buildData(type, "ON FOOT")

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val snap = WearTelemetryRepository.readLatestSnapshot(applicationContext)
        val text = if (!snap.isLiveInGame) {
            PlayerTelemetrySnapshot.NO_DATA
        } else {
            when (snap.locomotion) {
                LocomotionState.ON_FOOT -> "ON FOOT"
                LocomotionState.EVA -> "EVA"
                LocomotionState.SEATED -> "SEATED"
                LocomotionState.UNKNOWN -> PlayerTelemetrySnapshot.NO_DATA
            }
        }
        return buildData(request.complicationType, text)
    }

    private fun buildData(type: ComplicationType, text: String): ComplicationData? {
        if (type != ComplicationType.SHORT_TEXT) return null
        return ShortTextComplicationData.Builder(
            text = plain(text),
            contentDescription = plain("SuitLink Posture $text"),
        ).setTitle(plain("MODE"))
            .setMonochromaticImage(monoIcon(this, R.drawable.ic_complication_posture))
            .setTapAction(launchHudPendingIntent(this, 118))
            .build()
    }
}

class TrackedContractComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        buildData(type, "1/2", "Priority Cargo • 1/2", 1f, 2f)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val snap = WearTelemetryRepository.readLatestSnapshot(applicationContext)
        val contract = snap.trackedContract?.takeIf { snap.isLiveInGame }
            ?: return buildData(request.complicationType, PlayerTelemetrySnapshot.NO_DATA, PlayerTelemetrySnapshot.NO_DATA, 0f, 1f)
        val shortText = if (contract.objectivesTotal > 0) {
            "${contract.objectivesCompleted}/${contract.objectivesTotal}"
        } else {
            contract.title.trim().take(10).ifEmpty { PlayerTelemetrySnapshot.NO_DATA }
        }
        val objective = contract.objectiveText?.takeIf { it.isNotBlank() }
        val longText = when {
            contract.objectivesTotal > 0 -> "${contract.title} • ${contract.objectivesCompleted}/${contract.objectivesTotal}"
            objective != null -> objective
            else -> contract.title
        }
        val target = contract.objectivesTotal.coerceAtLeast(1).toFloat()
        val value = contract.objectivesCompleted.toFloat().coerceIn(0f, target)
        return buildData(request.complicationType, shortText, longText, value, target)
    }

    private fun buildData(
        type: ComplicationType,
        shortText: String,
        longText: String,
        value: Float,
        target: Float,
    ): ComplicationData? {
        val tap = launchHudPendingIntent(this, 119)
        val icon = monoIcon(this, R.drawable.ic_complication_contract)
        return when (type) {
            ComplicationType.GOAL_PROGRESS -> GoalProgressComplicationData.Builder(
                value = value,
                targetValue = target,
                contentDescription = plain("SuitLink Contract $longText"),
            ).setText(plain(shortText))
                .setTitle(plain("OBJ"))
                .setMonochromaticImage(icon)
                .setTapAction(tap)
                .build()
            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(
                text = plain(longText),
                contentDescription = plain("SuitLink Contract $longText"),
            ).setMonochromaticImage(icon)
                .setTapAction(tap)
                .build()
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(
                text = plain(shortText),
                contentDescription = plain("SuitLink Contract $longText"),
            ).setTitle(plain("OBJ"))
                .setMonochromaticImage(icon)
                .setTapAction(tap)
                .build()
            else -> null
        }
    }
}
