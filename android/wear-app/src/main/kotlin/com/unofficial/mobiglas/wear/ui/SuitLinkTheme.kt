package com.unofficial.mobiglas.wear.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.CurvedTextStyle
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Typography
import com.unofficial.mobiglas.protocol.MobiGlasConfig
import com.unofficial.mobiglas.protocol.ThemePreset
import com.unofficial.mobiglas.wear.R

val ChakraPetchFontFamily: FontFamily = FontFamily(
    Font(R.font.chakra_petch_medium, FontWeight.Medium),
    Font(R.font.chakra_petch_semibold, FontWeight.SemiBold),
    Font(R.font.chakra_petch_bold, FontWeight.Bold),
)

val TabularNumericStyle = TextStyle(
    fontFamily = ChakraPetchFontFamily,
    fontFeatureSettings = "tnum",
)

val SuitLinkTypography: Typography = Typography(
    defaultFontFamily = ChakraPetchFontFamily,
)

/**
 * Compact optical typography tokens tuned for the 227 dp circular SuitLink spatial HUD
 * (Wear M3 defaults are sized for full-width list rows and truncate inside 2x2 pods).
 */
@Immutable
data class SuitLinkHudTextStyles(
    val curvedHeader: CurvedTextStyle = CurvedTextStyle(
        fontFamily = ChakraPetchFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 8.2.sp,
    ),
    val arcGaugeLabel: CurvedTextStyle = CurvedTextStyle(
        fontFamily = ChakraPetchFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 7.6.sp,
    ),
    val podLabel: TextStyle = TextStyle(
        fontFamily = ChakraPetchFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 8.5.sp,
        lineHeight = 10.sp,
        letterSpacing = 0.4.sp,
    ),
    val podValue: TextStyle = TextStyle(
        fontFamily = ChakraPetchFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 13.sp,
        lineHeight = 15.sp,
        fontFeatureSettings = "tnum",
    ),
    val podValueCompact: TextStyle = TextStyle(
        fontFamily = ChakraPetchFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        lineHeight = 13.sp,
        fontFeatureSettings = "tnum",
    ),
    val miniLabel: TextStyle = TextStyle(
        fontFamily = ChakraPetchFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 7.5.sp,
        lineHeight = 9.sp,
        letterSpacing = 0.3.sp,
    ),
    val miniValue: TextStyle = TextStyle(
        fontFamily = ChakraPetchFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 9.5.sp,
        lineHeight = 11.sp,
        fontFeatureSettings = "tnum",
    ),
    val footer: TextStyle = TextStyle(
        fontFamily = ChakraPetchFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 8.sp,
        lineHeight = 9.5.sp,
        letterSpacing = 0.3.sp,
    ),
    val locationHero: TextStyle = TextStyle(
        fontFamily = ChakraPetchFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 14.5.sp,
        lineHeight = 17.sp,
        letterSpacing = 0.45.sp,
    ),
    val wingLabel: TextStyle = TextStyle(
        fontFamily = ChakraPetchFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 7.6.sp,
        lineHeight = 9.5.sp,
        letterSpacing = 0.35.sp,
    ),
    val wingValue: TextStyle = TextStyle(
        fontFamily = ChakraPetchFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 11.5.sp,
        lineHeight = 13.5.sp,
        letterSpacing = 0.35.sp,
        fontFeatureSettings = "tnum",
    ),
    val contractTitle: TextStyle = TextStyle(
        fontFamily = ChakraPetchFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 9.5.sp,
        lineHeight = 11.5.sp,
        letterSpacing = 0.35.sp,
        fontFeatureSettings = "tnum",
    ),
    val contractObjective: TextStyle = TextStyle(
        fontFamily = ChakraPetchFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 8.2.sp,
        lineHeight = 10.sp,
        letterSpacing = 0.2.sp,
    ),
)

val SuitLinkHudText = SuitLinkHudTextStyles()

/**
 * Authoritative Wear Compose palette synced to the SuitLink v6 watch face (`DESIGN.md`).
 */
@Immutable
data class SuitLinkPalette(
    val accent: Color,
    val accentSecondary: Color,
    val trackArc: Color,
    val podFill: Color,
    val podBorder: Color,
    val podBorderCore: Color,
    val reticleTick: Color,
    val dotColor: Color,
    val radialCenter: Color,
    val radialMid: Color,
    val textHero: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val iconTint: Color,
    val safe: Color,
    val hazard: Color,
    val warning: Color,
)

fun suitLinkPaletteFor(config: MobiGlasConfig): SuitLinkPalette {
    val accent = Color(config.activeAccentArgb)
    val trackArc = when (config.themePreset) {
        ThemePreset.CLASSIC_CYAN -> Color(0xFF172E3B)
        ThemePreset.MICROTECH_FROST -> Color(0xFF172B45)
        ThemePreset.DRAKE_AMBER -> Color(0xFF3B280D)
        ThemePreset.AEGIS_CRIMSON -> Color(0xFF3B1216)
        ThemePreset.MEDIC_EMERALD -> Color(0xFF0D3528)
    }
    val podBorder = if (config.themePreset == ThemePreset.CLASSIC_CYAN && config.customAccentArgb == null) {
        Color(0xFF64BCE0)
    } else {
        accent.copy(alpha = 0.85f)
    }
    return SuitLinkPalette(
        accent = accent,
        accentSecondary = Color(config.themePreset.secondaryHex),
        trackArc = trackArc,
        podFill = Color(config.themePreset.surfaceHex).copy(alpha = 0.82f),
        podBorder = podBorder,
        podBorderCore = Color(0x66B8F0FF),
        reticleTick = Color(0xFFB0D0E0),
        dotColor = Color(0xFF7094AD),
        radialCenter = Color(0xFF051018),
        radialMid = Color(0xFF030A10),
        textHero = Color(0xFFE6FBFF),
        textPrimary = Color(0xFFF2FBFF),
        textSecondary = Color(0xFFD4ECF6),
        textMuted = Color(0xFFB8D2DF),
        iconTint = Color(0xFFE4F8FF),
        safe = Color(config.themePreset.safeHex),
        hazard = Color(config.themePreset.dangerHex),
        warning = Color(0xFFFF9500),
    )
}

val LocalSuitLinkPalette = staticCompositionLocalOf {
    suitLinkPaletteFor(MobiGlasConfig())
}

@Composable
fun SuitLinkTheme(
    config: MobiGlasConfig,
    content: @Composable () -> Unit,
) {
    val palette = remember(config.themePreset, config.customAccentArgb) {
        suitLinkPaletteFor(config)
    }
    val colorScheme = remember(config.themePreset, config.customAccentArgb) {
        val surface = Color(config.themePreset.surfaceHex)
        ColorScheme(
            primary = palette.accent,
            primaryDim = palette.accent.copy(alpha = 0.72f),
            onPrimary = Color(0xFF00141A),
            primaryContainer = surface,
            onPrimaryContainer = palette.textHero,
            secondary = palette.accentSecondary,
            secondaryDim = palette.accentSecondary.copy(alpha = 0.72f),
            onSecondary = Color(0xFF00141A),
            surfaceContainer = surface,
            surfaceContainerLow = surface.copy(alpha = 0.72f),
            surfaceContainerHigh = surface,
            onSurface = palette.textPrimary,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.podBorder,
            outlineVariant = palette.trackArc,
            background = Color.Black,
            onBackground = palette.textPrimary,
            error = palette.hazard,
            onError = Color(0xFF280003),
        )
    }

    CompositionLocalProvider(LocalSuitLinkPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = SuitLinkTypography,
            content = content,
        )
    }
}
