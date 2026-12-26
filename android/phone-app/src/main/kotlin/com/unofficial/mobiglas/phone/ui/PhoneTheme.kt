package com.unofficial.mobiglas.phone.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import com.unofficial.mobiglas.protocol.MobiGlasConfig

@Composable
fun PhoneMobiGlasTheme(
    config: MobiGlasConfig,
    content: @Composable () -> Unit,
) {
    val colors = remember(config.themePreset, config.customAccentArgb) {
        val accent = Color(config.activeAccentArgb)
        val secondary = Color(config.themePreset.secondaryHex)
        val surfaceContainer = Color(config.themePreset.surfaceHex)

        darkColorScheme(
            primary = accent,
            onPrimary = Color(0xFF00141A),
            secondary = secondary,
            onSecondary = Color(0xFF041A22),
            background = Color(0xFF050A0E),
            onBackground = Color(0xFFE6F4F8),
            surface = Color(0xFF071017),
            onSurface = Color(0xFFE6F4F8),
            surfaceVariant = surfaceContainer,
            onSurfaceVariant = Color(0xFFB3CDD6),
            error = Color(0xFFFF5A5F),
            onError = Color(0xFF280003),
        )
    }

    MaterialTheme(
        colorScheme = colors,
        content = content,
    )
}
