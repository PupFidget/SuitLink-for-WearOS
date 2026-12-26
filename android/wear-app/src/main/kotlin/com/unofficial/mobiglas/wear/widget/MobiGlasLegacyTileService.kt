package com.unofficial.mobiglas.wear.widget

import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders
import androidx.wear.protolayout.DimensionBuilders
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import com.unofficial.mobiglas.protocol.PlayerTelemetrySnapshot
import com.unofficial.mobiglas.protocol.ThemePreset
import com.unofficial.mobiglas.wear.MainActivity
import com.unofficial.mobiglas.wear.data.WearTelemetryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Coexistence TileService for Wear OS 5/6 devices that do not render partial-height
 * GlanceWearWidget hosts. Styled with the locked SuitLink v6 HUD palette and deduplicated
 * automatically on Wear OS 7+ via `group` in `res/xml/mobiglas_widget_info.xml`.
 */
class MobiGlasLegacyTileService : TileService() {

    private val tileScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onDestroy() {
        tileScope.cancel()
        super.onDestroy()
    }

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> =
        CallbackToFutureAdapter.getFuture { completer ->
            val job = tileScope.launch {
                try {
                    val snapshot = WearTelemetryRepository.readLatestSnapshot(applicationContext)
                    val config = WearTelemetryRepository.readConfig(applicationContext)
                    val fallbackName = WearTelemetryRepository.readLastKnownPlayerName(applicationContext)
                    completer.set(buildTile(snapshot, config, fallbackName))
                } catch (t: Throwable) {
                    completer.setException(t)
                }
            }
            completer.addCancellationListener({ job.cancel() }, { it.run() })
            "suitlink_tile_request"
        }

    private fun buildTile(
        snapshot: PlayerTelemetrySnapshot,
        config: com.unofficial.mobiglas.protocol.MobiGlasConfig,
        fallbackName: String?,
    ): TileBuilders.Tile {

        val launchActivity = ActionBuilders.LaunchAction.Builder()
            .setAndroidActivity(
                ActionBuilders.AndroidActivity.Builder()
                    .setPackageName(packageName)
                    .setClassName(MainActivity::class.java.name)
                    .build(),
            )
            .build()

        val accentArgb = config.activeAccentArgb.toInt()
        val secondaryArgb = config.themePreset.secondaryHex.toInt()
        val podFillArgb = (0xD1 shl 24) or (config.themePreset.surfaceHex.toInt() and 0x00FFFFFF)
        val podBorderArgb = if (config.themePreset == ThemePreset.CLASSIC_CYAN && config.customAccentArgb == null) {
            0xFF64BCE0.toInt()
        } else {
            accentArgb
        }
        val safeArgb = config.themePreset.safeHex.toInt()
        val hazardArgb = config.themePreset.dangerHex.toInt()
        val atmoArgb = if (snapshot.isHazardAtmosphere) hazardArgb else safeArgb
        val hpArgb = if (snapshot.isCriticalHealth) hazardArgb else 0xFFF2FBFF.toInt()
        val handle = (snapshot.playerName ?: fallbackName)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.uppercase()
            ?.take(12)
            ?: "SUITLINK"

        val localLabel = (snapshot.locationLocal ?: snapshot.locationSystem ?: PlayerTelemetrySnapshot.NO_DATA)
            .uppercase()
            .take(10)

        val root = LayoutElementBuilders.Box.Builder()
            .setWidth(DimensionBuilders.expand())
            .setHeight(DimensionBuilders.expand())
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setBackground(
                        ModifiersBuilders.Background.Builder()
                            .setColor(ColorBuilders.argb(0xFF051018.toInt()))
                            .build(),
                    )
                    .setClickable(
                        ModifiersBuilders.Clickable.Builder()
                            .setId("open_mobiglas")
                            .setOnClick(launchActivity)
                            .build(),
                    )
                    .build(),
            )
            .addContent(
                LayoutElementBuilders.Column.Builder()
                    .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                    .addContent(
                        textLine(
                            if (snapshot.isLiveInGame) "SUITLINK // BIO STATUS" else "SUITLINK // OFFLINE",
                            secondaryArgb,
                            11f,
                            bold = true,
                        ),
                    )
                    .addContent(spacerHeight(8f))
                    .addContent(
                        LayoutElementBuilders.Row.Builder()
                            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
                            .addContent(
                                hudPod(
                                    label = "HEALTH",
                                    value = snapshot.formattedPercent(snapshot.healthPct),
                                    valueArgb = hpArgb,
                                    fillArgb = podFillArgb,
                                    borderArgb = if (snapshot.isCriticalHealth) hazardArgb else podBorderArgb,
                                ),
                            )
                            .addContent(spacerWidth(8f))
                            .addContent(
                                hudPod(
                                    label = "O₂",
                                    value = snapshot.formattedPercent(snapshot.bloodOxygenPct),
                                    valueArgb = 0xFFF2FBFF.toInt(),
                                    fillArgb = podFillArgb,
                                    borderArgb = podBorderArgb,
                                ),
                            )
                            .build(),
                    )
                    .addContent(spacerHeight(8f))
                    .addContent(
                        LayoutElementBuilders.Box.Builder()
                            .setModifiers(
                                ModifiersBuilders.Modifiers.Builder()
                                    .setBackground(
                                        ModifiersBuilders.Background.Builder()
                                            .setColor(ColorBuilders.argb(podFillArgb))
                                            .setCorner(
                                                ModifiersBuilders.Corner.Builder()
                                                    .setRadius(DimensionBuilders.dp(8f))
                                                    .build(),
                                            )
                                            .build(),
                                    )
                                    .setBorder(
                                        ModifiersBuilders.Border.Builder()
                                            .setWidth(DimensionBuilders.dp(1.2f))
                                            .setColor(ColorBuilders.argb(podBorderArgb))
                                            .build(),
                                    )
                                    .setPadding(
                                        ModifiersBuilders.Padding.Builder()
                                            .setStart(DimensionBuilders.dp(10f))
                                            .setEnd(DimensionBuilders.dp(10f))
                                            .setTop(DimensionBuilders.dp(4f))
                                            .setBottom(DimensionBuilders.dp(4f))
                                            .build(),
                                    )
                                    .build(),
                            )
                            .addContent(
                                LayoutElementBuilders.Row.Builder()
                                    .addContent(textLine(snapshot.formattedAtmosphere(), atmoArgb, 11f, bold = true))
                                    .addContent(textLine("  •  ", 0xFFB8D2DF.toInt(), 11f, bold = false))
                                    .addContent(
                                        textLine(
                                            snapshot.formattedTemp(snapshot.externalTempC, config.useFahrenheit),
                                            0xFFE6FBFF.toInt(),
                                            11f,
                                            bold = true,
                                        ),
                                    )
                                    .addContent(textLine("  •  ", 0xFFB8D2DF.toInt(), 11f, bold = false))
                                    .addContent(textLine(localLabel, 0xFFD4ECF6.toInt(), 11f, bold = true))
                                    .build(),
                            )
                            .build(),
                    )
                    .addContent(spacerHeight(8f))
                    .addContent(
                        textLine(
                            "$handle // ${snapshot.formattedConnectionStatus()}",
                            0xFFB8D2DF.toInt(),
                            10f,
                            bold = true,
                        ),
                    )
                    .build(),
            )
            .build()

        return TileBuilders.Tile.Builder()
            .setResourcesVersion(RESOURCES_VERSION)
            .setTileTimeline(
                TimelineBuilders.Timeline.Builder()
                    .addTimelineEntry(
                        TimelineBuilders.TimelineEntry.Builder()
                            .setLayout(LayoutElementBuilders.Layout.Builder().setRoot(root).build())
                            .build(),
                    )
                    .build(),
            )
            .build()
    }

    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest,
    ): ListenableFuture<ResourceBuilders.Resources> =
        immediateFuture(
            ResourceBuilders.Resources.Builder().setVersion(RESOURCES_VERSION).build(),
        )

    private fun hudPod(
        label: String,
        value: String,
        valueArgb: Int,
        fillArgb: Int,
        borderArgb: Int,
    ): LayoutElementBuilders.LayoutElement =
        LayoutElementBuilders.Box.Builder()
            .setWidth(DimensionBuilders.dp(74f))
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setBackground(
                        ModifiersBuilders.Background.Builder()
                            .setColor(ColorBuilders.argb(fillArgb))
                            .setCorner(
                                ModifiersBuilders.Corner.Builder()
                                    .setRadius(DimensionBuilders.dp(10f))
                                    .build(),
                            )
                            .build(),
                    )
                    .setBorder(
                        ModifiersBuilders.Border.Builder()
                            .setWidth(DimensionBuilders.dp(1.2f))
                            .setColor(ColorBuilders.argb(borderArgb))
                            .build(),
                    )
                    .setPadding(
                        ModifiersBuilders.Padding.Builder()
                            .setStart(DimensionBuilders.dp(8f))
                            .setEnd(DimensionBuilders.dp(8f))
                            .setTop(DimensionBuilders.dp(7f))
                            .setBottom(DimensionBuilders.dp(7f))
                            .build(),
                    )
                    .build(),
            )
            .addContent(
                LayoutElementBuilders.Column.Builder()
                    .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                    .addContent(textLine(label, 0xFFD4ECF6.toInt(), 9f, bold = true))
                    .addContent(textLine(value, valueArgb, 16f, bold = true))
                    .build(),
            )
            .build()

    private fun spacerHeight(dp: Float): LayoutElementBuilders.Spacer =
        LayoutElementBuilders.Spacer.Builder().setHeight(DimensionBuilders.dp(dp)).build()

    private fun spacerWidth(dp: Float): LayoutElementBuilders.Spacer =
        LayoutElementBuilders.Spacer.Builder().setWidth(DimensionBuilders.dp(dp)).build()

    private fun <T : Any> immediateFuture(value: T): ListenableFuture<T> =
        CallbackToFutureAdapter.getFuture { completer ->
            completer.set(value)
            "immediate"
        }

    private fun textLine(value: String, argb: Int, sizeSp: Float, bold: Boolean): LayoutElementBuilders.Text =
        LayoutElementBuilders.Text.Builder()
            .setText(value)
            .setFontStyle(
                LayoutElementBuilders.FontStyle.Builder()
                    .setColor(ColorBuilders.argb(argb))
                    .setSize(DimensionBuilders.sp(sizeSp))
                    .setWeight(
                        if (bold) LayoutElementBuilders.FONT_WEIGHT_BOLD else LayoutElementBuilders.FONT_WEIGHT_NORMAL,
                    )
                    .build(),
            )
            .build()

    private companion object {
        const val RESOURCES_VERSION = "2"
    }
}
