package com.unofficial.mobiglas.phone.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.unofficial.mobiglas.phone.bridge.ConnectionProbeResult
import com.unofficial.mobiglas.phone.bridge.LanHostValidator
import com.unofficial.mobiglas.protocol.ConnectionState
import com.unofficial.mobiglas.protocol.GameConnectionConfig
import com.unofficial.mobiglas.protocol.MobiGlasConfig
import com.unofficial.mobiglas.protocol.PlayerTelemetrySnapshot
import com.unofficial.mobiglas.protocol.ThemePreset
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhoneCompanionApp(
    connection: GameConnectionConfig?,
    bridgeRunning: Boolean,
    connectedWatches: Int,
    snapshotFlow: StateFlow<PlayerTelemetrySnapshot>,
    config: MobiGlasConfig,
    onSaveConnection: (GameConnectionConfig) -> Unit,
    onClearConnection: () -> Unit,
    onToggleBridge: (Boolean) -> Unit,
    onUpdateConfig: ((MobiGlasConfig) -> MobiGlasConfig) -> Unit,
    onTestConnection: (suspend (GameConnectionConfig) -> ConnectionProbeResult)? = null,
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
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Link, contentDescription = "Link") },
                    label = { Text("Link") },
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Palette, contentDescription = "Theme") },
                    label = { Text("Theme") },
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Tune, contentDescription = "Stats") },
                    label = { Text("Stats") },
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Default.Info, contentDescription = "About") },
                    label = { Text("About") },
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
        )
    }
}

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
) {
    val snapshot by snapshotFlow.collectAsState()
    val scope = rememberCoroutineScope()
    var isTesting by remember { mutableStateOf(false) }
    var probeResult by remember(connection) { mutableStateOf<ConnectionProbeResult?>(null) }

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                        color = MaterialTheme.colorScheme.primary,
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
                        modifier = Modifier.padding(top = 6.dp),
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

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
    config: MobiGlasConfig,
    onUpdateConfig: ((MobiGlasConfig) -> MobiGlasConfig) -> Unit,
) {
    val customAccents = listOf(0xFF5CE1E6L, 0xFF38BDF8L, 0xFF34D399L, 0xFFF59E0BL, 0xFFF87171L, 0xFFC084FCL)

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        item {
            Text("mobiGlas Colour Presets", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }

        itemsIndexed(ThemePreset.entries) { _, preset ->
            val selected = config.themePreset == preset && config.customAccentArgb == null
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        width = if (selected) 2.dp else 0.dp,
                        color = if (selected) Color(preset.primaryHex) else Color.Transparent,
                        shape = RoundedCornerShape(16.dp),
                    )
                    .clickable {
                        onUpdateConfig { it.copy(themePreset = preset, customAccentArgb = null) }
                    },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(14.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color(preset.primaryHex)),
                    )
                    Text(preset.displayName, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    if (selected) {
                        Text("Active", style = MaterialTheme.typography.labelMedium, color = Color(preset.primaryHex))
                    }
                }
            }
        }

        item {
            Text("Custom Accent Override", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                customAccents.forEach { argb ->
                    val active = config.customAccentArgb == argb
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color(argb))
                            .border(if (active) 3.dp else 1.dp, Color.White, CircleShape)
                            .clickable { onUpdateConfig { it.copy(customAccentArgb = argb) } },
                    )
                }
            }
        }

        item {
            SettingToggleRow(
                title = "Use Fahrenheit (°F)",
                subtitle = "Display body and external temperatures in °F instead of °C",
                checked = config.useFahrenheit,
                onCheckedChange = { useF -> onUpdateConfig { it.copy(useFahrenheit = useF) } },
            )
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
private fun StatsAndAlertsTab(
    config: MobiGlasConfig,
    onUpdateConfig: ((MobiGlasConfig) -> MobiGlasConfig) -> Unit,
) {
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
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
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(18.dp),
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
) {
    val scope = rememberCoroutineScope()
    var host by remember { mutableStateOf(initial?.host.orEmpty()) }
    var port by remember { mutableStateOf((initial?.port ?: GameConnectionConfig.DEFAULT_SC_GRPC_PORT).toString()) }
    var passphrase by remember { mutableStateOf(initial?.passphrase.orEmpty()) }
    var showPassphrase by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var isTesting by remember { mutableStateOf(false) }
    var probeResult by remember { mutableStateOf<ConnectionProbeResult?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Connect to Star Citizen PC") },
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
                )
                OutlinedTextField(
                    value = port,
                    onValueChange = {
                        port = it
                        errorText = null
                        probeResult = null
                    },
                    label = { Text("Port (default 2942)") },
                    singleLine = true,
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
                        .onSuccess { valid -> onSave(valid) }
                        .onFailure { err -> errorText = err.message }
                },
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
