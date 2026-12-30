package space.suitlink.wear.widget

import androidx.compose.ui.graphics.toArgb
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
import space.suitlink.protocol.PlayerTelemetrySnapshot
import space.suitlink.wear.MainActivity
import space.suitlink.wear.data.WearTelemetryRepository
import space.suitlink.wear.ui.suitLinkPaletteFor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Coexistence TileService for Wear OS 5/6 devices that do not render partial-height
 * GlanceWearWidget hosts. Styled with the locked SuitLink v6 HUD palette and deduplicated
 * automatically on Wear OS 7+ via `group` in `res/xml/suitlink_widget_info.xml`.
 */
class SuitLinkLegacyTileService : TileService() {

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
        config: space.suitlink.protocol.SuitLinkConfig,
        fallbackName: String?,
    ): TileBuilders.Tile {

        val launchActivity = launchPageAction(MainActivity.PAGE_PHYSICAL)
        val launchLocation = launchPageAction(MainActivity.PAGE_LOCATION)

        val palette = suitLinkPaletteFor(config)
        val rootBgArgb = palette.radialCenter.toArgb()
        val secondaryArgb = palette.accentSecondary.toArgb()
        val podFillArgb = palette.podFill.toArgb()
        val podBorderArgb = palette.podBorder.toArgb()
        val safeArgb = palette.safe.toArgb()
        val hazardArgb = palette.hazard.toArgb()
        val textPrimaryArgb = palette.textPrimary.toArgb()
        val textHeroArgb = palette.textHero.toArgb()
        val textSecondaryArgb = palette.textSecondary.toArgb()
        val textMutedArgb = palette.textMuted.toArgb()
        val atmoArgb = when {
            !snapshot.isLiveInGame || snapshot.breathableAtmosphere == null -> textMutedArgb
            snapshot.isHazardAtmosphere -> hazardArgb
            else -> safeArgb
        }
        val hpArgb = if (snapshot.isCriticalHealth) hazardArgb else textPrimaryArgb
        val o2Value = snapshot.bloodOxygenPct
        val isLowOxygen = snapshot.isLiveInGame &&
            o2Value != null &&
            o2Value.isFinite() &&
            o2Value <= config.alertConfig.oxygenDangerPct
        val o2Argb = if (isLowOxygen) hazardArgb else textPrimaryArgb
        val o2BorderArgb = if (isLowOxygen) hazardArgb else podBorderArgb
        val extTemp = snapshot.externalTempC
        val extTempArgb = when {
            !snapshot.isLiveInGame || extTemp == null || !extTemp.isFinite() -> textMutedArgb
            extTemp < -20f -> palette.cold.toArgb()
            extTemp > 60f -> hazardArgb
            extTemp > 40f -> palette.warning.toArgb()
            else -> textHeroArgb
        }
        val handle = (snapshot.playerName ?: fallbackName)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.uppercase()
            ?.take(12)
            ?: "SUITLINK"

        val localLabel = formatWidgetLocationText(snapshot)

        val root = LayoutElementBuilders.Box.Builder()
            .setWidth(DimensionBuilders.expand())
            .setHeight(DimensionBuilders.expand())
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setBackground(
                        ModifiersBuilders.Background.Builder()
                            .setColor(ColorBuilders.argb(rootBgArgb))
                            .build(),
                    )
                    .setClickable(
                        ModifiersBuilders.Clickable.Builder()
                            .setId("open_suitlink")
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
                                    labelArgb = textSecondaryArgb,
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
                                    labelArgb = textSecondaryArgb,
                                    valueArgb = o2Argb,
                                    fillArgb = podFillArgb,
                                    borderArgb = o2BorderArgb,
                                ),
                            )
                            .build(),
                    )
                    .addContent(spacerHeight(8f))
                    .addContent(
                        LayoutElementBuilders.Box.Builder()
                            .setWidth(DimensionBuilders.dp(172f))
                            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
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
                                    .setClickable(
                                        ModifiersBuilders.Clickable.Builder()
                                            .setId("open_suitlink_location")
                                            .setOnClick(launchLocation)
                                            .build(),
                                    )
                                    .build(),
                            )
                            .addContent(
                                LayoutElementBuilders.Row.Builder()
                                    .setWidth(
                                        if (localLabel.length > 12) DimensionBuilders.expand() else DimensionBuilders.wrap(),
                                    )
                                    .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
                                    .addContent(textLine(snapshot.formattedAtmosphere(), atmoArgb, 11f, bold = true))
                                    .addContent(textLine("  •  ", textMutedArgb, 11f, bold = false))
                                    .addContent(
                                        textLine(
                                            snapshot.formattedTemp(snapshot.externalTempC),
                                            extTempArgb,
                                            11f,
                                            bold = true,
                                        ),
                                    )
                                    .addContent(textLine("  •  ", textMutedArgb, 11f, bold = false))
                                    .addContent(
                                        if (localLabel.length > 12) {
                                            LayoutElementBuilders.Box.Builder()
                                                .setWidth(DimensionBuilders.weight(1f))
                                                .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_START)
                                                .addContent(
                                                    textLine(
                                                        localLabel,
                                                        textSecondaryArgb,
                                                        11f,
                                                        bold = true,
                                                        ellipsizeEnd = true,
                                                    ),
                                                )
                                                .build()
                                        } else {
                                            textLine(
                                                localLabel,
                                                textSecondaryArgb,
                                                11f,
                                                bold = true,
                                                ellipsizeEnd = false,
                                            )
                                        },
                                    )
                                    .build(),
                            )
                            .build(),
                    )
                    .addContent(spacerHeight(8f))
                    .addContent(
                        textLine(
                            "$handle // ${snapshot.formattedConnectionStatus()}",
                            textMutedArgb,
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

    private fun launchPageAction(targetPage: Int): ActionBuilders.LaunchAction =
        ActionBuilders.LaunchAction.Builder()
            .setAndroidActivity(
                ActionBuilders.AndroidActivity.Builder()
                    .setPackageName(packageName)
                    .setClassName(MainActivity::class.java.name)
                    .addKeyToExtraMapping(
                        MainActivity.EXTRA_TARGET_PAGE,
                        ActionBuilders.AndroidIntExtra.Builder()
                            .setValue(targetPage)
                            .build(),
                    )
                    .build(),
            )
            .build()

    private fun hudPod(
        label: String,
        value: String,
        labelArgb: Int,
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
                            .setTop(DimensionBuilders.dp(7.5f))
                            .setBottom(DimensionBuilders.dp(6.5f))
                            .build(),
                    )
                    .build(),
            )
            .addContent(
                LayoutElementBuilders.Column.Builder()
                    .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                    .addContent(
                        LayoutElementBuilders.Box.Builder()
                            .setHeight(DimensionBuilders.dp(11f))
                            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
                            .apply {
                                if (label.contains("₂")) {
                                    setModifiers(
                                        ModifiersBuilders.Modifiers.Builder()
                                            .setPadding(
                                                ModifiersBuilders.Padding.Builder()
                                                    .setTop(DimensionBuilders.dp(0.75f))
                                                    .build(),
                                            )
                                            .build(),
                                    )
                                }
                            }
                            .addContent(textLine(label, labelArgb, 8f, bold = true))
                            .build(),
                    )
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

    private fun textLine(
        value: String,
        argb: Int,
        sizeSp: Float,
        bold: Boolean,
        ellipsizeEnd: Boolean = false,
    ): LayoutElementBuilders.Text =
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
            .apply {
                if (ellipsizeEnd) {
                    setMaxLines(1)
                    setOverflow(LayoutElementBuilders.TEXT_OVERFLOW_ELLIPSIZE_END)
                }
            }
            .build()

    private companion object {
        const val RESOURCES_VERSION = "2"
    }
}
