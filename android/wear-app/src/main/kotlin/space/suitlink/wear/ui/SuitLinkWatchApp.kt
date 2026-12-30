package space.suitlink.wear.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.AmbientMode
import androidx.wear.compose.foundation.LocalAmbientModeManager
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.PagerDefaults
import androidx.wear.compose.foundation.pager.PagerState
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.material3.AnimatedPage
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.HorizontalPageIndicator
import androidx.wear.compose.material3.HorizontalPagerScaffold
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListHeaderDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.PagerScaffoldDefaults
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.SwitchButtonDefaults
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import androidx.compose.ui.tooling.preview.Preview
import space.suitlink.protocol.ConnectionState
import space.suitlink.protocol.IntoxicationLevel
import space.suitlink.protocol.LocomotionState
import space.suitlink.protocol.SuitLinkConfig
import space.suitlink.protocol.PlayerStatId
import space.suitlink.protocol.PlayerTelemetrySnapshot
import space.suitlink.protocol.ThemeCategory
import space.suitlink.protocol.ThemePreset
import space.suitlink.protocol.TrackedContractSnapshot
import space.suitlink.wear.R
import space.suitlink.wear.data.WatchBridgeState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

private fun PlayerTelemetrySnapshot.projectPhysical(): PlayerTelemetrySnapshot = copy(
    externalTempC = null,
    ambientRadiationRate = null,
    breathableAtmosphere = null,
    pressureHpa = null,
    gravityG = null,
    intoxicationLevel = null,
    locationSystem = null,
    locationLocal = null,
    jurisdiction = null,
    armisticeZone = null,
    crimeStat = null,
    trackedContract = null,
    uecBalance = null,
    sequence = 0L,
    updatedAtUnixMs = 0L,
    gameTimeUnixMs = null,
)

private fun PlayerTelemetrySnapshot.projectEnvironment(): PlayerTelemetrySnapshot = copy(
    healthPct = null,
    bloodOxygenPct = null,
    thirstPct = null,
    hungerPct = null,
    heartRateBpm = null,
    bodyTempC = null,
    locationSystem = null,
    locationLocal = null,
    jurisdiction = null,
    armisticeZone = null,
    crimeStat = null,
    trackedContract = null,
    uecBalance = null,
    sequence = 0L,
    updatedAtUnixMs = 0L,
    gameTimeUnixMs = null,
)

private fun PlayerTelemetrySnapshot.projectLocation(): PlayerTelemetrySnapshot = copy(
    healthPct = null,
    bloodOxygenPct = null,
    thirstPct = null,
    hungerPct = null,
    heartRateBpm = null,
    bodyTempC = null,
    externalTempC = null,
    ambientRadiationRate = null,
    breathableAtmosphere = null,
    pressureHpa = null,
    gravityG = null,
    intoxicationLevel = null,
    sequence = 0L,
    updatedAtUnixMs = 0L,
    gameTimeUnixMs = null,
)

/**
 * Production root that collects telemetry and bridge flows strictly inside each page,
 * preventing 2 Hz telemetry ticks from recomposing `SuitLinkTheme`, `HorizontalPager`,
 * or `WatchSettingsPage`.
 */
@Composable
fun SuitLinkWatchRoot(
    snapshotFlow: StateFlow<PlayerTelemetrySnapshot>,
    bridgeStateFlow: StateFlow<WatchBridgeState>,
    config: SuitLinkConfig,
    onUpdateConfig: ((SuitLinkConfig) -> SuitLinkConfig) -> Unit,
    initialPage: Int = 0,
    pageNavigationRequests: StateFlow<Pair<Int, Long>>? = null,
) {
    val ambientManager = LocalAmbientModeManager.current
    val isAmbient = ambientManager?.currentAmbientMode is AmbientMode.Ambient

    SuitLinkTheme(config = config) {
        AppScaffold(
            timeText = {},
            modifier = Modifier.background(Color.Black),
        ) {
            val pagerState = rememberPagerState(
                initialPage = initialPage.coerceIn(0, 3),
                pageCount = { 4 },
            )

            if (pageNavigationRequests != null) {
                LaunchedEffect(pageNavigationRequests) {
                    pageNavigationRequests.collect { (targetPage, nonce) ->
                        if (nonce > 0L) {
                            pagerState.scrollToPage(targetPage.coerceIn(0, 3))
                        }
                    }
                }
            }

            Box(modifier = Modifier.fillMaxSize()) {
                val palette = LocalSuitLinkPalette.current
                // Single shared dot-matrix backdrop behind all 4 tabs (no per-page bitmap churn).
                SuitLinkBackdrop(isAmbient = isAmbient, showReticle = false)

                HorizontalPagerScaffold(
                    pagerState = pagerState,
                    pageIndicator = {
                        HorizontalPageIndicator(
                            pagerState = pagerState,
                            selectedColor = if (isAmbient) palette.textMuted.copy(alpha = 0.35f) else Color.White,
                            unselectedColor = if (isAmbient) palette.ambientBorder.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.30f),
                            backgroundColor = Color.Transparent,
                        )
                    },
                ) {
                    HorizontalPager(
                        state = pagerState,
                        beyondViewportPageCount = 3,
                        key = { it },
                        flingBehavior = PagerDefaults.snapFlingBehavior(
                            state = pagerState,
                            maxFlingPages = 1,
                            snapPositionalThreshold = PagerScaffoldDefaults.LowSnapPositionalThreshold,
                            snapAnimationSpec = PagerDefaults.SnapAnimationSpec,
                        ),
                        rotaryScrollableBehavior = RotaryScrollableDefaults.snapBehavior(
                            pagerState = pagerState,
                            snapSensitivity = RotaryScrollableDefaults.LowSnapSensitivity,
                        ),
                    ) { page ->
                        AnimatedPage(pageIndex = page, pagerState = pagerState) {
                            when (page) {
                                0 -> PhysicalPageHost(snapshotFlow, bridgeStateFlow, config, isAmbient, pagerState)
                                1 -> EnvironmentPageHost(snapshotFlow, bridgeStateFlow, config, isAmbient)
                                2 -> LocationPageHost(
                                    snapshotFlow = snapshotFlow,
                                    bridgeStateFlow = bridgeStateFlow,
                                    config = config,
                                    isAmbient = isAmbient,
                                    pagerState = pagerState,
                                )
                                else -> WatchSettingsPage(config, onUpdateConfig, isAmbient)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PhysicalPageHost(
    snapshotFlow: StateFlow<PlayerTelemetrySnapshot>,
    bridgeStateFlow: StateFlow<WatchBridgeState>,
    config: SuitLinkConfig,
    isAmbient: Boolean,
    pagerState: PagerState,
) {
    val rawSnapshot by snapshotFlow.collectAsState()
    val isPageActive by remember(pagerState) {
        derivedStateOf { pagerState.settledPage == 0 && !pagerState.isScrollInProgress }
    }
    PhysicalStatusPage(
        snapshot = rawSnapshot.projectPhysical(),
        bridgeStateFlow = bridgeStateFlow,
        config = config,
        isAmbient = isAmbient,
        isPageActive = isPageActive,
    )
}

@Composable
private fun EnvironmentPageHost(
    snapshotFlow: StateFlow<PlayerTelemetrySnapshot>,
    bridgeStateFlow: StateFlow<WatchBridgeState>,
    config: SuitLinkConfig,
    isAmbient: Boolean,
) {
    val rawSnapshot by snapshotFlow.collectAsState()
    SuitEnvironmentPage(rawSnapshot.projectEnvironment(), bridgeStateFlow, config, isAmbient)
}

@Composable
private fun LocationPageHost(
    snapshotFlow: StateFlow<PlayerTelemetrySnapshot>,
    bridgeStateFlow: StateFlow<WatchBridgeState>,
    config: SuitLinkConfig,
    isAmbient: Boolean,
    pagerState: PagerState,
) {
    val rawSnapshot by snapshotFlow.collectAsState()
    val isPageActive by remember(pagerState) {
        derivedStateOf { pagerState.settledPage == 2 && !pagerState.isScrollInProgress }
    }
    LocationContractPage(
        snapshot = rawSnapshot.projectLocation(),
        bridgeStateFlow = bridgeStateFlow,
        config = config,
        isAmbient = isAmbient,
        isPageActive = isPageActive,
    )
}

@Composable
fun SuitLinkWatchApp(
    snapshot: PlayerTelemetrySnapshot,
    config: SuitLinkConfig,
    onUpdateConfig: ((SuitLinkConfig) -> SuitLinkConfig) -> Unit,
    bridgeState: WatchBridgeState = WatchBridgeState(),
) {
    val snapshotFlow = remember { MutableStateFlow(snapshot) }
    val bridgeStateFlow = remember { MutableStateFlow(bridgeState) }
    SideEffect {
        snapshotFlow.value = snapshot
        bridgeStateFlow.value = bridgeState
    }
    SuitLinkWatchRoot(
        snapshotFlow = snapshotFlow,
        bridgeStateFlow = bridgeStateFlow,
        config = config,
        onUpdateConfig = onUpdateConfig,
    )
}

private fun PlayerTelemetrySnapshot.pilotHandle(): String =
    playerName?.trim()?.takeIf { it.isNotEmpty() }?.uppercase()?.take(12) ?: "SUITLINK"

internal fun formatLocationHeaderAndTitle(snapshot: PlayerTelemetrySnapshot): Pair<String?, String> {
    val system = snapshot.locationSystem?.trim()?.takeIf { it.isNotEmpty() }?.uppercase()
    val local = snapshot.locationLocal?.trim()?.takeIf { it.isNotEmpty() }?.uppercase()
    return when {
        system != null && local != null -> system to local
        local != null -> null to local
        system != null -> null to system
        else -> null to PlayerTelemetrySnapshot.NO_DATA
    }
}

private fun LocomotionState.hudLabel(): String? = when (this) {
    LocomotionState.ON_FOOT -> "ON FOOT"
    LocomotionState.EVA -> "EVA"
    LocomotionState.SEATED -> "SEATED"
    LocomotionState.UNKNOWN -> null
}

@Composable
private fun ClampHudFontScale(
    maxFontScale: Float = 1.0f,
    content: @Composable () -> Unit,
) {
    val current = LocalDensity.current
    if (current.fontScale <= maxFontScale) {
        content()
    } else {
        val clamped = remember(current.density, current.fontScale, maxFontScale) {
            Density(density = current.density, fontScale = current.fontScale.coerceAtMost(maxFontScale))
        }
        CompositionLocalProvider(LocalDensity provides clamped, content = content)
    }
}

@Composable
private fun EmptyStatsHintPod(isAmbient: Boolean) {
    val palette = LocalSuitLinkPalette.current
    SuitLinkSystemStatusPod(
        headline = "NO STATS ENABLED",
        detail = "CHECK SETTINGS",
        accentColor = palette.textMuted,
        isAmbient = isAmbient,
    )
}

@Composable
private fun PhysicalStatusPage(
    snapshot: PlayerTelemetrySnapshot,
    bridgeStateFlow: StateFlow<WatchBridgeState>,
    config: SuitLinkConfig,
    isAmbient: Boolean,
    isPageActive: Boolean = true,
) {
    val palette = LocalSuitLinkPalette.current
    val isEmergency = snapshot.connectionState == ConnectionState.INCAPACITATED
    val o2Pct = snapshot.bloodOxygenPct?.takeIf { it.isFinite() }
    val hydPct = snapshot.thirstPct?.takeIf { it.isFinite() }
    val nutPct = snapshot.hungerPct?.takeIf { it.isFinite() }
    val hpPct = snapshot.healthPct?.takeIf { it.isFinite() }
    val bodyTemp = snapshot.bodyTempC?.takeIf { it.isFinite() }
    val pulseBpm = snapshot.heartRateBpm?.takeIf { it > 0 }
    val o2Color = if ((o2Pct ?: 100f) <= 35f) palette.hazard else palette.accent
    val hydColor = if ((hydPct ?: 100f) <= 25f) palette.warning else palette.accent
    val nutColor = if ((nutPct ?: 100f) <= 25f) palette.warning else palette.accent
    val healthAccent = when {
        snapshot.isCriticalHealth || isEmergency -> palette.hazard
        (hpPct ?: 100f) <= 50f -> palette.warning
        else -> palette.accent
    }
    val bodyTempColor = when {
        bodyTemp == null -> palette.textMuted
        bodyTemp > 39.5f || bodyTemp < 34.0f -> palette.hazard
        bodyTemp > 38.0f || bodyTemp < 35.5f -> palette.warning
        else -> palette.textPrimary
    }
    val bodyTempBorder = when (bodyTempColor) {
        palette.hazard -> palette.hazard
        palette.warning -> palette.warning
        else -> palette.podBorder
    }
    val pulseColor = when {
        pulseBpm == null -> palette.textMuted
        pulseBpm > 145 || pulseBpm < 45 -> palette.hazard
        pulseBpm > 120 || pulseBpm < 50 -> palette.warning
        else -> palette.textPrimary
    }
    val pulseBorder = when (pulseColor) {
        palette.hazard -> palette.hazard
        palette.warning -> palette.warning
        else -> palette.podBorder
    }

    ScreenScaffold(timeText = {}) { _ ->
        ClampHudFontScale(maxFontScale = 1.0f) {
            Box(modifier = Modifier.fillMaxSize()) {
                SuitLinkSideReticleTicks(isAmbient = isAmbient)

                SuitLinkCurvedHeader(
                    title = if (isEmergency) "MEDICAL EMERGENCY" else "SUITLINK // PHYSICAL",
                    isEmergency = isEmergency,
                    isAmbient = isAmbient,
                )

                if (!snapshot.isLiveInGame) {
                    OfflineStatusPod(bridgeStateFlow, snapshot.connectionState, isAmbient)
                } else {
                    val pods = buildList {
                        if (PlayerStatId.HEALTH in config.visibleStats) {
                            add(
                                PodSlotData(
                                    slot = HudPodSlot.TOP_LEFT,
                                    label = "HEALTH",
                                    valueText = snapshot.formattedPercent(hpPct),
                                    iconRes = R.drawable.ic_complication_health,
                                    valueColor = when {
                                        hpPct == null -> palette.textMuted
                                        snapshot.isCriticalHealth -> palette.hazard
                                        else -> palette.textPrimary
                                    },
                                    borderAccent = if (snapshot.isCriticalHealth || isEmergency) palette.hazard else healthAccent.takeIf { it == palette.warning } ?: palette.podBorder,
                                    progressFraction = hpPct?.let { (it / 100f).coerceIn(0f, 1f) },
                                    progressColor = healthAccent,
                                ),
                            )
                        }
                        if (PlayerStatId.BLOOD_OXYGEN in config.visibleStats) {
                            add(
                                PodSlotData(
                                    slot = HudPodSlot.TOP_RIGHT,
                                    label = "BLOOD O₂",
                                    valueText = snapshot.formattedPercent(o2Pct),
                                    iconRes = R.drawable.ic_complication_oxygen,
                                    valueColor = when {
                                        o2Pct == null -> palette.textMuted
                                        o2Color == palette.hazard -> palette.hazard
                                        else -> palette.textPrimary
                                    },
                                    borderAccent = if (o2Color == palette.hazard) palette.hazard else palette.podBorder,
                                    progressFraction = o2Pct?.let { (it / 100f).coerceIn(0f, 1f) },
                                    progressColor = o2Color,
                                ),
                            )
                        }
                        if (PlayerStatId.HYDRATION in config.visibleStats) {
                            add(
                                PodSlotData(
                                    slot = HudPodSlot.MID_LEFT,
                                    label = "HYD",
                                    valueText = snapshot.formattedPercent(hydPct),
                                    iconRes = R.drawable.ic_complication_hydration,
                                    valueColor = when {
                                        hydPct == null -> palette.textMuted
                                        hydColor == palette.warning -> palette.warning
                                        else -> palette.textPrimary
                                    },
                                    borderAccent = if (hydColor == palette.warning) palette.warning else palette.podBorder,
                                    progressFraction = hydPct?.let { (it / 100f).coerceIn(0f, 1f) },
                                    progressColor = hydColor,
                                ),
                            )
                        }
                        if (PlayerStatId.NUTRITION in config.visibleStats) {
                            add(
                                PodSlotData(
                                    slot = HudPodSlot.MID_RIGHT,
                                    label = "NTR",
                                    valueText = snapshot.formattedPercent(nutPct),
                                    iconRes = R.drawable.ic_complication_nutrition,
                                    valueColor = when {
                                        nutPct == null -> palette.textMuted
                                        nutColor == palette.warning -> palette.warning
                                        else -> palette.textPrimary
                                    },
                                    borderAccent = if (nutColor == palette.warning) palette.warning else palette.podBorder,
                                    progressFraction = nutPct?.let { (it / 100f).coerceIn(0f, 1f) },
                                    progressColor = nutColor,
                                ),
                            )
                        }
                        if (PlayerStatId.HEART_RATE in config.visibleStats) {
                            add(
                                PodSlotData(
                                    slot = HudPodSlot.BOT_LEFT,
                                    label = "PULSE",
                                    valueText = snapshot.formattedHeartRate(),
                                    iconRes = R.drawable.ic_complication_heart,
                                    valueColor = pulseColor,
                                    borderAccent = pulseBorder,
                                    compactValue = true,
                                    animatedHeartRateBpm = snapshot.heartRateBpm,
                                ),
                            )
                        }
                        if (PlayerStatId.BODY_TEMP in config.visibleStats) {
                            add(
                                PodSlotData(
                                    slot = HudPodSlot.BOT_RIGHT,
                                    label = "BODY",
                                    valueText = snapshot.formattedTemp(bodyTemp),
                                    iconRes = R.drawable.ic_complication_body_temp,
                                    valueColor = bodyTempColor,
                                    borderAccent = bodyTempBorder,
                                    compactValue = true,
                                ),
                            )
                        }
                    }
                    if (pods.isEmpty()) {
                        EmptyStatsHintPod(isAmbient = isAmbient)
                    } else {
                        SuitLinkSixPodGrid(pods = pods, isAmbient = isAmbient, isPageActive = isPageActive)
                    }
                }

                SuitLinkPilotFooter(
                    pilotHandle = snapshot.pilotHandle(),
                    statusText = snapshot.formattedConnectionStatus(),
                    isAmbient = isAmbient,
                )
            }
        }
    }
}

@Composable
private fun SuitEnvironmentPage(
    snapshot: PlayerTelemetrySnapshot,
    bridgeStateFlow: StateFlow<WatchBridgeState>,
    config: SuitLinkConfig,
    isAmbient: Boolean,
) {
    val palette = LocalSuitLinkPalette.current
    val isHazard = snapshot.isHazardAtmosphere || snapshot.isHighRadiation
    val atmoColor = when (snapshot.breathableAtmosphere) {
        true -> palette.safe
        false -> palette.hazard
        null -> palette.textMuted
    }
    val atmoBorder = if (snapshot.breathableAtmosphere == false) palette.hazard else palette.podBorder
    val radRate = snapshot.ambientRadiationRate?.takeIf { it.isFinite() && it >= 0f }
    val radColor = when {
        radRate == null -> palette.textMuted
        snapshot.isHighRadiation -> palette.hazard
        radRate >= 0.30f -> palette.warning
        else -> palette.textPrimary
    }
    val radBorder = when {
        radRate == null -> palette.podBorder
        snapshot.isHighRadiation -> palette.hazard
        radRate >= 0.30f -> palette.warning
        else -> palette.podBorder
    }
    val extTemp = snapshot.externalTempC?.takeIf { it.isFinite() }
    val extColor = when {
        extTemp == null -> palette.textMuted
        extTemp < -20f -> palette.cold
        extTemp > 60f -> palette.hazard
        extTemp > 40f -> palette.warning
        else -> palette.textPrimary
    }
    val extBorder = when {
        extTemp == null -> palette.podBorder
        extTemp < -20f -> palette.cold
        extTemp > 60f -> palette.hazard
        extTemp > 40f -> palette.warning
        else -> palette.podBorder
    }
    val press = snapshot.pressureHpa?.takeIf { it >= 0 }
    val pressColor = when {
        press == null -> palette.textMuted
        press < 200 || press > 2500 -> palette.hazard
        press < 700 -> palette.warning
        else -> palette.textPrimary
    }
    val pressBorder = when {
        press == null -> palette.podBorder
        press < 200 || press > 2500 -> palette.hazard
        press < 700 -> palette.warning
        else -> palette.podBorder
    }
    val grav = snapshot.gravityG?.takeIf { it.isFinite() && it >= 0f }
    val gravColor = when {
        grav == null -> palette.textMuted
        grav >= 2.0f -> palette.warning
        else -> palette.textPrimary
    }
    val gravBorder = when {
        grav == null -> palette.podBorder
        grav >= 2.0f -> palette.warning
        else -> palette.podBorder
    }
    val toxLevel = snapshot.intoxicationLevel
    val toxColor = when {
        toxLevel == null -> palette.textMuted
        toxLevel.code >= 3 -> palette.hazard
        toxLevel.code >= 1 -> palette.warning
        else -> palette.safe
    }
    val toxBorder = when {
        toxLevel == null -> palette.podBorder
        toxLevel.code >= 3 -> palette.hazard
        toxLevel.code >= 1 -> palette.warning
        else -> palette.podBorder
    }
    val atmoText = snapshot.formattedAtmosphere()

    ScreenScaffold(timeText = {}) { _ ->
        ClampHudFontScale(maxFontScale = 1.0f) {
            Box(modifier = Modifier.fillMaxSize()) {
                SuitLinkSideReticleTicks(isAmbient = isAmbient)

                SuitLinkCurvedHeader(
                    title = "SUITLINK // SUIT & ENV",
                    isEmergency = isHazard,
                    isAmbient = isAmbient,
                )

                if (!snapshot.isLiveInGame) {
                    OfflineStatusPod(bridgeStateFlow, snapshot.connectionState, isAmbient)
                } else {
                    val pods = buildList {
                        if (PlayerStatId.ATMOSPHERE in config.visibleStats) {
                            add(
                                PodSlotData(
                                    slot = HudPodSlot.TOP_LEFT,
                                    label = "ATMOS",
                                    valueText = atmoText,
                                    iconRes = R.drawable.ic_complication_env,
                                    valueColor = atmoColor,
                                    borderAccent = atmoBorder,
                                    compactValue = true,
                                ),
                            )
                        }
                        if (PlayerStatId.RADIATION in config.visibleStats) {
                            add(
                                PodSlotData(
                                    slot = HudPodSlot.TOP_RIGHT,
                                    label = "RAD",
                                    valueText = snapshot.formattedRadiation(),
                                    iconRes = R.drawable.ic_complication_radiation,
                                    valueColor = radColor,
                                    borderAccent = radBorder,
                                    compactValue = true,
                                ),
                            )
                        }
                        if (PlayerStatId.EXTERNAL_TEMP in config.visibleStats) {
                            add(
                                PodSlotData(
                                    slot = HudPodSlot.MID_LEFT,
                                    label = "EXT TEMP",
                                    valueText = snapshot.formattedTemp(extTemp),
                                    iconRes = R.drawable.ic_complication_ext_temp,
                                    valueColor = extColor,
                                    borderAccent = extBorder,
                                    compactValue = true,
                                ),
                            )
                        }
                        if (PlayerStatId.PRESSURE in config.visibleStats) {
                            add(
                                PodSlotData(
                                    slot = HudPodSlot.MID_RIGHT,
                                    label = "PRESS",
                                    valueText = snapshot.formattedPressure(),
                                    iconRes = R.drawable.ic_complication_pressure,
                                    valueColor = pressColor,
                                    borderAccent = pressBorder,
                                    compactValue = true,
                                ),
                            )
                        }
                        if (PlayerStatId.GRAVITY in config.visibleStats) {
                            add(
                                PodSlotData(
                                    slot = HudPodSlot.BOT_LEFT,
                                    label = "GRAV",
                                    valueText = snapshot.formattedGravity(),
                                    iconRes = R.drawable.ic_complication_gravity,
                                    valueColor = gravColor,
                                    borderAccent = gravBorder,
                                    compactValue = true,
                                ),
                            )
                        }
                        if (PlayerStatId.INTOXICATION in config.visibleStats) {
                            add(
                                PodSlotData(
                                    slot = HudPodSlot.BOT_RIGHT,
                                    label = "TOX",
                                    valueText = toxLevel?.label ?: PlayerTelemetrySnapshot.NO_DATA,
                                    iconRes = R.drawable.ic_complication_intoxication,
                                    valueColor = toxColor,
                                    borderAccent = toxBorder,
                                    compactValue = true,
                                ),
                            )
                        }
                    }
                    if (pods.isEmpty()) {
                        EmptyStatsHintPod(isAmbient = isAmbient)
                    } else {
                        SuitLinkSixPodGrid(pods = pods, isAmbient = isAmbient, isPageActive = false)
                    }
                }

                SuitLinkPilotFooter(
                    pilotHandle = snapshot.pilotHandle(),
                    statusText = snapshot.formattedConnectionStatus(),
                    isAmbient = isAmbient,
                )
            }
        }
    }
}

@Composable
private fun LocationContractPage(
    snapshot: PlayerTelemetrySnapshot,
    bridgeStateFlow: StateFlow<WatchBridgeState>,
    config: SuitLinkConfig,
    isAmbient: Boolean,
    isPageActive: Boolean = true,
) {
    val palette = LocalSuitLinkPalette.current
    val (systemLine, localTitle) = formatLocationHeaderAndTitle(snapshot)
    val locomotionTag = snapshot.locomotion.hudLabel()
    val headerMeta = listOfNotNull(systemLine, locomotionTag).joinToString(" • ")

    val zoneText = when (snapshot.armisticeZone) {
        true -> "ARMISTICE"
        false -> "OPEN"
        null -> PlayerTelemetrySnapshot.NO_DATA
    }
    val lawAccentColor = when (snapshot.armisticeZone) {
        true -> palette.safe
        false -> palette.warning
        null -> palette.textMuted
    }
    val crimeStat = snapshot.crimeStat
    val crimeAccentColor = when {
        crimeStat == null || crimeStat < 0 -> palette.textMuted
        crimeStat > 0 -> palette.hazard
        else -> palette.safe
    }
    val contract = snapshot.trackedContract
    val contractTitle = contract?.let {
        if (it.objectivesTotal > 0) {
            "${it.title.uppercase()}  ${it.objectivesCompleted}/${it.objectivesTotal}"
        } else {
            it.title.uppercase()
        }
    }
    val showLocation = PlayerStatId.LOCATION in config.visibleStats
    val showLaw = PlayerStatId.JURISDICTION in config.visibleStats
    val showCrime = PlayerStatId.CRIME_STAT in config.visibleStats
    val showContract = PlayerStatId.CONTRACT in config.visibleStats

    ScreenScaffold(timeText = {}) { _ ->
        ClampHudFontScale(maxFontScale = 1.0f) {
            Box(modifier = Modifier.fillMaxSize()) {
                SuitLinkSideReticleTicks(isAmbient = isAmbient)

                SuitLinkCurvedHeader(
                    title = "SUITLINK // LOCATION",
                    isEmergency = false,
                    isAmbient = isAmbient,
                )

                if (!snapshot.isLiveInGame) {
                    OfflineStatusPod(bridgeStateFlow, snapshot.connectionState, isAmbient)
                } else if (!showLocation && !showLaw && !showCrime && !showContract) {
                    EmptyStatsHintPod(isAmbient = isAmbient)
                } else {
                    SuitLinkLocationLayout(
                        showLocation = showLocation,
                        headerMeta = headerMeta,
                        localTitle = localTitle,
                        showLaw = showLaw,
                        lawLabel = (snapshot.jurisdiction ?: "LAW").uppercase(),
                        lawValue = zoneText,
                        lawAccentColor = lawAccentColor,
                        showCrime = showCrime,
                        crimeValue = snapshot.formattedCrimeStat(),
                        crimeAccentColor = crimeAccentColor,
                        showContract = showContract,
                        contractTitle = contractTitle,
                        contractObjective = contract?.objectiveText,
                        isAmbient = isAmbient,
                        isPageActive = isPageActive,
                    )
                }

                SuitLinkPilotFooter(
                    pilotHandle = snapshot.pilotHandle(),
                    statusText = snapshot.formattedConnectionStatus(),
                    isAmbient = isAmbient,
                )
            }
        }
    }
}

@Composable
private fun ThemeDualSwatchDot(
    ringColor: Color,
    coreColor: Color,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val strokePx = 2.dp.toPx()
        drawCircle(
            color = coreColor,
            radius = (this.size.minDimension - strokePx) / 2f,
        )
        drawCircle(
            color = ringColor,
            radius = (this.size.minDimension - strokePx) / 2f,
            style = Stroke(width = strokePx),
        )
    }
}

@Composable
private fun WatchSettingsPage(
    config: SuitLinkConfig,
    onUpdateConfig: ((SuitLinkConfig) -> SuitLinkConfig) -> Unit,
    isAmbient: Boolean = false,
) {
    val palette = LocalSuitLinkPalette.current
    val layoutDirection = LocalLayoutDirection.current
    var showThemePicker by remember { mutableStateOf(false) }
    var selectedCategory by remember { mutableStateOf<ThemeCategory?>(null) }
    val settingsListState = rememberTransformingLazyColumnState()
    val pickerListState = rememberTransformingLazyColumnState()
    val activeListState = if (showThemePicker) pickerListState else settingsListState
    val transformationSpec = rememberTransformationSpec()
    val switchColors = if (isAmbient) {
        SwitchButtonDefaults.switchButtonColors(
            checkedContainerColor = Color.Black,
            uncheckedContainerColor = Color.Black,
            checkedContentColor = palette.textSecondary.copy(alpha = 0.50f),
            uncheckedContentColor = palette.textMuted.copy(alpha = 0.40f),
            checkedThumbColor = palette.ambientBorder,
            uncheckedThumbColor = palette.ambientBorder,
            checkedThumbIconColor = Color.Black,
            checkedTrackColor = Color.Black,
            uncheckedTrackColor = Color.Black,
            checkedTrackBorderColor = palette.ambientBorder,
            uncheckedTrackBorderColor = palette.ambientBorder,
        )
    } else {
        SwitchButtonDefaults.switchButtonColors(
            checkedContainerColor = palette.podFill,
            uncheckedContainerColor = palette.podFill.copy(alpha = 0.65f),
            checkedContentColor = palette.textPrimary,
            uncheckedContentColor = palette.textSecondary,
        )
    }

    BackHandler(enabled = showThemePicker) {
        showThemePicker = false
    }

    val filteredPresets = remember(selectedCategory) {
        if (selectedCategory == null) {
            ThemePreset.entries
        } else {
            ThemePreset.entries.filter { it.category == selectedCategory }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        ScreenScaffold(
            scrollState = activeListState,
            timeText = {},
            edgeButton = {
                EdgeButton(
                    onClick = {
                        if (showThemePicker) {
                            showThemePicker = false
                        } else {
                            val presets = ThemePreset.entries
                            val next = presets[(presets.indexOf(config.themePreset) + 1) % presets.size]
                            onUpdateConfig { it.copy(themePreset = next, customAccentArgb = null) }
                        }
                    },
                    colors = if (isAmbient) {
                        ButtonDefaults.buttonColors(
                            containerColor = Color.Black,
                            contentColor = palette.textMuted.copy(alpha = 0.45f),
                        )
                    } else {
                        ButtonDefaults.buttonColors()
                    },
                    border = if (isAmbient) {
                        ButtonDefaults.outlinedButtonBorder(
                            enabled = true,
                            borderColor = palette.ambientBorder,
                            borderWidth = 1.dp,
                        )
                    } else {
                        null
                    },
                    modifier = Modifier
                        .padding(bottom = 16.dp)
                        .scrollable(
                            activeListState,
                            orientation = Orientation.Vertical,
                            reverseDirection = true,
                            overscrollEffect = rememberOverscrollEffect(),
                        ),
                ) {
                    ClampHudFontScale(maxFontScale = 1.0f) {
                        Text(
                            text = if (showThemePicker) "DONE" else "NEXT THEME",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 12.5.sp,
                                lineHeight = 14.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            },
        ) { contentPadding ->
            val clearedPadding = PaddingValues(
                start = contentPadding.calculateStartPadding(layoutDirection),
                top = maxOf(contentPadding.calculateTopPadding(), 18.dp),
                end = contentPadding.calculateEndPadding(layoutDirection),
                bottom = contentPadding.calculateBottomPadding() + 24.dp,
            )

            if (!showThemePicker) {
                TransformingLazyColumn(
                    state = settingsListState,
                    contentPadding = clearedPadding,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    item(key = "header") {
                        ListHeader(
                            transformation = SurfaceTransformation(transformationSpec),
                            modifier = Modifier
                                .fillMaxWidth()
                                .transformedHeight(this, transformationSpec)
                                .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding),
                        ) {
                            ClampHudFontScale(maxFontScale = 1.0f) {
                                Text(
                                    text = "SUITLINK // SETTINGS",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (isAmbient) palette.accentSecondary.copy(alpha = 0.40f) else palette.accentSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    item(key = "haptics") {
                        SwitchButton(
                            checked = config.alertConfig.hapticsEnabled,
                            onCheckedChange = { enabled ->
                                onUpdateConfig { it.copy(alertConfig = it.alertConfig.copy(hapticsEnabled = enabled)) }
                            },
                            label = { Text("Hazard Haptics", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            colors = switchColors,
                            transformation = SurfaceTransformation(transformationSpec),
                            modifier = Modifier
                                .fillMaxWidth()
                                .transformedHeight(this, transformationSpec)
                                .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding),
                        )
                    }

                    item(key = "keep_awake") {
                        SwitchButton(
                            checked = config.keepScreenOnWhilePlaying,
                            onCheckedChange = { awake -> onUpdateConfig { it.copy(keepScreenOnWhilePlaying = awake) } },
                            label = { Text("Keep Awake", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            colors = switchColors,
                            transformation = SurfaceTransformation(transformationSpec),
                            modifier = Modifier
                                .fillMaxWidth()
                                .transformedHeight(this, transformationSpec)
                                .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding),
                        )
                    }

                    item(key = "theme_selector") {
                        Button(
                            onClick = { showThemePicker = true },
                            icon = {
                                ThemeDualSwatchDot(
                                    ringColor = if (isAmbient) Color(config.activeAccentArgb).copy(alpha = 0.45f) else Color(config.activeAccentArgb),
                                    coreColor = if (isAmbient) Color.Black else Color(config.themePreset.surfaceHex),
                                    size = 16.dp,
                                )
                            },
                            label = {
                                Text(
                                    text = config.themePreset.displayName,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            secondaryLabel = {
                                Text(
                                    text = config.themePreset.category.label,
                                    color = if (isAmbient) palette.textMuted.copy(alpha = 0.40f) else palette.accentSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isAmbient) Color.Black else palette.podFill,
                                contentColor = if (isAmbient) palette.textSecondary.copy(alpha = 0.50f) else palette.textHero,
                            ),
                            border = ButtonDefaults.outlinedButtonBorder(
                                enabled = true,
                                borderColor = if (isAmbient) palette.ambientBorder else palette.podBorder,
                                borderWidth = 1.25.dp,
                            ),
                            transformation = SurfaceTransformation(transformationSpec),
                            modifier = Modifier
                                .fillMaxWidth()
                                .transformedHeight(this, transformationSpec)
                                .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding),
                        )
                    }

                    item(key = "disclaimer") {
                        ClampHudFontScale(maxFontScale = 1.0f) {
                            Text(
                                text = "Unofficial Star Citizen companion. Not endorsed by RSI/CIG.",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isAmbient) palette.textMuted.copy(alpha = 0.40f) else palette.textMuted,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 24.dp, top = 6.dp, end = 24.dp, bottom = 12.dp),
                            )
                        }
                    }
                }
            } else {
                TransformingLazyColumn(
                    state = pickerListState,
                    contentPadding = clearedPadding,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    item(key = "picker_header") {
                        ListHeader(
                            transformation = SurfaceTransformation(transformationSpec),
                            modifier = Modifier
                                .fillMaxWidth()
                                .transformedHeight(this, transformationSpec)
                                .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding),
                        ) {
                            ClampHudFontScale(maxFontScale = 1.0f) {
                                Text(
                                    text = "SUITLINK // THEMES (${filteredPresets.size})",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (isAmbient) palette.accentSecondary.copy(alpha = 0.40f) else palette.accentSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    item(key = "category_chips") {
                        val categories: List<ThemeCategory?> = remember {
                            listOf<ThemeCategory?>(null) + ThemeCategory.entries
                        }
                        ClampHudFontScale(maxFontScale = 1.0f) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 2.dp),
                            ) {
                                categories.forEach { cat ->
                                    val selected = selectedCategory == cat
                                    CompactButton(
                                        onClick = { selectedCategory = cat },
                                        modifier = Modifier.widthIn(min = 56.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = when {
                                                isAmbient -> Color.Black
                                                selected -> palette.accent
                                                else -> palette.podFill.copy(alpha = 0.72f)
                                            },
                                            contentColor = when {
                                                isAmbient -> palette.textMuted.copy(alpha = if (selected) 0.55f else 0.35f)
                                                selected -> palette.onPrimary
                                                else -> palette.textSecondary
                                            },
                                        ),
                                        border = ButtonDefaults.outlinedButtonBorder(
                                            enabled = true,
                                            borderColor = when {
                                                isAmbient -> palette.ambientBorder
                                                selected -> palette.accent
                                                else -> palette.podBorder.copy(alpha = 0.4f)
                                            },
                                            borderWidth = 1.dp,
                                        ),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier.defaultMinSize(minWidth = 36.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = cat?.label ?: "All",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                textAlign = TextAlign.Center,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    items(filteredPresets, key = { it.name }) { preset ->
                        val isSelected = config.themePreset == preset
                        val presetColor = Color(preset.primaryHex)
                        Button(
                            onClick = {
                                onUpdateConfig { it.copy(themePreset = preset, customAccentArgb = null) }
                            },
                            icon = {
                                ThemeDualSwatchDot(
                                    ringColor = if (isAmbient) presetColor.copy(alpha = 0.40f) else presetColor,
                                    coreColor = if (isAmbient) Color.Black else Color(preset.surfaceHex),
                                    size = 14.dp,
                                )
                            },
                            label = {
                                Text(
                                    text = preset.displayName,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            secondaryLabel = {
                                Text(
                                    text = if (isSelected) "Active • ${preset.category.label}" else preset.category.label,
                                    color = when {
                                        isAmbient -> palette.textMuted.copy(alpha = 0.40f)
                                        isSelected -> presetColor
                                        else -> palette.textMuted
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = when {
                                    isAmbient -> Color.Black
                                    isSelected -> palette.podFill
                                    else -> Color(preset.surfaceHex).copy(alpha = 0.65f)
                                },
                                contentColor = when {
                                    isAmbient -> palette.textSecondary.copy(alpha = 0.45f)
                                    isSelected -> palette.textHero
                                    else -> palette.textSecondary
                                },
                            ),
                            border = ButtonDefaults.outlinedButtonBorder(
                                enabled = true,
                                borderColor = when {
                                    isAmbient -> palette.ambientBorder
                                    isSelected -> presetColor
                                    else -> Color(preset.podBorderHex).copy(alpha = 0.45f)
                                },
                                borderWidth = if (isSelected && !isAmbient) 1.5.dp else 1.dp,
                            ),
                            transformation = SurfaceTransformation(transformationSpec),
                            modifier = Modifier
                                .fillMaxWidth()
                                .transformedHeight(this, transformationSpec)
                                .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding),
                        )
                    }
                }
            }
        }
    }
}

internal fun resolveOfflineStatusText(
    bridgeState: WatchBridgeState,
    snapshotState: ConnectionState,
): Pair<String, String> {
    if (!bridgeState.phoneReachable) {
        return "PHONE OFFLINE" to "Connect watch to phone"
    }
    if (!bridgeState.bridgeRunning) {
        return "BRIDGE STOPPED" to "Start Bridge on phone"
    }
    val effectiveState = if (snapshotState != ConnectionState.DISCONNECTED) {
        snapshotState
    } else {
        bridgeState.pcConnectionState
    }
    return when (effectiveState) {
        ConnectionState.UNAUTHENTICATED -> "AUTH REQUIRED" to "Check passphrase on phone"
        ConnectionState.STANDBY_FRONT_END -> "UPLINK STANDBY" to "Star Citizen in menu"
        ConnectionState.STANDBY_LOADING -> "LOADING UNIVERSE" to "Waiting for character..."
        else -> "BRIDGE ACTIVE" to (
            bridgeState.statusDetail?.trim()?.takeIf { it.isNotEmpty() }
                ?: "Connecting to Star Citizen..."
            )
    }
}

@Composable
private fun OfflineStatusPod(
    bridgeStateFlow: StateFlow<WatchBridgeState>,
    snapshotState: ConnectionState,
    isAmbient: Boolean,
) {
    val bridgeState by bridgeStateFlow.collectAsState()
    val palette = LocalSuitLinkPalette.current
    val (headline, detail) = resolveOfflineStatusText(bridgeState, snapshotState)
    val accent = when (headline) {
        "AUTH REQUIRED" -> palette.hazard
        "UPLINK STANDBY", "LOADING UNIVERSE" -> palette.warning
        "BRIDGE ACTIVE" -> palette.accent
        else -> palette.podBorder
    }
    SuitLinkSystemStatusPod(
        headline = headline,
        detail = detail,
        accentColor = accent,
        isAmbient = isAmbient,
    )
}

@Preview(device = "id:wearos_small_round", showSystemUi = true)
@Composable
private fun SuitLinkWatchAppPreview() {
    SuitLinkWatchApp(
        snapshot = PlayerTelemetrySnapshot(
            connectionState = ConnectionState.ACTIVE,
            healthPct = 97f,
            bloodOxygenPct = 100f,
            thirstPct = 50f,
            hungerPct = 88f,
            heartRateBpm = 60,
            bodyTempC = 37f,
            intoxicationLevel = IntoxicationLevel.SOBER,
            externalTempC = 20f,
            ambientRadiationRate = 0f,
            breathableAtmosphere = true,
            pressureHpa = 1013,
            gravityG = 1f,
            locationSystem = "Stanton",
            locationLocal = "Area18",
            jurisdiction = "ArcCorp",
            armisticeZone = true,
            crimeStat = 0,
            uecBalance = 820_817L,
            playerName = "TestPilot",
            trackedContract = TrackedContractSnapshot(
                title = "Priority Cargo",
                objectiveText = "Deliver to Baijini Point",
            ),
        ),
        config = SuitLinkConfig(),
        onUpdateConfig = {},
        bridgeState = WatchBridgeState(
            phoneReachable = true,
            bridgeRunning = true,
            pcConfigured = true,
            pcConnectionState = ConnectionState.ACTIVE,
        ),
    )
}
