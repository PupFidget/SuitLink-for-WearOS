package com.unofficial.mobiglas.wear.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import androidx.compose.remote.creation.compose.modifier.border
import androidx.compose.remote.creation.compose.modifier.clickable
import androidx.compose.remote.creation.compose.modifier.clip
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.modifier.fillMaxWidth
import androidx.compose.remote.creation.compose.modifier.padding
import androidx.compose.remote.creation.compose.shapes.RemoteRoundedCornerShape
import androidx.compose.remote.creation.compose.state.RemoteImageBitmap
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.state.rsp
import androidx.compose.remote.creation.compose.text.RemoteFontWeight
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlin.math.abs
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
import com.unofficial.mobiglas.protocol.MobiGlasConfig
import com.unofficial.mobiglas.protocol.PlayerTelemetrySnapshot
import com.unofficial.mobiglas.protocol.ThemePreset
import com.unofficial.mobiglas.wear.MainActivity
import com.unofficial.mobiglas.wear.R
import com.unofficial.mobiglas.wear.data.WearTelemetryRepository

@AssociateWithGlanceWearWidget(MobiGlasWearWidget::class)
class MobiGlasWearWidgetService : GlanceWearWidgetService() {
    override val widget: GlanceWearWidget = MobiGlasWearWidget()
}

class MobiGlasWearWidget : GlanceWearWidget() {

    override suspend fun provideWidgetData(
        context: Context,
        params: WearWidgetParams,
    ): WearWidgetData {
        val snapshot = WearTelemetryRepository.readLatestSnapshot(context)
        val config = WearTelemetryRepository.readConfig(context)
        val lastPlayerName = WearTelemetryRepository.readLastKnownPlayerName(context)
        val isLarge = params.containerType == ContainerInfo.CONTAINER_TYPE_LARGE
        val bgBitmap: ImageBitmap? = getCachedBackgroundBitmap(context)

        return WearWidgetDocument(
            background = {
                if (bgBitmap != null) {
                    RemoteImage(
                        bitmap = RemoteImageBitmap(bgBitmap),
                        contentDescription = null,
                        modifier = RemoteModifier.fillMaxSize(),
                        contentScale = RemoteContentScale.Crop,
                    )
                } else {
                    RemoteBox(
                        modifier = RemoteModifier
                            .fillMaxSize()
                            .background(Color(0xFF000000).rc),
                    )
                }
            },
        ) {
            MobiGlasWidgetContent(
                isLarge = isLarge,
                snapshot = snapshot,
                config = config,
                fallbackPlayerName = lastPlayerName,
            )
        }
    }

    companion object {
        @Volatile
        private var cachedBgBitmap: ImageBitmap? = null

        private fun getCachedBackgroundBitmap(context: Context): ImageBitmap? {
            cachedBgBitmap?.let { return it }
            return synchronized(this) {
                cachedBgBitmap ?: BitmapFactory.decodeResource(
                    context.resources,
                    R.drawable.suitlink_widget_bg,
                )?.asImageBitmap()?.also { cachedBgBitmap = it }
            }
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
        runCatching { MobiGlasWearWidget().triggerUpdateAll(context.applicationContext) }
    }

    @Synchronized
    internal fun resetForTesting() {
        lastPushMs = 0L
        lastPushed = null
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
}

@RemoteComposable
@Composable
private fun MobiGlasWidgetContent(
    isLarge: Boolean,
    snapshot: PlayerTelemetrySnapshot,
    config: MobiGlasConfig,
    fallbackPlayerName: String?,
) {
    val openApp = rememberPendingIntentAction { ctx ->
        PendingIntent.getActivity(
            ctx,
            301,
            Intent(ctx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    val accent = Color(config.activeAccentArgb)
    val secondary = Color(config.themePreset.secondaryHex)
    val podFill = Color(config.themePreset.surfaceHex).copy(alpha = 0.85f)
    val podBorder = if (config.themePreset == ThemePreset.CLASSIC_CYAN && config.customAccentArgb == null) {
        Color(0xFF64BCE0)
    } else {
        accent.copy(alpha = 0.85f)
    }
    val trackColor = when (config.themePreset) {
        ThemePreset.CLASSIC_CYAN -> Color(0xFF172E3B)
        ThemePreset.MICROTECH_FROST -> Color(0xFF172B45)
        ThemePreset.DRAKE_AMBER -> Color(0xFF3B280D)
        ThemePreset.AEGIS_CRIMSON -> Color(0xFF3B1216)
        ThemePreset.MEDIC_EMERALD -> Color(0xFF0D3528)
    }
    val safeColor = Color(config.themePreset.safeHex)
    val hazardColor = Color(config.themePreset.dangerHex)
    val textPrimary = Color(0xFFF2FBFF)
    val textHero = Color(0xFFE6FBFF)
    val textSecondary = Color(0xFFD4ECF6)
    val textMuted = Color(0xFFB8D2DF)

    val hpPct = if (snapshot.isLiveInGame) (snapshot.healthPct ?: 0f).coerceIn(0f, 100f) / 100f else 0f
    val o2Pct = if (snapshot.isLiveInGame) (snapshot.bloodOxygenPct ?: 0f).coerceIn(0f, 100f) / 100f else 0f
    val hpColor = if (snapshot.isCriticalHealth) hazardColor else textPrimary
    val hpBarColor = if (snapshot.isCriticalHealth) hazardColor else accent
    val atmoColor = if (snapshot.isHazardAtmosphere) hazardColor else safeColor

    val handle = (snapshot.playerName ?: fallbackPlayerName)
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.uppercase()
        ?.take(12)
        ?: "SUITLINK"
    val footerLine = "$handle // ${snapshot.formattedConnectionStatus()}"
    val podShape = RemoteRoundedCornerShape(10.rdp)
    val pillShape = RemoteRoundedCornerShape(8.rdp)

    RemoteColumn(
        modifier = RemoteModifier
            .fillMaxSize()
            .clickable(openApp)
            .padding(if (isLarge) 10.rdp else 6.rdp),
        verticalArrangement = RemoteArrangement.spacedBy(if (isLarge) 6.rdp else 4.rdp),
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
                RemoteText(
                    text = "HP".rs,
                    color = textSecondary.rc,
                    fontSize = 9.rsp,
                    fontWeight = RemoteFontWeight.Bold,
                )
                RemoteText(
                    text = snapshot.formattedPercent(snapshot.healthPct).rs,
                    color = hpColor.rc,
                    fontSize = if (isLarge) 15.rsp else 13.rsp,
                    fontWeight = RemoteFontWeight.Bold,
                )
                RemoteLinearProgressIndicator(
                    progress = hpPct.rf,
                    modifier = RemoteModifier.fillMaxWidth(),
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
                    .border(1.rdp, podBorder.rc, podShape)
                    .padding(horizontal = 8.rdp, vertical = if (isLarge) 6.rdp else 4.rdp),
                verticalArrangement = RemoteArrangement.spacedBy(2.rdp),
                horizontalAlignment = RemoteAlignment.CenterHorizontally,
            ) {
                RemoteText(
                    text = "O₂".rs,
                    color = textSecondary.rc,
                    fontSize = 9.rsp,
                    fontWeight = RemoteFontWeight.Bold,
                )
                RemoteText(
                    text = snapshot.formattedPercent(snapshot.bloodOxygenPct).rs,
                    color = textPrimary.rc,
                    fontSize = if (isLarge) 15.rsp else 13.rsp,
                    fontWeight = RemoteFontWeight.Bold,
                )
                RemoteLinearProgressIndicator(
                    progress = o2Pct.rf,
                    modifier = RemoteModifier.fillMaxWidth(),
                    colors = RemoteProgressIndicatorDefaults.colors(
                        indicatorColor = accent.rc,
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
                    text = snapshot.formattedTemp(snapshot.externalTempC, config.useFahrenheit).rs,
                    color = textHero.rc,
                    fontSize = 10.rsp,
                    fontWeight = RemoteFontWeight.Bold,
                )
                RemoteText(
                    text = "  •  ".rs,
                    color = textMuted.rc,
                    fontSize = 10.rsp,
                )
                RemoteText(
                    text = (snapshot.locationLocal ?: snapshot.locationSystem ?: PlayerTelemetrySnapshot.NO_DATA)
                        .uppercase()
                        .take(10)
                        .rs,
                    color = textSecondary.rc,
                    fontSize = 10.rsp,
                    fontWeight = RemoteFontWeight.Bold,
                )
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
private fun MobiGlasWidgetRoundPreview(
    @PreviewParameter(RoundAllWidgetPreviewParams::class) params: WearWidgetParams,
) {
    WearWidgetPreview(widget = MobiGlasWearWidget(), params = params)
}

@Preview
@Composable
private fun MobiGlasWidgetSquirclePreview(
    @PreviewParameter(SquircleAllWidgetPreviewParams::class) params: WearWidgetParams,
) {
    WearWidgetPreview(widget = MobiGlasWearWidget(), params = params)
}

@Preview(
    name = "Widget Preview Asset",
    device = "spec:width=1000dp,height=1000dp,dpi=320",
)
@Composable
private fun MobiGlasWidgetRectangularPreview(
    @PreviewParameter(RectangularAllWidgetPreviewParams::class) params: WearWidgetParams,
) {
    WearWidgetPreview(widget = MobiGlasWearWidget(), params = params)
}
