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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Tune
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.unofficial.mobiglas.protocol.ConnectionState
import com.unofficial.mobiglas.protocol.MobiGlasConfig
import com.unofficial.mobiglas.protocol.PairingPayload
import com.unofficial.mobiglas.protocol.PlayerStatId
import com.unofficial.mobiglas.protocol.PlayerTelemetrySnapshot
import com.unofficial.mobiglas.protocol.ProtocolJson
import com.unofficial.mobiglas.protocol.ThemePreset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhoneCompanionApp(
    pairing: PairingPayload?,
    bridgeRunning: Boolean,
    connectedWatches: Int,
    snapshot: PlayerTelemetrySnapshot,
    config: MobiGlasConfig,
    onSavePairing: (PairingPayload) -> Unit,
    onClearPairing: () -> Unit,
    onToggleBridge: (Boolean) -> Unit,
    onUpdateConfig: ((MobiGlasConfig) -> MobiGlasConfig) -> Unit,
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showPairingDialog by rememberSaveable { mutableStateOf(false) }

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
                    pairing = pairing,
                    bridgeRunning = bridgeRunning,
                    connectedWatches = connectedWatches,
                    snapshot = snapshot,
                    onOpenPairingDialog = { showPairingDialog = true },
                    onClearPairing = onClearPairing,
                    onToggleBridge = onToggleBridge,
                )
                1 -> ThemeTab(config = config, onUpdateConfig = onUpdateConfig)
                2 -> StatsAndAlertsTab(config = config, onUpdateConfig = onUpdateConfig)
                else -> AboutTab()
            }
        }
    }

    if (showPairingDialog) {
        PairingDialog(
            onDismiss = { showPairingDialog = false },
            onPair = { payload ->
                onSavePairing(payload)
                showPairingDialog = false
            },
        )
    }
}

@Composable
private fun LinkTab(
    pairing: PairingPayload?,
    bridgeRunning: Boolean,
    connectedWatches: Int,
    snapshot: PlayerTelemetrySnapshot,
    onOpenPairingDialog: () -> Unit,
    onClearPairing: () -> Unit,
    onToggleBridge: (Boolean) -> Unit,
) {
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
                    Text("PC Relay & Watch Status", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = when (snapshot.connectionState) {
                            ConnectionState.ACTIVE -> "Live: Star Citizen 5.0 LIVE active"
                            ConnectionState.INCAPACITATED -> "Alert: Character incapacitated"
                            ConnectionState.STANDBY_FRONT_END -> "Standby: Star Citizen in main menu"
                            ConnectionState.STANDBY_LOADING -> "Standby: Loading into universe"
                            ConnectionState.CONNECTING -> "Connecting to Windows PC relay..."
                            ConnectionState.UNAUTHENTICATED -> "Auth failed: re-pair or check PC passphrase"
                            ConnectionState.DISCONNECTED -> if (bridgeRunning) "Waiting for Windows relay..." else "Bridge stopped"
                        },
                        color = MaterialTheme.colorScheme.primary,
                    )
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
                            enabled = pairing != null,
                        ) {
                            Text(if (bridgeRunning) "Stop Bridge" else "Start Bridge")
                        }
                        OutlinedButton(onClick = onOpenPairingDialog) {
                            Text(if (pairing == null) "Pair PC Relay" else "Re-Pair")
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
                    Text("Paired Windows PC", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (pairing == null) {
                        Text(
                            "Run `sc-wear-relay --show-pairing` on your Windows PC, then enter or paste the pairing payload here. The Star Citizen Game Telemetry Passphrase always stays on your Windows PC.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text("Endpoint: wss://${pairing.host}:${pairing.port}", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Pinned Cert SHA-256: ${pairing.certSha256.take(16)}...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = onClearPairing) {
                            Text("Unpair PC", color = MaterialTheme.colorScheme.error)
                        }
                    }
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
                    Text("• Star Citizen SDK crates (sc-5.0.4): Star Citizen Developer Terms and Licence", style = MaterialTheme.typography.bodySmall)
                    Text("• AndroidX Compose, Wear Compose M3, DataStore, Lifecycle: Apache-2.0", style = MaterialTheme.typography.bodySmall)
                    Text("• Kotlin, Coroutines, Serialization: Apache-2.0", style = MaterialTheme.typography.bodySmall)
                    Text("• OkHttp: Apache-2.0", style = MaterialTheme.typography.bodySmall)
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
private fun PairingDialog(
    onDismiss: () -> Unit,
    onPair: (PairingPayload) -> Unit,
) {
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("8443") }
    var token by remember { mutableStateOf("") }
    var certSha256 by remember { mutableStateOf("") }
    var rawJson by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pair Windows PC Relay") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = rawJson,
                    onValueChange = { text ->
                        rawJson = text
                        ProtocolJson.decodePairingUri(text)?.let { parsed ->
                            host = parsed.host
                            port = parsed.port.toString()
                            token = parsed.token
                            certSha256 = parsed.certSha256
                            errorText = null
                        }
                    },
                    label = { Text("Paste QR JSON (optional)") },
                    singleLine = true,
                )
                OutlinedTextField(value = host, onValueChange = { host = it }, label = { Text("PC LAN IP") }, singleLine = true)
                OutlinedTextField(value = port, onValueChange = { port = it }, label = { Text("Port (default 8443)") }, singleLine = true)
                OutlinedTextField(value = token, onValueChange = { token = it }, label = { Text("Pairing Token") }, singleLine = true)
                OutlinedTextField(value = certSha256, onValueChange = { certSha256 = it }, label = { Text("Cert SHA-256 (64 hex)") }, singleLine = true)
                if (errorText != null) {
                    Text(errorText!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsedPort = port.toIntOrNull()
                    val cleanCert = certSha256.trim().lowercase()
                    when {
                        host.isBlank() -> errorText = "Enter PC LAN IP"
                        parsedPort == null || parsedPort !in 1024..65535 -> errorText = "Invalid port"
                        token.trim().length < 16 -> errorText = "Invalid pairing token"
                        cleanCert.length != 64 || !cleanCert.all { it in '0'..'9' || it in 'a'..'f' } ->
                            errorText = "Cert SHA-256 must be 64 hex characters"
                        else -> onPair(PairingPayload(host.trim(), parsedPort, token.trim(), cleanCert))
                    }
                },
            ) {
                Text("Save Pairing")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
