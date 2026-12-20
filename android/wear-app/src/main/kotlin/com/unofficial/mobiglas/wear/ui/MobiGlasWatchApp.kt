package com.unofficial.mobiglas.wear.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.AmbientMode
import androidx.wear.compose.foundation.AmbientTickEffect
import androidx.wear.compose.foundation.LocalAmbientModeManager
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.PagerDefaults
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.material3.AnimatedPage
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.EdgeButton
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
import com.unofficial.mobiglas.protocol.ConnectionState
import com.unofficial.mobiglas.protocol.IntoxicationLevel
import com.unofficial.mobiglas.protocol.LocomotionState
import com.unofficial.mobiglas.protocol.MobiGlasConfig
import com.unofficial.mobiglas.protocol.PlayerStatId
import com.unofficial.mobiglas.protocol.PlayerTelemetrySnapshot
import com.unofficial.mobiglas.protocol.ThemePreset
import com.unofficial.mobiglas.protocol.TrackedContractSnapshot
import com.unofficial.mobiglas.wear.R

@Composable
fun MobiGlasWatchApp(
    snapshot: PlayerTelemetrySnapshot,
    config: MobiGlasConfig,
    onUpdateConfig: ((MobiGlasConfig) -> MobiGlasConfig) -> Unit,
) {
    val ambientManager = LocalAmbientModeManager.current
    val isAmbient = ambientManager?.currentAmbientMode is AmbientMode.Ambient
    var ambientMinuteTick by remember { mutableIntStateOf(0) }
    ambientManager?.AmbientTickEffect { ambientMinuteTick++ }

    SuitLinkTheme(config = config) {
        AppScaffold(
            timeText = {},
            modifier = Modifier.background(Color.Black),
        ) {
            val pagerState = rememberPagerState(pageCount = { 4 })

            HorizontalPagerScaffold(pagerState = pagerState) {
                HorizontalPager(
                    state = pagerState,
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
                            0 -> PhysicalStatusPage(snapshot, config, isAmbient)
                            1 -> SuitEnvironmentPage(snapshot, config, isAmbient)
                            2 -> LocationContractPage(snapshot, config, isAmbient)
                            else -> WatchSettingsPage(config, onUpdateConfig)
                        }
                    }
                }
            }
        }
    }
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
private fun PhysicalStatusPage(
    snapshot: PlayerTelemetrySnapshot,
    config: MobiGlasConfig,
    isAmbient: Boolean,
) {
    val palette = LocalSuitLinkPalette.current
    val isEmergency = snapshot.connectionState == ConnectionState.INCAPACITATED
    val o2Pct = snapshot.bloodOxygenPct
    val hydPct = snapshot.thirstPct
    val nutPct = snapshot.hungerPct
    val hpPct = snapshot.healthPct
    val o2Color = if ((o2Pct ?: 100f) <= 35f) palette.hazard else palette.accent
    val hydColor = if ((hydPct ?: 100f) <= 25f) palette.warning else palette.accent
    val nutColor = if ((nutPct ?: 100f) <= 25f) palette.warning else palette.accent
    val healthAccent = when {
        snapshot.isCriticalHealth || isEmergency -> palette.hazard
        (hpPct ?: 100f) <= 50f -> palette.warning
        else -> palette.accent
    }

    ScreenScaffold(timeText = {}) { contentPadding ->
        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            SuitLinkBackdrop(isAmbient = isAmbient, showReticle = true)

            SuitLinkCurvedHeader(
                title = if (isEmergency) "MEDICAL EMERGENCY" else "SUITLINK // PHYSICAL",
                isEmergency = isEmergency,
                isAmbient = isAmbient,
            )

            if (!snapshot.isLiveInGame) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(contentPadding)
                        .padding(horizontal = 30.dp),
                ) {
                    OfflineStatusPod(snapshot.connectionState, isAmbient)
                }
            } else {
                val pods = buildList {
                    if (PlayerStatId.HEALTH in config.visibleStats) {
                        add(
                            PodSlotData(
                                slot = HudPodSlot.TOP_LEFT,
                                label = "HEALTH",
                                valueText = snapshot.formattedPercent(hpPct),
                                iconRes = R.drawable.ic_complication_health,
                                valueColor = if (snapshot.isCriticalHealth) palette.hazard else palette.textPrimary,
                                borderAccent = if (snapshot.isCriticalHealth || isEmergency) palette.hazard else healthAccent.takeIf { it == palette.warning } ?: palette.podBorder,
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
                                valueColor = if (o2Color == palette.hazard) palette.hazard else palette.textPrimary,
                                borderAccent = if (o2Color == palette.hazard) palette.hazard else palette.podBorder,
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
                                valueColor = if (hydColor == palette.warning) palette.warning else palette.textPrimary,
                                borderAccent = if (hydColor == palette.warning) palette.warning else palette.podBorder,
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
                                valueColor = if (nutColor == palette.warning) palette.warning else palette.textPrimary,
                                borderAccent = if (nutColor == palette.warning) palette.warning else palette.podBorder,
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
                                compactValue = true,
                            ),
                        )
                    }
                    if (PlayerStatId.BODY_TEMP in config.visibleStats) {
                        add(
                            PodSlotData(
                                slot = HudPodSlot.BOT_RIGHT,
                                label = "BODY",
                                valueText = snapshot.formattedTemp(snapshot.bodyTempC, config.useFahrenheit),
                                compactValue = true,
                            ),
                        )
                    }
                }
                SuitLinkSixPodGrid(pods = pods, isAmbient = isAmbient)
            }

            SuitLinkPilotFooter(
                pilotHandle = snapshot.pilotHandle(),
                statusText = snapshot.formattedConnectionStatus(),
                isAmbient = isAmbient,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 20.dp),
            )
        }
    }
}

@Composable
private fun SuitEnvironmentPage(
    snapshot: PlayerTelemetrySnapshot,
    config: MobiGlasConfig,
    isAmbient: Boolean,
) {
    val palette = LocalSuitLinkPalette.current
    val isHazard = snapshot.isHazardAtmosphere || snapshot.isHighRadiation
    val atmoColor = if (snapshot.isHazardAtmosphere) palette.hazard else palette.safe
    val radColor = if (snapshot.isHighRadiation) palette.hazard else palette.warning
    val extColor = when {
        (snapshot.externalTempC ?: 0f) < -20f -> Color(0xFFBAE6FD)
        (snapshot.externalTempC ?: 0f) > 60f -> palette.hazard
        (snapshot.externalTempC ?: 0f) > 40f -> palette.warning
        else -> palette.textPrimary
    }
    val toxCode = snapshot.intoxicationLevel?.code ?: 0
    val toxColor = when {
        toxCode >= 3 -> palette.hazard
        toxCode >= 1 -> palette.warning
        else -> palette.safe
    }

    ScreenScaffold(timeText = {}) { contentPadding ->
        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            SuitLinkBackdrop(isAmbient = isAmbient, showReticle = true)

            SuitLinkCurvedHeader(
                title = "SUITLINK // SUIT & ENV",
                isEmergency = isHazard,
                isAmbient = isAmbient,
            )

            if (!snapshot.isLiveInGame) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(contentPadding)
                        .padding(horizontal = 30.dp),
                ) {
                    OfflineStatusPod(snapshot.connectionState, isAmbient)
                }
            } else {
                val pods = buildList {
                    if (PlayerStatId.ATMOSPHERE in config.visibleStats) {
                        add(
                            PodSlotData(
                                slot = HudPodSlot.TOP_LEFT,
                                label = "ATMOS",
                                valueText = snapshot.formattedAtmosphere(),
                                iconRes = R.drawable.ic_complication_env,
                                valueColor = atmoColor,
                                borderAccent = atmoColor,
                            ),
                        )
                    }
                    if (PlayerStatId.RADIATION in config.visibleStats) {
                        add(
                            PodSlotData(
                                slot = HudPodSlot.TOP_RIGHT,
                                label = "RAD",
                                valueText = snapshot.formattedRadiation(),
                                valueColor = radColor,
                                borderAccent = if (snapshot.isHighRadiation) palette.hazard else palette.podBorder,
                                compactValue = true,
                            ),
                        )
                    }
                    if (PlayerStatId.EXTERNAL_TEMP in config.visibleStats) {
                        add(
                            PodSlotData(
                                slot = HudPodSlot.MID_LEFT,
                                label = "EXT TEMP",
                                valueText = snapshot.formattedTemp(snapshot.externalTempC, config.useFahrenheit),
                                valueColor = extColor,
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
                                compactValue = true,
                            ),
                        )
                    }
                    if (PlayerStatId.INTOXICATION in config.visibleStats) {
                        add(
                            PodSlotData(
                                slot = HudPodSlot.BOT_RIGHT,
                                label = "TOX",
                                valueText = snapshot.intoxicationLevel?.label ?: PlayerTelemetrySnapshot.NO_DATA,
                                valueColor = toxColor,
                                borderAccent = toxColor,
                                compactValue = true,
                            ),
                        )
                    }
                }
                SuitLinkSixPodGrid(pods = pods, isAmbient = isAmbient)
            }

            SuitLinkPilotFooter(
                pilotHandle = snapshot.pilotHandle(),
                statusText = snapshot.formattedConnectionStatus(),
                isAmbient = isAmbient,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 20.dp),
            )
        }
    }
}

@Composable
private fun LocationContractPage(
    snapshot: PlayerTelemetrySnapshot,
    config: MobiGlasConfig,
    isAmbient: Boolean,
) {
    val palette = LocalSuitLinkPalette.current
    val (systemLine, localTitle) = formatLocationHeaderAndTitle(snapshot)
    val locomotionTag = snapshot.locomotion.hudLabel()
    val headerMeta = listOfNotNull(systemLine, locomotionTag).joinToString(" • ")

    ScreenScaffold(timeText = {}) { contentPadding ->
        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            SuitLinkBackdrop(isAmbient = isAmbient, showReticle = true)

            SuitLinkCurvedHeader(
                title = "SUITLINK // LOCATION",
                isEmergency = false,
                isAmbient = isAmbient,
            )

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 18.dp, end = 18.dp, top = 28.dp, bottom = 34.dp),
            ) {
                if (!snapshot.isLiveInGame) {
                    OfflineStatusPod(snapshot.connectionState, isAmbient)
                } else {
                    val showLocation = PlayerStatId.LOCATION in config.visibleStats
                    val showUec = PlayerStatId.UEC_BALANCE in config.visibleStats
                    if (showLocation || showUec) {
                        val podShape = RoundedCornerShape(10.dp)
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp)
                                .clip(podShape)
                                .background(if (isAmbient) Color.Black else palette.podFill, podShape)
                                .border(1.25.dp, if (isAmbient) Color(0xFF3A4A54) else palette.podBorder, podShape)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            if (showLocation) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_complication_location),
                                        contentDescription = null,
                                        tint = if (isAmbient) palette.iconTint.copy(alpha = 0.45f) else palette.iconTint,
                                        modifier = Modifier.size(11.dp),
                                    )
                                    Text(
                                        text = headerMeta.ifEmpty { "LOCATION" },
                                        style = SuitLinkHudText.podLabel,
                                        color = if (isAmbient) palette.textSecondary.copy(alpha = 0.42f) else palette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    text = localTitle,
                                    style = SuitLinkHudText.podValue,
                                    color = if (isAmbient) palette.textHero.copy(alpha = 0.55f) else palette.textHero,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (showUec) {
                                Text(
                                    text = snapshot.formattedUec(),
                                    style = SuitLinkHudText.miniValue,
                                    color = if (isAmbient) palette.accent.copy(alpha = 0.50f) else palette.accent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    val showLaw = PlayerStatId.JURISDICTION in config.visibleStats
                    val showCrime = PlayerStatId.CRIME_STAT in config.visibleStats
                    if (showLaw || showCrime) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (showLaw) {
                                val zoneText = when (snapshot.armisticeZone) {
                                    true -> "ARMISTICE"
                                    false -> "OPEN"
                                    null -> PlayerTelemetrySnapshot.NO_DATA
                                }
                                SuitLinkMiniPill(
                                    label = (snapshot.jurisdiction ?: "LAW").uppercase(),
                                    value = zoneText,
                                    accentColor = if (snapshot.armisticeZone == true) palette.safe else palette.warning,
                                    isAmbient = isAmbient,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (showCrime) {
                                SuitLinkMiniPill(
                                    label = "CRIME",
                                    value = snapshot.formattedCrimeStat(),
                                    accentColor = if ((snapshot.crimeStat ?: 0) > 0) palette.hazard else palette.safe,
                                    isAmbient = isAmbient,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }

                    if (PlayerStatId.CONTRACT in config.visibleStats && snapshot.trackedContract != null) {
                        val contract = snapshot.trackedContract!!
                        val podShape = RoundedCornerShape(10.dp)
                        val titleLine = if (contract.objectivesTotal > 0) {
                            "${contract.title.uppercase()}  ${contract.objectivesCompleted}/${contract.objectivesTotal}"
                        } else {
                            contract.title.uppercase()
                        }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(1.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp)
                                .clip(podShape)
                                .background(if (isAmbient) Color.Black else palette.podFill, podShape)
                                .border(1.dp, if (isAmbient) Color(0xFF3A4A54) else palette.podBorder.copy(alpha = 0.72f), podShape)
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = titleLine,
                                style = SuitLinkHudText.miniValue,
                                color = if (isAmbient) palette.textPrimary.copy(alpha = 0.50f) else palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!contract.objectiveText.isNullOrBlank()) {
                                Text(
                                    text = contract.objectiveText!!,
                                    style = SuitLinkHudText.miniLabel,
                                    color = if (isAmbient) palette.textSecondary.copy(alpha = 0.35f) else palette.textSecondary,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            SuitLinkPilotFooter(
                pilotHandle = snapshot.pilotHandle(),
                statusText = snapshot.formattedConnectionStatus(),
                isAmbient = isAmbient,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 20.dp),
            )
        }
    }
}

@Composable
private fun WatchSettingsPage(
    config: MobiGlasConfig,
    onUpdateConfig: ((MobiGlasConfig) -> MobiGlasConfig) -> Unit,
) {
    val palette = LocalSuitLinkPalette.current
    val listState = rememberTransformingLazyColumnState()
    val transformationSpec = rememberTransformationSpec()

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        SuitLinkBackdrop(
            isAmbient = false,
            showReticle = false,
        )

        ScreenScaffold(
            scrollState = listState,
            timeText = {},
            edgeButton = {
                EdgeButton(
                    onClick = {
                        val presets = ThemePreset.entries
                        val next = presets[(presets.indexOf(config.themePreset) + 1) % presets.size]
                        onUpdateConfig { it.copy(themePreset = next, customAccentArgb = null) }
                    },
                    modifier = Modifier.scrollable(
                        listState,
                        orientation = Orientation.Vertical,
                        reverseDirection = true,
                        overscrollEffect = rememberOverscrollEffect(),
                    ),
                ) {
                    Text(
                        text = "NEXT THEME",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    )
                }
            },
        ) { contentPadding ->
            TransformingLazyColumn(
                state = listState,
                contentPadding = contentPadding,
                modifier = Modifier.fillMaxSize(),
            ) {
                item {
                    ListHeader(
                        transformation = SurfaceTransformation(transformationSpec),
                        modifier = Modifier
                            .fillMaxWidth()
                            .transformedHeight(this, transformationSpec)
                            .minimumVerticalContentPadding(ListHeaderDefaults.minimumTopListContentPadding),
                    ) {
                        Text(
                            text = "SUITLINK // SETTINGS",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = palette.accentSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                item {
                    SwitchButton(
                        checked = config.alertConfig.hapticsEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateConfig { it.copy(alertConfig = it.alertConfig.copy(hapticsEnabled = enabled)) }
                        },
                        label = { Text("Hazard Haptics", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        colors = SwitchButtonDefaults.switchButtonColors(
                            checkedContainerColor = palette.podFill,
                            uncheckedContainerColor = palette.podFill.copy(alpha = 0.65f),
                            checkedContentColor = palette.textPrimary,
                            uncheckedContentColor = palette.textSecondary,
                        ),
                        transformation = SurfaceTransformation(transformationSpec),
                        modifier = Modifier
                            .fillMaxWidth()
                            .transformedHeight(this, transformationSpec)
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding),
                    )
                }

                item {
                    SwitchButton(
                        checked = config.useFahrenheit,
                        onCheckedChange = { useF -> onUpdateConfig { it.copy(useFahrenheit = useF) } },
                        label = { Text("Fahrenheit (°F)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        colors = SwitchButtonDefaults.switchButtonColors(
                            checkedContainerColor = palette.podFill,
                            uncheckedContainerColor = palette.podFill.copy(alpha = 0.65f),
                            checkedContentColor = palette.textPrimary,
                            uncheckedContentColor = palette.textSecondary,
                        ),
                        transformation = SurfaceTransformation(transformationSpec),
                        modifier = Modifier
                            .fillMaxWidth()
                            .transformedHeight(this, transformationSpec)
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding),
                    )
                }

                item {
                    SwitchButton(
                        checked = config.keepScreenOnWhilePlaying,
                        onCheckedChange = { awake -> onUpdateConfig { it.copy(keepScreenOnWhilePlaying = awake) } },
                        label = { Text("Keep Awake", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        colors = SwitchButtonDefaults.switchButtonColors(
                            checkedContainerColor = palette.podFill,
                            uncheckedContainerColor = palette.podFill.copy(alpha = 0.65f),
                            checkedContentColor = palette.textPrimary,
                            uncheckedContentColor = palette.textSecondary,
                        ),
                        transformation = SurfaceTransformation(transformationSpec),
                        modifier = Modifier
                            .fillMaxWidth()
                            .transformedHeight(this, transformationSpec)
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding),
                    )
                }

                items(ThemePreset.entries) { preset ->
                    val isSelected = config.themePreset == preset
                    val presetColor = Color(preset.primaryHex)
                    Button(
                        onClick = { onUpdateConfig { it.copy(themePreset = preset, customAccentArgb = null) } },
                        label = {
                            Text(
                                text = preset.displayName,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        secondaryLabel = if (isSelected) {
                            { Text("Active Theme", color = presetColor, maxLines = 1) }
                        } else {
                            null
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isSelected) palette.podFill else palette.podFill.copy(alpha = 0.58f),
                            contentColor = if (isSelected) palette.textHero else palette.textSecondary,
                        ),
                        border = ButtonDefaults.outlinedButtonBorder(
                            enabled = true,
                            borderColor = if (isSelected) presetColor else palette.podBorder.copy(alpha = 0.45f),
                            borderWidth = if (isSelected) 1.5.dp else 1.dp,
                        ),
                        transformation = SurfaceTransformation(transformationSpec),
                        modifier = Modifier
                            .fillMaxWidth()
                            .transformedHeight(this, transformationSpec)
                            .minimumVerticalContentPadding(ButtonDefaults.minimumVerticalListContentPadding),
                    )
                }

                item {
                    Text(
                        text = "Unofficial Star Citizen companion. Not endorsed by RSI/CIG.",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textMuted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun OfflineStatusPod(
    state: ConnectionState,
    isAmbient: Boolean,
) {
    val palette = LocalSuitLinkPalette.current
    val headline = when (state) {
        ConnectionState.STANDBY_FRONT_END -> "UPLINK STANDBY"
        ConnectionState.STANDBY_LOADING -> "LOADING UNIVERSE"
        ConnectionState.CONNECTING -> "ESTABLISHING LINK"
        ConnectionState.UNAUTHENTICATED -> "AUTH REQUIRED"
        else -> "SUITLINK OFFLINE"
    }
    val detail = when (state) {
        ConnectionState.STANDBY_FRONT_END -> "Star Citizen in menu"
        ConnectionState.STANDBY_LOADING -> "Waiting for character..."
        ConnectionState.CONNECTING -> "Syncing via Phone Companion"
        ConnectionState.UNAUTHENTICATED -> "Check passphrase on PC"
        else -> "Start Bridge on phone"
    }
    val shape = RoundedCornerShape(12.dp)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (isAmbient) Color.Black else palette.podFill, shape)
            .border(1.25.dp, if (isAmbient) Color(0xFF3A4A54) else palette.podBorder, shape)
            .padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
        Text(
            text = headline,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = if (isAmbient) palette.textMuted.copy(alpha = 0.55f) else palette.accent,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = detail,
            style = MaterialTheme.typography.labelSmall,
            color = if (isAmbient) palette.textSecondary.copy(alpha = 0.40f) else palette.textSecondary,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Preview(device = "id:wearos_small_round", showSystemUi = true)
@Composable
private fun MobiGlasWatchAppPreview() {
    MobiGlasWatchApp(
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
        config = MobiGlasConfig(),
        onUpdateConfig = {},
    )
}
