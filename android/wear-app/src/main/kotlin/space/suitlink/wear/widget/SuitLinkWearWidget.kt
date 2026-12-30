package space.suitlink.wear.widget

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.remote.creation.compose.action.rememberPendingIntentAction
import androidx.compose.remote.creation.compose.layout.RemoteAlignment
import androidx.compose.remote.creation.compose.layout.RemoteArrangement
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.layout.RemoteContentScale
import androidx.compose.remote.creation.compose.layout.RemoteImage
import androidx.compose.remote.creation.compose.layout.RemoteRow
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.basicMarquee
import androidx.compose.remote.creation.compose.modifier.border
import androidx.compose.remote.creation.compose.modifier.clickable
import androidx.compose.remote.creation.compose.modifier.clip
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.fillMaxWidth
import androidx.compose.remote.creation.compose.modifier.height
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.shapes.RemoteRoundedCornerShape
import androidx.compose.remote.creation.compose.state.RemoteImageBitmap
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.state.rsp
import androidx.compose.remote.creation.compose.text.RemoteFontWeight
import androidx.compose.remote.creation.compose.text.RemoteTextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.glance.wear.AssociateWithGlanceWearWidget
import androidx.glance.wear.GlanceWearWidget
import androidx.glance.wear.GlanceWearWidgetService
import androidx.glance.wear.WearWidgetData
import androidx.glance.wear.WearWidgetDocument
import androidx.glance.wear.core.ContainerInfo
import androidx.glance.wear.core.WearWidgetParams
import androidx.glance.wear.tooling.preview.RectangularAllWidgetPreviewParams
import androidx.glance.wear.tooling.preview.RoundAllWidgetPreviewParams
import androidx.glance.wear.tooling.preview.SquircleAllWidgetPreviewParams
import androidx.glance.wear.tooling.preview.WearWidgetPreview
import androidx.wear.compose.remote.material3.RemoteLinearProgressIndicator
import androidx.wear.compose.remote.material3.RemoteProgressIndicatorDefaults
import androidx.wear.compose.remote.material3.RemoteText
import androidx.wear.tiles.TileService
import kotlinx.coroutines.CancellationException
import space.suitlink.protocol.AlertConfig
import space.suitlink.protocol.SuitLinkConfig
import space.suitlink.protocol.PlayerTelemetrySnapshot
import space.suitlink.wear.MainActivity
import space.suitlink.wear.complications.formatShortSystemName
import space.suitlink.wear.data.WearTelemetryRepository
import space.suitlink.wear.ui.SuitLinkPalette
import space.suitlink.wear.ui.suitLinkPaletteFor
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal fun formatWidgetLocationText(snapshot: PlayerTelemetrySnapshot): String {
    if (!snapshot.isLiveInGame) return PlayerTelemetrySnapshot.NO_DATA
    val local = snapshot.locationLocal?.trim()?.takeIf { it.isNotEmpty() }
    val system = formatShortSystemName(snapshot.locationSystem)
    return (local ?: system ?: PlayerTelemetrySnapshot.NO_DATA).uppercase()
}

@SuppressLint("RestrictedApi")
private fun RemoteModifier.locationMarquee(): RemoteModifier =
    basicMarquee(
        iterations = Int.MAX_VALUE,
        repeatDelayMillis = 1500f,
        initialDelayMillis = 1200f,
        spacing = 24f,
        velocity = 22f,
    )

/**
 * Pure-Kotlin ARGB_8888 pixel-buffer generator for the SuitLink widget backdrop
 * (`#000000` outer canvas + radial gradient + radially fading dot-matrix grid).
 * Contains zero `android.graphics.*` calls so JVM unit tests can verify theme tinting directly.
 */
internal fun renderWidgetBackdropPixels(
    width: Int = 464,
    height: Int = 288,
    radialCenterArgb: Int,
    radialMidArgb: Int,
    dotColorArgb: Int,
    density: Float = 2f,
): IntArray {
    if (width <= 0 || height <= 0) return IntArray(0)
    val pixels = IntArray(width * height)
    val cx = width / 2f
    val cy = height / 2f
    val rMax = (hypot(cx, cy) * 0.96f).coerceAtLeast(1f)

    val cR = (radialCenterArgb ushr 16) and 0xFF
    val cG = (radialCenterArgb ushr 8) and 0xFF
    val cB = radialCenterArgb and 0xFF

    val mR = (radialMidArgb ushr 16) and 0xFF
    val mG = (radialMidArgb ushr 8) and 0xFF
    val mB = radialMidArgb and 0xFF

    for (y in 0 until height) {
        val dy = y + 0.5f - cy
        val rowOffset = y * width
        for (x in 0 until width) {
            val dx = x + 0.5f - cx
            val t = (hypot(dx, dy) / rMax).coerceIn(0f, 1f)
            val r: Int
            val g: Int
            val b: Int
            if (t <= 0.70f) {
                val f = t / 0.70f
                r = (cR + (mR - cR) * f).roundToInt().coerceIn(0, 255)
                g = (cG + (mG - cG) * f).roundToInt().coerceIn(0, 255)
                b = (cB + (mB - cB) * f).roundToInt().coerceIn(0, 255)
            } else {
                val f = (t - 0.70f) / 0.30f
                r = (mR * (1f - f)).roundToInt().coerceIn(0, 255)
                g = (mG * (1f - f)).roundToInt().coerceIn(0, 255)
                b = (mB * (1f - f)).roundToInt().coerceIn(0, 255)
            }
            pixels[rowOffset + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    val safeDensity = density.coerceAtLeast(0.5f)
    val pitch = 8f * safeDensity
    val dotRadius = 0.72f * safeDensity
    val dA = ((dotColorArgb ushr 24) and 0xFF) / 255f
    val dR = (dotColorArgb ushr 16) and 0xFF
    val dG = (dotColorArgb ushr 8) and 0xFF
    val dB = dotColorArgb and 0xFF

    val maxStepsX = ceil(cx / pitch).toInt()
    val maxStepsY = ceil(cy / pitch).toInt()

    for (iy in -maxStepsY..maxStepsY) {
        val dy = iy * pitch
        val dotY = cy + dy
        for (ix in -maxStepsX..maxStepsX) {
            val dx = ix * pitch
            val dist = hypot(dx, dy)
            if (dist >= rMax) continue
            val fade = widgetDotFadeAlpha(dist / rMax)
            if (fade <= 0.01f) continue
            val dotX = cx + dx
            val yStart = max(0, floor(dotY - dotRadius - 0.5f).toInt())
            val yEnd = min(height - 1, ceil(dotY + dotRadius + 0.5f).toInt())
            val xStart = max(0, floor(dotX - dotRadius - 0.5f).toInt())
            val xEnd = min(width - 1, ceil(dotX + dotRadius + 0.5f).toInt())
            for (py in yStart..yEnd) {
                val rowOffset = py * width
                val pdy = py + 0.5f - dotY
                for (px in xStart..xEnd) {
                    val pdx = px + 0.5f - dotX
                    val cov = (dotRadius + 0.5f - hypot(pdx, pdy)).coerceIn(0f, 1f)
                    if (cov <= 0f) continue
                    val alpha = (fade * cov * dA).coerceIn(0f, 1f)
                    val idx = rowOffset + px
                    val bg = pixels[idx]
                    val bgR = (bg ushr 16) and 0xFF
                    val bgG = (bg ushr 8) and 0xFF
                    val bgB = bg and 0xFF
                    val outR = (bgR + (dR - bgR) * alpha).roundToInt().coerceIn(0, 255)
                    val outG = (bgG + (dG - bgG) * alpha).roundToInt().coerceIn(0, 255)
                    val outB = (bgB + (dB - bgB) * alpha).roundToInt().coerceIn(0, 255)
                    pixels[idx] = (0xFF shl 24) or (outR shl 16) or (outG shl 8) or outB
                }
            }
        }
    }

    return pixels
}

private fun widgetDotFadeAlpha(t: Float): Float = when {
    t <= 0.55f -> 0.16f + (0.24f - 0.16f) * (t / 0.55f)
    t <= 0.63f -> 0.24f + (1.00f - 0.24f) * ((t - 0.55f) / 0.08f)
    t <= 0.79f -> 1.00f + (0.72f - 1.00f) * ((t - 0.63f) / 0.16f)
    t <= 0.87f -> 0.72f + (0.33f - 0.72f) * ((t - 0.79f) / 0.08f)
    t <= 0.95f -> 0.33f + (0.14f - 0.33f) * ((t - 0.87f) / 0.08f)
    t < 1.00f -> 0.14f * (1f - (t - 0.95f) / 0.05f)
    else -> 0f
}

@AssociateWithGlanceWearWidget(SuitLinkWearWidget::class)
class SuitLinkWearWidgetService : GlanceWearWidgetService() {
    override val widget: GlanceWearWidget = SuitLinkWearWidget()
}

class SuitLinkWearWidget : GlanceWearWidget() {

    override suspend fun provideWidgetData(
        context: Context,
        params: WearWidgetParams,
    ): WearWidgetData {
        val snapshot = WearTelemetryRepository.readLatestSnapshot(context)
        val config = WearTelemetryRepository.readConfig(context)
        val palette = suitLinkPaletteFor(config)
        val lastPlayerName = WearTelemetryRepository.readLastKnownPlayerName(context)
        val isLarge = params.containerType == ContainerInfo.CONTAINER_TYPE_LARGE
        val bgBitmap: ImageBitmap = getCachedBackgroundBitmap(palette)

        return WearWidgetDocument(
            background = {
                RemoteImage(
                    bitmap = RemoteImageBitmap(bgBitmap),
                    contentDescription = null,
                    modifier = RemoteModifier.fillMaxSize(),
                    contentScale = RemoteContentScale.Crop,
                )
            },
        ) {
            SuitLinkWidgetContent(
                isLarge = isLarge,
                snapshot = snapshot,
                palette = palette,
                fallbackPlayerName = lastPlayerName,
                oxygenDangerPct = config.alertConfig.oxygenDangerPct,
            )
        }
    }

    companion object {
        private data class WidgetBackdropKey(
            val radialCenterArgb: Int,
            val radialMidArgb: Int,
            val dotColorArgb: Int,
        )

        private const val MAX_WIDGET_BACKDROP_CACHE = 6
        private val backdropCache = object : LinkedHashMap<WidgetBackdropKey, ImageBitmap>(
            MAX_WIDGET_BACKDROP_CACHE,
            0.75f,
            true,
        ) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<WidgetBackdropKey, ImageBitmap>?,
            ): Boolean = size > MAX_WIDGET_BACKDROP_CACHE
        }

        private fun getCachedBackgroundBitmap(palette: SuitLinkPalette): ImageBitmap {
            val key = WidgetBackdropKey(
                radialCenterArgb = palette.radialCenter.toArgb(),
                radialMidArgb = palette.radialMid.toArgb(),
                dotColorArgb = palette.dotColor.toArgb(),
            )
            synchronized(backdropCache) {
                backdropCache[key]?.let { return it }
            }
            val pixels = renderWidgetBackdropPixels(
                width = 464,
                height = 288,
                radialCenterArgb = key.radialCenterArgb,
                radialMidArgb = key.radialMidArgb,
                dotColorArgb = key.dotColorArgb,
                density = 2f,
            )
            val bitmap = Bitmap.createBitmap(pixels, 464, 288, Bitmap.Config.ARGB_8888).asImageBitmap()
            synchronized(backdropCache) {
                backdropCache[key] = bitmap
            }
            return bitmap
        }
    }
}

/**
 * Thread-safe refresh throttle for GlanceWearWidget so background telemetry,
 * bridge heartbeats, and node churn never trigger redundant widget rebuilds.
 */
object WidgetRefreshCoordinator {
    const val CRITICAL_COOLDOWN_MS = 2_000L
    const val ROUTINE_COOLDOWN_MS = 15_000L

    private var lastPushMs: Long = 0L
    private var lastPushed: PlayerTelemetrySnapshot? = null

    fun shouldRefreshWidget(
        prev: PlayerTelemetrySnapshot?,
        next: PlayerTelemetrySnapshot,
        lastPushMs: Long,
        nowMs: Long,
    ): Boolean {
        if (prev == null) return true
        val critical = prev.connectionState != next.connectionState ||
            prev.isCriticalHealth != next.isCriticalHealth ||
            prev.isHazardAtmosphere != next.isHazardAtmosphere
        val minWait = if (critical) CRITICAL_COOLDOWN_MS else ROUTINE_COOLDOWN_MS
        if (nowMs - lastPushMs < minWait) return false
        if (critical) return true

        return pctDelta(prev.healthPct, next.healthPct) >= 2f ||
            pctDelta(prev.bloodOxygenPct, next.bloodOxygenPct) >= 2f ||
            prev.breathableAtmosphere != next.breathableAtmosphere ||
            floatDelta(prev.externalTempC, next.externalTempC) >= 1f ||
            prev.locationLocal != next.locationLocal ||
            prev.locationSystem != next.locationSystem ||
            prev.playerName != next.playerName
    }

    @Synchronized
    private fun claimRefreshIfDue(
        snapshot: PlayerTelemetrySnapshot,
        force: Boolean,
        nowMs: Long,
    ): Boolean {
        if (!force && !shouldRefreshWidget(lastPushed, snapshot, lastPushMs, nowMs)) return false
        if (force && (nowMs - lastPushMs) < CRITICAL_COOLDOWN_MS) return false
        lastPushMs = nowMs
        lastPushed = snapshot
        return true
    }

    suspend fun maybeRequestRefresh(
        context: Context,
        snapshot: PlayerTelemetrySnapshot,
        force: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (!claimRefreshIfDue(snapshot, force, nowMs)) return
        runCatching { SuitLinkWearWidget().triggerUpdateAll(context.applicationContext) }
    }

    suspend fun refreshOnConfigChange(context: Context) {
        val appCtx = context.applicationContext
        try {
            SuitLinkWearWidget().triggerUpdateAll(appCtx)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
        }
        try {
            TileService.getUpdater(appCtx).requestUpdate(SuitLinkLegacyTileService::class.java)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
        }
    }

    @Synchronized
    internal fun resetForTesting() {
        lastPushMs = 0L
        lastPushed = null
    }

    private fun pctDelta(a: Float?, b: Float?): Float {
        if (a == null && b == null) return 0f
        if (a == null || b == null) return 100f
        if (a.isFinite() != b.isFinite()) return 100f
        if (!a.isFinite() && !b.isFinite()) return 0f
        return abs(a - b)
    }

    private fun floatDelta(a: Float?, b: Float?): Float {
        if (a == null && b == null) return 0f
        if (a == null || b == null) return Float.MAX_VALUE
        if (a.isFinite() != b.isFinite()) return Float.MAX_VALUE
        if (!a.isFinite() && !b.isFinite()) return 0f
        return abs(a - b)
    }
}

@RemoteComposable
@Composable
private fun SuitLinkWidgetContent(
    isLarge: Boolean,
    snapshot: PlayerTelemetrySnapshot,
    palette: SuitLinkPalette,
    fallbackPlayerName: String?,
    oxygenDangerPct: Int = AlertConfig().oxygenDangerPct,
) {
    val openApp = rememberPendingIntentAction { ctx ->
        PendingIntent.getActivity(
            ctx,
            301,
            Intent(ctx, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_TARGET_PAGE, MainActivity.PAGE_PHYSICAL)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
    val openLocation = rememberPendingIntentAction { ctx ->
        PendingIntent.getActivity(
            ctx,
            302,
            Intent(ctx, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_TARGET_PAGE, MainActivity.PAGE_LOCATION)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    val accent = palette.accent
    val secondary = palette.accentSecondary
    val podFill = palette.podFill.copy(alpha = 0.85f)
    val podBorder = palette.podBorder
    val trackColor = palette.trackArc
    val safeColor = palette.safe
    val hazardColor = palette.hazard
    val textPrimary = palette.textPrimary
    val textSecondary = palette.textSecondary
    val textMuted = palette.textMuted
    val extTemp = snapshot.externalTempC
    val extTempColor = when {
        !snapshot.isLiveInGame || extTemp == null || !extTemp.isFinite() -> textMuted
        extTemp < -20f -> palette.cold
        extTemp > 60f -> palette.hazard
        extTemp > 40f -> palette.warning
        else -> palette.textHero
    }

    val hpPct = if (snapshot.isLiveInGame) {
        snapshot.healthPct?.takeIf { it.isFinite() }?.coerceIn(0f, 100f)?.div(100f) ?: 0f
    } else {
        0f
    }
    val o2Value = snapshot.bloodOxygenPct
    val o2Pct = if (snapshot.isLiveInGame) {
        o2Value?.takeIf { it.isFinite() }?.coerceIn(0f, 100f)?.div(100f) ?: 0f
    } else {
        0f
    }
    val isLowOxygen = snapshot.isLiveInGame &&
        o2Value != null &&
        o2Value.isFinite() &&
        o2Value <= oxygenDangerPct
    val hpColor = if (snapshot.isCriticalHealth) hazardColor else textPrimary
    val hpBarColor = if (snapshot.isCriticalHealth) hazardColor else accent
    val o2Color = if (isLowOxygen) hazardColor else textPrimary
    val o2BarColor = if (isLowOxygen) hazardColor else accent
    val o2BorderColor = if (isLowOxygen) hazardColor else podBorder
    val atmoColor = when {
        !snapshot.isLiveInGame || snapshot.breathableAtmosphere == null -> textMuted
        snapshot.isHazardAtmosphere -> hazardColor
        else -> safeColor
    }

    val handle = (snapshot.playerName ?: fallbackPlayerName)
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.uppercase()
        ?.take(12)
        ?: "SUITLINK"
    val footerLine = "$handle // ${snapshot.formattedConnectionStatus()}"
    val locationText = formatWidgetLocationText(snapshot)
    val podShape = RemoteRoundedCornerShape(10.rdp)
    val pillShape = RemoteRoundedCornerShape(8.rdp)

    RemoteColumn(
        modifier = RemoteModifier
            .fillMaxSize()
            .clickable(openApp)
            .padding(if (isLarge) 10.rdp else 6.rdp),
        verticalArrangement = RemoteArrangement.spacedBy(
            if (isLarge) 6.rdp else 4.rdp,
            RemoteAlignment.CenterVertically,
        ),
        horizontalAlignment = RemoteAlignment.CenterHorizontally,
    ) {
        RemoteText(
            text = (if (snapshot.isLiveInGame) "SUITLINK // BIO STATUS" else "SUITLINK // OFFLINE").rs,
            color = secondary.rc,
            fontSize = 10.rsp,
            fontWeight = RemoteFontWeight.Bold,
        )

        RemoteRow(
            modifier = RemoteModifier.fillMaxWidth(),
            horizontalArrangement = RemoteArrangement.spacedBy(6.rdp),
            verticalAlignment = RemoteAlignment.CenterVertically,
        ) {
            RemoteColumn(
                modifier = RemoteModifier
                    .weight(1f.rf)
                    .clip(podShape)
                    .background(podFill.rc)
                    .border(1.rdp, (if (snapshot.isCriticalHealth) hazardColor else podBorder).rc, podShape)
                    .padding(horizontal = 8.rdp, vertical = if (isLarge) 6.rdp else 4.rdp),
                verticalArrangement = RemoteArrangement.spacedBy(2.rdp),
                horizontalAlignment = RemoteAlignment.CenterHorizontally,
            ) {
                RemoteBox(
                    modifier = RemoteModifier.height(11.rdp),
                    contentAlignment = RemoteAlignment.Center,
                ) {
                    RemoteText(
                        text = "HEALTH".rs,
                        color = textSecondary.rc,
                        fontSize = 8.rsp,
                        fontWeight = RemoteFontWeight.Bold,
                    )
                }
                RemoteText(
                    text = snapshot.formattedPercent(snapshot.healthPct).rs,
                    color = hpColor.rc,
                    fontSize = if (isLarge) 15.rsp else 13.rsp,
                    fontWeight = RemoteFontWeight.Bold,
                )
                RemoteLinearProgressIndicator(
                    progress = hpPct.rf,
                    modifier = RemoteModifier
                        .fillMaxWidth()
                        .height(4.rdp),
                    colors = RemoteProgressIndicatorDefaults.colors(
                        indicatorColor = hpBarColor.rc,
                        trackColor = trackColor.rc,
                    ),
                    strokeWidth = 3.rdp,
                )
            }

            RemoteColumn(
                modifier = RemoteModifier
                    .weight(1f.rf)
                    .clip(podShape)
                    .background(podFill.rc)
                    .border(1.rdp, o2BorderColor.rc, podShape)
                    .padding(horizontal = 8.rdp, vertical = if (isLarge) 6.rdp else 4.rdp),
                verticalArrangement = RemoteArrangement.spacedBy(2.rdp),
                horizontalAlignment = RemoteAlignment.CenterHorizontally,
            ) {
                RemoteBox(
                    modifier = RemoteModifier.height(11.rdp),
                    contentAlignment = RemoteAlignment.Center,
                ) {
                    RemoteText(
                        text = "O₂".rs,
                        color = textSecondary.rc,
                        fontSize = 8.rsp,
                        fontWeight = RemoteFontWeight.Bold,
                    )
                }
                RemoteText(
                    text = snapshot.formattedPercent(snapshot.bloodOxygenPct).rs,
                    color = o2Color.rc,
                    fontSize = if (isLarge) 15.rsp else 13.rsp,
                    fontWeight = RemoteFontWeight.Bold,
                )
                RemoteLinearProgressIndicator(
                    progress = o2Pct.rf,
                    modifier = RemoteModifier
                        .fillMaxWidth()
                        .height(4.rdp),
                    colors = RemoteProgressIndicatorDefaults.colors(
                        indicatorColor = o2BarColor.rc,
                        trackColor = trackColor.rc,
                    ),
                    strokeWidth = 3.rdp,
                )
            }
        }

        if (isLarge) {
            RemoteRow(
                modifier = RemoteModifier
                    .fillMaxWidth()
                    .clip(pillShape)
                    .background(podFill.rc)
                    .border(1.rdp, podBorder.rc, pillShape)
                    .clickable(openLocation)
                    .padding(horizontal = 8.rdp, vertical = 4.rdp),
                horizontalArrangement = RemoteArrangement.Center,
                verticalAlignment = RemoteAlignment.CenterVertically,
            ) {
                RemoteText(
                    text = snapshot.formattedAtmosphere().rs,
                    color = atmoColor.rc,
                    fontSize = 10.rsp,
                    fontWeight = RemoteFontWeight.Bold,
                )
                RemoteText(
                    text = "  •  ".rs,
                    color = textMuted.rc,
                    fontSize = 10.rsp,
                )
                RemoteText(
                    text = snapshot.formattedTemp(snapshot.externalTempC).rs,
                    color = extTempColor.rc,
                    fontSize = 10.rsp,
                    fontWeight = RemoteFontWeight.Bold,
                )
                RemoteText(
                    text = "  •  ".rs,
                    color = textMuted.rc,
                    fontSize = 10.rsp,
                )
                if (locationText.length > 12) {
                    RemoteText(
                        text = locationText.rs,
                        color = textSecondary.rc,
                        fontSize = 10.rsp,
                        fontWeight = RemoteFontWeight.Bold,
                        maxLines = 1,
                        overflow = RemoteTextOverflow.Clip,
                        modifier = RemoteModifier
                            .weight(1f.rf)
                            .locationMarquee(),
                    )
                } else {
                    RemoteText(
                        text = locationText.rs,
                        color = textSecondary.rc,
                        fontSize = 10.rsp,
                        fontWeight = RemoteFontWeight.Bold,
                        maxLines = 1,
                        overflow = RemoteTextOverflow.Ellipsis,
                    )
                }
            }

            RemoteText(
                text = footerLine.rs,
                color = textMuted.rc,
                fontSize = 9.rsp,
                fontWeight = RemoteFontWeight.SemiBold,
            )
        }
    }
}

@Preview
@Composable
private fun SuitLinkWidgetRoundPreview(
    @PreviewParameter(RoundAllWidgetPreviewParams::class) params: WearWidgetParams,
) {
    WearWidgetPreview(widget = SuitLinkWearWidget(), params = params)
}

@Preview
@Composable
private fun SuitLinkWidgetSquirclePreview(
    @PreviewParameter(SquircleAllWidgetPreviewParams::class) params: WearWidgetParams,
) {
    WearWidgetPreview(widget = SuitLinkWearWidget(), params = params)
}

@Preview(
    name = "Widget Preview Asset",
    device = "spec:width=1000dp,height=1000dp,dpi=320",
)
@Composable
private fun SuitLinkWidgetRectangularPreview(
    @PreviewParameter(RectangularAllWidgetPreviewParams::class) params: WearWidgetParams,
) {
    WearWidgetPreview(widget = SuitLinkWearWidget(), params = params)
}
