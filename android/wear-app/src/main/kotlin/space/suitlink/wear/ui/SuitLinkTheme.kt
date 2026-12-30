package space.suitlink.wear.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.CurvedTextStyle
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Typography
import space.suitlink.protocol.SuitLinkConfig
import space.suitlink.wear.R
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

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
        fontSize = 7.0.sp,
        lineHeight = 8.5.sp,
        letterSpacing = 0.28.sp,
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
        fontSize = 6.5.sp,
        lineHeight = 8.0.sp,
        letterSpacing = 0.22.sp,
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
        fontSize = 6.8.sp,
        lineHeight = 8.2.sp,
        letterSpacing = 0.28.sp,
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
 * Authoritative Wear Compose palette synced to the SuitLink 21-theme cross-surface contract (`DESIGN.md`).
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
    val ekgTrace: Color,
    val ekgGlow: Color,
    val ambientBorder: Color,
    val safe: Color,
    val hazard: Color,
    val warning: Color,
    val cold: Color,
    val onPrimary: Color,
    val onSecondary: Color,
)

private fun contrastRatio(a: Color, b: Color): Float {
    val la = a.luminance()
    val lb = b.luminance()
    val lighter = max(la, lb)
    val darker = min(la, lb)
    return (lighter + 0.05f) / (darker + 0.05f)
}

internal fun computeLuminanceSafeOnColor(background: Color): Color {
    val darkTinted = Color(0xFF050A0E)
    val lightTinted = Color(0xFFF7FCFF)
    val cDarkTinted = contrastRatio(background, darkTinted)
    val cLightTinted = contrastRatio(background, lightTinted)
    return when {
        cDarkTinted >= 4.5f && cDarkTinted >= cLightTinted -> darkTinted
        cLightTinted >= 4.5f -> lightTinted
        contrastRatio(background, Color.Black) >= contrastRatio(background, Color.White) -> Color.Black
        else -> Color.White
    }
}

private fun rgbToHsv(color: Color): Triple<Float, Float, Float> {
    val r = color.red
    val g = color.green
    val b = color.blue
    val maxVal = max(r, max(g, b))
    val minVal = min(r, min(g, b))
    val delta = maxVal - minVal
    val h = when {
        delta <= 1e-6f -> 0f
        maxVal == r -> ((g - b) / delta).let { if (it < 0f) it + 6f else it } * 60f
        maxVal == g -> (((b - r) / delta) + 2f) * 60f
        else -> (((r - g) / delta) + 4f) * 60f
    }
    val s = if (maxVal <= 1e-6f) 0f else delta / maxVal
    return Triple(h % 360f, s, maxVal)
}

private fun hueDistanceDeg(h1: Float, h2: Float): Float {
    val d = abs(h1 - h2) % 360f
    return min(d, 360f - d)
}

private fun pickCollisionSafeCandidate(
    baseColor: Color,
    accentHue: Float,
    surface: Color,
    candidates: List<Color>,
    avoidHues: List<Float> = emptyList(),
): Color {
    val baseHue = rgbToHsv(baseColor).first
    if (hueDistanceDeg(accentHue, baseHue) >= 25f) return baseColor

    return candidates.firstOrNull { cand ->
        val h = rgbToHsv(cand).first
        hueDistanceDeg(accentHue, h) >= 25f &&
            avoidHues.all { hueDistanceDeg(it, h) >= 25f } &&
            contrastRatio(cand, surface) >= 4.5f
    } ?: candidates.firstOrNull { cand ->
        val h = rgbToHsv(cand).first
        hueDistanceDeg(accentHue, h) >= 25f && contrastRatio(cand, surface) >= 4.5f
    } ?: candidates.firstOrNull { cand ->
        hueDistanceDeg(accentHue, rgbToHsv(cand).first) >= 25f
    } ?: baseColor
}

fun suitLinkPaletteFor(config: SuitLinkConfig): SuitLinkPalette {
    val preset = config.themePreset
    val surface = Color(preset.surfaceHex)
    val customArgb = config.customAccentArgb

    val accent = Color(customArgb ?: preset.primaryHex)
    val podBorder = if (customArgb != null) accent.copy(alpha = 0.85f) else Color(preset.podBorderHex)
    val ekgGlow = if (customArgb != null) accent else Color(preset.ekgGlowHex)
    val onPrimary = if (customArgb != null) computeLuminanceSafeOnColor(accent) else Color(preset.onPrimaryHex)

    val baseSafe = Color(preset.safeHex)
    val baseWarning = Color(preset.warningHex)
    val baseHazard = Color(preset.dangerHex)

    val (safe, warning, hazard) = if (customArgb != null) {
        val (accentHue, accentSat, _) = rgbToHsv(accent)
        if (accentSat < 0.25f) {
            Triple(baseSafe, baseWarning, baseHazard)
        } else {
            val resolvedHazard = pickCollisionSafeCandidate(
                baseColor = baseHazard,
                accentHue = accentHue,
                surface = surface,
                candidates = listOf(
                    Color(0xFFE838A8),
                    Color(0xFFFF7E1A),
                    Color(0xFFFF3884),
                    Color(0xFFFF4769),
                    Color(0xFFFF5A5F),
                ),
                avoidHues = listOf(rgbToHsv(baseWarning).first),
            )
            val resolvedWarning = pickCollisionSafeCandidate(
                baseColor = baseWarning,
                accentHue = accentHue,
                surface = surface,
                candidates = listOf(
                    Color(0xFFEAFF38),
                    Color(0xFFFF6B1A),
                    Color(0xFFB8FF1A),
                    Color(0xFFFFE600),
                    Color(0xFFFF9500),
                ),
                avoidHues = listOf(rgbToHsv(resolvedHazard).first),
            )
            val resolvedSafe = pickCollisionSafeCandidate(
                baseColor = baseSafe,
                accentHue = accentHue,
                surface = surface,
                candidates = listOf(
                    Color(0xFF38E8FF),
                    Color(0xFF66EB5E),
                    Color(0xFF38E8D0),
                    Color(0xFF3EE8AC),
                ),
            )
            Triple(resolvedSafe, resolvedWarning, resolvedHazard)
        }
    } else {
        Triple(baseSafe, baseWarning, baseHazard)
    }

    return SuitLinkPalette(
        accent = accent,
        accentSecondary = Color(preset.secondaryHex),
        trackArc = Color(preset.trackHex),
        podFill = surface.copy(alpha = 0.82f),
        podBorder = podBorder,
        podBorderCore = Color(preset.podBorderCoreHex),
        reticleTick = Color(preset.reticleTickHex),
        dotColor = Color(preset.dotColorHex),
        radialCenter = Color(preset.radialCenterHex),
        radialMid = Color(preset.radialMidHex),
        textHero = Color(preset.heroHex),
        textPrimary = Color(preset.textPrimaryHex),
        textSecondary = Color(preset.textSecondaryHex),
        textMuted = Color(preset.textMutedHex),
        iconTint = Color(preset.iconTintHex),
        ekgTrace = Color(preset.ekgTraceHex),
        ekgGlow = ekgGlow,
        ambientBorder = Color(preset.ambientBorderHex),
        safe = safe,
        hazard = hazard,
        warning = warning,
        cold = Color(preset.coldHex),
        onPrimary = onPrimary,
        onSecondary = Color(preset.onSecondaryHex),
    )
}

val LocalSuitLinkPalette = staticCompositionLocalOf {
    suitLinkPaletteFor(SuitLinkConfig())
}

@Composable
fun SuitLinkTheme(
    config: SuitLinkConfig,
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
            onPrimary = palette.onPrimary,
            primaryContainer = surface,
            onPrimaryContainer = palette.textHero,
            secondary = palette.accentSecondary,
            secondaryDim = palette.accentSecondary.copy(alpha = 0.72f),
            onSecondary = palette.onSecondary,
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
            onError = computeLuminanceSafeOnColor(palette.hazard),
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
