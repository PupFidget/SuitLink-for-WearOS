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
import com.unofficial.mobiglas.protocol.PlayerTelemetrySnapshot
import com.unofficial.mobiglas.wear.MainActivity
import com.unofficial.mobiglas.wear.R
import com.unofficial.mobiglas.wear.data.WearTelemetryRepository
import java.util.Locale
import kotlin.math.abs

/**
 * Throttles watch face complication refreshes to protect watch battery:
 * - Normal updates capped at once every 20 seconds (only when values materially change)
 * - Critical hazard / connection transitions debounced to 2 seconds
 */
object ComplicationRefreshCoordinator {

    private var lastPushMs: Long = 0L
    private var lastPushed: PlayerTelemetrySnapshot? = null

    private val providerClasses = listOf(
        HealthComplicationService::class.java,
        BloodOxygenComplicationService::class.java,
        HeartRateComplicationService::class.java,
        HydrationComplicationService::class.java,
        NutritionComplicationService::class.java,
        EnvironmentComplicationService::class.java,
        LocationContractComplicationService::class.java,
        PlayerStatusComplicationService::class.java,
    )

    fun maybeRequestRefresh(context: Context, snapshot: PlayerTelemetrySnapshot) {
        val now = System.currentTimeMillis()
        val prev = lastPushed
        val critical = prev == null ||
            prev.connectionState != snapshot.connectionState ||
            prev.playerName != snapshot.playerName ||
            prev.isCriticalHealth != snapshot.isCriticalHealth ||
            prev.isHazardAtmosphere != snapshot.isHazardAtmosphere ||
            prev.isHighRadiation != snapshot.isHighRadiation ||
            prev.trackedContract != snapshot.trackedContract

        val minInterval = if (critical) 2_000L else 20_000L
        if (now - lastPushMs < minInterval) return
        if (prev != null && !critical && !changedEnoughForComplications(prev, snapshot)) return

        lastPushMs = now
        lastPushed = snapshot

        val appCtx = context.applicationContext
        providerClasses.forEach { clazz ->
            ComplicationDataSourceUpdateRequester
                .create(appCtx, ComponentName(appCtx, clazz))
                .requestUpdateAll()
        }
    }

    private fun changedEnoughForComplications(
        a: PlayerTelemetrySnapshot,
        b: PlayerTelemetrySnapshot,
    ): Boolean {
        return pctDelta(a.healthPct, b.healthPct) >= 2f ||
            pctDelta(a.bloodOxygenPct, b.bloodOxygenPct) >= 2f ||
            pctDelta(a.thirstPct, b.thirstPct) >= 2f ||
            pctDelta(a.hungerPct, b.hungerPct) >= 2f ||
            a.heartRateBpm != b.heartRateBpm ||
            a.locationLocal != b.locationLocal ||
            a.breathableAtmosphere != b.breathableAtmosphere
    }

    private fun pctDelta(a: Float?, b: Float?): Float {
        if (a == null && b == null) return 0f
        if (a == null || b == null) return 100f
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
