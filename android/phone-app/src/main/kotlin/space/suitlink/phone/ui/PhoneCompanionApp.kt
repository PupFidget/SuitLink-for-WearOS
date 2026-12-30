package space.suitlink.phone.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import space.suitlink.phone.bridge.ConnectionProbeResult
import space.suitlink.phone.bridge.DiscoveredServer
import space.suitlink.phone.bridge.DiscoveryState
import space.suitlink.phone.bridge.LanHostValidator
import space.suitlink.phone.bridge.WatchInstallLaunchResult
import space.suitlink.phone.bridge.WatchInstallStatus
import space.suitlink.protocol.ConnectionState
import space.suitlink.protocol.GameConnectionConfig
import space.suitlink.protocol.SuitLinkConfig
import space.suitlink.protocol.PlayerTelemetrySnapshot
import space.suitlink.protocol.ThemeCategory
import space.suitlink.protocol.ThemePreset
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.hypot

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhoneCompanionApp(
    connection: GameConnectionConfig?,
    bridgeRunning: Boolean,
    connectedWatches: Int,
    snapshotFlow: StateFlow<PlayerTelemetrySnapshot>,
    config: SuitLinkConfig,
    onSaveConnection: (GameConnectionConfig) -> Unit,
    onClearConnection: () -> Unit,
    onToggleBridge: (Boolean) -> Unit,
    onUpdateConfig: ((SuitLinkConfig) -> SuitLinkConfig) -> Unit,
    onTestConnection: (suspend (GameConnectionConfig) -> ConnectionProbeResult)? = null,
    onDiscoverServers: ((Int) -> Flow<DiscoveryState>)? = null,
    watchInstallStatus: WatchInstallStatus = WatchInstallStatus(),
    onInstallWearApp: (suspend () -> WatchInstallLaunchResult)? = null,
    onInstallWatchFace: (suspend () -> WatchInstallLaunchResult)? = null,
    onRefreshWatchStatus: (() -> Unit)? = null,
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showConnectionDialog by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "SUITLINK",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Star Citizen 5.0 Companion • Watch Bridge",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        },
        bottomBar = {
            val navItemColors = NavigationBarItemDefaults.colors(
                selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                selectedTextColor = MaterialTheme.colorScheme.primary,
                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Link, contentDescription = "Link") },
                    label = { Text("Link") },
                    colors = navItemColors,
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Palette, contentDescription = "Theme") },
                    label = { Text("Theme") },
                    colors = navItemColors,
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Tune, contentDescription = "Stats") },
                    label = { Text("Stats") },
                    colors = navItemColors,
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Default.Info, contentDescription = "About") },
                    label = { Text("About") },
                    colors = navItemColors,
                )
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
        ) {
            when (selectedTab) {
                0 -> LinkTab(
                    connection = connection,
                    bridgeRunning = bridgeRunning,
                    connectedWatches = connectedWatches,
                    snapshotFlow = snapshotFlow,
                    onOpenConnectionDialog = { showConnectionDialog = true },
                    onClearConnection = onClearConnection,
                    onToggleBridge = onToggleBridge,
                    onTestConnection = onTestConnection,
                    watchInstallStatus = watchInstallStatus,
                    onInstallWearApp = onInstallWearApp,
                    onInstallWatchFace = onInstallWatchFace,
                    onRefreshWatchStatus = onRefreshWatchStatus,
                )
                1 -> ThemeTab(config = config, onUpdateConfig = onUpdateConfig)
                2 -> StatsAndAlertsTab(config = config, onUpdateConfig = onUpdateConfig)
                else -> AboutTab()
            }
        }
    }

    if (showConnectionDialog) {
        GameConnectionDialog(
            initial = connection,
            onDismiss = { showConnectionDialog = false },
            onSave = { cfg ->
                onSaveConnection(cfg)
                showConnectionDialog = false
            },
            onTestConnection = onTestConnection,
            onDiscoverServers = onDiscoverServers,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LinkTab(
    connection: GameConnectionConfig?,
    bridgeRunning: Boolean,
    connectedWatches: Int,
    snapshotFlow: StateFlow<PlayerTelemetrySnapshot>,
    onOpenConnectionDialog: () -> Unit,
    onClearConnection: () -> Unit,
    onToggleBridge: (Boolean) -> Unit,
    onTestConnection: (suspend (GameConnectionConfig) -> ConnectionProbeResult)? = null,
    watchInstallStatus: WatchInstallStatus = WatchInstallStatus(),
    onInstallWearApp: (suspend () -> WatchInstallLaunchResult)? = null,
    onInstallWatchFace: (suspend () -> WatchInstallLaunchResult)? = null,
    onRefreshWatchStatus: (() -> Unit)? = null,
) {
    val snapshot by snapshotFlow.collectAsState()
    val scope = rememberCoroutineScope()
    var isTesting by remember { mutableStateOf(false) }
    var probeResult by remember(connection) { mutableStateOf<ConnectionProbeResult?>(null) }
    var isLaunchingInstall by remember { mutableStateOf(false) }
    var installResult by remember { mutableStateOf<WatchInstallLaunchResult?>(null) }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Star Citizen PC & Watch Status", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = when (snapshot.connectionState) {
                            ConnectionState.ACTIVE -> "Live: Star Citizen 5.0 LIVE active"
                            ConnectionState.INCAPACITATED -> "Alert: Character incapacitated"
                            ConnectionState.STANDBY_FRONT_END -> "Standby: Star Citizen in main menu"
                            ConnectionState.STANDBY_LOADING -> "Standby: Loading into universe"
                            ConnectionState.CONNECTING -> "Connecting to Star Citizen..."
                            ConnectionState.UNAUTHENTICATED -> "Auth failed: check Game Telemetry Passphrase"
                            ConnectionState.DISCONNECTED -> if (bridgeRunning) "Waiting for Star Citizen..." else "Bridge stopped"
                        },
                        color = if (snapshot.connectionState == ConnectionState.UNAUTHENTICATED) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                    )
                    if (!snapshot.statusDetail.isNullOrBlank()) {
                        val isErrorDetail = snapshot.connectionState == ConnectionState.UNAUTHENTICATED ||
                            (bridgeRunning && snapshot.connectionState == ConnectionState.DISCONNECTED)
                        Text(
                            text = snapshot.statusDetail!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isErrorDetail) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = "Paired Wear OS watches reachable: $connectedWatches",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(top = 2.dp),
                    ) {
                        Button(
                            onClick = { onToggleBridge(!bridgeRunning) },
                            enabled = connection != null,
                        ) {
                            Text(if (bridgeRunning) "Stop Bridge" else "Start Bridge")
                        }
                        OutlinedButton(onClick = onOpenConnectionDialog) {
                            Text(if (connection == null) "Connect PC" else "Edit PC")
                        }
                    }
                }
            }
        }

        if (watchInstallStatus.hasAnyWatch) {
            item {
                val needsWearApp = !watchInstallStatus.allWearAppsInstalled
                val needsWatchFace = !watchInstallStatus.allWatchFacesInstalled
                val endsWithButtons = (needsWearApp || needsWatchFace) && installResult == null
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(
                            start = 16.dp,
                            top = 16.dp,
                            end = 16.dp,
                            bottom = if (endsWithButtons) 12.dp else 16.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Wear OS Apps", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            if (onRefreshWatchStatus != null) {
                                CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                                    TextButton(
                                        onClick = {
                                            installResult = null
                                            onRefreshWatchStatus()
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.height(20.dp),
                                    ) {
                                        Text(
                                            text = "Refresh",
                                            style = MaterialTheme.typography.labelMedium.copy(lineHeight = 14.sp),
                                        )
                                    }
                                }
                            }
                        }

                        watchInstallStatus.nodes.forEach { node ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(node.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(
                                    text = if (node.wearAppInstalled) {
                                        "SuitLink HUD: Installed"
                                    } else {
                                        "SuitLink HUD: Not installed"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (node.wearAppInstalled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                )
                                Text(
                                    text = when {
                                        node.watchFaceInstalled -> "SuitLink Watch Face: Installed"
                                        !node.wearAppInstalled -> "SuitLink Watch Face: Not detected (install SuitLink HUD to auto-detect)"
                                        else -> "SuitLink Watch Face: Not installed"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (node.watchFaceInstalled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        if (needsWearApp || needsWatchFace) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 2.dp),
                            ) {
                                if (needsWearApp && onInstallWearApp != null) {
                                    Button(
                                        enabled = !isLaunchingInstall,
                                        onClick = {
                                            isLaunchingInstall = true
                                            installResult = null
                                            scope.launch {
                                                installResult = try {
                                                    onInstallWearApp()
                                                } finally {
                                                    isLaunchingInstall = false
                                                }
                                            }
                                        },
                                    ) {
                                        Text(if (isLaunchingInstall) "Opening..." else "Install SuitLink HUD")
                                    }
                                }
                                if (needsWatchFace && onInstallWatchFace != null) {
                                    if (needsWearApp) {
                                        OutlinedButton(
                                            enabled = !isLaunchingInstall,
                                            onClick = {
                                                isLaunchingInstall = true
                                                installResult = null
                                                scope.launch {
                                                    installResult = try {
                                                        onInstallWatchFace()
                                                    } finally {
                                                        isLaunchingInstall = false
                                                    }
                                                }
                                            },
                                        ) {
                                            Text("Install Watch Face")
                                        }
                                    } else {
                                        Button(
                                            enabled = !isLaunchingInstall,
                                            onClick = {
                                                isLaunchingInstall = true
                                                installResult = null
                                                scope.launch {
                                                    installResult = try {
                                                        onInstallWatchFace()
                                                    } finally {
                                                        isLaunchingInstall = false
                                                    }
                                                }
                                            },
                                        ) {
                                            Text(if (isLaunchingInstall) "Opening..." else "Install Watch Face")
                                        }
                                    }
                                }
                            }
                        }

                        installResult?.let { result ->
                            Text(
                                text = result.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (result.launchedCount > 0 && result.failedCount == 0) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                            )
                        }
                    }
                }
            }
        }

        item {
            val endsWithButtons = connection != null && !isTesting && probeResult == null
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(
                        start = 16.dp,
                        top = 16.dp,
                        end = 16.dp,
                        bottom = if (endsWithButtons) 12.dp else 16.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("Gaming PC Connection", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (connection == null) {
                        Text(
                            "In Star Citizen: Options > Comms, FOIP, VR & Head Tracking. Set Game Telemetry = Yes, Local Services Access = External, and Game Telemetry Actions = No. Then tap Connect PC and enter your PC's LAN IP and passphrase.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text("Endpoint: grpc://${connection.host}:${connection.port}", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Passphrase: stored securely in Android Keystore (never sent to watch)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(top = 2.dp),
                        ) {
                            if (onTestConnection != null) {
                                OutlinedButton(
                                    enabled = !isTesting,
                                    onClick = {
                                        isTesting = true
                                        probeResult = null
                                        scope.launch {
                                            probeResult = try {
                                                onTestConnection(connection)
                                            } finally {
                                                isTesting = false
                                            }
                                        }
                                    },
                                ) {
                                    Text(if (isTesting) "Testing..." else "Test Connection")
                                }
                            }
                            TextButton(
                                onClick = {
                                    probeResult = null
                                    onClearConnection()
                                },
                            ) {
                                Text("Disconnect PC", color = MaterialTheme.colorScheme.error)
                            }
                        }
                        if (isTesting) {
                            Text(
                                text = "Probing Star Citizen telemetry endpoint...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        probeResult?.let { result ->
                            Text(
                                text = result.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (result.success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Trusted Network Advisory", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Star Citizen's External gRPC service is unencrypted. Keep Game Telemetry Actions set to No and use this only on a trusted private Wi-Fi or VPN. SuitLink restricts connections to private LAN/VPN addresses.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (snapshot.isLiveInGame) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Live Player Feed Preview", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text("Health ${snapshot.formattedPercent(snapshot.healthPct)} • O2 ${snapshot.formattedPercent(snapshot.bloodOxygenPct)} • ${snapshot.formattedHeartRate()}")
                        Text("Atmo ${snapshot.formattedAtmosphere()} • ${snapshot.formattedLocationLine()}")
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemeTab(
    config: SuitLinkConfig,
    onUpdateConfig: ((SuitLinkConfig) -> SuitLinkConfig) -> Unit,
) {
    val customAccents = listOf(0xFF5CE1E6L, 0xFF38BDF8L, 0xFF34D399L, 0xFFF59E0BL, 0xFFF87171L, 0xFFC084FCL)
    val tokens = LocalPhoneThemeTokens.current
    var selectedCategoryName by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedCategory = remember(selectedCategoryName) {
        ThemeCategory.entries.firstOrNull { it.name == selectedCategoryName }
    }
    val filteredPresets = remember(selectedCategory) {
        if (selectedCategory == null) {
            ThemePreset.entries
        } else {
            ThemePreset.entries.filter { it.category == selectedCategory }
        }
    }
    val presetRows = remember(filteredPresets) {
        filteredPresets.chunked(2)
    }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        item {
            LiveMiniHudPreviewHeader(
                config = config,
                tokens = tokens,
            )
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "SuitLink Cockpit Themes",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    item {
                        FilterChip(
                            selected = selectedCategory == null,
                            onClick = { selectedCategoryName = null },
                            label = { Text("All (${ThemePreset.entries.size})") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selectedCategory == null,
                                selectedBorderColor = MaterialTheme.colorScheme.primary,
                                borderColor = MaterialTheme.colorScheme.outline,
                            ),
                        )
                    }
                    items(ThemeCategory.entries, key = { it.name }) { category ->
                        val isCatSelected = selectedCategory == category
                        FilterChip(
                            selected = isCatSelected,
                            onClick = {
                                selectedCategoryName = if (isCatSelected) null else category.name
                            },
                            label = { Text(category.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = isCatSelected,
                                selectedBorderColor = MaterialTheme.colorScheme.primary,
                                borderColor = MaterialTheme.colorScheme.outline,
                            ),
                        )
                    }
                }
            }
        }

        items(presetRows, key = { row -> row.joinToString("-") { it.name } }) { rowPresets ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                rowPresets.forEach { preset ->
                    ThemeGridCard(
                        preset = preset,
                        selected = config.themePreset == preset && config.customAccentArgb == null,
                        activeBasePreset = config.themePreset == preset && config.customAccentArgb != null,
                        activeOverrideAccentArgb = config.customAccentArgb,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            onUpdateConfig { it.copy(themePreset = preset, customAccentArgb = null) }
                        },
                    )
                }
                if (rowPresets.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(14.dp),
                ) {
                    Text(
                        text = "Custom Accent Override",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        customAccents.forEach { argb ->
                            val active = config.customAccentArgb == argb
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Color(argb))
                                    .border(
                                        width = if (active) 3.dp else 1.dp,
                                        color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
                                        shape = CircleShape,
                                    )
                                    .clickable { onUpdateConfig { it.copy(customAccentArgb = argb) } },
                            )
                        }
                    }
                    if (config.customAccentArgb != null) {
                        AssistChip(
                            onClick = { onUpdateConfig { it.copy(customAccentArgb = null) } },
                            label = { Text("Reset to Preset Accent") },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                labelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                leadingIconContentColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    }
                    Text(
                        text = "Overrides accent borders and progress arcs in the Watch App, Widget, and Phone App. Watch Face colors are set in your Wear OS companion app.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            SettingToggleRow(
                title = "Keep Watch Screen Awake",
                subtitle = "Keep the Watch App visible while Star Citizen is active",
                checked = config.keepScreenOnWhilePlaying,
                onCheckedChange = { awake -> onUpdateConfig { it.copy(keepScreenOnWhilePlaying = awake) } },
            )
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(16.dp),
            ) {
                Text(
                    text = "Tip: To change Watch Face colours and complication slots, open your official Wear OS / Pixel Watch app and customize the Watch Face directly just like any standard watch face.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp),
                )
            }
        }
    }
}

@Composable
private fun LiveMiniHudPreviewHeader(
    config: SuitLinkConfig,
    tokens: PhoneThemeTokens,
) {
    val preset = config.themePreset
    val activeAccent = Color(config.activeAccentArgb)
    val trackColor = Color(preset.trackHex)
    val podFill = Color(preset.surfaceHex).copy(alpha = 0.86f)
    val heroText = Color(preset.heroHex)
    val secondaryText = Color(preset.textSecondaryHex)

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, tokens.podBorder.copy(alpha = 0.45f)),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
        ) {
            // 120.dp Circular Mini-HUD Preview Dial (fontScale clamped to 1.0f inside miniature dial)
            val baseDensity = LocalDensity.current
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(120.dp)
                    .clip(CircleShape)
                    .background(Color.Black)
                    .border(1.dp, tokens.podBorder.copy(alpha = 0.35f), CircleShape),
            ) {
                CompositionLocalProvider(
                    LocalDensity provides Density(density = baseDensity.density, fontScale = 1.0f),
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val radius = size.minDimension / 2f
                        val center = Offset(size.width / 2f, size.height / 2f)

                        // Active theme radialCenter -> radialMid -> OLED black glow
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(tokens.radialCenter, tokens.radialMid, Color.Black),
                                center = center,
                                radius = radius,
                            ),
                            radius = radius,
                            center = center,
                        )

                        // Dot-matrix hint
                        val stepPx = 7.dp.toPx()
                        val dotRadius = 0.9.dp.toPx()
                        val maxDotDist = radius * 0.78f
                        var y = center.y - maxDotDist
                        while (y <= center.y + maxDotDist) {
                            var x = center.x - maxDotDist
                            while (x <= center.x + maxDotDist) {
                                val dist = hypot((x - center.x).toDouble(), (y - center.y).toDouble()).toFloat()
                                if (dist <= maxDotDist) {
                                    val fade = (1f - (dist / maxDotDist)) * 0.48f
                                    drawCircle(
                                        color = tokens.dotColor.copy(alpha = fade),
                                        radius = dotRadius,
                                        center = Offset(x, y),
                                    )
                                }
                                x += stepPx
                            }
                            y += stepPx
                        }

                        // 2 outer bezel arcs (.0 active over .2 track)
                        val arcStroke = 4.5.dp.toPx()
                        val arcInset = 6.dp.toPx()
                        val arcSize = Size(size.width - arcInset * 2f, size.height - arcInset * 2f)
                        val arcTopLeft = Offset(arcInset, arcInset)

                        // Left outer arc (130° to 230°)
                        drawArc(
                            color = trackColor,
                            startAngle = 132f,
                            sweepAngle = 96f,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = Stroke(width = arcStroke, cap = StrokeCap.Round),
                        )
                        drawArc(
                            color = activeAccent,
                            startAngle = 228f,
                            sweepAngle = -74f,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = Stroke(width = arcStroke, cap = StrokeCap.Round),
                        )

                        // Right outer arc (-48° to 48°)
                        drawArc(
                            color = trackColor,
                            startAngle = -48f,
                            sweepAngle = 96f,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = Stroke(width = arcStroke, cap = StrokeCap.Round),
                        )
                        drawArc(
                            color = activeAccent,
                            startAngle = 48f,
                            sweepAngle = -82f,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = Stroke(width = arcStroke, cap = StrokeCap.Round),
                        )

                        // 2 mini curved pods (38.dp x 28.dp raised to center.y - 23.dp)
                        val podWidth = 38.dp.toPx()
                        val podHeight = 28.dp.toPx()
                        val podCorner = CornerRadius(9.dp.toPx(), 9.dp.toPx())
                        val leftPodTopLeft = Offset(center.x - podWidth - 3.dp.toPx(), center.y - 23.dp.toPx())
                        val rightPodTopLeft = Offset(center.x + 3.dp.toPx(), center.y - 23.dp.toPx())

                        listOf(leftPodTopLeft, rightPodTopLeft).forEach { topLeft ->
                            drawRoundRect(
                                color = podFill,
                                topLeft = topLeft,
                                size = Size(podWidth, podHeight),
                                cornerRadius = podCorner,
                            )
                            drawRoundRect(
                                color = activeAccent.copy(alpha = 0.85f),
                                topLeft = topLeft,
                                size = Size(podWidth, podHeight),
                                cornerRadius = podCorner,
                                style = Stroke(width = 1.2.dp.toPx()),
                            )
                        }
                    }

                    // Text centered inside fixed 38.dp x 28.dp pod boxes + semantic SAFE badge
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 37.dp),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.size(width = 38.dp, height = 28.dp),
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("HP", fontSize = 6.5.sp, color = secondaryText, fontWeight = FontWeight.SemiBold, lineHeight = 8.sp)
                                    Text("97%", fontSize = 9.sp, color = heroText, fontWeight = FontWeight.Bold, lineHeight = 10.sp)
                                }
                            }
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.size(width = 38.dp, height = 28.dp),
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("O₂", fontSize = 6.5.sp, color = secondaryText, fontWeight = FontWeight.SemiBold, lineHeight = 8.sp)
                                    Text("100%", fontSize = 9.sp, color = heroText, fontWeight = FontWeight.Bold, lineHeight = 10.sp)
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(podFill)
                                .border(0.8.dp, tokens.safe.copy(alpha = 0.8f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                        ) {
                            Text(
                                text = "SAFE",
                                fontSize = 6.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = tokens.safe,
                                lineHeight = 8.sp,
                            )
                        }
                    }
                }
            }

            // Active theme details + SAFE / WARN / HAZARD semantic pills
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = preset.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = heroText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                Text(
                    text = if (config.customAccentArgb != null) {
                        "${preset.category.label} • Custom Accent"
                    } else {
                        preset.category.label
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = activeAccent,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = preset.tagline,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SemanticPreviewPill(label = "SAFE", color = tokens.safe, fillColor = podFill)
                    SemanticPreviewPill(label = "WARN", color = tokens.warning, fillColor = podFill)
                    SemanticPreviewPill(label = "HAZARD", color = tokens.hazard, fillColor = podFill)
                }
            }
        }
    }
}

@Composable
private fun SemanticPreviewPill(
    label: String,
    color: Color,
    fillColor: Color,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(fillColor)
            .border(1.dp, color.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = label,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = color,
            lineHeight = 11.sp,
        )
    }
}

@Composable
private fun ThemeGridCard(
    preset: ThemePreset,
    selected: Boolean,
    activeBasePreset: Boolean,
    activeOverrideAccentArgb: Long?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val cardBorderColor = when {
        selected -> Color(preset.primaryHex)
        activeBasePreset && activeOverrideAccentArgb != null -> Color(activeOverrideAccentArgb)
        else -> Color(preset.podBorderHex).copy(alpha = 0.28f)
    }
    val cardBorderWidth = if (selected || activeBasePreset) 2.dp else 1.dp

    val channels = listOf(
        Color(preset.primaryHex),
        Color(preset.secondaryHex),
        Color(preset.trackHex),
        Color(preset.surfaceHex),
        Color(preset.heroHex),
    )

    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = Color(preset.surfaceHex)),
        border = BorderStroke(cardBorderWidth, cardBorderColor),
        shape = RoundedCornerShape(18.dp),
        modifier = modifier,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(18.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    channels.forEachIndexed { idx, channelColor ->
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(channelColor)
                                .then(
                                    if (idx == 3) {
                                        Modifier.border(
                                            1.dp,
                                            Color(preset.podBorderHex).copy(alpha = 0.55f),
                                            CircleShape,
                                        )
                                    } else {
                                        Modifier
                                    },
                                ),
                        )
                    }
                }
                if (selected) {
                    Text(
                        text = "Active",
                        style = MaterialTheme.typography.labelSmall.copy(lineHeight = 13.sp),
                        fontWeight = FontWeight.Bold,
                        color = Color(preset.primaryHex),
                        maxLines = 1,
                    )
                } else if (activeBasePreset) {
                    Text(
                        text = "Base",
                        style = MaterialTheme.typography.labelSmall.copy(lineHeight = 13.sp),
                        fontWeight = FontWeight.SemiBold,
                        color = Color(activeOverrideAccentArgb ?: preset.primaryHex),
                        maxLines = 1,
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = preset.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color(preset.heroHex),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = preset.tagline,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(preset.textMutedHex),
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun StatsAndAlertsTab(
    config: SuitLinkConfig,
    onUpdateConfig: ((SuitLinkConfig) -> SuitLinkConfig) -> Unit,
) {
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item { Spacer(Modifier.height(8.dp)) }

        item {
            SettingToggleRow(
                title = "Haptic Hazard Alerts",
                subtitle = "Subtle watch vibration on low health, low O2, hazardous atmosphere, radiation, or downed state",
                checked = config.alertConfig.hapticsEnabled,
                onCheckedChange = { enabled ->
                    onUpdateConfig { it.copy(alertConfig = it.alertConfig.copy(hapticsEnabled = enabled)) }
                },
            )
            Spacer(Modifier.height(6.dp))
            Text("Watch App Stats & Order", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }

        itemsIndexed(config.statOrder, key = { _, id -> id.name }) { index, stat ->
            val enabled = stat in config.visibleStats
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(14.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(stat.label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    IconButton(
                        enabled = index > 0,
                        onClick = {
                            onUpdateConfig { current ->
                                val list = current.statOrder.toMutableList()
                                val item = list.removeAt(index)
                                list.add(index - 1, item)
                                current.copy(statOrder = list)
                            }
                        },
                    ) {
                        Icon(Icons.Default.ArrowUpward, contentDescription = "Move up")
                    }
                    IconButton(
                        enabled = index < config.statOrder.lastIndex,
                        onClick = {
                            onUpdateConfig { current ->
                                val list = current.statOrder.toMutableList()
                                val item = list.removeAt(index)
                                list.add(index + 1, item)
                                current.copy(statOrder = list)
                            }
                        },
                    ) {
                        Icon(Icons.Default.ArrowDownward, contentDescription = "Move down")
                    }
                    Switch(
                        checked = enabled,
                        onCheckedChange = { checked ->
                            onUpdateConfig { current ->
                                val updated = current.visibleStats.toMutableSet()
                                if (checked) updated.add(stat) else updated.remove(stat)
                                current.copy(visibleStats = updated)
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun AboutTab() {
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Unofficial Community Project", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "This project is unofficial and independent. It is neither endorsed nor supported by Roberts Space Industries or Cloud Imperium Games.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "Free and non-commercial: no ads, no tracking, no in-app purchases. All player telemetry stays strictly on your Windows PC, Android phone, and Wear OS watch.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Open Source Licenses", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("• Star Citizen Telemetry Schema (sc.game.telemetry.v1, sc-5.0.4): Star Citizen Developer Terms and Licence", style = MaterialTheme.typography.bodySmall)
                    Text("• AndroidX Compose, Wear Compose M3, DataStore, Lifecycle: Apache-2.0", style = MaterialTheme.typography.bodySmall)
                    Text("• Kotlin, Coroutines, Serialization: Apache-2.0", style = MaterialTheme.typography.bodySmall)
                    Text("• gRPC-OkHttp & gRPC-Stub: Apache-2.0", style = MaterialTheme.typography.bodySmall)
                    Text("• Google Play Services Wearable: Android SDK License", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun GameConnectionDialog(
    initial: GameConnectionConfig?,
    onDismiss: () -> Unit,
    onSave: (GameConnectionConfig) -> Unit,
    onTestConnection: (suspend (GameConnectionConfig) -> ConnectionProbeResult)? = null,
    onDiscoverServers: ((Int) -> Flow<DiscoveryState>)? = null,
    watchInstallStatus: WatchInstallStatus = WatchInstallStatus(),
    onInstallWearApp: (suspend () -> WatchInstallLaunchResult)? = null,
    onInstallWatchFace: (suspend () -> WatchInstallLaunchResult)? = null,
    onRefreshWatchStatus: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var host by remember { mutableStateOf(initial?.host.orEmpty()) }
    var port by remember { mutableStateOf((initial?.port ?: GameConnectionConfig.DEFAULT_SC_GRPC_PORT).toString()) }
    var passphrase by remember { mutableStateOf(initial?.passphrase.orEmpty()) }
    var showPassphrase by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var isTesting by remember { mutableStateOf(false) }
    var probeResult by remember { mutableStateOf<ConnectionProbeResult?>(null) }
    var discoveryState by remember { mutableStateOf<DiscoveryState>(DiscoveryState.Idle) }
    var discoveryJob by remember { mutableStateOf<Job?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            discoveryJob?.cancel()
            discoveryJob = null
        }
    }

    val isScanning = discoveryState is DiscoveryState.Scanning

    AlertDialog(
        onDismissRequest = {
            discoveryJob?.cancel()
            onDismiss()
        },
        title = {
            Text(
                text = "Connect Gaming PC",
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                Text(
                    "Set Game Telemetry = Yes, Local Services Access = External, and Game Telemetry Actions = No in Star Citizen.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = host,
                    onValueChange = {
                        host = it
                        errorText = null
                        probeResult = null
                    },
                    label = { Text("Gaming PC LAN IP or Hostname") },
                    placeholder = { Text("192.168.1.50") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        autoCorrectEnabled = false,
                        capitalization = KeyboardCapitalization.None,
                        imeAction = ImeAction.Next,
                    ),
                )
                if (onDiscoverServers != null) {
                    OutlinedButton(
                        enabled = !isTesting,
                        onClick = {
                            if (isScanning) {
                                discoveryJob?.cancel()
                                discoveryJob = null
                                discoveryState = DiscoveryState.Idle
                            } else {
                                val parsedPort = port.trim().toIntOrNull()
                                if (parsedPort == null) {
                                    errorText = "Enter a valid port number (1024–65535)."
                                    return@OutlinedButton
                                }
                                LanHostValidator.validatePort(parsedPort)
                                    .onSuccess { validPort ->
                                        errorText = null
                                        probeResult = null
                                        discoveryJob?.cancel()
                                        discoveryJob = scope.launch {
                                            onDiscoverServers(validPort).collect { state ->
                                                discoveryState = state
                                            }
                                            discoveryJob = null
                                        }
                                    }
                                    .onFailure { err ->
                                        errorText = err.message
                                    }
                            }
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.size(6.dp))
                        Text(if (isScanning) "Cancel Scan" else "Scan LAN")
                    }
                    when (val state = discoveryState) {
                        DiscoveryState.Idle -> Unit
                        is DiscoveryState.Scanning -> {
                            val progress = if (state.totalCount > 0) {
                                (state.scannedCount.toFloat() / state.totalCount.toFloat()).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                text = "Scanning ${state.subnetLabel} (${state.scannedCount}/${state.totalCount})...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            state.servers.forEach { server ->
                                DiscoveredServerRow(
                                    server = server,
                                    onSelect = {
                                        discoveryJob?.cancel()
                                        discoveryJob = null
                                        host = server.host
                                        errorText = null
                                        probeResult = null
                                        discoveryState = DiscoveryState.Idle
                                    },
                                )
                            }
                        }
                        is DiscoveryState.Completed -> {
                            if (state.servers.isEmpty()) {
                                Text(
                                    text = "No servers found on ${state.subnetLabel} port ${port.trim()}. Verify Local Services Access = External and Firewall TCP ${port.trim()}.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                Text(
                                    text = "Found ${state.servers.size} host${if (state.servers.size == 1) "" else "s"} on ${state.subnetLabel}. Tap to use:",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                state.servers.forEach { server ->
                                    DiscoveredServerRow(
                                        server = server,
                                        onSelect = {
                                            host = server.host
                                            errorText = null
                                            probeResult = null
                                            discoveryState = DiscoveryState.Idle
                                        },
                                    )
                                }
                            }
                        }
                        is DiscoveryState.Error -> {
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = port,
                    onValueChange = {
                        port = it
                        errorText = null
                        probeResult = null
                    },
                    label = { Text("Port (default 2942)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Next,
                    ),
                )
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = {
                        passphrase = it
                        errorText = null
                        probeResult = null
                    },
                    label = { Text("Game Telemetry Passphrase") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false,
                        capitalization = KeyboardCapitalization.None,
                        imeAction = ImeAction.Done,
                    ),
                    visualTransformation = if (showPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showPassphrase = !showPassphrase }) {
                            Icon(
                                imageVector = if (showPassphrase) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (showPassphrase) "Hide passphrase" else "Show passphrase",
                            )
                        }
                    },
                )
                if (onTestConnection != null) {
                    OutlinedButton(
                        enabled = !isTesting,
                        onClick = {
                            val parsedPort = port.trim().toIntOrNull()
                            if (parsedPort == null) {
                                errorText = "Enter a valid port number (1024–65535)."
                                return@OutlinedButton
                            }
                            val candidate = GameConnectionConfig(host = host, port = parsedPort, passphrase = passphrase)
                            LanHostValidator.validateConfig(candidate)
                                .onSuccess { valid ->
                                    errorText = null
                                    probeResult = null
                                    isTesting = true
                                    scope.launch {
                                        probeResult = try {
                                            onTestConnection(valid)
                                        } finally {
                                            isTesting = false
                                        }
                                    }
                                }
                                .onFailure { err ->
                                    errorText = err.message
                                }
                        },
                    ) {
                        Text(if (isTesting) "Testing..." else "Test Connection")
                    }
                }
                if (isTesting) {
                    Text(
                        text = "Probing Star Citizen telemetry endpoint...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                probeResult?.let { result ->
                    Text(
                        text = result.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (result.success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
                if (errorText != null) {
                    Text(errorText!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsedPort = port.trim().toIntOrNull()
                    if (parsedPort == null) {
                        errorText = "Enter a valid port number (1024–65535)."
                        return@Button
                    }
                    val candidate = GameConnectionConfig(host = host, port = parsedPort, passphrase = passphrase)
                    LanHostValidator.validateConfig(candidate)
                        .onSuccess { valid ->
                            discoveryJob?.cancel()
                            onSave(valid)
                        }
                        .onFailure { err -> errorText = err.message }
                },
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    discoveryJob?.cancel()
                    onDismiss()
                },
            ) { Text("Cancel") }
        },
    )
}

@Composable
private fun DiscoveredServerRow(
    server: DiscoveredServer,
    onSelect: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (server.hostname != null) "${server.host} (${server.hostname})" else server.host,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = if (server.verifiedHttp2) "Star Citizen gRPC" else "Open port ${server.port}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (server.verifiedHttp2) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = "${server.latencyMs} ms",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
